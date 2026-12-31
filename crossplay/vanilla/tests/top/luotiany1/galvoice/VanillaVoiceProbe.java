package top.luotiany1.galvoice;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class VanillaVoiceProbe {
    public static void main(String[] args) throws Exception {
        short[] samples = new short[VoicePacket.SAMPLES];
        for (int i = 0; i < samples.length; i++) samples[i] = (short) (10000 * Math.sin(i * 0.1));
        byte[] frame = ImaAdpcm.encode(samples);
        if (frame.length != VoicePacket.AUDIO_BYTES || ImaAdpcm.decode(frame).length != samples.length)
            throw new AssertionError("Fabric voice codec contract changed");
        if (!Arrays.equals(ImaAdpcm.decode(ImaAdpcm.encode(new short[VoicePacket.SAMPLES])), new short[VoicePacket.SAMPLES]))
            throw new AssertionError("Silence codec changed");
        var directory = Files.createTempDirectory(Path.of(args[0]), "voice-settings-");
        var path = directory.resolve("galvoice.properties");
        try {
            var settings = new VoiceSettings(path);
            if (settings.get().micGain() != 1 || settings.get().volume() != 1 || settings.worldListening())
                throw new AssertionError("Fabric voice defaults changed");
            settings.update(new VoiceSettings.Snapshot("test-input", "test-output", 0.5, 1.5));
            settings.toggleWorldListening();
            if (!settings.save()) throw new AssertionError("Voice settings save failed");
            var loaded = new VoiceSettings(path);
            if (!loaded.get().input().equals("test-input") || loaded.get().micGain() != 0.5 || !loaded.worldListening())
                throw new AssertionError("Voice settings persistence changed");
            System.out.println("PASS Fabric voice codec, defaults, device/range settings persistence; no audio devices opened");
        } finally { Files.deleteIfExists(path); Files.deleteIfExists(directory); }
    }
}
