package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Properties;
import java.util.function.BiConsumer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.VersionParsingException;

public final class FabricMaster implements ClientModInitializer {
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
        MasterClient client = RuntimeClient.INSTANCE;
        try {
            client.onInitializeClient();
        } catch (LinkageError incompatible) {
            if (!RuntimeClient.future) throw incompatible;
            RuntimeClient.disable(incompatible);
        }
    }

    static String selectAdapter(Properties adapters, String version) {
        String exact = adapters.getProperty(version);
        if (exact != null) return exact;
        String latest = adapters.getProperty("latest");
        try {
            if (SemanticVersion.parse(version).compareTo(SemanticVersion.parse(latest)) > 0) {
                return adapters.getProperty(latest);
            }
        } catch (VersionParsingException ignored) {
            // Non-semantic snapshots do not imply forward compatibility.
        }
        return null;
    }

    private static final class RuntimeClient {
        static boolean future;
        static volatile MasterClient INSTANCE = load();

        private static MasterClient disable(Throwable failure) {
            System.getLogger("FabricMaster").log(System.Logger.Level.WARNING,
                    "Newer Minecraft API incompatible, disabling FabricMaster", failure);
            return INSTANCE = new MasterClient() {
                private final GalEndpoint<Object> offline = new GalEndpoint<>(true, (peer, bytes) -> {}, error -> {});
                public GalApi<?> getApi() { return offline; }
                public Object getPeer() { return null; }
                public void onInitializeClient() {}
            };
        }

        private static MasterClient load() {
            String version = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow()
                    .getMetadata().getVersion().getFriendlyString();
            Properties adapters = new Properties();
            try (InputStream input = FabricMaster.class.getResourceAsStream("/mastergal-clients.properties")) {
                if (input == null) {
                    throw new IllegalStateException("FabricMaster adapter index is missing");
                }
                adapters.load(input);
                String name = selectAdapter(adapters, version);
                if (name == null) {
                    throw new IllegalStateException("FabricMaster has no verified adapter for Minecraft " + version);
                }
                future = !adapters.containsKey(version);
                if (future) System.getLogger("FabricMaster").log(System.Logger.Level.WARNING,
                        "Trying latest adapter on unverified Minecraft " + version);
                if (name.equals("basic1194")) {
                    Class<?> basic = Class.forName(FabricMaster.class.getPackageName()
                            + ".fabriccompat.FabricClientBasic1194");
                    return new MasterClient() {
                        private Object call(String method) {
                            try { return basic.getMethod(method).invoke(null); }
                            catch (ReflectiveOperationException failure) {
                                throw new IllegalStateException("Fabric basic adapter failed", failure);
                            }
                        }
                        public GalApi<?> getApi() { return (GalApi<?>) call("api"); }
                        public Object getPeer() { return call("peer"); }
                        public void onInitializeClient() { call("initialize"); }
                    };
                }
                Class<?> type = Class.forName(FabricMaster.class.getPackageName() + "." + name);
                return type.asSubclass(MasterClient.class).getDeclaredConstructor().newInstance();
            } catch (IOException | ReflectiveOperationException | LinkageError failure) {
                if (future) return disable(failure);
                throw new IllegalStateException("FabricMaster could not load its adapter for Minecraft " + version,
                        failure);
            }
        }
    }
}
