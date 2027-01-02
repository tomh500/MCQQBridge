#include "voice_jni.h"

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_8) != JNI_OK) return JNI_ERR;
    jclass type = env->FindClass("java/lang/ClassLoader");
    if (!type) return JNI_ERR;
    auto get = env->GetStaticMethodID(type, "getSystemClassLoader", "()Ljava/lang/ClassLoader;");
    jobject loader = get ? env->CallStaticObjectMethod(type, get) : nullptr;
    bool ready = loader && !env->ExceptionCheck() && register_voice_natives(env, loader);
    if (loader) env->DeleteLocalRef(loader);
    env->DeleteLocalRef(type);
    return ready ? JNI_VERSION_1_8 : JNI_ERR;
}
