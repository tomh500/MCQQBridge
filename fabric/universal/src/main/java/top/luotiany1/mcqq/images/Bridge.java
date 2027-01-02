package top.luotiany1.mcqq.images;

import java.io.InputStream;
import java.lang.reflect.*;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;

/** Minecraft references are names, so the Java 17 entrypoint is safe on every target. */
final class Bridge {
    final String version;
    final boolean modern;
    private final Properties names = new Properties();
    private final Map<String, Class<?>> classes = new HashMap<>();
    private final Map<String, Method> methods = new HashMap<>();
    private final Map<String, Field> fields = new HashMap<>();

    Bridge(String version) throws Exception {
        var semantic=net.fabricmc.loader.api.SemanticVersion.parse(version);
        modern=semantic.getVersionComponent(0)>=26;
        String bindingVersion = version.replaceFirst("-(rc|pre)\\.(\\d+)$", "-$1-$2");
        InputStream input=Bridge.class.getResourceAsStream("/bindings/"+bindingVersion+".properties");
        if(input==null && semantic.compareTo(net.fabricmc.loader.api.SemanticVersion.parse("26.4.1"))>0) {
            bindingVersion="26.4.1";
            input=Bridge.class.getResourceAsStream("/bindings/"+bindingVersion+".properties");
            System.err.println("[MCQQ Images] Trying 26.4.1 adapter on unverified Minecraft "+version);
        }
        this.version=bindingVersion;
        if(input==null) throw new IllegalArgumentException("Unsupported Minecraft: "+version);
        try(InputStream stream=input) { names.load(stream); }
    }
    Class<?> type(String name) throws Exception {
        Class<?> result=classes.get(name);
        if (result==null) {
            String runtime=names.getProperty("c|"+name,name);
            if (!modern) runtime=FabricLoader.getInstance().getMappingResolver().mapClassName("intermediary",runtime);
            result=Class.forName(runtime); classes.put(name,result);
        }
        return result;
    }
    Object field(Object target, String owner, String name) throws Exception {
        String key=owner+"|"+name;
        Field field=fields.get(key);
        if (field==null) {
            field=type(owner).getField(names.getProperty("f|"+owner+"|"+name,name)); fields.put(key,field);
        }
        return field.get(target);
    }
    Object privateField(Object target,String owner,String name) throws Exception {
        Field field=type(owner).getDeclaredField(names.getProperty("f|"+owner+"|"+name,name));
        field.setAccessible(true); return field.get(target);
    }
    void privateSet(Object target,String owner,String name,Object value) throws Exception {
        Field field=type(owner).getDeclaredField(names.getProperty("f|"+owner+"|"+name,name));
        field.setAccessible(true); field.set(target,value);
    }
    Object privateCall(Object target,String owner,String name) throws Exception {
        Set<String> candidates=new HashSet<>(Arrays.asList(names.getProperty("m|"+owner+"|"+name,name).split(",")));
        for(Method method:type(owner).getDeclaredMethods()) if(candidates.contains(method.getName()) && method.getParameterCount()==0) {
            method.setAccessible(true); return method.invoke(target);
        }
        throw new NoSuchMethodException(owner+"|"+name);
    }
    Object call(Object target, String owner, String name, Object... args) throws Exception {
        StringBuilder key=new StringBuilder(owner+"|"+name);
        for (Object arg:args) key.append('|').append(arg==null ? "null" : arg.getClass().getName());
        Method selected=methods.get(key.toString());
        if (selected==null) {
            Set<String> candidates=new HashSet<>(Arrays.asList(names.getProperty("m|"+owner+"|"+name,name).split(",")));
            for (Method method:type(owner).getMethods()) {
                if (candidates.contains(method.getName()) && compatible(method.getParameterTypes(),args)) {
                    selected=method; break;
                }
            }
            if (selected==null) throw new NoSuchMethodException(key.toString());
            methods.put(key.toString(),selected);
        }
        return selected.invoke(target,args);
    }
    Object create(String owner,Object... args) throws Exception {
        for (Constructor<?> constructor:type(owner).getConstructors())
            if (compatible(constructor.getParameterTypes(),args)) return constructor.newInstance(args);
        throw new NoSuchMethodException("Constructor "+owner);
    }
    static boolean compatible(Class<?>[] types,Object[] args) {
        if (types.length!=args.length) return false;
        for (int i=0;i<types.length;i++) {
            Class<?> type=types[i];
            if (type.isPrimitive()) type=Map.of(int.class,Integer.class,boolean.class,Boolean.class,
                float.class,Float.class,double.class,Double.class,long.class,Long.class,
                byte.class,Byte.class,short.class,Short.class,char.class,Character.class).get(type);
            if (args[i]==null ? types[i].isPrimitive() : !type.isInstance(args[i])) return false;
        }
        return true;
    }
    String idClass() { return modern || version.equals("1.21.11")
        ? "net.minecraft.resources.Identifier" : "net.minecraft.resources.ResourceLocation"; }
    Object id(String path) throws Exception {
        return version.startsWith("1.20") ? create(idClass(), "mcqq_images", path)
                : call(null,idClass(),"fromNamespaceAndPath","mcqq_images",path);
    }
    Object client() throws Exception { return call(null,"net.minecraft.client.Minecraft","getInstance"); }
    void execute(Runnable runnable) throws Exception {
        call(client(),"net.minecraft.util.thread.BlockableEventLoop","execute",runnable);
    }
    String text(Object component) throws Exception { return (String)call(component,"net.minecraft.network.chat.Component","getString"); }
    private Object texture(Object image) throws Exception {
        return legacyClickEvent() ? create("net.minecraft.client.renderer.texture.DynamicTexture",image)
            : create("net.minecraft.client.renderer.texture.DynamicTexture",(java.util.function.Supplier<String>)()->"QQ chat image",image);
    }
    boolean legacyClickEvent() {
        return directTextureBlit() || Set.of("1.21.2", "1.21.3", "1.21.4").contains(version);
    }
    private boolean directTextureBlit() {
        return version.startsWith("1.20") || version.equals("1.21") || version.equals("1.21.1");
    }
    String literalContentsClass() {
        return Set.of("1.20", "1.20.1", "1.20.2").contains(version)
                ? "net.minecraft.network.chat.contents.LiteralContents"
                : "net.minecraft.network.chat.contents.PlainTextContents";
    }
    private boolean textureProviders() { return version.startsWith("26.4"); }

    void registerTexture(Object manager, Object id, byte[] png) throws Exception {
        String owner = "net.minecraft.client.renderer.texture.TextureManager";
        if (textureProviders()) {
            Object provider = create("net.minecraft.client.renderer.texture.Base64TextureProvider2d",
                    Base64.getEncoder().encodeToString(png));
            call(manager, owner, "registerProvider", id, provider);
            return;
        }
        Object nativeImage = call(null, "com.mojang.blaze3d.platform.NativeImage", "read", png);
        Object texture = null;
        try {
            texture = texture(nativeImage);
            call(manager, owner, "register", id, texture);
        } catch (Exception failure) {
            Object cleanup = texture == null ? nativeImage : texture;
            if (cleanup instanceof AutoCloseable close) close.close();
            throw failure;
        }
    }
    String graphicsClass() { return modern
        ? "net.minecraft.client.gui.GuiGraphicsExtractor" : "net.minecraft.client.gui.GuiGraphics"; }
    Object pipeline() throws Exception {
        if (directTextureBlit() || textureProviders()) return null;
        if (legacyClickEvent() || version.equals("1.21.5")) return (java.util.function.Function<Object,Object>)id -> {
            try { return call(null,"net.minecraft.client.renderer.RenderType","guiTextured",id); }
            catch(Exception error) { throw new IllegalStateException(error); }
        };
        return field(null,"net.minecraft.client.renderer.RenderPipelines","GUI_TEXTURED");
    }
    void blit(Object graphics, Object pipeline, Object id, int x, int y, int w, int h, int imageW, int imageH)
            throws Exception {
        if (textureProviders()) {
            call(graphics, graphicsClass(), "blit", id, x, y, x + w, y + h, 0f, 1f, 0f, 1f);
        } else if (directTextureBlit()) {
            call(graphics, graphicsClass(), "blit", id, x, y, w, h, 0f, 0f, imageW, imageH, imageW, imageH);
        } else {
            call(graphics, graphicsClass(), "blit", pipeline, id, x, y, 0f, 0f, w, h, imageW, imageH, imageW, imageH);
        }
    }
    Object screen() throws Exception {
        Object minecraft=client();
        return modern && !version.startsWith("26.1")
            ? call(field(minecraft,"net.minecraft.client.Minecraft","gui"),"net.minecraft.client.gui.Gui","screen")
            : field(minecraft,"net.minecraft.client.Minecraft","screen");
    }
    boolean hidden() throws Exception {
        Object minecraft=client();
        if (modern && !version.startsWith("26.1")) {
            Object gui=field(minecraft,"net.minecraft.client.Minecraft","gui");
            return (boolean)call(field(gui,"net.minecraft.client.gui.Gui","hud"),"net.minecraft.client.gui.Hud","isHidden");
        }
        return (boolean)field(field(minecraft,"net.minecraft.client.Minecraft","options"),"net.minecraft.client.Options","hideGui");
    }
}
