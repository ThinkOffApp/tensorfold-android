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
