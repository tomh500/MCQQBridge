#include "overlay_jni.h"
#include <windows.h>
#include <array>
#include <string>
namespace {
HANDLE pipe = INVALID_HANDLE_VALUE;
ULONGLONG retry_at = 0;
void disconnect() { if (pipe != INVALID_HANDLE_VALUE) CloseHandle(pipe); pipe = INVALID_HANDLE_VALUE; }
bool connect() {
    if (pipe != INVALID_HANDLE_VALUE) return true;
    if (GetTickCount64() < retry_at) return false;
    retry_at = GetTickCount64() + 1000;
    auto name = L"\\\\.\\pipe\\GalClient-" + std::to_wstring(GetCurrentProcessId());
    pipe = CreateFileW(name.c_str(), GENERIC_READ | GENERIC_WRITE, 0, nullptr, OPEN_EXISTING, FILE_FLAG_WRITE_THROUGH, nullptr);
    if (pipe == INVALID_HANDLE_VALUE) return false;
    DWORD mode = PIPE_READMODE_MESSAGE | PIPE_NOWAIT;
    if (!SetNamedPipeHandleState(pipe, &mode, nullptr, nullptr)) { disconnect(); return false; }
    return true;
}
void JNICALL send(JNIEnv* env, jclass, jbyteArray data) {
    if (!data) return;
    jsize size = env->GetArrayLength(data);
    if (size < 1 || size > 16384 || !connect()) return;
    std::array<jbyte, 16384> bytes{};
    env->GetByteArrayRegion(data, 0, size, bytes.data());
    if (env->ExceptionCheck()) return;
    DWORD written = 0;
    if (!WriteFile(pipe, bytes.data(), static_cast<DWORD>(size), &written, nullptr) || written != static_cast<DWORD>(size)) disconnect();
}
jbyteArray JNICALL poll(JNIEnv* env, jclass) {
    if (!connect()) return nullptr;
    DWORD available = 0;
    if (!PeekNamedPipe(pipe, nullptr, 0, nullptr, &available, nullptr)) { disconnect(); return nullptr; }
    if (!available) return nullptr;
    std::array<jbyte, 16384> bytes{}; DWORD read = 0;
    if (!ReadFile(pipe, bytes.data(), static_cast<DWORD>(bytes.size()), &read, nullptr)) { disconnect(); return nullptr; }
    jbyteArray result = env->NewByteArray(static_cast<jsize>(read));
    if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(read), bytes.data());
    return result;
}
void JNICALL close(JNIEnv*, jclass) { disconnect(); }
}
bool register_overlay_natives(JNIEnv* env, jobject loader) {
    jclass loader_type = env->GetObjectClass(loader);
    auto method = env->GetMethodID(loader_type, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
    jstring name = env->NewStringUTF("top.luotiany1.mcqq.crossplay.NativeOverlay");
    auto type = static_cast<jclass>(env->CallObjectMethod(loader, method, name));
    bool failed = env->ExceptionCheck();
    env->DeleteLocalRef(loader_type); env->DeleteLocalRef(name);
    if (failed || !type) return false;
    JNINativeMethod methods[]{
        {const_cast<char*>("send"), const_cast<char*>("([B)V"), reinterpret_cast<void*>(send)},
        {const_cast<char*>("poll"), const_cast<char*>("()[B"), reinterpret_cast<void*>(poll)},
        {const_cast<char*>("close"), const_cast<char*>("()V"), reinterpret_cast<void*>(close)}
    };
    bool result = env->RegisterNatives(type, methods, 3) == JNI_OK;
    env->DeleteLocalRef(type); return result;
}
