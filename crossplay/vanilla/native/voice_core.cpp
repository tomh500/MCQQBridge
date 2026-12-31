#include "voice_core.h"
#include <algorithm>
#include <cmath>
#include <fstream>
#include <iomanip>
#include <sstream>
#include <atomic>
#include <windows.h>

namespace master::voice {
namespace {
constexpr int steps[]{7,8,9,10,11,12,13,14,16,17,19,21,23,25,28,31,34,37,41,45,50,55,60,66,73,80,88,97,
    107,118,130,143,157,173,190,209,230,253,279,307,337,371,408,449,494,544,598,658,724,796,876,963,1060,
    1166,1282,1411,1552,1707,1878,2066,2272,2499,2749,3024,3327,3660,4026,4428,4871,5358,5894,6484,
    7132,7845,8630,9493,10442,11487,12635,13899,15289,16818,18500,20350,22385,24623,27086,29794,32767};
constexpr int deltas[]{-1,-1,-1,-1,2,4,6,8};
struct Adpcm {
    int predictor;
    int index;
    int nibble(int code) {
        int step = steps[index];
        int change = step >> 3;
        if (code & 4) change += step;
        if (code & 2) change += step >> 1;
        if (code & 1) change += step >> 2;
        predictor = clamp(predictor + ((code & 8) ? -change : change));
        index = std::clamp(index + deltas[code & 7], 0, 88);
        return predictor;
    }
    int sample(int value) {
        int delta = value - predictor;
        int remaining = std::abs(delta);
        int step = steps[index];
        int code = delta < 0 ? 8 : 0;
        for (int bit = 4; bit > 0; bit >>= 1, step >>= 1) {
            if (remaining >= step) { code |= bit; remaining -= step; }
        }
        nibble(code);
        return code;
    }
};

std::string escape_property(const std::string& value) {
    int count = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, value.data(), static_cast<int>(value.size()), nullptr, 0);
    std::wstring wide(count, L'\0');
    if (count) MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, value.data(), static_cast<int>(value.size()), wide.data(), count);
    std::string out;
    constexpr char hex[] = "0123456789ABCDEF";
    for (wchar_t ch : wide) {
        if (ch == '\\') out += "\\\\";
        else if (ch == '\n') out += "\\n";
        else if (ch == '\r') out += "\\r";
        else if (ch == '\t') out += "\\t";
        else if (ch < 33 || ch > 126) {
            out += "\\u";
            for (int shift : {12, 8, 4, 0}) out += hex[(ch >> shift) & 15];
        } else out += static_cast<char>(ch);
    }
    return out;
}
std::string unescape_property(const std::string& value) {
    std::wstring wide;
    for (std::size_t index = 0; index < value.size(); ++index) {
        wchar_t ch = static_cast<unsigned char>(value[index]);
        if (ch == '\\' && index + 1 < value.size()) {
            ch = value[++index];
            if (ch == 'n') ch = '\n'; else if (ch == 'r') ch = '\r'; else if (ch == 't') ch = '\t';
            else if (ch == 'u' && index + 4 < value.size()) {
                unsigned parsed = 0;
                bool valid = true;
                for (int offset = 1; offset <= 4; ++offset) {
                    unsigned char digit = value[index + offset];
                    int nibble = digit >= '0' && digit <= '9' ? digit - '0' :
                        digit >= 'a' && digit <= 'f' ? digit - 'a' + 10 :
                        digit >= 'A' && digit <= 'F' ? digit - 'A' + 10 : -1;
                    if (nibble < 0) { valid = false; break; }
                    parsed = (parsed << 4) | nibble;
                }
                if (valid) { ch = static_cast<wchar_t>(parsed); index += 4; }
            }
        }
        wide += ch;
    }
    int count = WideCharToMultiByte(CP_UTF8, 0, wide.data(), static_cast<int>(wide.size()), nullptr, 0, nullptr, nullptr);
    std::string out(count, '\0');
    if (count) WideCharToMultiByte(CP_UTF8, 0, wide.data(), static_cast<int>(wide.size()), out.data(), count, nullptr, nullptr);
    return out;
}
double gain(const std::string& value) {
    try { double number = std::stod(value); return std::isfinite(number) ? std::clamp(number, 0.0, 2.0) : 1; }
    catch (...) { return 1; }
}
}

std::int16_t clamp(int value) { return static_cast<std::int16_t>(std::clamp(value, -32768, 32767)); }
Audio encode(const Pcm& pcm) {
    int change = 0;
    for (int index = 1; index <= 16; ++index) change += std::abs(static_cast<int>(pcm[index]) - pcm[index - 1]);
    int initial = 0;
    while (initial < 88 && steps[initial] < change / 16) ++initial;
    Adpcm state{pcm[0], initial};
    Audio bytes{};
    bytes[0] = static_cast<std::uint8_t>(pcm[0]);
    bytes[1] = static_cast<std::uint8_t>(pcm[0] >> 8);
    bytes[2] = static_cast<std::uint8_t>(initial);
    for (int index = 1; index < samples; ++index)
        bytes[4 + (index - 1) / 2] |= static_cast<std::uint8_t>(state.sample(pcm[index]) << (((index - 1) & 1) * 4));
    return bytes;
}

std::optional<Pcm> decode(std::span<const std::uint8_t> bytes) {
    if (bytes.size() != audio_bytes || bytes[2] > 88 || bytes[3] != 0) return std::nullopt;
    Adpcm state{static_cast<std::int16_t>(bytes[0] | (bytes[1] << 8)), bytes[2]};
    Pcm pcm{};
    pcm[0] = static_cast<std::int16_t>(state.predictor);
    for (int index = 1; index < samples; ++index)
        pcm[index] = static_cast<std::int16_t>(state.nibble((bytes[4 + (index - 1) / 2] >> (((index - 1) & 1) * 4)) & 15));
    return pcm;
}

std::optional<Packet> decode_packet(std::span<const std::uint8_t> bytes) {
    if (bytes.size() <= 19 + audio_bytes || bytes.size() > 19 + 64 + audio_bytes) return std::nullopt;
    int length = bytes[18];
    if (bytes[16] > 2 || bytes[17] == 0 || length != static_cast<int>(bytes.size()) - 19 - audio_bytes) return std::nullopt;
    if (!decode(bytes.subspan(19 + length))) return std::nullopt;
    Packet packet{};
    std::copy_n(bytes.begin(), 16, packet.speaker.begin());
    packet.channel = bytes[16]; packet.gain = bytes[17];
    packet.name.assign(reinterpret_cast<const char*>(bytes.data() + 19), length);
    std::copy_n(bytes.begin() + 19 + length, audio_bytes, packet.audio.begin());
    return packet;
}

Settings Settings::load(const std::filesystem::path& path) {
    Settings settings;
    std::ifstream stream(path, std::ios::binary);
    for (std::string line; std::getline(stream, line);) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        auto separator = line.find('=');
        if (separator == std::string::npos || line.starts_with('#') || line.starts_with('!')) continue;
        auto key = line.substr(0, separator), value = unescape_property(line.substr(separator + 1));
        if (key == "input") settings.input = value;
        if (key == "output") settings.output = value;
        if (key == "micGain") settings.mic_gain = gain(value);
        if (key == "volume") settings.volume = gain(value);
        if (key == "worldListening") settings.world_listening = value == "true";
    }
    return settings;
}

bool Settings::save(const std::filesystem::path& path) const {
    static std::atomic<unsigned> sequence{0};
    auto temporary = path;
    temporary += ".native." + std::to_string(GetCurrentProcessId()) + "." + std::to_string(++sequence) + ".tmp";
    struct Cleanup {
        std::filesystem::path path;
        ~Cleanup() { std::error_code error; std::filesystem::remove(path, error); }
    } cleanup{temporary};
    try {
        if (!path.parent_path().empty()) std::filesystem::create_directories(path.parent_path());
        std::ofstream stream(temporary, std::ios::binary | std::ios::trunc);
        stream << "#GalVoice\ninput=" << escape_property(input) << "\noutput=" << escape_property(output)
               << "\nmicGain=" << std::setprecision(17) << mic_gain << "\nvolume=" << volume
               << "\nworldListening=" << (world_listening ? "true" : "false") << '\n';
        stream.flush();
        if (!stream) return false;
        stream.close();
        return MoveFileExW(temporary.c_str(), path.c_str(), MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH) != FALSE;
    } catch (...) { return false; }
}

void Mixer::receive(Packet packet, Clock::time_point now) {
    auto found = std::find_if(streams_.begin(), streams_.end(), [&](const auto& value) { return value.speaker == packet.speaker; });
    if (found == streams_.end()) {
        if (streams_.size() >= 16) return;
        streams_.push_back({packet.speaker, now + std::chrono::milliseconds(frame_ms), now, {}});
        found = streams_.end() - 1;
    }
    found->last = now;
    if (found->queue.size() == 4) found->queue.pop_front();
    found->queue.push_back({std::move(packet), now});
}

bool Mixer::mix(std::array<int, samples>& output, Clock::time_point now) {
    output.fill(0);
    std::erase_if(streams_, [&](const auto& stream) { return now - stream.last > std::chrono::milliseconds(200); });
    bool has_audio = false;
    for (auto& stream : streams_) {
        if (now < stream.start) continue;
        while (!stream.queue.empty() && now - stream.queue.front().received >= std::chrono::milliseconds(200)) stream.queue.pop_front();
        if (stream.queue.empty()) continue;
        auto frame = std::move(stream.queue.front()); stream.queue.pop_front();
        auto pcm = decode(frame.packet.audio);
        if (!pcm) continue;
        for (int index = 0; index < samples; ++index) output[index] += (*pcm)[index] * frame.packet.gain / 255;
        has_audio = true;
    }
    return has_audio;
}

Pcm capture_pcm(std::span<const std::int16_t> input, int rate, int channels, double gain_value) {
    Pcm result{};
    if (rate < sample_rate || channels < 1 || input.size() < static_cast<std::size_t>(rate * frame_ms / 1000 * channels)) return result;
    int frames = rate * frame_ms / 1000;
    for (int index = 0; index < samples; ++index) {
        int begin = index * frames / samples, end = (index + 1) * frames / samples, sum = 0;
        for (int sample = begin * channels; sample < end * channels; ++sample) sum += input[sample];
        result[index] = clamp(static_cast<int>(sum * gain_value / ((end - begin) * channels)));
    }
    return result;
}

std::vector<std::int16_t> playback_pcm(const std::array<int, samples>& input, int rate, int channels, double gain_value) {
    int frames = rate * frame_ms / 1000;
    std::vector<std::int16_t> result(frames * channels);
    for (int index = 0; index < frames; ++index) {
        double offset = static_cast<double>(index) * samples / frames;
        int sample = static_cast<int>(offset), next = std::min(sample + 1, samples - 1);
        auto value = clamp(static_cast<int>((input[sample] + (input[next] - input[sample]) * (offset - sample)) * gain_value));
        for (int channel = 0; channel < channels; ++channel) result[index * channels + channel] = value;
    }
    return result;
}
}
