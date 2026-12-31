#include <jni.h>
#include <jvmti.h>
#include <windows.h>
#include <cstdio>
#include <filesystem>
#include <string>

namespace {
jclass transformer = nullptr;
jmethodID transform = nullptr;

bool target(const char* name) {
    return name && (std::string(name) == "net/minecraft/client/Minecraft" ||
        std::string(name) == "net/minecraft/network/protocol/common/custom/DiscardedPayload" ||
        std::string(name) == "net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl");
}

void JNICALL class_file(jvmtiEnv* ti, JNIEnv* env, jclass, jobject, const char* name,
        jobject, jint length, const unsigned char* bytes, jint* out_length, unsigned char** out) {
    if (!transformer || !target(name)) return;
    jbyteArray input = env->NewByteArray(length);
    if (!input) return;
    env->SetByteArrayRegion(input, 0, length, reinterpret_cast<const jbyte*>(bytes));
    jstring class_name = env->NewStringUTF(name);
    auto result = static_cast<jbyteArray>(env->CallStaticObjectMethod(transformer, transform, class_name, input));
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        std::fprintf(stderr, "[VanillaMaster] Hook failed: %s\n", name);
    } else if (result) {
        jsize size = env->GetArrayLength(result);
        if (ti->Allocate(size, out) == JVMTI_ERROR_NONE) {
            env->GetByteArrayRegion(result, 0, size, reinterpret_cast<jbyte*>(*out));
            *out_length = size;
            std::fprintf(stderr, "[VanillaMaster] Hooked %s\n", name);
        }
    }
    if (result) env->DeleteLocalRef(result);
    env->DeleteLocalRef(class_name);
    env->DeleteLocalRef(input);
}

void JNICALL vm_init(jvmtiEnv* ti, JNIEnv* env, jthread) {
    jclass local = env->FindClass("top/luotiany1/mcqq/crossplay/VanillaTransformer");
    if (local) {
        transformer = static_cast<jclass>(env->NewGlobalRef(local));
        transform = env->GetStaticMethodID(transformer, "transform", "(Ljava/lang/String;[B)[B");
        env->DeleteLocalRef(local);
    }
    if (env->ExceptionCheck() || !transformer || !transform) {
        env->ExceptionDescribe();
        env->FatalError("VanillaMaster Java bridge could not be loaded");
        return;
    }
    if (ti->SetEventNotificationMode(JVMTI_ENABLE, JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, nullptr) != JVMTI_ERROR_NONE)
        env->FatalError("VanillaMaster class hook could not be enabled");
}
}

extern "C" JNIEXPORT jint JNICALL Agent_OnLoad(JavaVM* vm, char* options, void*) {
    jvmtiEnv* ti = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&ti), JVMTI_VERSION_1_2) != JNI_OK) return JNI_ERR;
    HMODULE module = nullptr;
    if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
            reinterpret_cast<LPCWSTR>(&Agent_OnLoad), &module)) return JNI_ERR;
    wchar_t path[32768];
    DWORD size = GetModuleFileNameW(module, path, 32768);
    if (!size || size >= 32768) return JNI_ERR;
    auto jar = std::filesystem::path(path).parent_path() / L"VanillaMaster-0.1.0.jar";
    // The bridge is selected locally beside this DLL, never by a server packet.
    if (options && *options) {
        std::fprintf(stderr, "[VanillaMaster] This agent takes no options\n");
        return JNI_ERR;
    }
    auto utf8 = jar.u8string();
    std::error_code file_error;
    if (!std::filesystem::is_regular_file(jar, file_error) ||
            ti->AddToSystemClassLoaderSearch(reinterpret_cast<const char*>(utf8.c_str())) != JVMTI_ERROR_NONE) {
        std::fprintf(stderr, "[VanillaMaster] Missing or unreadable sibling VanillaMaster-0.1.0.jar\n");
        return JNI_ERR;
    }
    jvmtiCapabilities capabilities{};
    capabilities.can_generate_all_class_hook_events = 1;
    if (ti->AddCapabilities(&capabilities) != JVMTI_ERROR_NONE) return JNI_ERR;
    jvmtiEventCallbacks callbacks{};
    callbacks.VMInit = vm_init;
    callbacks.ClassFileLoadHook = class_file;
    if (ti->SetEventCallbacks(&callbacks, sizeof(callbacks)) != JVMTI_ERROR_NONE ||
            ti->SetEventNotificationMode(JVMTI_ENABLE, JVMTI_EVENT_VM_INIT, nullptr) != JVMTI_ERROR_NONE)
        return JNI_ERR;
    return JNI_OK;
}
