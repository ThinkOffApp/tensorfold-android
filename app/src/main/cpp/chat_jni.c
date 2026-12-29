#include <jni.h>
#include <stdlib.h>
#include <stdint.h>
#include <stddef.h>
#include <stdio.h>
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
typedef struct {JNIEnv *env; jobject stream; jmethodID method;} Callback;
static void output(void *opaque,const uint8_t *bytes,size_t n){Callback*c=opaque;JNIEnv*e=c->env;if((*e)->ExceptionCheck(e))return;jbyteArray a=(*e)->NewByteArray(e,(jsize)n);if(!a)return;(*e)->SetByteArrayRegion(e,a,0,(jsize)n,(const jbyte*)bytes);(*e)->CallVoidMethod(e,c->stream,c->method,a);(*e)->DeleteLocalRef(e,a);}
JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_generateNative(JNIEnv*e,jclass cls,jstring model,jbyteArray prompt,jobject stream){(void)cls;const char*m=(*e)->GetStringUTFChars(e,model,0);if(!m)return;jbyte*p=(*e)->GetByteArrayElements(e,prompt,0);if(!p){(*e)->ReleaseStringUTFChars(e,model,m);return;}jclass sc=(*e)->GetObjectClass(e,stream);jmethodID method=(*e)->GetMethodID(e,sc,"token","([B)V");if(!method)goto done;Callback c={e,stream,method};size_t plen=(size_t)(*e)->GetArrayLength(e,prompt);int code=-2;const char*dis=getenv("TF_DISABLE_VULKAN");if(!dis||dis[0]!='1'){code=tf_vk_chat_generate_messages(m,(const uint8_t*)p,plen,output,&c);}if(code==-2){setenv("TF_CPU_EXPERT_POOL_BYTES","67108864",1);setenv("TF_QWEN4_RESIDENT_Q8","1",1);setenv("TF_CPU_THREADS","6",1);code=tf_chat_generate_messages(m,(const uint8_t*)p,plen,output,&c);}if(code<=-3 && !(*e)->ExceptionCheck(e)){
    jclass err=(*e)->FindClass(e,"com/thinkoff/tensorfold/EngineBridge$PromptTooLong");
    char message[32];
    snprintf(message,sizeof(message),"%d",-3-code);
    if(err)(*e)->ThrowNew(e,err,message);
    goto done;
}
if(code&&!(*e)->ExceptionCheck(e)){__android_log_print(ANDROID_LOG_ERROR,"TensorFoldEngine","generation failed: code=%d prompt_bytes=%zu",code,plen);jclass err=(*e)->FindClass(e,"java/lang/IllegalStateException");char message[96];snprintf(message,sizeof(message),"TensorFold generation failed (code %d)",code);(*e)->ThrowNew(e,err,message);}done:(*e)->DeleteLocalRef(e,sc);(*e)->ReleaseByteArrayElements(e,prompt,p,JNI_ABORT);(*e)->ReleaseStringUTFChars(e,model,m);}
JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_stopNative(JNIEnv*e,jclass c){(void)e;(void)c;tf_vk_chat_stop();tf_chat_stop();}
JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_resetNative(JNIEnv*e,jclass c){(void)e;(void)c;tf_vk_chat_reset();}
JNIEXPORT jint JNICALL Java_com_thinkoff_tensorfold_EngineBridge_exportKvNative(JNIEnv*e,jclass c,jstring path){(void)c;const char*p=(*e)->GetStringUTFChars(e,path,0);if(!p)return -1;int result=tf_vk_chat_export_cache(p);(*e)->ReleaseStringUTFChars(e,path,p);return result;}
JNIEXPORT jint JNICALL Java_com_thinkoff_tensorfold_EngineBridge_queueKvNative(JNIEnv*e,jclass c,jstring path){(void)c;const char*p=(*e)->GetStringUTFChars(e,path,0);if(!p)return -1;int result=tf_vk_chat_queue_cache(p);(*e)->ReleaseStringUTFChars(e,path,p);return result;}
JNIEXPORT jboolean JNICALL Java_com_thinkoff_tensorfold_EngineBridge_canGiveMemoryBackNative(JNIEnv*e,jclass c){(void)e;(void)c;return tf_vk_chat_background?JNI_TRUE:JNI_FALSE;}
JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_EngineBridge_backgroundNative(JNIEnv*e,jclass c,jboolean on){(void)e;(void)c;if(tf_vk_chat_background)tf_vk_chat_background(on?1:0);}
