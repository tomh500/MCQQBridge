#include "voice_audio.h"
#include <windows.h>
#include <mmsystem.h>
#include <algorithm>
#include <memory>

namespace master::voice {
namespace {
std::string utf8(const wchar_t* value) {
    int size = WideCharToMultiByte(CP_UTF8, 0, value, -1, nullptr, 0, nullptr, nullptr);
    if (size <= 1) return {};
    std::string text(size, '\0');
    WideCharToMultiByte(CP_UTF8, 0, value, -1, text.data(), size, nullptr, nullptr);
    text.pop_back();
    return text;
}
std::string device_id(bool input, UINT index) {
    if (input) {
        WAVEINCAPSW caps{};
        if (waveInGetDevCapsW(index, &caps, sizeof(caps)) != MMSYSERR_NOERROR) return {};
        return "winmm:in:" + std::to_string(index) + ":" + utf8(caps.szPname);
    }
    WAVEOUTCAPSW caps{};
    if (waveOutGetDevCapsW(index, &caps, sizeof(caps)) != MMSYSERR_NOERROR) return {};
    return "winmm:out:" + std::to_string(index) + ":" + utf8(caps.szPname);
}
std::optional<UINT> device_index(bool input, const std::string& id) {
    if (id.empty()) return WAVE_MAPPER;
    UINT count = input ? waveInGetNumDevs() : waveOutGetNumDevs();
    for (UINT index = 0; index < count; ++index) if (device_id(input, index) == id) return index;
    return std::nullopt;
}

struct Block {
    WAVEHDR header{};
    std::vector<std::int16_t> pcm;
};

class WaveDevice {
    HWAVEIN input_ = nullptr;
    HWAVEOUT output_ = nullptr;
    std::array<Block, 3> blocks_;
    std::size_t next_input_ = 0;
public:
    int rate = sample_rate;
    int channels = 1;
    bool open(bool input, const std::string& id) {
        auto index = device_index(input, id);
        if (!index) return false;
        for (int try_rate : {16000, 48000, 44100}) for (int try_channels : {1, 2}) {
            WAVEFORMATEX format{};
            format.wFormatTag = WAVE_FORMAT_PCM;
            format.nChannels = static_cast<WORD>(try_channels);
            format.nSamplesPerSec = try_rate;
            format.wBitsPerSample = 16;
            format.nBlockAlign = static_cast<WORD>(try_channels * 2);
            format.nAvgBytesPerSec = try_rate * format.nBlockAlign;
            MMRESULT result = input ? waveInOpen(&input_, *index, &format, 0, 0, CALLBACK_NULL)
                                    : waveOutOpen(&output_, *index, &format, 0, 0, CALLBACK_NULL);
            if (result != MMSYSERR_NOERROR) { input_ = nullptr; output_ = nullptr; continue; }
            rate = try_rate; channels = try_channels;
            for (auto& block : blocks_) {
                block.pcm.assign(rate * frame_ms / 1000 * channels, 0);
                block.header.lpData = reinterpret_cast<LPSTR>(block.pcm.data());
                block.header.dwBufferLength = static_cast<DWORD>(block.pcm.size() * sizeof(std::int16_t));
                result = input ? waveInPrepareHeader(input_, &block.header, sizeof(WAVEHDR))
                               : waveOutPrepareHeader(output_, &block.header, sizeof(WAVEHDR));
                if (result != MMSYSERR_NOERROR) break;
                if (input && waveInAddBuffer(input_, &block.header, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
                    result = MMSYSERR_ERROR; break;
                }
            }
            if (result == MMSYSERR_NOERROR && (!input || waveInStart(input_) == MMSYSERR_NOERROR)) return true;
            close();
        }
        return false;
    }
    bool is_open() const { return input_ || output_; }
    std::optional<Pcm> capture(double gain) {
        if (!input_) return std::nullopt;
        auto& block = blocks_[next_input_];
        auto flags = InterlockedCompareExchange(reinterpret_cast<volatile LONG*>(&block.header.dwFlags), 0, 0);
        if (!(flags & WHDR_DONE)) return std::nullopt;
        std::optional<Pcm> result;
        if (block.header.dwBytesRecorded == block.header.dwBufferLength) result = capture_pcm(block.pcm, rate, channels, gain);
        block.header.dwBytesRecorded = 0;
        if (waveInAddBuffer(input_, &block.header, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) close();
        next_input_ = (next_input_ + 1) % blocks_.size();
        return result;
    }
    bool play(const std::array<int, samples>& pcm, double gain) {
        if (!output_) return false;
        for (auto& block : blocks_) {
            auto flags = InterlockedCompareExchange(reinterpret_cast<volatile LONG*>(&block.header.dwFlags), 0, 0);
            if (flags & WHDR_INQUEUE) continue;
            auto converted = playback_pcm(pcm, rate, channels, gain);
            std::copy(converted.begin(), converted.end(), block.pcm.begin());
            return waveOutWrite(output_, &block.header, sizeof(WAVEHDR)) == MMSYSERR_NOERROR;
        }
        return true;
    }
    void close() {
        if (input_) {
            waveInReset(input_);
            for (auto& block : blocks_) if (block.header.dwFlags & WHDR_PREPARED)
                waveInUnprepareHeader(input_, &block.header, sizeof(WAVEHDR));
            waveInClose(input_); input_ = nullptr;
        }
        if (output_) {
            waveOutReset(output_);
            for (auto& block : blocks_) if (block.header.dwFlags & WHDR_PREPARED)
                waveOutUnprepareHeader(output_, &block.header, sizeof(WAVEHDR));
            waveOutClose(output_); output_ = nullptr;
        }
        for (auto& block : blocks_) { block.header = {}; block.pcm.clear(); }
        next_input_ = 0;
    }
    ~WaveDevice() { close(); }
};
}

std::vector<Device> devices(bool input) {
    std::vector<Device> result{{"", ""}};
    UINT count = input ? waveInGetNumDevs() : waveOutGetNumDevs();
    for (UINT index = 0; index < count; ++index) {
        if (input) {
            WAVEINCAPSW caps{};
            if (waveInGetDevCapsW(index, &caps, sizeof(caps)) == MMSYSERR_NOERROR) result.push_back({device_id(true, index), utf8(caps.szPname)});
        } else {
            WAVEOUTCAPSW caps{};
            if (waveOutGetDevCapsW(index, &caps, sizeof(caps)) == MMSYSERR_NOERROR) result.push_back({device_id(false, index), utf8(caps.szPname)});
        }
    }
    return result;
}

AudioEngine::AudioEngine(Settings settings) : settings_(std::move(settings)), worker_([this](auto stop) { run(stop); }) {}
AudioEngine::~AudioEngine() { worker_.request_stop(); wake_.notify_all(); if (worker_.joinable()) worker_.join(); }
void AudioEngine::configure(Settings settings) {
    std::lock_guard lock(mutex_);
    if (settings.input != settings_.input) { ++generation_; captured_.clear(); input_failed_ = false; }
    if (settings.output != settings_.output) output_failed_ = false;
    settings_ = std::move(settings); wake_.notify_all();
}
void AudioEngine::capture(bool requested) {
    std::lock_guard lock(mutex_);
    if (capture_ != requested) { capture_ = requested; ++generation_; captured_.clear(); if (requested) input_failed_ = false; }
    wake_.notify_all();
}
void AudioEngine::receive(Packet packet) {
    std::lock_guard lock(mutex_);
    if (received_.size() == 64) received_.pop_front();
    received_.push_back({std::move(packet), Clock::now()}); wake_.notify_all();
}
std::optional<Audio> AudioEngine::poll() {
    std::lock_guard lock(mutex_);
    while (!captured_.empty()) {
        auto frame = std::move(captured_.front()); captured_.pop_front();
        if (capture_ && frame.generation == generation_ && Clock::now() - frame.time < std::chrono::milliseconds(200)) return frame.audio;
    }
    return std::nullopt;
}
void AudioEngine::reset() {
    std::lock_guard lock(mutex_);
    capture_ = false; ++generation_; ++session_generation_; captured_.clear(); received_.clear(); input_failed_ = false; output_failed_ = false;
    wake_.notify_all();
}
bool AudioEngine::input_failed() const { std::lock_guard lock(mutex_); return input_failed_; }
bool AudioEngine::output_failed() const { std::lock_guard lock(mutex_); return output_failed_; }

void AudioEngine::run(std::stop_token stop) {
    WaveDevice input, output;
    Mixer mixer;
    std::string input_id, output_id;
    std::uint64_t generation = 0, session_generation = 0, failed_generation = static_cast<std::uint64_t>(-1);
    auto next_mix = Clock::now(), last_audio = next_mix, retry_output = next_mix;
    while (!stop.stop_requested()) {
        Settings settings;
        bool capture_requested;
        bool input_reset = false, session_reset = false;
        std::deque<TimedPacket> received;
        {
            std::unique_lock lock(mutex_);
            wake_.wait_for(lock, stop, std::chrono::milliseconds(5), [] { return false; });
            settings = settings_; capture_requested = capture_;
            if (generation != generation_) {
                generation = generation_;
                input_reset = true;
            }
            if (session_generation != session_generation_) { session_generation = session_generation_; session_reset = true; }
            received.swap(received_);
        }
        if (stop.stop_requested()) break;
        if (input_reset) input.close();
        if (session_reset) { input.close(); output.close(); mixer.reset(); }
        if (!capture_requested || settings.input != input_id) input.close();
        input_id = settings.input;
        if (capture_requested && !input.is_open() && failed_generation != generation) {
            if (!input.open(true, input_id)) {
                failed_generation = generation;
                std::lock_guard lock(mutex_); input_failed_ = true;
            }
        }
        if (capture_requested && input.is_open()) {
            if (auto pcm = input.capture(settings.mic_gain)) {
                auto frame = encode(*pcm);
                std::lock_guard lock(mutex_);
                if (capture_ && generation == generation_) {
                    if (captured_.size() == 4) captured_.pop_front();
                    captured_.push_back({frame, Clock::now(), generation});
                }
            }
            if (!input.is_open()) {
                failed_generation = generation;
                std::lock_guard lock(mutex_); input_failed_ = true;
            }
        }
        if (settings.output != output_id || settings.volume == 0) {
            output.close(); mixer.reset(); output_id = settings.output;
        }
        auto now = Clock::now();
        for (auto& frame : received) if (now - frame.received < std::chrono::milliseconds(200) && settings.volume > 0)
            mixer.receive(std::move(frame.packet), frame.received);
        if (now < next_mix) continue;
        next_mix = now + std::chrono::milliseconds(frame_ms);
        std::array<int, samples> mix{};
        bool has_audio = mixer.mix(mix, now);
        if (has_audio) last_audio = now;
        else if (now - last_audio >= std::chrono::seconds(2)) output.close();
        if (has_audio && !output.is_open() && now >= retry_output) {
            bool opened = output.open(false, output_id);
            { std::lock_guard lock(mutex_); output_failed_ = !opened; }
            if (!opened) retry_output = now + std::chrono::seconds(3);
        }
        if (output.is_open() && !output.play(mix, settings.volume)) {
            output.close(); retry_output = now + std::chrono::seconds(3);
            std::lock_guard lock(mutex_); output_failed_ = true;
        }
    }
}
}
