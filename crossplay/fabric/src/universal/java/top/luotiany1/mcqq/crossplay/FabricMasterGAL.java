package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Properties;
import java.util.function.BiConsumer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class FabricMasterGAL implements ClientModInitializer {
    /**
     * The context type is the Minecraft client for the current game version.
     * Assign to GalApi<Minecraft> (or GalApi<MinecraftClient> with Yarn).
     */
    @SuppressWarnings("unchecked")
    public static <T> GalApi<T> api() {
        return (GalApi<T>) RuntimeClient.INSTANCE.getApi();
    }

    public static <T> void listenForEvent(String namespace, String system, String event,
                                           BiConsumer<T, Map<String, Object>> handler) {
        new GalEventApi<T>(api()).listenForEvent(namespace, system, event, handler);
    }

    public static boolean notifyToServer(String namespace, String system, String event, Map<String, Object> data) {
        return new GalEventApi<>(api()).notifyPeer(RuntimeClient.INSTANCE.getPeer(), namespace, system, event, data);
    }

    @Override
    public void onInitializeClient() {
        RuntimeClient.INSTANCE.onInitializeClient();
    }

    private static final class RuntimeClient {
        static final MasterClient INSTANCE = load();

        private static MasterClient load() {
            String version = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow()
                    .getMetadata().getVersion().getFriendlyString();
            Properties adapters = new Properties();
            try (InputStream input = FabricMasterGAL.class.getResourceAsStream("/mastergal-clients.properties")) {
                if (input == null) {
                    throw new IllegalStateException("FabricMasterGAL adapter index is missing");
                }
                adapters.load(input);
                String name = adapters.getProperty(version);
                if (name == null) {
                    throw new IllegalStateException("FabricMasterGAL has no verified adapter for Minecraft " + version);
                }
                Class<?> type = Class.forName(FabricMasterGAL.class.getPackageName() + "." + name);
                return type.asSubclass(MasterClient.class).getDeclaredConstructor().newInstance();
            } catch (IOException | ReflectiveOperationException | LinkageError failure) {
                throw new IllegalStateException("FabricMasterGAL could not load its adapter for Minecraft " + version,
                        failure);
            }
        }
    }
}
