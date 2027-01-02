package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.text.TextComponentString;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.Display;

public final class NativeVoiceBindings {
    private static GalApi<Minecraft> api;
    private static KeyBinding talk, settings;
    private static NativeScreenAccess screen;
    private static final Map<String,JsonObject> languages=new HashMap<String,JsonObject>();
    static void initialize(GalApi<Minecraft> endpoint) {
        api=endpoint;
        talk=new KeyBinding("key.galvoice.push_to_talk",-97,"key.categories.galvoice");
        settings=new KeyBinding("key.galvoice.settings",Keyboard.KEY_V,"key.categories.galvoice");
        Minecraft client=Minecraft.getMinecraft();
        List<KeyBinding> keys=new ArrayList<KeyBinding>(Arrays.asList(client.gameSettings.keyBindings));
        for(KeyBinding key:keys) if(key.getKeyDescription().equals(talk.getKeyDescription())) throw new IllegalStateException("Duplicate voice controls");
        java.nio.file.Path options=client.mcDataDir.toPath().resolve("options.txt");
        talk.setKeyCode(LegacyKeyOptions.savedCode(options,talk.getKeyDescription(),talk.getKeyCode()));
        settings.setKeyCode(LegacyKeyOptions.savedCode(options,settings.getKeyDescription(),settings.getKeyCode()));
        keys.add(talk); keys.add(settings);
        client.gameSettings.keyBindings=keys.toArray(new KeyBinding[keys.size()]);
        KeyBinding.resetKeyBindingArrayAndHash();
    }
    static void tick() {
        Minecraft client=Minecraft.getMinecraft();
        int flags=0;
        if(client.player!=null && api.canSendEvent(client,"galvoice:upload_v1")) flags|=1;
        if(talk.isKeyDown()) flags|=2;
        if(settings.isPressed()) flags|=4;
        while(talk.isPressed()) { }
        if(client.currentScreen==null) flags|=8;
        if(Display.isActive()) flags|=16;
        if(api.canSendEvent(client,"galvoice:listen_mode_v1")) flags|=32;
        NativeVoiceCore.tick(flags,client.player==null ? "" : client.player.getUniqueID().toString(),client.player==null ? "" : client.player.getName());
    }
    static void draw() {
        ScaledResolution size=new ScaledResolution(Minecraft.getMinecraft());
        NativeVoiceCore.draw(null,size.getScaledWidth(),size.getScaledHeight());
    }
    public static boolean send(String action,byte[] bytes) { return api.sendEvent(Minecraft.getMinecraft(),action,bytes); }
    public static void openSettings() {
        Minecraft client=Minecraft.getMinecraft();
        if(!(client.currentScreen instanceof LegacyVoiceScreen)) client.displayGuiScreen(new LegacyVoiceScreen(client.currentScreen));
    }
    public static void bindScreen(Object value) { screen=(NativeScreenAccess)value; }
    public static void unbindScreen(Object value) { if(screen==value) screen=null; }
    public static void button(Object value,String caption,int x,int y,int width,int action,boolean enabled,boolean trim) {
        ((NativeScreenAccess)value).installButton(caption,x,y,width,action,enabled,trim);
    }
    public static void slider(Object value,int action,int x,int y,int width,double gain) { ((NativeScreenAccess)value).installSlider(action,x,y,width,gain); }
    public static void refresh() { if(screen!=null) screen.rebuild(); }
    public static void finish() { if(screen!=null) screen.closeFromNative(); }
    public static void message(String key) {
        if(Minecraft.getMinecraft().player!=null) Minecraft.getMinecraft().player.sendMessage(new TextComponentString(label(key,null)));
    }
    public static String label(String key,String argument) {
        String language=Minecraft.getMinecraft().gameSettings.language;
        String value=translated(language,key);
        if(value==null) value=translated("en_us",key);
        if(value==null) value=net.minecraft.client.resources.I18n.format(key);
        return argument==null ? value : String.format(value,argument);
    }
    private static String translated(String language,String key) {
        JsonObject values=languages.get(language);
        if(values==null) {
            values=new JsonObject();
            if(language.matches("[a-z]{2}_[a-z]{2}")) try(InputStream input=NativeVoiceBindings.class.getResourceAsStream("/assets/galvoice/lang/"+language+".json")) {
                if(input!=null) values=new JsonParser().parse(new InputStreamReader(input,"UTF-8")).getAsJsonObject();
            } catch(IOException ignored) { }
            languages.put(language,values);
        }
        return values.has(key) ? values.get(key).getAsString() : null;
    }
    public static int measure(String text) { return Minecraft.getMinecraft().fontRenderer.getStringWidth(text); }
    public static void fill(Object graphics,int x,int y,int right,int bottom,int color) { Gui.drawRect(x,y,right,bottom,color); }
    public static void text(Object graphics,String text,int x,int y,int color) { Minecraft.getMinecraft().fontRenderer.drawStringWithShadow(text,x,y,color); }
    public static void face(Object graphics,String id,int x,int y,int size) {
        UUID player=UUID.fromString(id);
        Minecraft client=Minecraft.getMinecraft();
        net.minecraft.client.network.NetworkPlayerInfo info=client.getConnection()==null ? null : client.getConnection().getPlayerInfo(player);
        client.getTextureManager().bindTexture(info==null ? DefaultPlayerSkin.getDefaultSkin(player) : info.getLocationSkin());
        GlStateManager.color(1,1,1,1);
        Gui.drawScaledCustomSizeModalRect(x,y,8,8,8,8,size,size,64,64);
    }
}
