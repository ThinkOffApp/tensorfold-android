#include <jni.h>
#include <stdlib.h>
#include <stdint.h>
#include <stddef.h>
#include <stdio.h>
#include <string.h>
#include <android/log.h>
extern int tf_vk_chat_generate_messages(const char*,const uint8_t*,size_t,void(*)(void*,const uint8_t*,size_t),void*);
extern void tf_vk_chat_stop(void);
extern int tf_chat_generate_messages(const char*,const uint8_t*,size_t,void(*)(void*,const uint8_t*,size_t),void*);
extern void tf_chat_stop(void);
extern void tf_vk_chat_reset(void);
extern int tf_vk_chat_export_cache(const char*);
extern int tf_vk_chat_queue_cache(const char*);
/* Weak: engines before 27 Dec 2026 do not have it. */
extern void tf_vk_chat_background(int on) __attribute__((weak));
typedef struct {
    JNIEnv *env;
    jobject stream;
    jmethodID method;
    uint8_t last[256];
    size_t last_len;
} Callback;

static void output(void *opaque, const uint8_t *bytes, size_t n) {
    Callback *callback = opaque;
    JNIEnv *env = callback->env;
    if ((*env)->ExceptionCheck(env)) {
        // Do not let native generation continue after a Java stream callback failed.
        tf_vk_chat_stop();
        tf_chat_stop();
        return;
    }

    callback->last_len = n < sizeof(callback->last) ? n : sizeof(callback->last) - 1;
    if (callback->last_len) memcpy(callback->last, bytes, callback->last_len);
    callback->last[callback->last_len] = 0;

    jbyteArray chunk = (*env)->NewByteArray(env, (jsize)n);
    if (!chunk) return; // Keep the pending JVM exception for the native entry point to return.
    (*env)->SetByteArrayRegion(env, chunk, 0, (jsize)n, (const jbyte *)bytes);
    if (!(*env)->ExceptionCheck(env)) (*env)->CallVoidMethod(env, callback->stream, callback->method, chunk);
    (*env)->DeleteLocalRef(env, chunk);
    if ((*env)->ExceptionCheck(env)) {
        tf_vk_chat_stop();
        tf_chat_stop();
    }
}

JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_generateNative(
        JNIEnv *env, jclass cls, jstring model, jbyteArray prompt, jobject stream) {
    (void)cls;
    const char *model_path = (*env)->GetStringUTFChars(env, model, 0);
    if (!model_path) return;
    jbyte *prompt_bytes = (*env)->GetByteArrayElements(env, prompt, 0);
    if (!prompt_bytes) {
        (*env)->ReleaseStringUTFChars(env, model, model_path);
        return;
    }

    jclass stream_class = (*env)->GetObjectClass(env, stream);
    jmethodID method = (*env)->GetMethodID(env, stream_class, "token", "([B)V");
    if (!method) goto done;

    Callback callback = {.env = env, .stream = stream, .method = method};
    size_t prompt_len = (size_t)(*env)->GetArrayLength(env, prompt);
    int code = -2;
    const char *disable_vulkan = getenv("TF_DISABLE_VULKAN");
    if (!disable_vulkan || disable_vulkan[0] != '1') {
        code = tf_vk_chat_generate_messages(model_path, (const uint8_t *)prompt_bytes,
                prompt_len, output, &callback);
    }
    if (code == -2 && !(*env)->ExceptionCheck(env)) {
        callback.last_len = 0;
        callback.last[0] = 0;
        setenv("TF_CPU_EXPERT_POOL_BYTES", "67108864", 1);
        setenv("TF_QWEN4_RESIDENT_Q8", "1", 1);
        setenv("TF_CPU_THREADS", "6", 1);
        code = tf_chat_generate_messages(model_path, (const uint8_t *)prompt_bytes,
                prompt_len, output, &callback);
    }
    if (code <= -3 && !(*env)->ExceptionCheck(env)) {
        jclass error_class = (*env)->FindClass(env,
                "com/thinkoff/tensorfold/EngineBridge$PromptTooLong");
        char message[32];
        snprintf(message, sizeof(message), "%d", -3 - code);
        if (error_class) (*env)->ThrowNew(env, error_class, message);
        goto done;
    }
    if (code && !(*env)->ExceptionCheck(env)) {
        char message[384];
        if (callback.last_len) {
            snprintf(message, sizeof(message),
                    "TensorFold generation failed (code %d): %.*s", code,
                    (int)callback.last_len, (const char *)callback.last);
        } else {
            snprintf(message, sizeof(message),
                    "TensorFold generation failed (code %d); native engine supplied no detail", code);
        }
        __android_log_print(ANDROID_LOG_ERROR, "TensorFoldEngine",
                "generation failed: code=%d prompt_bytes=%zu detail=%s",
                code, prompt_len, callback.last_len ? (const char *)callback.last : "<none>");
        jclass error_class = (*env)->FindClass(env, "java/lang/IllegalStateException");
        if (error_class) (*env)->ThrowNew(env, error_class, message);
    }

done:
    (*env)->DeleteLocalRef(env, stream_class);
    (*env)->ReleaseByteArrayElements(env, prompt, prompt_bytes, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, model, model_path);
}
JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_stopNative(JNIEnv*e,jclass c){(void)e;(void)c;tf_vk_chat_stop();tf_chat_stop();}
JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_resetNative(JNIEnv*e,jclass c){(void)e;(void)c;tf_vk_chat_reset();}
JNIEXPORT jint JNICALL Java_com_thinkoff_tensorfold_EngineBridge_exportKvNative(JNIEnv*e,jclass c,jstring path){(void)c;const char*p=(*e)->GetStringUTFChars(e,path,0);if(!p)return -1;int result=tf_vk_chat_export_cache(p);(*e)->ReleaseStringUTFChars(e,path,p);return result;}
JNIEXPORT jint JNICALL Java_com_thinkoff_tensorfold_EngineBridge_queueKvNative(JNIEnv*e,jclass c,jstring path){(void)c;const char*p=(*e)->GetStringUTFChars(e,path,0);if(!p)return -1;int result=tf_vk_chat_queue_cache(p);(*e)->ReleaseStringUTFChars(e,path,p);return result;}
JNIEXPORT jboolean JNICALL Java_com_thinkoff_tensorfold_EngineBridge_canGiveMemoryBackNative(JNIEnv*e,jclass c){(void)e;(void)c;return tf_vk_chat_background?JNI_TRUE:JNI_FALSE;}
JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_backgroundNative(JNIEnv*e,jclass c,jboolean on){(void)e;(void)c;if(tf_vk_chat_background)tf_vk_chat_background(on?1:0);}

extern void tf_vk_chat_unload(void) __attribute__((weak));
JNIEXPORT jboolean JNICALL Java_com_thinkoff_tensorfold_EngineBridge_unloadNative(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    if (!tf_vk_chat_unload) return JNI_FALSE;
    tf_vk_chat_unload();
    return JNI_TRUE;
}

/* The document UI reports an unavailable engine on binaries built before saved prefixes. */
extern int tf_vk_chat_count_tokens(const char *, const uint8_t *, size_t, int) __attribute__((weak));
extern int tf_vk_chat_prefill_and_save(const char *, const uint8_t *, size_t, const char *) __attribute__((weak));
extern int tf_vk_chat_prefill_progress(void) __attribute__((weak));
extern void tf_vk_chat_set_state_file(const char *) __attribute__((weak));

JNIEXPORT jboolean JNICALL Java_com_thinkoff_tensorfold_DocumentEngine_supported(JNIEnv *e, jclass cls) {
    (void)e; (void)cls;
    return tf_vk_chat_count_tokens && tf_vk_chat_prefill_and_save &&
           tf_vk_chat_prefill_progress && tf_vk_chat_set_state_file;
}

JNIEXPORT jint JNICALL Java_com_thinkoff_tensorfold_DocumentEngine_progress(JNIEnv *e, jclass cls) {
    (void)e; (void)cls;
    return tf_vk_chat_prefill_progress ? tf_vk_chat_prefill_progress() : 0;
}

JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_DocumentEngine_use(JNIEnv *e, jclass cls, jstring path) {
    (void)cls;
    if (!tf_vk_chat_set_state_file) return;
    const char *p = path ? (*e)->GetStringUTFChars(e, path, NULL) : NULL;
    tf_vk_chat_set_state_file(p);
    if (p) (*e)->ReleaseStringUTFChars(e, path, p);
}

JNIEXPORT jint JNICALL Java_com_thinkoff_tensorfold_DocumentEngine_run(
        JNIEnv *e, jclass cls, jstring model, jbyteArray bytes, jboolean prefix, jstring save) {
    if (!Java_com_thinkoff_tensorfold_DocumentEngine_supported(e, cls)) return -1;
    const char *m = (*e)->GetStringUTFChars(e, model, NULL);
    if (!m) return -1;
    jint result = -1;
    jsize n = (*e)->GetArrayLength(e, bytes);
    jbyte *b = (*e)->GetByteArrayElements(e, bytes, NULL);
    if (b) {
        if (!save) {
            result = tf_vk_chat_count_tokens(m, (const uint8_t *)b, (size_t)n, prefix ? 1 : 0);
        } else {
            const char *file = (*e)->GetStringUTFChars(e, save, NULL);
            if (file) {
                result = tf_vk_chat_prefill_and_save(m, (const uint8_t *)b, (size_t)n, file);
                (*e)->ReleaseStringUTFChars(e, save, file);
            }
        }
        (*e)->ReleaseByteArrayElements(e, bytes, b, JNI_ABORT);
    }
    (*e)->ReleaseStringUTFChars(e, model, m);
    return result;
}

extern int tf_vk_chat_document_source(void) __attribute__((weak));
extern void tf_vk_chat_trim_memory(int level) __attribute__((weak));

JNIEXPORT jint JNICALL Java_com_thinkoff_tensorfold_DocumentEngine_source(JNIEnv *e, jclass cls) {
    (void)e; (void)cls;
    return tf_vk_chat_document_source ? tf_vk_chat_document_source() : -1;
}

JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_trimIdleNative(JNIEnv *e, jclass cls) {
    (void)e; (void)cls;
    if (tf_vk_chat_trim_memory) tf_vk_chat_trim_memory(10);
}
