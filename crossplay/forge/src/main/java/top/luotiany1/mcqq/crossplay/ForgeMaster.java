package top.luotiany1.mcqq.crossplay;

import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;

@Mod(modid = ForgeMaster.MOD_ID, name = "ForgeMaster", version = ForgeMaster.VERSION,
        acceptedMinecraftVersions = "[1.8],[1.8.8],[1.8.9],[1.12.2]", clientSideOnly = true, acceptableRemoteVersions = "*")
public final class ForgeMaster {
    public static final String MOD_ID = "forgemaster";
    public static final String VERSION = "0.3.20";

    public ForgeMaster() {
        if (Adapter.MODERN) {
            Adapter.CLIENT.start();
        }
    }

    public static GalApi<Minecraft> api() {
        return Adapter.CLIENT.api();
    }

    public static GalEventApi<Minecraft> events() {
        return Adapter.CLIENT.events();
    }

    public static void onSessionClosed(Consumer<Minecraft> listener) {
        Adapter.CLIENT.onSessionClosed(listener);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        Adapter.CLIENT.start();
    }

    private static final class Adapter {
        static final String FORGE_VERSION = modernForgeVersion();
        static final boolean MODERN = FORGE_VERSION != null;
        static final ForgeClient CLIENT = load();

        private static String modernForgeVersion() {
            try {
                Class<?> version = Class.forName("net.minecraftforge.versions.forge.ForgeVersion");
                return (String) version.getMethod("getVersion").invoke(null);
            } catch (ClassNotFoundException legacy) {
                return null;
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("ForgeMaster could not identify the Forge runtime", failure);
            }
        }

        private static ForgeClient load() {
            try {
                String implementation;
                if (!MODERN) {
                    // The compiler inlines Loader.MC_VERSION, so read it from the running FML.
                    String game = (String) Loader.class.getField("MC_VERSION").get(null);
                    switch (game) {
                        case "1.8":
                            implementation = "ForgeLegacy18";
                            break;
                        case "1.8.8":
                            implementation = "ForgeLegacy188";
                            break;
                        case "1.8.9":
                            implementation = "ForgeLegacy189";
                            break;
                        case "1.12.2":
                            return new ForgeLegacyClient();
                        default:
                            throw new IllegalStateException("Unsupported legacy Minecraft version: " + game);
                    }
                } else if (FORGE_VERSION.startsWith("36.")) {
                    implementation = "Forge116Client";
                } else if (FORGE_VERSION.startsWith("47.")) {
                    implementation = "ForgeMidClient";
                } else if (FORGE_VERSION.startsWith("61.")) {
                    implementation = "ForgeMappedClient";
                } else {
                    implementation = "ForgeModernClient";
                }
                return Class.forName("top.luotiany1.mcqq.crossplay." + implementation)
                        .asSubclass(ForgeClient.class).getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("ForgeMaster could not load its Forge adapter", failure);
            }
        }
    }
}
