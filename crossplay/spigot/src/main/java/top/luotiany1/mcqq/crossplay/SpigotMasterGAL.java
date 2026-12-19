package top.luotiany1.mcqq.crossplay;

import java.util.Arrays;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.function.BiConsumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.scheduler.BukkitTask;

/** Legacy binary superclass for plugins compiled against the old entry point. */
public abstract class SpigotMasterGAL extends JavaPlugin implements Listener {
    private final GalEndpoint<Player> gal = new GalEndpoint<>(false,
            (player, bytes) -> player.sendPluginMessage(this, GalPacket.BACKEND_CHANNEL, bytes),
            failure -> getLogger().warning("MasterGAL handler failed: " + failure.getClass().getSimpleName()));
    private final GalPrograms programs = new GalPrograms(gal);
    public GalPrograms programs() { return programs; }
    private final GalEventApi<Player> events = new GalEventApi<>(gal);
    private final Set<UUID> bedrockPlayers = new HashSet<>();
    private final Map<UUID, PendingForm> forms = new HashMap<>();
    private final Map<UUID, PendingMenu> menus = new HashMap<>();
    private final GalPreferences preferences = new GalPreferences(this);
    private final Map<UUID, MenuChoice> choices = new HashMap<>();
    private static final class MenuChoice {
        boolean nativeUi;
        int revision;
    }
    public GalPreferences preferences() { return preferences; }

    @EventHandler
    public void loadChoice(org.bukkit.event.player.PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        MenuChoice choice = new MenuChoice();
        choices.put(id, choice);
        preferences.get(id, "mastergal:menu").thenAccept(value -> {
            if ("native".equals(value) && isEnabled()) getServer().getScheduler().runTask(this, () -> {
                if (choices.get(id) == choice && choice.revision == 0) choice.nativeUi = true;
            });
        });
    }

    private boolean chooseMenu(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) return false;
        Player player = (Player)sender;
        UUID id = player.getUniqueId();
        MenuChoice choice = choices.computeIfAbsent(id, ignored -> new MenuChoice());
        if (args.length == 0) {
            player.sendMessage("菜单偏好 " + (choice.nativeUi ? "原生" : "自动") + "  /galmenu auto | native");
            return true;
        }
        if (args.length != 1 || !("native".equals(args[0]) || "auto".equals(args[0]))) return false;
        int revision = ++choice.revision;
        choice.nativeUi = "native".equals(args[0]);
        player.sendMessage(choice.nativeUi ? "已优先使用原生菜单" : "已恢复自动选择菜单");
        preferences.put(id, "mastergal:menu", args[0]).whenComplete((unused, error) -> {
            if (error != null && isEnabled()) getServer().getScheduler().runTask(this, () -> {
                if (choices.get(id) == choice && choice.revision == revision)
                    player.sendMessage("存储不可用，本次设置仅在当前连接生效。");
            });
        });
        return true;
    }

    private ControlMaster controlMaster;
    private int nextFormId;
    private int nextMenuId;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        packDelivery = new PackDelivery(this);
        boolean enabled = getConfig().getBoolean("client-sdk.enabled", false);
        sdk.setEnabled(enabled);
        if (enabled && getConfig().getBoolean("client-sdk.dynamic-extensions", false)) {
            programs.enable();
            getServer().getPluginManager().registerEvents(programs, this);
            getLogger().info("Opt-in display programs enabled");
        }
        items.setCreativeSync(enabled);
        if (!enabled) gal.filterOutbound(action -> !GalSdk.extensionAction(action));
        getCommand("galgive").setExecutor(items);
        getServer().getPluginManager().registerEvents(items, this);
        getServer().getPluginManager().registerEvents(entities, this);
        getLogger().info("Client SDK extensions " + (enabled ? "enabled" : "disabled"));
        if (getConfig().getBoolean("master.enabled")) {
            try {
                controlMaster = new ControlMaster(getConfig().getInt("master.port", 18776));
            } catch (IllegalArgumentException invalid) {
                getLogger().warning(invalid.getMessage());
            }
        }
        Messenger messenger = getServer().getMessenger();
        messenger.registerOutgoingPluginChannel(this, ProbeFrame.BACKEND_CHANNEL);
        messenger.registerIncomingPluginChannel(this, ProbeFrame.BACKEND_CHANNEL, this::probe);
        messenger.registerOutgoingPluginChannel(this, BedrockForm.CHANNEL);
        messenger.registerIncomingPluginChannel(this, BedrockForm.CHANNEL, this::formResponse);
        messenger.registerOutgoingPluginChannel(this, GalPacket.BACKEND_CHANNEL);
        messenger.registerIncomingPluginChannel(this, GalPacket.BACKEND_CHANNEL,
                (channel, player, bytes) -> gal.receive(player, bytes));
        gal.onRequest("mastergal:world", (player, payload) ->
                player.getWorld().getName().getBytes(StandardCharsets.UTF_8));
        gal.onEvent("mastergal:client_event", (player, payload) ->
                gal.sendEvent(player, "mastergal:notice", player.getWorld().getName().getBytes(StandardCharsets.UTF_8)));
        gal.onEvent("mastergal:menu_result", this::menuResponse);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, gal::expire, 20, 20);
    }

    @Override
    public void onDisable() {
        choices.clear();
        bedrockPlayers.clear();
        forms.values().forEach(pending -> cancelTimer(pending.timeout));
        forms.clear();
        menus.values().forEach(pending -> cancelTimer(pending.timeout));
        menus.clear();
        getServer().getOnlinePlayers().forEach(gal::close);
    }

    private final GalSdk sdk = new GalSdk(this);
    public GalSdk sdk() { return sdk; }

    private final GalEntities entities = new GalEntities();
    public GalEntities entities() { return entities; }

    private final GalItems items = new GalItems();

    public GalItems items() { return items; }

    private final GalContent<Player> content = new GalContent<>(gal);

    /** Per-peer capability checks for server-authored catalogs and HUDs. */
    public GalContent<Player> content() {
        return content;
    }

    public GalEventApi<Player> events() { return events; }

    public GalApi<Player> api() {
        return gal;
    }

    /** Whether the current connection completed the GAL handshake. Call on the server thread. */
    public boolean isClientReady(Player player) {
        return isEnabled() && gal.isReady(player);
    }

    /**
     * Try an enhanced menu and run the caller's native menu immediately if no request was sent.
     * A dispatched menu reports its eventual result through onResult only.
     */
    public void showMenu(Player player, GalMenu menu, IntConsumer onResult, Runnable nativeMenu) {
        Objects.requireNonNull(nativeMenu);
        MenuChoice choice = choices.get(player.getUniqueId());
        if ((choice != null && choice.nativeUi) || !showMenu(player, menu, onResult)) {
            nativeMenu.run();
        }
    }

    public void listenForEvent(String namespace, String system, String event,
                               BiConsumer<Player, Map<String, Object>> handler) {
        events.listenForEvent(namespace, system, event, handler);
    }

    public boolean notifyToClient(Player player, String namespace, String system, String event,
                                  Map<String, Object> data) {
        return events.notifyPeer(player, namespace, system, event, data);
    }

    public int notifyToMultiClients(List<Player> players, String namespace, String system, String event,
                                    Map<String, Object> data) {
        int sent = 0;
        for (Player player : new LinkedHashSet<>(players)) {
            if (notifyToClient(player, namespace, system, event, data)) {
                sent++;
            }
        }
        return sent;
    }

    public int notifyToClientsNearby(Player except, Location origin, double distance, String namespace,
                                     String system, String event, Map<String, Object> data) {
        World world = Objects.requireNonNull(origin.getWorld());
        if (!Double.isFinite(distance) || distance < 0) {
            throw new IllegalArgumentException("Distance must be finite and nonnegative");
        }
        int sent = 0;
        double radiusSquared = distance * distance;
        for (Player player : world.getPlayers()) {
            if (!player.equals(except) && player.getLocation().distanceSquared(origin) <= radiusSquared
                    && notifyToClient(player, namespace, system, event, data)) {
                sent++;
            }
        }
        return sent;
    }

    /**
     * Open a server-authored menu on a compatible Fabric client or through Floodgate for Bedrock.
     * Older Java clients return false so the caller can keep using its native inventory menu.
     */
    public boolean showMenu(Player player, GalMenu menu, IntConsumer onResult) {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("Use the Spigot server thread to open a menu");
        }
        Objects.requireNonNull(menu);
        Objects.requireNonNull(onResult);
        if (!isEnabled() || !player.isOnline()) {
            return false;
        }
        UUID uuid = player.getUniqueId();
        if (menus.containsKey(uuid)) {
            return false;
        }
        boolean canvas = menu.canvas != null && gal.canSendEvent(player, "mastergal:canvas_open");
        if (canvas || gal.canSendEvent(player, "mastergal:menu_open")) {
            int id = ++nextMenuId;
            byte[] bytes = menu.encodeOpen(id, canvas);
            BukkitTask timeout = menu.canvas != null ? null : getServer().getScheduler().runTaskLater(this, () ->
                    finishMenu(uuid, id, GalMenu.UNAVAILABLE), 1200L);
            menus.put(uuid, new PendingMenu(id, menu.buttons.size(), onResult, timeout));
            boolean dispatched = false;
            try {
                dispatched = gal.sendEvent(player, canvas ? "mastergal:canvas_open" : "mastergal:menu_open", bytes);
                return dispatched;
            } finally {
                if (!dispatched) {
                    menus.remove(uuid);
                    cancelTimer(timeout);
                }
            }
        }
        return showBedrockMenu(player, menu, onResult);
    }

    /** Whether the current backend connection was identified as Bedrock by the proxy. */
    public boolean supportsBedrockForms(Player player) {
        return isEnabled() && player.isOnline() && bedrockPlayers.contains(player.getUniqueId());
    }

    /** Render a button menu only for Bedrock. Java players can continue into the native inventory. */
    public boolean showBedrockMenu(Player player, GalMenu menu, IntConsumer onResult) {
        List<BedrockForm.Button> buttons = new java.util.ArrayList<>();
        for (GalMenu.Button button : menu.buttons) {
            buttons.add(new BedrockForm.Button(button.label, button.texture));
        }
        return showBedrockForm(player, new BedrockForm(menu.title, menu.content, buttons), onResult, menu.canvas == null);
    }

    private void probe(String channel, Player player, byte[] bytes) {
        ProbeFrame request = ProbeFrame.decode(bytes);
        if (request == null || request.kind != ProbeFrame.Kind.REQUEST) {
            return;
        }
        player.sendPluginMessage(this, channel, ProbeFrame.success(request.id, player.getWorld().getName()));
    }

    /**
     * Send a Bedrock form on the server thread. The callback receives a zero-based button index,
     * CLOSED, or UNAVAILABLE. Returns false if the request was not dispatched.
     */
    public boolean showBedrockForm(Player player, BedrockForm form, IntConsumer onResult) {
        return showBedrockForm(player, form, onResult, true);
    }

    private static void cancelTimer(BukkitTask task) {
        if (task != null) task.cancel();
    }

    private boolean showBedrockForm(Player player, BedrockForm form, IntConsumer onResult, boolean timed) {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("Use the Spigot server thread to open a form");
        }
        Objects.requireNonNull(onResult);
        UUID uuid = player.getUniqueId();
        if (!supportsBedrockForms(player) || forms.containsKey(uuid)) {
            return false;
        }
        int id = ++nextFormId;
        byte[] bytes = form.encodeOpen(id);
        BukkitTask timeout = !timed ? null : getServer().getScheduler().runTaskLater(this, () -> {
            PendingForm pending = forms.remove(uuid);
            if (pending != null) {
                pending.onResult.accept(BedrockForm.UNAVAILABLE);
            }
        }, 1200L);
        forms.put(uuid, new PendingForm(id, form.buttons.size(), onResult, timeout));
        try {
            player.sendPluginMessage(this, BedrockForm.CHANNEL, bytes);
        } catch (RuntimeException sendFailure) {
            forms.remove(uuid);
            cancelTimer(timeout);
            throw sendFailure;
        }
        return true;
    }

    private void formResponse(String channel, Player player, byte[] bytes) {
        UUID uuid = player.getUniqueId();
        if (Arrays.equals(bytes, BedrockForm.AVAILABLE)) {
            bedrockPlayers.add(uuid);
            return;
        }
        PendingForm pending = forms.get(uuid);
        if (pending == null) {
            return;
        }
        BedrockForm.Frame response = BedrockForm.decode(bytes);
        if (response != null && response.form == null && response.id == pending.id
                && response.index < pending.buttonCount) {
            finishForm(uuid, response.index);
        }
    }

    private void menuResponse(Player player, byte[] bytes) {
        UUID uuid = player.getUniqueId();
        PendingMenu pending = menus.get(uuid);
        GalMenu.Frame response = GalMenu.decode(bytes);
        if (pending != null && response != null && response.menu == null
                && response.id == pending.id && response.index >= GalMenu.CLOSED
                && response.index < pending.buttonCount) {
            finishMenu(uuid, response.id, response.index);
        }
    }

    private void finishMenu(UUID uuid, int id, int result) {
        PendingMenu pending = menus.get(uuid);
        if (pending != null && pending.id == id && menus.remove(uuid, pending)) {
            cancelTimer(pending.timeout);
            pending.onResult.accept(result);
        }
    }

    private void finishForm(UUID uuid, int result) {
        PendingForm pending = forms.remove(uuid);
        if (pending != null) {
            cancelTimer(pending.timeout);
            pending.onResult.accept(result);
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        choices.remove(player.getUniqueId());
        gal.close(player);
        sdk.forget(player);
        programs.forget(player);
        bedrockPlayers.remove(player.getUniqueId());
        discardMenus(player.getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        discardMenus(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        discardMenus(event.getPlayer().getUniqueId());
    }

    private void discardMenus(UUID uuid) {
        PendingForm pending = forms.remove(uuid);
        if (pending != null) {
            cancelTimer(pending.timeout);
        }
        PendingMenu menu = menus.remove(uuid);
        if (menu != null) {
            cancelTimer(menu.timeout);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("galmenu")) return chooseMenu(sender, args);
        if (command.getName().equalsIgnoreCase("mastergalstatus")) {
            ControlMaster master = controlMaster;
            if (master == null) {
                sender.sendMessage("C++ Master connection is disabled.");
            } else {
                getServer().getScheduler().runTaskAsynchronously(this, () -> {
                    String result = master.readiness();
                    getServer().getScheduler().runTask(this, () -> sender.sendMessage(result));
                });
            }
            return true;
        }
        if (!(sender instanceof Player)) {
            return false;
        }
        Player player = (Player) sender;
        if (command.getName().equals("mastergalsdk")) {
            sdk.refresh(player).thenAccept(profile -> {
                if (player.isOnline()) player.sendMessage("MasterGAL " + profile);
            });
            return true;
        }
        if (command.getName().equals("mastergalclient")) {
            gal.request(player, "mastergal:client_info", new byte[0]).whenComplete((version, failure) -> {
                if (player.isOnline()) {
                    player.sendMessage(failure == null
                            ? "客户端响应版本：" + new String(version, StandardCharsets.UTF_8)
                            : "当前连接未返回客户端版本。");
                }
            });
            return true;
        }
        BedrockForm form = new BedrockForm("MasterGAL", "测试服务端表单回调和资源包图标。",
                Arrays.asList(new BedrockForm.Button("确认", "textures/ui/mastergal/probe.png"),
                        new BedrockForm.Button("返回")));
        boolean sent = showBedrockForm(player, form, result -> {
            if (result >= 0) {
                sender.sendMessage("SpigotMaster 收到按钮 " + (result + 1));
            } else if (result == BedrockForm.UNAVAILABLE) {
                sender.sendMessage("基岩版表单暂不可用。");
            }
        });
        if (!sent) {
            sender.sendMessage("当前连接无法打开新表单。");
        }
        return true;
    }

    private static final class PendingForm {
        final int id;
        final int buttonCount;
        final IntConsumer onResult;
        final BukkitTask timeout;

        PendingForm(int id, int buttonCount, IntConsumer onResult, BukkitTask timeout) {
            this.id = id;
            this.buttonCount = buttonCount;
            this.onResult = onResult;
            this.timeout = timeout;
        }
    }

    private static final class PendingMenu {
        final int id;
        final int buttonCount;
        final IntConsumer onResult;
        final BukkitTask timeout;

        PendingMenu(int id, int buttonCount, IntConsumer onResult, BukkitTask timeout) {
            this.id = id;
            this.buttonCount = buttonCount;
            this.onResult = onResult;
            this.timeout = timeout;
        }
    }

    private PackDelivery packDelivery;

    /** Request the negotiated pack once per proxy session. Call on the main thread. */
    public void requestResourcePack(org.bukkit.entity.Player player) {
        packDelivery.send(player, "JOIN");
    }

    /** Stage a developer ZIP for the next Pack Studio build on this machine. */
    public void registerResourcePack(org.bukkit.plugin.Plugin owner, java.io.File zip, String target)
            throws java.io.IOException {
        String name = owner.getName();
        if (!name.matches("[A-Za-z0-9_.-]+") || name.equals(".") || name.equals("..")
                || !target.matches("modern|classic|all")) throw new IllegalArgumentException("Invalid pack or target");
        java.nio.file.Path file = zip.toPath().toRealPath();
        if (!file.startsWith(owner.getDataFolder().toPath().toRealPath())
                || !java.nio.file.Files.isRegularFile(file) || java.nio.file.Files.size(file) > 67108864L)
            throw new java.io.IOException("Expected a plugin-owned ZIP up to 64 MiB");
        java.nio.file.Path dir = getDataFolder().toPath().resolve("pack-requests").resolve(name);
        java.nio.file.Files.createDirectories(dir);
        java.nio.file.Path tmp = java.nio.file.Files.createTempFile(dir, "request", ".tmp");
        try {
            java.nio.file.Files.copy(file, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            java.nio.file.Files.move(tmp, dir.resolve(target + ".zip"), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } finally {
            java.nio.file.Files.deleteIfExists(tmp);
        }
    }
}
