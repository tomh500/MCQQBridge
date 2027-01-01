package top.luotiany1.galvoice;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import top.luotiany1.mcqq.crossplay.NativeVoiceCore;

public final class VanillaVoiceProbe {
    public static void main(String[] args) throws Exception {
        short[] samples = new short[VoicePacket.SAMPLES];
        for (int i = 0; i < samples.length; i++) samples[i] = (short) (10000 * Math.sin(i * 0.1));
        byte[] frame = ImaAdpcm.encode(samples);
        Random random = new Random(749103);
        for (int vector = 0; vector < 1000; vector++) {
            for (int i = 0; i < samples.length; i++) samples[i] = vector == 0 ? 0 : vector == 1 ? Short.MIN_VALUE : vector == 2 ? Short.MAX_VALUE : (short) random.nextInt();
            byte[] reference = ImaAdpcm.encode(samples);
            byte[] nativeBytes = NativeVoiceCore.encode(samples);
            if (!Arrays.equals(reference, nativeBytes) || !Arrays.equals(ImaAdpcm.decode(reference), NativeVoiceCore.decode(nativeBytes)))
                throw new AssertionError("C++/Java voice codec mismatch: vector " + vector);
        }
        byte[] bad = frame.clone(); bad[2] = 89;
        if (NativeVoiceCore.decode(bad) != null || NativeVoiceCore.decode(new byte[1]) != null)
            throw new AssertionError("Native decoder accepted malformed frame");
        var nativeSettings = new VoiceSettings(Path.of(args[0]).resolve("native-voice.properties"));
        if (!nativeSettings.get().input().equals(" 中文麦克风😀\\=test") || !nativeSettings.get().output().equals("扬声器") || !nativeSettings.worldListening())
            throw new AssertionError("C++ settings are incompatible with Java Properties");
        NativeVoiceCore.initialize(Path.of(args[0]).resolve("native-voice.properties").toString());
        try {
            NativeVoiceCore.reset();
            if (!NativeVoiceCore.saveSettings()) throw new AssertionError("Native settings save failed");
        } finally { NativeVoiceCore.close(); }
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
            System.out.println("PASS 1000 C++/Java codec vectors, malformed frames, Unicode Java Properties interoperability, voice defaults; no audio devices opened");
        } finally { Files.deleteIfExists(path); Files.deleteIfExists(directory); }
    }
}
