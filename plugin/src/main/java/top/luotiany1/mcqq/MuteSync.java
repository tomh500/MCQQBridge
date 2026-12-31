package top.luotiany1.mcqq;

import com.google.gson.*;
import dev.aura.bungeechat.api.account.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.*;
import net.md_5.bungee.api.event.*;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.event.EventHandler;
import net.md_5.bungee.event.EventPriority;
import top.luotiany1.mcqq.moderation.MuteWire;
import top.luotiany1.mcqq.moderation.MuteWire.Message;

public final class MuteSync implements Listener, AutoCloseable {
    private final MCQQBridge plugin;
    private final Map<String, byte[]> keys = new HashMap<>();
    private final Map<UUID, Message> states = new HashMap<>();
    private final LinkedHashSet<String> seen = new LinkedHashSet<>();
    private final Path stateFile;
    private long revision;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<Runnable>(1024));

    MuteSync(MCQQBridge plugin) throws IOException {
        this.plugin = plugin;
        stateFile = new File(plugin.getDataFolder(), "mute-sync-state.json").toPath();
        try (Reader input = Files.newBufferedReader(new File(plugin.getDataFolder(), "mute-sync-keys.json").toPath(), StandardCharsets.UTF_8)) {
            JsonObject configuration = new JsonParser().parse(input).getAsJsonObject();
            configuration.entrySet().forEach(entry -> keys.put(entry.getKey(), MuteWire.key(entry.getValue().getAsString())));
        }
        if (Files.exists(stateFile)) try (Reader input = Files.newBufferedReader(stateFile, StandardCharsets.UTF_8)) {
            JsonObject saved = new JsonParser().parse(input).getAsJsonObject();
            revision = saved.get("revision").getAsLong();
            saved.getAsJsonObject("states").entrySet().forEach(entry -> {
                JsonObject value = entry.getValue().getAsJsonObject();
                UUID target = UUID.fromString(entry.getKey());
                states.put(target, new Message(MuteWire.STATE, target, value.get("until").getAsLong(),
                    value.get("revision").getAsLong(), "", value.get("reason").getAsString()));
            });
            for (JsonElement id : saved.getAsJsonArray("seen")) seen.add(id.getAsString());
        }
        BungeeChatAccountStorage storage = AccountManager.getAccountStorage();
        if (!(storage instanceof SerializedStorage)) AccountManager.setAccountStorage(new SerializedStorage(storage));
        plugin.getProxy().registerChannel(MuteWire.CHANNEL);
        plugin.getProxy().getPluginManager().registerListener(plugin, this);
        plugin.getProxy().getScheduler().schedule(plugin, () -> submit(() -> {
            for (ProxiedPlayer player : new ArrayList<>(plugin.getProxy().getPlayers())) {
                Message state = observe(player.getUniqueId());
                if (state != null) broadcast(state);
            }
        }), 1, 1, TimeUnit.SECONDS);
    }

    private void submit(Runnable action) {
        try {
            worker.execute(() -> {
                try { action.run(); }
                catch (RuntimeException failure) { plugin.getLogger().warning("Mute sync failed: " + failure.getClass().getSimpleName()); }
            });
        } catch (RejectedExecutionException busy) { plugin.getLogger().fine("Mute sync busy; pending updates will retry"); }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void packet(PluginMessageEvent event) {
        if (!event.getTag().equals(MuteWire.CHANNEL)) return;
        event.setCancelled(true);
        if (!(event.getSender() instanceof Server) || !(event.getReceiver() instanceof ProxiedPlayer)) return;
        Server origin = (Server) event.getSender();
        if (((ProxiedPlayer) event.getReceiver()).getServer() != origin) return;
        String server = origin.getInfo().getName();
        byte[] key = keys.get(server);
        if (key == null) return;
        final Message request;
        try { request = MuteWire.decode(event.getData(), key); }
        catch (IOException | IllegalArgumentException invalid) { return; }
        if (request.operation != MuteWire.QUERY && request.operation != MuteWire.CHANGE) return;
        submit(() -> {
            if (request.operation == MuteWire.CHANGE && !seen.contains(request.id)) {
                BungeeChatAccount account = account(request.target);
                if (request.until == -1) account.mutePermanetly();
                else account.setMutedUntil(Math.max(0, request.until));
                AccountManager.saveAccount(account);
                Message state = record(request.target, normalized(account), request.reason);
                seen.add(request.id);
                while (seen.size() > 4096) seen.remove(seen.iterator().next());
                persist();
                broadcast(state);
            }
            Message state = observe(request.target);
            if (state != null) send(origin.getInfo(), new Message(MuteWire.STATE, state.target,
                state.until, state.revision, request.id, state.reason));
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void command(ChatEvent event) {
        if (event.isCancelled() || !event.isCommand() || !(event.getSender() instanceof ProxiedPlayer)) return;
        ProxiedPlayer actor = (ProxiedPlayer) event.getSender();
        if (actor.getServer() == null || !keys.containsKey(actor.getServer().getInfo().getName())) return;
        String line = event.getMessage().substring(1);
        int separator = line.indexOf(' ');
        String label = (separator < 0 ? line : line.substring(0, separator)).toLowerCase(Locale.ROOT);
        if (!label.equals("mute") && !label.equals("unmute")) return;
        event.setCancelled(true);
        String arguments = separator < 0 ? "" : line.substring(separator + 1);
        if (arguments.length() > 256 || arguments.chars().anyMatch(c -> c < 32)) {
            actor.sendMessage(new TextComponent("禁言参数过长或包含控制字符。"));
            return;
        }
        send(actor.getServer().getInfo(), new Message(MuteWire.COMMAND, actor.getUniqueId(),
            label.equals("mute") ? 0 : 1, 0, UUID.randomUUID().toString(), arguments));
    }

    private BungeeChatAccount account(UUID target) {
        if (!AccountManager.getAccount(target).isPresent()) AccountManager.loadAccount(target);
        return AccountManager.getAccount(target).orElseThrow(() -> new IllegalStateException("Unknown chat account"));
    }

    private long normalized(BungeeChatAccount account) {
        if (!account.isMuted()) return 0;
        long until = account.getMutedUntil().getTime();
        return until >= 253370764800000L ? -1 : until;
    }

    private Message observe(UUID target) {
        BungeeChatAccount account = account(target);
        long until = normalized(account);
        Message previous = states.get(target);
        if (previous != null && previous.until == until) return previous;
        AccountManager.saveAccount(account);
        Message result = record(target, until, "");
        persist();
        return result;
    }

    private Message record(UUID target, long until, String reason) {
        Message previous = states.get(target);
        String actualReason = until == 0 ? "" : reason;
        if (previous != null && previous.until == until && previous.reason.equals(actualReason)) return previous;
        Message state = new Message(MuteWire.STATE, target, until, ++revision, "", actualReason);
        states.put(target, state);
        return state;
    }

    private void broadcast(Message state) {
        for (String name : keys.keySet()) {
            ServerInfo server = plugin.getProxy().getServerInfo(name);
            if (server != null) send(server, state);
        }
    }

    private void send(ServerInfo server, Message message) {
        try { server.sendData(MuteWire.CHANNEL, MuteWire.encode(message, keys.get(server.getName())), false); }
        catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    private void persist() {
        JsonObject saved = new JsonObject(), records = new JsonObject();
        saved.addProperty("revision", revision);
        states.forEach((target, state) -> {
            JsonObject value = new JsonObject();
            value.addProperty("until", state.until);
            value.addProperty("revision", state.revision);
            value.addProperty("reason", state.reason);
            records.add(target.toString(), value);
        });
        saved.add("states", records);
        JsonArray ids = new JsonArray();
        seen.forEach(ids::add);
        saved.add("seen", ids);
        Path temporary = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
        try {
            Files.write(temporary, saved.toString().getBytes(StandardCharsets.UTF_8));
            try { Files.move(temporary, stateFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(temporary, stateFile, StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    @Override public void close() {
        worker.shutdown();
        try { if (!worker.awaitTermination(5, TimeUnit.SECONDS)) plugin.getLogger().warning("Mute sync writer still draining"); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
    }

    /** The legacy SQL implementation reuses prepared statements across API calls. */
    private static final class SerializedStorage implements BungeeChatAccountStorage {
        private final BungeeChatAccountStorage delegate;
        SerializedStorage(BungeeChatAccountStorage delegate) { this.delegate = delegate; }
        @Override public synchronized void save(BungeeChatAccount account) { delegate.save(account); }
        @Override public synchronized AccountInfo load(UUID target) { return delegate.load(target); }
        @Override public synchronized boolean requiresConsoleAccountSave() { return delegate.requiresConsoleAccountSave(); }
    }
}
