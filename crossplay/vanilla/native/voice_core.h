#pragma once

#include <array>
#include <chrono>
#include <cstdint>
#include <deque>
#include <filesystem>
#include <optional>
#include <span>
#include <string>
#include <vector>

namespace master::voice {
inline constexpr int sample_rate = 16000;
inline constexpr int frame_ms = 40;
inline constexpr int samples = 640;
inline constexpr int audio_bytes = 324;
using Pcm = std::array<std::int16_t, samples>;
using Audio = std::array<std::uint8_t, audio_bytes>;
using SpeakerId = std::array<std::uint8_t, 16>;
using Clock = std::chrono::steady_clock;

Audio encode(const Pcm& pcm);
std::optional<Pcm> decode(std::span<const std::uint8_t> bytes);

struct Packet {
    SpeakerId speaker;
    std::string name;
    std::uint8_t channel;
    std::uint8_t gain;
    Audio audio;
};
std::optional<Packet> decode_packet(std::span<const std::uint8_t> bytes);

struct Settings {
    std::string input;
    std::string output;
    double mic_gain = 1;
    double volume = 1;
    bool world_listening = false;
    static Settings load(const std::filesystem::path& path);
    bool save(const std::filesystem::path& path) const;
};

struct Device {
    std::string id;
    std::string name;
};

class TalkGate {
    bool released_ = false;
public:
    bool update(bool ready, bool down, bool unobstructed, bool focused, double gain) {
        if (!down) released_ = true;
        bool result = ready && released_ && down && unobstructed && focused && gain > 0;
        if (!result && down) released_ = false;
        return result;
    }
    void reset() { released_ = false; }
};

struct TimedPacket { Packet packet; Clock::time_point received; };
class Mixer {
    struct Stream {
        SpeakerId speaker;
        Clock::time_point start;
        Clock::time_point last;
        std::deque<TimedPacket> queue;
    };
    std::vector<Stream> streams_;
public:
    void receive(Packet packet, Clock::time_point now);
    bool mix(std::array<int, samples>& output, Clock::time_point now);
    void reset() { streams_.clear(); }
};

std::int16_t clamp(int value);
Pcm capture_pcm(std::span<const std::int16_t> input, int rate, int channels, double gain);
std::vector<std::int16_t> playback_pcm(const std::array<int, samples>& input, int rate, int channels, double gain);
}
