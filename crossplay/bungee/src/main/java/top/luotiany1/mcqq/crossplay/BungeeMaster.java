package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntConsumer;
import java.util.logging.Level;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;
import net.md_5.bungee.event.EventHandler;
import org.geysermc.floodgate.api.FloodgateApi;

public final class BungeeMaster extends Plugin implements Listener {
    private static final long PROBE_TIMEOUT = TimeUnit.SECONDS.toNanos(4);
    private static final int CONFIGURATION_PROTOCOL = 764;
    private static final byte[] GAL_REGISTRATION = GalPacket.CLIENT_CHANNEL.getBytes(StandardCharsets.UTF_8);
    private final Map<UUID, PendingProbe> pending = new ConcurrentHashMap<>();
    private final Map<ProxiedPlayer, Server> galSessions = new ConcurrentHashMap<>();
    private final AtomicInteger sequence = new AtomicInteger();
    private FloodgateForms floodgateForms;
    private PackSessions packs;
    private final AtomicBoolean checkingControl = new AtomicBoolean();
    private ControlMaster control;
    private ProxyRegistry registry;
    private boolean serveRegistry;
    private final Map<ProxiedPlayer, ProxyRegistry.Transfer> transfers = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        control = loadSettings();
        registerControlStatus(control);
        try {
            registry = ProxyRegistry.load(getDataFolder().toPath(), getProxy().getServers().keySet());
            getLogger().info("Proxy registry " + registry.summary());
        } catch (IOException | IllegalArgumentException invalid) {
            getLogger().log(Level.WARNING, "Proxy registry unavailable. Keeping vanilla routing.", invalid);
        }
        getProxy().registerChannel(ProxyRegistry.CHANNEL);
        getProxy().registerChannel(PackSessions.CHANNEL);
        Path index = ProxyRegistry.config(getDataFolder().toPath(), "pack-index.properties");
        if(Files.isRegularFile(index)){
            try {
                packs=new PackSessions(index);
                getProxy().getPluginManager().registerCommand(this, new Command("galpacklocal") {
                    @Override public void execute(CommandSender sender, String[] args) {
                        if(sender instanceof ProxiedPlayer) packs.local((ProxiedPlayer)sender);
                    }
                });
                getLogger().info("Gal SMP resource pack routing ready");
            } catch(Exception error){ throw new IllegalStateException("Invalid pack index",error); }
        }
        try {
            floodgateForms = new FloodgateForms(FloodgateApi.class);
        } catch (ReflectiveOperationException | LinkageError failure) {
            getLogger().log(Level.WARNING, "Floodgate forms adapter unavailable; using native inventory fallback.", failure);
        }
        getProxy().registerChannel(ProbeFrame.CLIENT_CHANNEL);
        getProxy().registerChannel(ProbeFrame.BACKEND_CHANNEL);
        getProxy().registerChannel(BedrockForm.CHANNEL);
        getProxy().registerChannel(TextForms.CHANNEL);
        getProxy().registerChannel(GalPacket.CLIENT_CHANNEL);
        getProxy().registerChannel(GalPacket.BACKEND_CHANNEL);
        getProxy().getPluginManager().registerListener(this, this);
        getProxy().getScheduler().schedule(this, this::expireProbes, 1, 1, TimeUnit.SECONDS);
        getProxy().getPluginManager().registerCommand(this, new Command("crossplay") {
            @Override
            public void execute(CommandSender sender, String[] args) {
                if (sender instanceof ProxiedPlayer) {
                    openProbe((ProxiedPlayer) sender);
                }
            }
        });
    }

    private ControlMaster loadSettings() {
        Path config = ProxyRegistry.config(getDataFolder().toPath(), "config.yml");
        try {
            if (Files.notExists(config)) {
                Files.createDirectories(config.getParent());
                try (InputStream input = getResourceAsStream("config.yml")) {
                    Files.copy(input, config);
                }
            }
            Configuration settings = ConfigurationProvider.getProvider(YamlConfiguration.class).load(config.toFile());
            serveRegistry = settings.getBoolean("registry.serve-union", false);
            return settings.getBoolean("master.enabled")
                    ? new ControlMaster(settings.getInt("master.port", 18776)) : null;
        } catch (IOException | RuntimeException failure) {
            getLogger().warning("BungeeMaster configuration could not be loaded: " + failure.getClass().getSimpleName());
            return null;
        }
    }

    private void registerControlStatus(ControlMaster master) {
        getProxy().getPluginManager().registerCommand(this, new Command("mastergalstatus", "mastergal.status") {
            @Override
            public void execute(CommandSender sender, String[] args) {
                if (master == null) {
                    sender.sendMessage(TextComponent.fromLegacyText("C++ Master connection is disabled."));
                } else {
                    getProxy().getScheduler().runAsync(BungeeMaster.this, () ->
                            sender.sendMessage(TextComponent.fromLegacyText(master.readiness())));
                }
            }
        });
    }

    @Override
    public void onDisable() {
        getProxy().getScheduler().cancel(this);
        pending.clear();
        getProxy().unregisterChannel(ProxyRegistry.CHANNEL);
        getProxy().unregisterChannel(PackSessions.CHANNEL);
        galSessions.clear();
        transfers.clear();
        getProxy().unregisterChannel(ProbeFrame.CLIENT_CHANNEL);
        getProxy().unregisterChannel(ProbeFrame.BACKEND_CHANNEL);
        getProxy().unregisterChannel(BedrockForm.CHANNEL);
        getProxy().unregisterChannel(TextForms.CHANNEL);
        getProxy().unregisterChannel(GalPacket.CLIENT_CHANNEL);
        getProxy().unregisterChannel(GalPacket.BACKEND_CHANNEL);
    }

    @EventHandler
    public void onPluginMessage(PluginMessageEvent event) {
        String channel = event.getTag();
        if (ProxyRegistry.CHANNEL.equals(channel)) {
            boolean intercepted = event.isCancelled();
            event.setCancelled(true);
            if (!intercepted && event.getSender() instanceof Server && event.getReceiver() instanceof ProxiedPlayer) {
                onProxyRequest((Server) event.getSender(), (ProxiedPlayer) event.getReceiver(), event.getData());
            }
            return;
        }
        if(PackSessions.CHANNEL.equals(channel)){
            boolean intercepted=event.isCancelled();
            event.setCancelled(true);
            if(!intercepted && packs!=null)packs.handle(event);
            return;
        }
        if (GalPacket.CLIENT_CHANNEL.equals(channel) || GalPacket.BACKEND_CHANNEL.equals(channel)) {
            boolean intercepted = event.isCancelled();
            event.setCancelled(true);
            if (!intercepted) {
                relayGal(event);
            }
        } else if (ProbeFrame.CLIENT_CHANNEL.equals(channel)) {
            boolean intercepted = event.isCancelled();
            event.setCancelled(true);
            if (!intercepted && event.getSender() instanceof ProxiedPlayer) {
                ProxiedPlayer player = (ProxiedPlayer) event.getSender();
                ProbeFrame probe = ProbeFrame.decode(event.getData());
                if (probe != null && probe.kind == ProbeFrame.Kind.REQUEST
                        && !FloodgateApi.getInstance().isFloodgatePlayer(player.getUniqueId())) {
                    startProbe(player, player.getServer(), probe.id, false);
                }
            }
        } else if (ProbeFrame.BACKEND_CHANNEL.equals(channel)) {
            boolean intercepted = event.isCancelled();
            event.setCancelled(true);
            if (!intercepted && event.getSender() instanceof Server
                    && event.getReceiver() instanceof ProxiedPlayer) {
                completeProbe((ProxiedPlayer) event.getReceiver(), (Server) event.getSender(), event.getData());
            }
        } else if (TextForms.CHANNEL.equals(channel)) {
            boolean intercepted = event.isCancelled();
            event.setCancelled(true);
            if (!intercepted && event.getSender() instanceof Server && event.getReceiver() instanceof ProxiedPlayer)
                TextForms.open((ProxiedPlayer)event.getReceiver(), (Server)event.getSender(), event.getData());
        } else if (BedrockForm.CHANNEL.equals(channel)) {
            boolean intercepted = event.isCancelled();
            event.setCancelled(true);
            if (!intercepted && event.getSender() instanceof Server
                    && event.getReceiver() instanceof ProxiedPlayer) {
                openBackendForm((ProxiedPlayer) event.getReceiver(), (Server) event.getSender(), event.getData());
            }
        }
    }

    private void onProxyRequest(Server server, ProxiedPlayer player, byte[] bytes) {
        if (!player.isConnected() || player.getServer() != server) return;
        GalPacket request = GalPacket.decode(bytes);
        if (request == null || request.kind != GalPacket.Kind.REQUEST) return;
        if (request.payload.length == 0 && ProxyRegistry.CONTROL.equals(request.action)
                && control != null && checkingControl.compareAndSet(false, true)) {
            getProxy().getScheduler().runAsync(this, () -> {
                try {
                    String result = control.readiness();
                    if (player.isConnected() && player.getServer() == server) {
                        server.sendData(ProxyRegistry.CHANNEL, ProxyRegistry.reply(request, result));
                    }
                } finally {
                    checkingControl.set(false);
                }
            });
            return;
        }
        String value = ProxyRegistry.status(request, registry, getDescription().getVersion(),
                server.getInfo().getName(), getProxy().getOnlineCount(), control != null);
        server.sendData(ProxyRegistry.CHANNEL, ProxyRegistry.reply(request, value));
    }

    private void relayGal(PluginMessageEvent event) {
        GalPacket frame = GalPacket.decode(event.getData());
        if (frame == null || frame.kind == GalPacket.Kind.RESET) {
            return;
        }
        if (GalPacket.CLIENT_CHANNEL.equals(event.getTag()) && event.getSender() instanceof ProxiedPlayer
                && frame.kind != GalPacket.Kind.WELCOME) {
            ProxiedPlayer player = (ProxiedPlayer) event.getSender();
            Server current = player.getServer();
            if (current == null || FloodgateApi.getInstance().isFloodgatePlayer(player.getUniqueId())) {
                return;
            }
            if (frame.kind == GalPacket.Kind.HELLO) {
                galSessions.put(player, current);
            }
            if (galSessions.get(player) == current) {
                if (serveRegistry && frame.kind == GalPacket.Kind.REQUEST && GalRegistrySync.ACTION.equals(frame.action)) {
                    ProxyRegistry.Transfer transfer = transfers.computeIfAbsent(player, ignored -> new ProxyRegistry.Transfer());
                    player.sendData(GalPacket.CLIENT_CHANNEL, transfer.reply(registry, current.getInfo().getName(), frame));
                    return;
                }
                current.sendData(GalPacket.BACKEND_CHANNEL, event.getData());
            }
        } else if (GalPacket.BACKEND_CHANNEL.equals(event.getTag()) && event.getSender() instanceof Server
                && event.getReceiver() instanceof ProxiedPlayer && frame.kind != GalPacket.Kind.HELLO) {
            ProxiedPlayer player = (ProxiedPlayer) event.getReceiver();
            if (player.getServer() == event.getSender() && galSessions.get(player) == event.getSender()) {
                player.sendData(GalPacket.CLIENT_CHANNEL, event.getData());
            }
        }
    }

    private void openBackendForm(ProxiedPlayer player, Server server, byte[] bytes) {
        if (player.getServer() != server) {
            return;
        }
        BedrockForm.Frame request = BedrockForm.decode(bytes);
        if (request == null || request.form == null) {
            return;
        }
        FloodgateApi floodgate = FloodgateApi.getInstance();
        UUID uuid = player.getUniqueId();
        if (!floodgate.isFloodgatePlayer(uuid)) {
            replyForm(player, server, request.id, BedrockForm.UNAVAILABLE);
            return;
        }
        boolean sent = sendForm(uuid, request.form, index -> {
            int result = index >= request.form.buttons.size() ? BedrockForm.CLOSED : index;
            replyForm(player, server, request.id, result);
        });
        if (!sent) {
            replyForm(player, server, request.id, BedrockForm.UNAVAILABLE);
        }
    }

    private boolean sendForm(UUID player, BedrockForm form, IntConsumer result) {
        if (floodgateForms == null) {
            return false;
        }
        try {
            return floodgateForms.send(FloodgateApi.getInstance(), player, form, result);
        } catch (ReflectiveOperationException | LinkageError failure) {
            getLogger().log(Level.WARNING, "Floodgate could not dispatch a form.", failure);
            return false;
        }
    }

    private void replyForm(ProxiedPlayer player, Server server, int id, int index) {
        if (player.isConnected() && player.getServer() == server) {
            server.sendData(BedrockForm.CHANNEL, BedrockForm.encodeResult(id, index));
        }
    }

    private void openProbe(ProxiedPlayer player) {
        UUID uuid = player.getUniqueId();
        FloodgateApi floodgate = FloodgateApi.getInstance();
        if (!floodgate.isFloodgatePlayer(uuid)) {
            player.sendMessage(new TextComponent("请在 Fabric 客户端使用 /crossplayprobe。"));
            return;
        }
        Server server = player.getServer();
        BedrockForm form = new BedrockForm("跨端通信", "查询当前 Spigot 后端的世界。",
                Collections.singletonList(new BedrockForm.Button("查询", "textures/ui/mastergal/probe.png")));
        boolean sent = sendForm(uuid, form, index -> {
            if (index == 0 && player.getServer() == server) {
                startProbe(player, server, 0, true);
            }
        });
        if (!sent) {
            player.sendMessage(new TextComponent("跨端通信表单暂时无法打开。"));
        }
    }

    private void startProbe(ProxiedPlayer player, Server server, int clientId, boolean bedrock) {
        if (server == null || !player.isConnected() || player.getServer() != server) {
            return;
        }
        UUID uuid = player.getUniqueId();
        PendingProbe probe = new PendingProbe(player, server, sequence.incrementAndGet(), clientId, bedrock);
        if (pending.putIfAbsent(uuid, probe) != null) {
            return;
        }
        server.sendData(ProbeFrame.BACKEND_CHANNEL, ProbeFrame.request(probe.backendId));
    }

    private void expireProbes() {
        long now = System.nanoTime();
        pending.forEach((uuid, probe) -> {
            if (now - probe.startedAt >= PROBE_TIMEOUT && pending.remove(uuid, probe)) {
                reply(probe, null);
            }
        });
    }

    private void completeProbe(ProxiedPlayer player, Server server, byte[] bytes) {
        UUID uuid = player.getUniqueId();
        PendingProbe probe = pending.get(uuid);
        if (probe == null || probe.player != player || probe.server != server) {
            return;
        }
        ProbeFrame response = ProbeFrame.decode(bytes);
        if (response == null || response.id != probe.backendId || response.kind == ProbeFrame.Kind.REQUEST) {
            return;
        }
        if (pending.remove(uuid, probe)) {
            reply(probe, response.kind == ProbeFrame.Kind.SUCCESS ? response.world : null);
        }
    }

    private void reply(PendingProbe probe, String world) {
        if (!probe.player.isConnected() || probe.player.getServer() != probe.server) {
            return;
        }
        if (probe.bedrock) {
            BedrockForm form = new BedrockForm("跨端通信",
                    world == null ? "当前后端暂未响应。" : "当前世界：" + world,
                    Collections.singletonList(new BedrockForm.Button("关闭")));
            if (!sendForm(probe.player.getUniqueId(), form, index -> {})) {
                probe.player.sendMessage(new TextComponent("跨端通信表单暂时无法打开。"));
            }
        } else {
            byte[] response = world == null
                    ? ProbeFrame.unavailable(probe.clientId)
                    : ProbeFrame.success(probe.clientId, world);
            probe.player.sendData(ProbeFrame.CLIENT_CHANNEL, response);
        }
    }

    @EventHandler
    public void onSwitch(ServerSwitchEvent event) {
        ProxiedPlayer player = event.getPlayer();
        Server current = player.getServer();
        Server previous = galSessions.get(player);
        if (previous != null && previous != current && galSessions.remove(player, previous)) {
            player.sendData(GalPacket.CLIENT_CHANNEL, GalPacket.reset());
        }
        if (current != null) {
            if (FloodgateApi.getInstance().isFloodgatePlayer(player.getUniqueId())) {
                current.sendData(BedrockForm.CHANNEL, BedrockForm.AVAILABLE);
            } else if (event.getFrom() != null && player.getPendingConnection().getVersion() >= CONFIGURATION_PROTOCOL) {
                // Switching configuration phases can clear the client's registered GAL channel.
                player.sendData("minecraft:register", GAL_REGISTRATION);
            }
        }
        pending.computeIfPresent(player.getUniqueId(), (uuid, probe) ->
                probe.player == player && probe.server != current ? null : probe);
    }

    @EventHandler
    public void onDisconnect(PlayerDisconnectEvent event) {
        ProxiedPlayer player = event.getPlayer();
        if(packs!=null)packs.remove(player);
        galSessions.remove(player);
        transfers.remove(player);
        pending.computeIfPresent(player.getUniqueId(), (uuid, probe) -> probe.player == player ? null : probe);
    }

    private static final class PendingProbe {
        final ProxiedPlayer player;
        final Server server;
        final int backendId;
        final int clientId;
        final boolean bedrock;
        final long startedAt = System.nanoTime();

        PendingProbe(ProxiedPlayer player, Server server, int backendId, int clientId, boolean bedrock) {
            this.player = player;
            this.server = server;
            this.backendId = backendId;
            this.clientId = clientId;
            this.bedrock = bedrock;
        }
    }
}
