#include "voice_jni.h"
#include "voice_audio.h"
#include <windows.h>
#include <algorithm>
#include <cmath>
#include <memory>
#include <optional>
#include <sstream>

using namespace master::voice;
namespace {
void check_java(JNIEnv* env) {
    if (env->ExceptionCheck()) throw std::runtime_error("Minecraft adapter raised an exception");
}
std::string string_value(JNIEnv* env, jstring text) {
    if (!text) return {};
    const jchar* value = env->GetStringChars(text, nullptr);
    if (!value) { check_java(env); return {}; }
    int length = env->GetStringLength(text);
    int bytes = WideCharToMultiByte(CP_UTF8, 0, reinterpret_cast<const wchar_t*>(value), length, nullptr, 0, nullptr, nullptr);
    std::string result(bytes, '\0');
    WideCharToMultiByte(CP_UTF8, 0, reinterpret_cast<const wchar_t*>(value), length, result.data(), bytes, nullptr, nullptr);
    env->ReleaseStringChars(text, value);
    return result;
}
jstring java_string(JNIEnv* env, const std::string& text) {
    int length = MultiByteToWideChar(CP_UTF8, 0, text.data(), static_cast<int>(text.size()), nullptr, 0);
    std::wstring value(length, L'\0');
    MultiByteToWideChar(CP_UTF8, 0, text.data(), static_cast<int>(text.size()), value.data(), length);
    return env->NewString(reinterpret_cast<const jchar*>(value.data()), length);
}

struct Bindings {
    jclass type = nullptr;
    jmethodID send, open, refresh, finish, message, label, measure, fill, text, face, button, slider;
    explicit Bindings(JNIEnv* env) {
        jclass local = env->FindClass("top/luotiany1/mcqq/crossplay/NativeVoiceBindings");
        if (!local) throw std::runtime_error("Native rendering adapter missing");
        type = static_cast<jclass>(env->NewGlobalRef(local));
        env->DeleteLocalRef(local);
        try {
            auto method = [&](const char* name, const char* signature) {
                auto id = env->GetStaticMethodID(type, name, signature);
                check_java(env);
                if (!id) throw std::runtime_error("Native rendering ABI mismatch");
                return id;
            };
            send = method("send", "(Ljava/lang/String;[B)Z");
            open = method("openSettings", "()V"); refresh = method("refresh", "()V"); finish = method("finish", "()V");
            message = method("message", "(Ljava/lang/String;)V");
            label = method("label", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
            measure = method("measure", "(Ljava/lang/String;)I");
            fill = method("fill", "(Ljava/lang/Object;IIIII)V");
            text = method("text", "(Ljava/lang/Object;Ljava/lang/String;III)V");
            face = method("face", "(Ljava/lang/Object;Ljava/lang/String;III)V");
            button = method("button", "(Ljava/lang/Object;Ljava/lang/String;IIIIZZ)V");
            slider = method("slider", "(Ljava/lang/Object;IIIID)V");
        } catch (...) { env->DeleteGlobalRef(type); type = nullptr; throw; }
    }
};
std::unique_ptr<Bindings> bindings;
Bindings& bridge(JNIEnv* env) { if (!bindings) bindings = std::make_unique<Bindings>(env); return *bindings; }

std::string label(JNIEnv* env, const std::string& key, const std::optional<std::string>& arg = std::nullopt) {
    auto& b = bridge(env);
    jstring name = java_string(env, key), argument = arg ? java_string(env, *arg) : nullptr;
    auto result = static_cast<jstring>(env->CallStaticObjectMethod(b.type, b.label, name, argument));
    check_java(env);
    auto value = string_value(env, result);
    if (result) env->DeleteLocalRef(result);
    if (argument) env->DeleteLocalRef(argument);
    env->DeleteLocalRef(name);
    return value;
}
int measure(JNIEnv* env, const std::string& value) {
    auto& b = bridge(env); jstring text = java_string(env, value);
    int result = env->CallStaticIntMethod(b.type, b.measure, text); check_java(env); env->DeleteLocalRef(text); return result;
}
void fill(JNIEnv* env, jobject graphics, int x, int y, int right, int bottom, std::uint32_t color) {
    auto& b = bridge(env); env->CallStaticVoidMethod(b.type, b.fill, graphics, x, y, right, bottom, static_cast<jint>(color));
    check_java(env);
}
void text(JNIEnv* env, jobject graphics, const std::string& value, int x, int y, std::uint32_t color) {
    auto& b = bridge(env); jstring message = java_string(env, value);
    env->CallStaticVoidMethod(b.type, b.text, graphics, message, x, y, static_cast<jint>(color)); check_java(env); env->DeleteLocalRef(message);
}
bool send(JNIEnv* env, const std::string& action, std::span<const std::uint8_t> bytes) {
    auto& b = bridge(env); jstring name = java_string(env, action);
    jbyteArray payload = env->NewByteArray(static_cast<jsize>(bytes.size()));
    env->SetByteArrayRegion(payload, 0, static_cast<jsize>(bytes.size()), reinterpret_cast<const jbyte*>(bytes.data()));
    bool result = env->CallStaticBooleanMethod(b.type, b.send, name, payload) == JNI_TRUE;
    check_java(env);
    env->DeleteLocalRef(name); env->DeleteLocalRef(payload); return result;
}
std::string fit(JNIEnv* env, std::string value, int width) {
    if (width <= 0) return {};
    if (measure(env, value) <= width) return value;
    const std::string suffix = "…";
    int available = width - measure(env, suffix);
    if (available <= 0) return {};
    while (!value.empty() && measure(env, value) > available) {
        auto index = value.size() - 1;
        while (index > 0 && (static_cast<unsigned char>(value[index]) & 0xc0) == 0x80) --index;
        value.resize(index);
    }
    return value + suffix;
}
std::string uuid(const SpeakerId& value) {
    const char* digits = "0123456789abcdef";
    std::string result;
    for (std::size_t index = 0; index < value.size(); ++index) {
        if (index == 4 || index == 6 || index == 8 || index == 10) result += '-';
        result += digits[value[index] >> 4]; result += digits[value[index] & 15];
    }
    return result;
}
struct Talker { Packet packet; Clock::time_point seen; };
struct Session {
    std::filesystem::path path;
    Settings settings;
    std::unique_ptr<AudioEngine> audio;
    TalkGate gate;
    std::vector<Talker> talkers;
    bool ready = false, requested = false, range_allowed = false, down = false, ui_input_failed = false;
    std::optional<bool> sent_world;
    std::string self, self_name;
    Clock::time_point last_upload{};
    std::vector<Device> inputs, outputs;
    int top = 0;
    explicit Session(std::filesystem::path file) : path(std::move(file)), settings(Settings::load(path)), audio(std::make_unique<AudioEngine>(settings)) {}
    void reset() {
        ready = false; sent_world.reset(); gate.reset(); talkers.clear(); last_upload = {}; audio->reset();
    }
};
std::unique_ptr<Session> session;

template<class Function> void guarded(JNIEnv* env, Function&& function) {
    try { function(); }
    catch (const std::exception& failure) {
        if (!env->ExceptionCheck()) {
            jclass type = env->FindClass("java/lang/IllegalStateException");
            env->ThrowNew(type, failure.what()); env->DeleteLocalRef(type);
        }
    } catch (...) {
        if (!env->ExceptionCheck()) {
            jclass type = env->FindClass("java/lang/IllegalStateException");
            env->ThrowNew(type, "Native voice failure"); env->DeleteLocalRef(type);
        }
    }
}
void JNICALL initialize(JNIEnv* env, jclass, jstring file) {
    guarded(env, [&] {
        if (session) throw std::runtime_error("Native voice already initialized");
        const jchar* path = env->GetStringChars(file, nullptr);
        check_java(env);
        if (!path) throw std::runtime_error("Missing settings path");
        std::wstring value(reinterpret_cast<const wchar_t*>(path), env->GetStringLength(file));
        env->ReleaseStringChars(file, path);
        bridge(env);
        session = std::make_unique<Session>(std::filesystem::path(value));
    });
}
void JNICALL tick(JNIEnv* env, jclass, jint flags, jstring self, jstring name) {
    guarded(env, [&] {
        if (!session) return;
        auto& s = *session;
        s.self = string_value(env, self); s.self_name = string_value(env, name); s.down = (flags & 2) != 0;
        s.range_allowed = (flags & 32) != 0;
        bool free_screen = (flags & 8) != 0;
        if (s.requested || ((flags & 4) && free_screen)) {
            s.requested = false; s.ui_input_failed = s.audio->input_failed();
            auto& b = bridge(env); env->CallStaticVoidMethod(b.type, b.open); free_screen = false;
            check_java(env);
        }
        bool available = (flags & 1) != 0;
        if (s.ready && !available) s.reset();
        s.ready = available; s.range_allowed = (flags & 32) != 0;
        if (available && s.range_allowed && (!s.sent_world || *s.sent_world != s.settings.world_listening)) {
            std::uint8_t value = s.settings.world_listening ? 1 : 0;
            if (send(env, "galvoice:listen_mode_v1", {&value, 1})) s.sent_world = s.settings.world_listening;
        }
        bool talking = s.gate.update(available, s.down, free_screen, (flags & 16) != 0, s.settings.mic_gain);
        s.audio->capture(talking);
        if (!talking) s.last_upload = {};
        else for (int count = 0; count < 3; ++count) {
            auto frame = s.audio->poll();
            if (!frame || !send(env, "galvoice:upload_v1", *frame)) break;
            s.last_upload = Clock::now();
        }
        auto now = Clock::now();
        std::erase_if(s.talkers, [&](const auto& talker) { return now - talker.seen > std::chrono::milliseconds(800); });
    });
}
void JNICALL receive(JNIEnv* env, jclass, jbyteArray payload, jstring self, jboolean available) {
    guarded(env, [&] {
        if (!session || !available || !payload) return;
        int size = env->GetArrayLength(payload);
        if (size < 0 || size > 19 + 64 + audio_bytes) return;
        std::vector<std::uint8_t> bytes(size);
        env->GetByteArrayRegion(payload, 0, size, reinterpret_cast<jbyte*>(bytes.data()));
        auto packet = decode_packet(bytes);
        if (!packet || uuid(packet->speaker) == string_value(env, self)) return;
        auto& s = *session;
        auto found = std::find_if(s.talkers.begin(), s.talkers.end(), [&](const auto& value) { return value.packet.speaker == packet->speaker; });
        if (found == s.talkers.end()) {
            if (s.talkers.size() >= 24) s.talkers.erase(s.talkers.begin());
            s.talkers.push_back({*packet, Clock::now()});
        } else { found->packet = *packet; found->seen = Clock::now(); }
        if (s.settings.volume > 0) s.audio->receive(std::move(*packet));
    });
}
void JNICALL draw(JNIEnv* env, jclass, jobject graphics, jint width, jint height) {
    guarded(env, [&] {
        if (!session || session->self.empty()) return;
        auto& s = *session;
        struct Badge { std::string id, name, status; std::uint32_t accent; };
        std::vector<Badge> badges;
        auto now = Clock::now();
        for (const auto& talker : s.talkers) {
            if (now - talker.seen > std::chrono::milliseconds(800)) continue;
            auto channel = talker.packet.channel;
            std::string key = channel == 0 ? (s.sent_world.value_or(false) ? "world" : "nearby") : channel == 1 ? "team" : "spectator";
            std::uint32_t accent = channel == 0 ? 0xff8fe6b7 : channel == 1 ? 0xff8fcaff : 0xffd3b3ff;
            badges.push_back({uuid(talker.packet.speaker), talker.packet.name, label(env, "galvoice.channel." + key), accent});
        }
        if (s.down && s.audio->input_failed()) badges.push_back({s.self, s.self_name, label(env, "galvoice.error.input"), 0xffffa991});
        else if (s.last_upload != Clock::time_point{} && now - s.last_upload < std::chrono::milliseconds(800))
            badges.push_back({s.self, s.self_name, label(env, "galvoice.sending"), 0xff8fe6b7});
        if (badges.empty()) return;
        int available = std::max(1, width - 12);
        int shown = std::min(static_cast<int>(badges.size()), std::min(3, std::max(1, (available + 3) / 75)));
        if (shown < static_cast<int>(badges.size()) && shown > 1 && shown * 75 + 26 > available) --shown;
        int hidden = static_cast<int>(badges.size()) - shown;
        int maximum = std::max(28, (available - (hidden ? 26 : 0) - (shown - 1) * 3) / shown);
        int x = 5, y = height - 38;
        auto& b = bridge(env);
        for (int index = 0; index < shown; ++index) {
            const auto& badge = badges[index];
            int natural = 24 + std::max(measure(env, badge.name), measure(env, badge.status));
            int size = std::min(maximum, std::max(59, natural));
            fill(env, graphics, x, y, x + size, y + 16, 0xe619222b);
            fill(env, graphics, x, y, x + 2, y + 16, badge.accent);
            jstring id = java_string(env, badge.id);
            env->CallStaticVoidMethod(b.type, b.face, graphics, id, x + 4, y + 2, 12); check_java(env); env->DeleteLocalRef(id);
            text(env, graphics, fit(env, badge.name, size - 23), x + 19, y, 0xfff5f7f8);
            text(env, graphics, fit(env, badge.status, size - 23), x + 19, y + 8, badge.accent);
            x += size + 3;
        }
        if (hidden) {
            fill(env, graphics, x, y, x + 23, y + 16, 0xd919222b);
            text(env, graphics, "+" + std::to_string(hidden), x + 4, y + 4, 0xffe3e9ee);
        }
        if (!s.talkers.empty() && s.audio->output_failed()) {
            auto error = fit(env, label(env, "galvoice.error.output"), available - 8);
            fill(env, graphics, 5, y + 18, 13 + measure(env, error), y + 29, 0xd919222b);
            text(env, graphics, error, 9, y + 19, 0xffffa991);
        }
    });
}
void JNICALL reset(JNIEnv*, jclass) { if (session) session->reset(); }
void JNICALL request(JNIEnv*, jclass) { if (session) session->requested = true; }
void JNICALL close(JNIEnv*, jclass) { session.reset(); }

std::string device_label(JNIEnv* env, bool input, const std::vector<Device>& devices, const std::string& selected) {
    auto found = std::find_if(devices.begin(), devices.end(), [&](const auto& value) { return value.id == selected; });
    std::string name = found == devices.end() ? label(env, "galvoice.device.missing") : found->id.empty() ? label(env, "galvoice.device.default") : found->name;
    return label(env, input ? "galvoice.device.input" : "galvoice.device.output", name);
}
void JNICALL build_ui(JNIEnv* env, jclass, jobject screen, jint width, jint height) {
    guarded(env, [&] {
        if (!session) return;
        auto& s = *session; auto& b = bridge(env);
        int range = s.range_allowed ? 24 : 0;
        s.top = std::max(22, (height - 132 - range) / 2);
        int size = std::min(300, width - 24), x = (width - size) / 2;
        s.inputs = devices(true); s.outputs = devices(false);
        auto button = [&](const std::string& value, int y, int action, bool active = true) {
            jstring caption = java_string(env, value);
            env->CallStaticVoidMethod(b.type, b.button, screen, caption, x, y, size, action, active ? JNI_TRUE : JNI_FALSE, action < 2 ? JNI_TRUE : JNI_FALSE);
            check_java(env);
            env->DeleteLocalRef(caption);
        };
        auto active = [](const auto& list, const std::string& selected) {
            return list.size() > 1 || std::none_of(list.begin(), list.end(), [&](const auto& value) { return value.id == selected; });
        };
        button(device_label(env, true, s.inputs, s.settings.input), s.top, 0, active(s.inputs, s.settings.input));
        button(device_label(env, false, s.outputs, s.settings.output), s.top + 24, 1, active(s.outputs, s.settings.output));
        env->CallStaticVoidMethod(b.type, b.slider, screen, 2, x, s.top + 48, size, s.settings.mic_gain);
        check_java(env);
        env->CallStaticVoidMethod(b.type, b.slider, screen, 3, x, s.top + 72, size, s.settings.volume);
        check_java(env);
        if (s.range_allowed) button(label(env, s.settings.world_listening ? "galvoice.listen.world" : "galvoice.listen.nearby"), s.top + 96, 4);
        button(label(env, "gui.done"), s.top + 108 + range, 5);
    });
}
void JNICALL draw_ui(JNIEnv* env, jclass, jobject graphics, jint width) {
    guarded(env, [&] {
        if (!session) return;
        auto title = label(env, "galvoice.settings");
        text(env, graphics, title, (width - measure(env, title)) / 2, session->top - 19, 0xffffffff);
        std::string key = session->ui_input_failed ? "galvoice.error.input" : session->audio->output_failed() ? "galvoice.error.output" : "";
        if (!key.empty()) {
            auto error = label(env, key);
            text(env, graphics, error, (width - measure(env, error)) / 2,
                    session->top + (session->range_allowed ? 120 : 96), 0xffff9d83);
        }
    });
}
void JNICALL action(JNIEnv* env, jclass, jint value) {
    guarded(env, [&] {
        if (!session) return;
        auto& s = *session; auto& b = bridge(env);
        if (value == 5) { env->CallStaticVoidMethod(b.type, b.finish); check_java(env); return; }
        if (value == 0 || value == 1) {
            auto& list = value == 0 ? s.inputs : s.outputs;
            auto& selected = value == 0 ? s.settings.input : s.settings.output;
            auto found = std::find_if(list.begin(), list.end(), [&](const auto& device) { return device.id == selected; });
            auto index = found == list.end() ? 0 : (static_cast<std::size_t>(found - list.begin()) + 1) % list.size();
            selected = list[index].id;
            if (value == 0) s.ui_input_failed = false;
        } else if (value == 4) s.settings.world_listening = !s.settings.world_listening;
        else return;
        s.audio->configure(s.settings);
        env->CallStaticVoidMethod(b.type, b.refresh);
        check_java(env);
    });
}
void JNICALL slider(JNIEnv* env, jclass, jint action, jdouble value) {
    guarded(env, [&] {
        if (!session || !std::isfinite(value)) return;
        if (action == 2) session->settings.mic_gain = std::clamp(value, 0.0, 2.0);
        else if (action == 3) session->settings.volume = std::clamp(value, 0.0, 2.0);
        session->audio->configure(session->settings);
    });
}
jstring JNICALL slider_label(JNIEnv* env, jclass, jint action, jdouble value) {
    jstring result = nullptr;
    guarded(env, [&] { result = java_string(env, label(env, action == 2 ? "galvoice.mic_gain" : "galvoice.output_volume", std::to_string(static_cast<int>(std::round(value * 100))))); });
    return result;
}
jboolean JNICALL save(JNIEnv* env, jclass) {
    bool result = false;
    guarded(env, [&] {
        result = !session || session->settings.save(session->path);
        if (!result) {
            auto& b = bridge(env); jstring key = java_string(env, "galvoice.error.save");
            env->CallStaticVoidMethod(b.type, b.message, key); check_java(env); env->DeleteLocalRef(key);
        }
    });
    return result ? JNI_TRUE : JNI_FALSE;
}
jbyteArray JNICALL encode_pcm(JNIEnv* env, jclass, jshortArray input) {
    jbyteArray result = nullptr;
    guarded(env, [&] {
        if (!input || env->GetArrayLength(input) != samples) throw std::runtime_error("Expected 640 PCM samples");
        Pcm pcm{}; env->GetShortArrayRegion(input, 0, samples, reinterpret_cast<jshort*>(pcm.data()));
        auto encoded = encode(pcm); result = env->NewByteArray(audio_bytes);
        env->SetByteArrayRegion(result, 0, audio_bytes, reinterpret_cast<const jbyte*>(encoded.data()));
    });
    return result;
}
jshortArray JNICALL decode_audio(JNIEnv* env, jclass, jbyteArray input) {
    jshortArray result = nullptr;
    guarded(env, [&] {
        if (!input || env->GetArrayLength(input) != audio_bytes) return;
        Audio encoded{}; env->GetByteArrayRegion(input, 0, audio_bytes, reinterpret_cast<jbyte*>(encoded.data()));
        auto pcm = decode(encoded); if (!pcm) return;
        result = env->NewShortArray(samples); env->SetShortArrayRegion(result, 0, samples, reinterpret_cast<const jshort*>(pcm->data()));
    });
    return result;
}
}

bool register_voice_natives(JNIEnv* env, jobject system_loader) {
    jclass loader = env->GetObjectClass(system_loader);
    auto load = env->GetMethodID(loader, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
    jstring name = env->NewStringUTF("top.luotiany1.mcqq.crossplay.NativeVoiceCore");
    auto type = static_cast<jclass>(env->CallObjectMethod(system_loader, load, name));
    bool load_failed = env->ExceptionCheck();
    env->DeleteLocalRef(name); env->DeleteLocalRef(loader);
    if (load_failed || !type) return false;
    JNINativeMethod methods[]{
#define NATIVE(name, signature, function) {const_cast<char*>(name), const_cast<char*>(signature), reinterpret_cast<void*>(function)}
        NATIVE("initialize", "(Ljava/lang/String;)V", initialize),
        NATIVE("tick", "(ILjava/lang/String;Ljava/lang/String;)V", tick),
        NATIVE("receive", "([BLjava/lang/String;Z)V", receive),
        NATIVE("draw", "(Ljava/lang/Object;II)V", draw),
        NATIVE("reset", "()V", reset), NATIVE("requestSettings", "()V", request), NATIVE("close", "()V", close),
        NATIVE("buildUi", "(Ljava/lang/Object;II)V", build_ui), NATIVE("drawUi", "(Ljava/lang/Object;I)V", draw_ui),
        NATIVE("action", "(I)V", action), NATIVE("slider", "(ID)V", slider),
        NATIVE("sliderLabel", "(ID)Ljava/lang/String;", slider_label), NATIVE("saveSettings", "()Z", save),
        NATIVE("encode", "([S)[B", encode_pcm), NATIVE("decode", "([B)[S", decode_audio)
#undef NATIVE
    };
    bool result = env->RegisterNatives(type, methods, static_cast<jint>(std::size(methods))) == JNI_OK;
    env->DeleteLocalRef(type);
    return result;
}
