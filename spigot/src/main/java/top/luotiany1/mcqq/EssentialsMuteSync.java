package top.luotiany1.mcqq;

import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.User;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import net.ess3.api.events.MuteStatusChangeEvent;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.plugin.messaging.PluginMessageListener;
import top.luotiany1.mcqq.moderation.MuteWire;
import top.luotiany1.mcqq.moderation.MuteWire.Message;

final class EssentialsMuteSync implements Listener, PluginMessageListener {
    private final SaidPlugin plugin;
    private final Essentials essentials;
    private final byte[] key;
    private final File pendingFile;
    private final Map<UUID, Message> pending = new HashMap<>();
    private final Map<UUID, Long> revisions = new HashMap<>();
    private final Map<UUID, Message> applied = new HashMap<>();
    private final LinkedHashSet<String> commands = new LinkedHashSet<>();

    EssentialsMuteSync(SaidPlugin plugin) throws IOException {
        this.plugin = plugin;
        essentials = (Essentials) Bukkit.getPluginManager().getPlugin("Essentials");
        key = MuteWire.key(new String(Files.readAllBytes(new File(plugin.getDataFolder(), "mute-sync.key").toPath()), StandardCharsets.US_ASCII));
        pendingFile = new File(plugin.getDataFolder(), "mute-sync-pending.yml");
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(pendingFile);
        for (String id : saved.getKeys(false)) {
            UUID target = UUID.fromString(id);
            pending.put(target, new Message(MuteWire.CHANGE, target, saved.getLong(id + ".until"), 0,
                saved.getString(id + ".event"), saved.getString(id + ".reason", "")));
        }
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, MuteWire.CHANNEL);
        Bukkit.getMessenger().registerIncomingPluginChannel(plugin, MuteWire.CHANNEL, this);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::refresh, 20, 20);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void changed(MuteStatusChangeEvent event) {
        UUID target = event.getAffected().getUUID();
        Bukkit.getScheduler().runTask(plugin, () -> {
            User user = essentials.getUser(target);
            if (user == null) return;
            long until = user.getMuted() ? (user.getMuteTimeout() > 0 ? user.getMuteTimeout() : -1) : 0;
            String reason = user.getMuteReason();
            if (reason != null && reason.length() > 256) reason = reason.substring(0, 256);
            Message change = new Message(MuteWire.CHANGE, target, until, 0, UUID.randomUUID().toString(), reason);
            pending.put(target, change);
            persist();
            send(change);
        });
    }

    private void refresh() {
        for (Message message : pending.values()) send(message);
        for (Player player : Bukkit.getOnlinePlayers())
            send(new Message(MuteWire.QUERY, player.getUniqueId(), 0, 0, UUID.randomUUID().toString(), ""));
    }

    private void send(Message message) {
        Player carrier = Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
        if (carrier == null) return;
        try {
            carrier.sendPluginMessage(plugin, MuteWire.CHANNEL, MuteWire.encode(message, key));
        } catch (IOException failure) {
            plugin.getLogger().warning("Mute synchronization send failed");
        }
    }

    @Override public void onPluginMessageReceived(String channel, Player carrier, byte[] packet) {
        try {
            Message message = MuteWire.decode(packet, key);
            if (message.operation == MuteWire.COMMAND) {
                if (message.until != 0 && message.until != 1) return;
                if (!commands.add(message.id) || message.reason.chars().anyMatch(c -> c < 32)) return;
                while (commands.size() > 4096) commands.remove(commands.iterator().next());
                Player actor = Bukkit.getPlayer(message.target);
                if (actor != null) Bukkit.dispatchCommand(actor, "essentials:" + (message.until == 0 ? "mute" : "unmute") + " " + message.reason);
                return;
            }
            if (message.operation != MuteWire.STATE || message.revision < revisions.getOrDefault(message.target, 0L)) return;
            Message local = pending.get(message.target);
            if (local != null && !local.id.equals(message.id)) return;
            if (local != null) { pending.remove(message.target); persist(); }
            revisions.put(message.target, message.revision);
            Message previous = applied.get(message.target);
            if (previous != null && previous.revision == message.revision && previous.until == message.until) return;
            User user = essentials.getUser(message.target);
            if (user == null) return;
            boolean muted = message.until == -1 || message.until > System.currentTimeMillis();
            user.setMuted(muted);
            user.setMuteTimeout(muted && message.until > 0 ? message.until : 0);
            user.setMuteReason(muted && !message.reason.isEmpty() ? message.reason : null);
            applied.put(message.target, message);
        } catch (IOException | IllegalArgumentException invalid) {
            plugin.getLogger().fine("Rejected invalid mute synchronization packet");
        }
    }

    private void persist() {
        YamlConfiguration saved = new YamlConfiguration();
        pending.forEach((id, message) -> {
            saved.set(id + ".until", message.until);
            saved.set(id + ".event", message.id);
            saved.set(id + ".reason", message.reason);
        });
        try { saved.save(pendingFile); }
        catch (IOException failure) { plugin.getLogger().severe("Unable to persist pending mute synchronization"); }
    }
}
