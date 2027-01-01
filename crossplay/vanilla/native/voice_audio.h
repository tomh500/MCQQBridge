#pragma once
#include "voice_core.h"
#include <atomic>
#include <condition_variable>
#include <mutex>
#include <thread>

namespace master::voice {
std::vector<Device> devices(bool input);

class AudioEngine {
    struct Captured { Audio audio; Clock::time_point time; std::uint64_t generation; };
    mutable std::mutex mutex_;
    std::condition_variable_any wake_;
    Settings settings_;
    bool capture_ = false;
    bool input_failed_ = false;
    bool output_failed_ = false;
    std::uint64_t generation_ = 0;
    std::uint64_t session_generation_ = 0;
    std::deque<Captured> captured_;
    std::deque<TimedPacket> received_;
    std::jthread worker_;
    void run(std::stop_token stop);
public:
    explicit AudioEngine(Settings settings);
    ~AudioEngine();
    void configure(Settings settings);
    void capture(bool requested);
    void receive(Packet packet);
    std::optional<Audio> poll();
    void reset();
    bool input_failed() const;
    bool output_failed() const;
};
}
