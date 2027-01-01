package top.luotiany1.mcqq.crossplay;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntConsumer;
import org.bukkit.entity.Player;

/** Plugin-facing operations. No loader, NMS or client classes are linked by Spigot. */
public final class GalSdk {
    public static final String PROFILE = "mastergal:sdk_profile_v1";
    public enum Capability {
        MENU, STATUS_ROW, CATALOG, LARGE_CATALOG, CREATIVE_TAB, JEI, REI, BROWSER, BEDROCK_FORM, CANVAS
    }

    public static final class Client {
        public final String loader, minecraft, sdk;
        public final Set<Capability> capabilities;
        private Client(String loader, String minecraft, String sdk, EnumSet<Capability> enabled) {
            this.loader = loader;
            this.minecraft = minecraft;
            this.sdk = sdk;
            this.capabilities = Collections.unmodifiableSet(enabled.clone());
        }
        public boolean supports(Capability feature) { return capabilities.contains(feature); }
        public String toString() { return loader + " " + minecraft + " SDK " + sdk + " " + capabilities; }
    }

    static boolean extensionAction(String action) {
        return PROFILE.equals(action) || GalContent.CATALOG.equals(action)
                || GalContent.OFFER.equals(action) || GalContent.CHUNK.equals(action)
                || GalContent.COMPRESSED.equals(action) || GalContent.PAGES.equals(action) || GalContent.STATUS.equals(action);
    }

    private boolean enabled;
    void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean enabled() { return enabled; }
    private final SpigotMasterGAL master;
    private final Map<UUID, Client> profiles = new HashMap<>();
    GalSdk(SpigotMasterGAL master) {
        this.master = master;
        master.api().onReady(peer -> { if (enabled) refresh(peer); });
    }
    void forget(Player player) { profiles.remove(player.getUniqueId()); }

    private EnumSet<Capability> live(Player p) {
        EnumSet<Capability> enabled = EnumSet.noneOf(Capability.class);
        GalApi<Player> api = master.api();
        if (master.supportsBedrockForms(p)) enabled.add(Capability.BEDROCK_FORM);
        if (api.canSendEvent(p, "mastergal:canvas_open")) enabled.add(Capability.CANVAS);
        if (api.canSendEvent(p, "mastergal:menu_open") && api.canRequest(p, "mastergal:menu_render_version"))
            enabled.add(Capability.MENU);
        if (api.canSendEvent(p, GalContent.STATUS)) enabled.add(Capability.STATUS_ROW);
        if (api.canSendEvent(p, GalContent.CATALOG)) enabled.add(Capability.CATALOG);
        if (api.canSendEvent(p, GalContent.COMPRESSED)) enabled.add(Capability.LARGE_CATALOG);
        return enabled;
    }

    /** Instant snapshot. The backend may not yet have received the optional profile response. */
    public Client client(Player p) {
        Client current = profiles.get(p.getUniqueId());
        EnumSet<Capability> enabled = live(p);
        if (current == null || !master.isClientReady(p)) {
            return new Client(enabled.contains(Capability.BEDROCK_FORM) ? "bedrock" :
                    master.isClientReady(p) ? "legacy" : "unknown", "-", "-", enabled);
        }
        if (enabled.contains(Capability.CATALOG)) {
            for (Capability feature : OPTIONAL) if (current.supports(feature)) enabled.add(feature);
        }
        return new Client(current.loader, current.minecraft, current.sdk, enabled);
    }

    private static final EnumSet<Capability> OPTIONAL = EnumSet.of(
            Capability.CREATIVE_TAB, Capability.JEI, Capability.REI, Capability.BROWSER);

    static Client parse(byte[] bytes, EnumSet<Capability> negotiated) {
        if (bytes == null || bytes.length > 256) throw new IllegalArgumentException("Bad SDK profile");
        String[] parts = new String(bytes, StandardCharsets.US_ASCII).split("\\|", -1);
        if (parts.length != 4 || !parts[0].matches("fabric|forge|neoforge|vanilla")
                || !parts[1].matches("[A-Za-z0-9_.+-]{1,48}") || !parts[2].matches("[A-Za-z0-9_.+-]{1,96}"))
            throw new IllegalArgumentException("Bad SDK profile");
        EnumSet<Capability> enabled = negotiated.clone();
        if (enabled.contains(Capability.CATALOG)) {
            for (String name : parts[3].split(",")) {
                for (Capability c : OPTIONAL) if (c.name().equals(name)) enabled.add(c);
            }
        }
        return new Client(parts[0], parts[1], parts[2], enabled);
    }

    public CompletableFuture<Client> refresh(Player p) {
        if (!master.api().canRequest(p, PROFILE)) return CompletableFuture.completedFuture(client(p));
        return master.api().request(p, PROFILE, new byte[0]).thenApply(bytes -> {
            Client value = parse(bytes, live(p));
            if (p.isOnline() && master.isClientReady(p)) profiles.put(p.getUniqueId(), value);
            return value;
        }).exceptionally(error -> client(p));
    }

    /** Descriptive version index only. Read this stream off the main thread, never per tick. */
    public BufferedReader inventory(String loader, String mc) throws IOException {
        if (!enabled) throw new IllegalStateException("Client SDK extensions disabled");
        if (!loader.matches("fabric|forge|neoforge") || !mc.matches("[0-9][a-z0-9.\\-]{1,30}"))
            throw new IllegalArgumentException("Unsupported index");
        return resource(loader + "-" + mc + ".tsv");
    }

    public BufferedReader versions() throws IOException {
        if (!enabled) throw new IllegalStateException("Client SDK extensions disabled");
        return resource("versions.tsv");
    }

    private static BufferedReader resource(String name) throws IOException {
        InputStream in = GalSdk.class.getResourceAsStream("/api-index/" + name);
        if (in == null) throw new FileNotFoundException(name);
        return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    /** All branches use the same server-side callback. No client state grants permission. */
    public void menu(Player p, GalMenu menu, IntConsumer result, Runnable vanilla) {
        Client view = client(p);
        if (view.supports(Capability.MENU) || view.supports(Capability.BEDROCK_FORM)
                || menu.canvas != null && view.supports(Capability.CANVAS))
            master.showMenu(p, menu, result, vanilla);
        else vanilla.run();
    }

    public GalContent<Player> content() { return master.content(); }
    public GalItems items() { return master.items(); }
}
