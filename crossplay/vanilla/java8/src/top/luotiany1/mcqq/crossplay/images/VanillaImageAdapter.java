package top.luotiany1.mcqq.crossplay.images;

import net.minecraft.client.Minecraft;
import net.minecraft.util.text.ITextComponent;

public final class VanillaImageAdapter {
    private static ChatPreviews engine;
    private VanillaImageAdapter() {}
    public static void initialize() throws Exception {
        MediaSource media=new MediaSource(Minecraft.getMinecraft().mcDataDir.toPath().resolve("config/mcqq-images.properties"));
        if(!media.isEnabled()) throw new IllegalStateException("Image previews disabled");
        engine=new ChatPreviews(media);
    }
    public static Object prepare(Object message) { return engine==null ? message : engine.prepare((ITextComponent)message); }
    public static void tick() { if(engine!=null) engine.tick(); }
    public static void draw() { if(engine!=null) try { engine.drawChat(); } catch(IllegalAccessException failure) { throw new IllegalStateException(failure); } }
    public static void viewer() { if(engine!=null) engine.drawViewer(); }
    public static boolean click(int x,int y,int button) { return engine!=null && engine.click(x,y,button); }
    public static boolean key(int key) { return engine!=null && engine.key(key); }
}
