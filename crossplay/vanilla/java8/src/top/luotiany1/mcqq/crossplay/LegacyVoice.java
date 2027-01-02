package top.luotiany1.mcqq.crossplay;

import net.minecraft.client.Minecraft;

final class LegacyVoice {
    private static boolean ready;
    static void initialize(GalApi<Minecraft> api) throws Exception {
        LegacyNativeModules.load("GalVoice-0.3.4.dll");
        NativeVoiceBindings.initialize(api);
        NativeVoiceCore.initialize(Minecraft.getMinecraft().mcDataDir.toPath().resolve("config/galvoice.properties").toString());
        api.onEvent("galvoice:audio_v1",(client,bytes)->NativeVoiceCore.receive(bytes,
                client.player==null ? "" : client.player.getUniqueID().toString(),client.player!=null && api.canSendEvent(client,"galvoice:upload_v1")));
        api.onReady(client -> NativeVoiceCore.reset());
        ready=true;
        VanillaModules.installed("galvoice","0.3.4","jni");
    }
    static void tick() { if(ready) NativeVoiceBindings.tick(); }
    static void reset() { if(ready) NativeVoiceCore.reset(); }
    static void draw() { if(ready) NativeVoiceBindings.draw(); }
    static void close() { if(ready) NativeVoiceCore.close(); }
}
