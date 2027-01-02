#include <jni.h>
#include <jvmti.h>
#include <windows.h>
#include <atomic>
#include <cstdio>
#include <filesystem>
#include <string>
#include <vector>
#include "overlay_jni.h"

namespace {
jclass transformer = nullptr;
jmethodID transform = nullptr;
std::atomic<bool> failed{false};
std::atomic_flag installing = ATOMIC_FLAG_INIT;

bool target(const char* name) {
    if (!name) return false;
    const std::string value(name);
    return value == "net/minecraft/client/Minecraft" ||
        value == "net/minecraft/network/protocol/common/custom/DiscardedPayload" ||
        value == "net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl" ||
        value == "net/minecraft/client/resources/language/ClientLanguage" ||
        value == "net/minecraft/client/gui/components/ChatComponent" ||
        value == "net/minecraft/client/gui/screens/ChatScreen" ||
        value == "net/minecraft/client/gui/components/events/ContainerEventHandler" ||
        value == "net/minecraft/client/gui/GuiGraphicsExtractor";
}

void property(JNIEnv* env, const char* key, const char* value) {
    jclass system = env->FindClass("java/lang/System");
    jmethodID setter = env->GetStaticMethodID(system, "setProperty", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
    jstring name = env->NewStringUTF(key);
    jstring text = env->NewStringUTF(value);
    jobject previous = env->CallStaticObjectMethod(system, setter, name, text);
    if (env->ExceptionCheck()) { env->ExceptionDescribe(); env->ExceptionClear(); }
    if (previous) env->DeleteLocalRef(previous);
    env->DeleteLocalRef(name);
    env->DeleteLocalRef(text);
    env->DeleteLocalRef(system);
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
        failed = true;
        property(env, "vanillamaster.native.ready", "false");
        property(env, "vanillamaster.status", "failed:unsupported class layout");
        std::fprintf(stderr, "[VanillaMaster] Hook failed: %s\n", name);
    } else if (result) {
        jsize size = env->GetArrayLength(result);
        if (ti->Allocate(size, out) == JVMTI_ERROR_NONE) {
            env->GetByteArrayRegion(result, 0, size, reinterpret_cast<jbyte*>(*out));
            *out_length = size;
            std::fprintf(stderr, "[VanillaMaster] Hooked %s\n", name);
        } else {
            failed = true;
            property(env, "vanillamaster.native.ready", "false");
            property(env, "vanillamaster.status", "failed:hook allocation");
        }
    }
    if (result) env->DeleteLocalRef(result);
    env->DeleteLocalRef(class_name);
    env->DeleteLocalRef(input);
}

bool prepare(jvmtiEnv* ti) {
    HMODULE module = nullptr;
    if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
            reinterpret_cast<LPCWSTR>(&prepare), &module)) return false;
    wchar_t path[32768];
    DWORD size = GetModuleFileNameW(module, path, 32768);
    if (!size || size >= 32768) return false;
    auto jar = std::filesystem::path(path).parent_path() / L"VanillaMaster-0.4.3.jar";
    std::error_code error;
    auto utf8 = jar.u8string();
    if (!std::filesystem::is_regular_file(jar, error) ||
            ti->AddToSystemClassLoaderSearch(reinterpret_cast<const char*>(utf8.c_str())) != JVMTI_ERROR_NONE) return false;
    jvmtiCapabilities capabilities{};
    capabilities.can_generate_all_class_hook_events = 1;
    capabilities.can_retransform_classes = 1;
    return ti->AddCapabilities(&capabilities) == JVMTI_ERROR_NONE;
}

bool install(jvmtiEnv* ti, JNIEnv* env) {
    property(env, "vanillamaster.native.ready", "false");
    property(env, "vanillamaster.status", "loading");
    property(env, "vanillamaster.voice", "false");
    jclass loader_type = env->FindClass("java/lang/ClassLoader");
    jmethodID get_loader = env->GetStaticMethodID(loader_type, "getSystemClassLoader", "()Ljava/lang/ClassLoader;");
    jobject loader = env->CallStaticObjectMethod(loader_type, get_loader);
    if (env->ExceptionCheck() || !loader) { env->DeleteLocalRef(loader_type); return false; }
    jmethodID load = env->GetMethodID(loader_type, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
    jstring name = env->NewStringUTF("top.luotiany1.mcqq.crossplay.VanillaTransformer");
    auto local = static_cast<jclass>(env->CallObjectMethod(loader, load, name));
    bool load_failed = env->ExceptionCheck();
    if (!load_failed && local) {
        transformer = static_cast<jclass>(env->NewGlobalRef(local));
        transform = env->GetStaticMethodID(transformer, "transform", "(Ljava/lang/String;[B)[B");
        env->DeleteLocalRef(local);
    }
    bool overlay_abi = !env->ExceptionCheck() && register_overlay_natives(env, loader);
    env->DeleteLocalRef(name);
    env->DeleteLocalRef(loader);
    env->DeleteLocalRef(loader_type);
    if (env->ExceptionCheck() || !transformer || !transform || !overlay_abi) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        return false;
    }
    return ti->SetEventNotificationMode(JVMTI_ENABLE, JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, nullptr) == JVMTI_ERROR_NONE;
}

void JNICALL vm_init(jvmtiEnv* ti, JNIEnv* env, jthread) {
    if (!install(ti, env)) {
        property(env, "vanillamaster.status", "failed:bridge load");
        return;
    }
    property(env, "vanillamaster.native.ready", "true");
}

bool options_valid(const char* options) {
    if (!options || !*options || std::string(options) == "voice=0") return true;
    return false;
}

bool callbacks(jvmtiEnv* ti) {
    jvmtiEventCallbacks events{};
    events.VMInit = vm_init;
    events.ClassFileLoadHook = class_file;
    return ti->SetEventCallbacks(&events, sizeof(events)) == JVMTI_ERROR_NONE;
}
}

extern "C" JNIEXPORT jint JNICALL Agent_OnLoad(JavaVM* vm, char* options, void*) {
    jvmtiEnv* ti = nullptr;
    if (!options_valid(options) || vm->GetEnv(reinterpret_cast<void**>(&ti), JVMTI_VERSION_1_2) != JNI_OK) return JNI_ERR;
    if (!prepare(ti) || !callbacks(ti)) return JNI_ERR;
    return ti->SetEventNotificationMode(JVMTI_ENABLE, JVMTI_EVENT_VM_INIT, nullptr) == JVMTI_ERROR_NONE ? JNI_OK : JNI_ERR;
}

extern "C" JNIEXPORT jint JNICALL Agent_OnAttach(JavaVM* vm, char* options, void*) {
    if (installing.test_and_set() || transformer) return JNI_ERR;
    jvmtiEnv* ti = nullptr;
    JNIEnv* env = nullptr;
    if (!options_valid(options) || vm->GetEnv(reinterpret_cast<void**>(&ti), JVMTI_VERSION_1_2) != JNI_OK ||
            vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_8) != JNI_OK) return JNI_ERR;
    // Only JVM-supported attach/retransformation is used; disabled attach is not bypassed.
    if (!prepare(ti) || !callbacks(ti) || !install(ti, env)) return JNI_ERR;
    jint count = 0;
    jclass* loaded = nullptr;
    if (ti->GetLoadedClasses(&count, &loaded) != JVMTI_ERROR_NONE) return JNI_ERR;
    std::vector<jclass> selected;
    for (jint index = 0; index < count; ++index) {
        char* signature = nullptr;
        if (ti->GetClassSignature(loaded[index], &signature, nullptr) == JVMTI_ERROR_NONE && signature) {
            std::string name(signature);
            if (name.size() > 2 && target(name.substr(1, name.size() - 2).c_str())) selected.push_back(loaded[index]);
            else env->DeleteLocalRef(loaded[index]);
            ti->Deallocate(reinterpret_cast<unsigned char*>(signature));
        } else env->DeleteLocalRef(loaded[index]);
    }
    ti->Deallocate(reinterpret_cast<unsigned char*>(loaded));
    auto result = selected.empty() ? JVMTI_ERROR_INVALID_CLASS :
        ti->RetransformClasses(static_cast<jint>(selected.size()), selected.data());
    for (jclass type : selected) env->DeleteLocalRef(type);
    if (result != JVMTI_ERROR_NONE || failed) {
        property(env, "vanillamaster.status", "failed:retransformation");
        return JNI_ERR;
    }
    property(env, "vanillamaster.native.ready", "true");
    return JNI_OK;
}
