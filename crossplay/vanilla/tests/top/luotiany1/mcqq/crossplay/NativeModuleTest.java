package top.luotiany1.mcqq.crossplay;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** Exercises DLL ABIs without constructing Minecraft or opening audio devices. */
public final class NativeModuleTest {
    public static void main(String[] args) throws Exception {
        VanillaNativeModules.load("GalVoice-0.3.4.dll");
        var codec = Class.forName("top.luotiany1.galvoice.ImaAdpcm");
        var encode = codec.getDeclaredMethod("encode", short[].class); encode.setAccessible(true);
        var decode = codec.getDeclaredMethod("decode", byte[].class); decode.setAccessible(true);
        var random = new java.util.Random(32767);
        for (int frame = 0; frame < 64; frame++) {
            short[] pcm = new short[640];
            for (int i=0;i<pcm.length;i++) pcm[i]=(short)(frame == 0 ? 0 : random.nextInt());
            byte[] javaBytes = (byte[])encode.invoke(null, (Object)pcm);
            byte[] nativeBytes = NativeVoiceCore.encode(pcm);
            if (!Arrays.equals(javaBytes,nativeBytes)) throw new AssertionError("Voice encoder differs");
            if (!Arrays.equals((short[])decode.invoke(null,(Object)javaBytes),NativeVoiceCore.decode(javaBytes)))
                throw new AssertionError("Voice decoder differs");
        }
        if (NativeVoiceCore.decode(new byte[4]) != null) throw new AssertionError("Invalid audio accepted");
        try { NativeVoiceCore.encode(new short[639]); throw new AssertionError("Invalid PCM accepted"); }
        catch (RuntimeException expected) { }
        VanillaImageCodec.initialize();
        BufferedImage image=new BufferedImage(19,13,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<13;y++) for(int x=0;x<19;x++) image.setRGB(x,y,random.nextInt());
        var stream=new ByteArrayOutputStream(); ImageIO.write(image,"PNG",stream);
        byte[] png=stream.toByteArray();
        int[] pixels=VanillaImageCodec.png(png);
        if(pixels==null || pixels[0]!=19 || pixels[1]!=13) throw new AssertionError("Image dimensions changed");
        var expected=ImageIO.read(new ByteArrayInputStream(png));
        for(int y=0;y<13;y++) for(int x=0;x<19;x++)
            if(expected.getRGB(x,y)!=pixels[2+y*19+x]) throw new AssertionError("PNG alpha/RGB changed");
        if(VanillaImageCodec.png(new byte[100])!=null) throw new AssertionError("Invalid PNG accepted");
        System.out.println("PASS JNI voice parity: 64 frames; PNG alpha/RGB parity; malformed inputs rejected; no audio device opened");
    }
}
