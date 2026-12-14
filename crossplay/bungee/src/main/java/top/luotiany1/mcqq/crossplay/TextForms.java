package top.luotiany1.mcqq.crossplay;

import java.io.*;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.concurrent.atomic.AtomicBoolean;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import org.geysermc.floodgate.api.FloodgateApi;

/** One text field, answered only on the backend which requested the form. */
final class TextForms {
    static final String CHANNEL = "gal:input";
    static void open(ProxiedPlayer player, Server server, byte[] packet) {
        if (server != player.getServer() || packet.length > 2048) return;
        FloodgateApi api = FloodgateApi.getInstance();
        if (!api.isFloodgatePlayer(player.getUniqueId())) return;
        try {
            DataInputStream input = new DataInputStream(new ByteArrayInputStream(packet));
            if (input.readByte() != 1) return;
            UUID token = new UUID(input.readLong(), input.readLong());
            String title = input.readUTF(), hint = input.readUTF();
            if (input.available() != 0 || title.length() > 80 || hint.length() > 240) return;
            AtomicBoolean answered = new AtomicBoolean();
            Consumer<String> reply = value -> {
                if (!answered.compareAndSet(false,true) || !player.isConnected() || player.getServer() != server) return;
                try {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    DataOutputStream out = new DataOutputStream(bytes);
                    out.writeByte(2);
                    out.writeLong(token.getMostSignificantBits());
                    out.writeLong(token.getLeastSignificantBits());
                    out.writeUTF(value == null || value.length() > 180 ? "" : value);
                    server.sendData(CHANNEL, bytes.toByteArray());
                } catch (IOException impossible) { throw new AssertionError(impossible); }
            };
            try {
                ClassLoader loader = FloodgateApi.class.getClassLoader();
                String path = "org.geysermc.cumulus.";
                Class<?> form = loader.loadClass(path+"form.CustomForm");
                Class<?> builder = loader.loadClass(path+"form.CustomForm$Builder");
                Class<?> response = loader.loadClass(path+"response.CustomFormResponse");
                Class<?> base = loader.loadClass(path+"form.util.FormBuilder");
                Object f = form.getMethod("builder").invoke(null);
                builder.getMethod("title",String.class).invoke(f,title);
                builder.getMethod("input",String.class,String.class).invoke(f,hint,"最多 180 字");
                Consumer<Object> valid = r -> {
                    try { reply.accept((String)response.getMethod("asInput",int.class).invoke(r,0)); }
                    catch (ReflectiveOperationException e) { reply.accept(null); }
                };
                builder.getMethod("validResultHandler",Consumer.class).invoke(f,valid);
                builder.getMethod("closedOrInvalidResultHandler",Runnable.class).invoke(f,(Runnable)() -> reply.accept(null));
                if (!(Boolean)FloodgateApi.class.getMethod("sendForm",UUID.class,base).invoke(api,player.getUniqueId(),f))
                    reply.accept(null);
            } catch (ReflectiveOperationException | LinkageError failure) { reply.accept(null); }
        } catch (IOException malformed) { /* discard incomplete frames */ }
    }
}
