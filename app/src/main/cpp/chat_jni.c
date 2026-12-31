#include <jni.h>
#include <stdlib.h>
#include <stdint.h>
#include <stddef.h>
extern int tf_vk_chat_generate_messages(const char*,const uint8_t*,size_t,void(*)(void*,const uint8_t*,size_t),void*);
extern void tf_vk_chat_stop(void);
extern int tf_chat_generate_messages(const char*,const uint8_t*,size_t,void(*)(void*,const uint8_t*,size_t),void*);
extern void tf_chat_stop(void);
/* Weak: engines before 27 Dec 2026 do not have it. */
extern void tf_vk_chat_background(int on) __attribute__((weak));
typedef struct {JNIEnv *env; jobject stream; jmethodID method;} Callback;
static void output(void *opaque,const uint8_t *bytes,size_t n){Callback*c=opaque;JNIEnv*e=c->env;if((*e)->ExceptionCheck(e))return;jbyteArray a=(*e)->NewByteArray(e,(jsize)n);if(!a)return;(*e)->SetByteArrayRegion(e,a,0,(jsize)n,(const jbyte*)bytes);(*e)->CallVoidMethod(e,c->stream,c->method,a);(*e)->DeleteLocalRef(e,a);}
JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_generateNative(JNIEnv*e,jclass cls,jstring model,jbyteArray prompt,jobject stream){(void)cls;const char*m=(*e)->GetStringUTFChars(e,model,0);if(!m)return;jbyte*p=(*e)->GetByteArrayElements(e,prompt,0);if(!p){(*e)->ReleaseStringUTFChars(e,model,m);return;}jclass sc=(*e)->GetObjectClass(e,stream);jmethodID method=(*e)->GetMethodID(e,sc,"token","([B)V");if(!method)goto done;Callback c={e,stream,method};size_t plen=(size_t)(*e)->GetArrayLength(e,prompt);int code=-2;const char*dis=getenv("TF_DISABLE_VULKAN");if(!dis||dis[0]!='1'){code=tf_vk_chat_generate_messages(m,(const uint8_t*)p,plen,output,&c);}if(code==-2){setenv("TF_CPU_EXPERT_POOL_BYTES","67108864",1);setenv("TF_QWEN4_RESIDENT_Q8","1",1);setenv("TF_CPU_THREADS","6",1);code=tf_chat_generate_messages(m,(const uint8_t*)p,plen,output,&c);}if(code&&!(*e)->ExceptionCheck(e)){jclass err=(*e)->FindClass(e,"java/lang/IllegalStateException");(*e)->ThrowNew(e,err,"TensorFold generation failed; check model files and memory");}done:(*e)->DeleteLocalRef(e,sc);(*e)->ReleaseByteArrayElements(e,prompt,p,JNI_ABORT);(*e)->ReleaseStringUTFChars(e,model,m);}
JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_stopNative(JNIEnv*e,jclass c){(void)e;(void)c;tf_vk_chat_stop();tf_chat_stop();}
JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_resetNative(JNIEnv*e,jclass c){(void)e;(void)c;}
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
