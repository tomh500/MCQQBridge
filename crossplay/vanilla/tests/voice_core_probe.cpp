#include "voice_core.h"
#include <fstream>
#include <iostream>
#include <stdexcept>
using namespace master::voice;
using namespace std::chrono_literals;
void require(bool value, const char* message) { if (!value) throw std::runtime_error(message); }
int main(int argc, char** argv) {
    try {
        require(argc == 2, "Expected test output directory");
        auto directory = std::filesystem::path(argv[1]) / "native-settings-test";
        std::filesystem::create_directories(directory);
        auto path = directory / "galvoice.properties";
        Settings settings;
        settings.input = " 中文麦克风😀\\=test";
        settings.output = "扬声器";
        settings.mic_gain = 0.5; settings.volume = 1.5; settings.world_listening = true;
        require(settings.save(path), "Initial settings save");
        require(settings.save(path), "Replace existing settings atomically");
        auto loaded = Settings::load(path);
        require(loaded.input == settings.input && loaded.output == settings.output && loaded.mic_gain == 0.5 && loaded.volume == 1.5 && loaded.world_listening, "Unicode settings roundtrip");
        std::filesystem::copy_file(path, directory.parent_path() / "native-voice.properties", std::filesystem::copy_options::overwrite_existing);
        std::filesystem::remove(path); std::filesystem::remove(directory);

        TalkGate gate;
        require(!gate.update(true, true, true, true, 1), "Held key on join must not capture");
        require(!gate.update(true, false, true, true, 1), "Release does not capture");
        require(gate.update(true, true, true, true, 1), "Press captures");
        require(!gate.update(true, true, true, false, 1), "Focus loss stops");
        require(!gate.update(true, true, true, true, 1), "Focus return requires release");
        gate.update(true, false, true, true, 1);
        require(!gate.update(true, true, false, true, 1), "Menu blocks");
        require(!gate.update(true, true, true, true, 1), "Menu close requires release");
        gate.update(true, false, true, true, 1);
        require(!gate.update(false, true, true, true, 1), "Disconnect blocks");
        require(!gate.update(true, true, true, true, 1), "Reconnect requires release");
        gate.reset();

        Pcm pcm{}; pcm.fill(1000);
        auto encoded = encode(pcm);
        require(decode(encoded).has_value(), "Valid ADPCM");
        auto malformed = encoded; malformed[2] = 89;
        require(!decode(malformed), "Reject invalid step index");
        malformed = encoded; malformed[3] = 1;
        require(!decode(malformed), "Reject nonzero reserved header");
        std::vector<std::uint8_t> bytes(20 + audio_bytes);
        bytes[16] = 0; bytes[17] = 255; bytes[18] = 1; bytes[19] = 'A';
        std::copy(encoded.begin(), encoded.end(), bytes.begin() + 20);
        require(decode_packet(bytes).has_value(), "Valid voice packet");
        bytes[18] = 2; require(!decode_packet(bytes), "Reject incorrect name size");
        bytes[18] = 1; bytes[16] = 3; require(!decode_packet(bytes), "Reject invalid channel");
        bytes[16] = 0; bytes[17] = 0; require(!decode_packet(bytes), "Reject zero gain");

        auto now = Clock::now();
        Packet packet{}; packet.audio = encoded; packet.gain = 255;
        Mixer mixer; mixer.receive(packet, now);
        std::array<int, samples> mix{};
        require(!mixer.mix(mix, now + 39ms), "Initial jitter buffer");
        require(mixer.mix(mix, now + 40ms) && mix[0] == 1000, "Mix first frame");
        packet.gain = 127; mixer.receive(packet, now + 40ms);
        require(mixer.mix(mix, now + 80ms) && mix[0] == 1000 * 127 / 255, "Server gain");
        mixer.receive(packet, now + 80ms);
        require(!mixer.mix(mix, now + 280ms), "Discard stale audio");
        mixer.reset(); packet.gain = 255;
        for (int i = 0; i < 17; ++i) { packet.speaker[0] = static_cast<std::uint8_t>(i); mixer.receive(packet, now); }
        require(mixer.mix(mix, now + 40ms) && mix[0] == 16000, "Bound concurrent streams to 16");
        mixer.reset();
        for (int i = 0; i < 5; ++i) mixer.receive(packet, now);
        for (int i = 0; i < 4; ++i) require(mixer.mix(mix, now + 40ms), "Bounded queue retains newest four");
        require(!mixer.mix(mix, now + 40ms), "No fifth queued frame");
        std::vector<std::int16_t> stereo(48000 * 40 / 1000 * 2, 2000);
        require(capture_pcm(stereo, 48000, 2, 0.5)[639] == 1000, "Capture resampling and gain");
        mix.fill(30000);
        auto playback = playback_pcm(mix, 44100, 2, 2);
        require(playback.size() == 3528 && playback.back() == 32767, "Playback resampling, channels and saturation");
        std::cout << "PASS native config replacement/Unicode, PTT lifecycle, packet bounds, mixer limits/TTL, resampling\n";
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
