package top.luotiany1.galinput;

import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.scheduler.BukkitTask;
import top.luotiany1.mcqq.crossplay.SpigotMasterGAL;

/** One bounded, private reply per player. Ordinary chat is never captured. */
public final class GalInput extends JavaPlugin implements Listener, PluginMessageListener {
    static final String CHANNEL = "gal:input";
    private final Map<UUID,Prompt> sessions = new HashMap<>();
    private org.bukkit.plugin.Plugin master;

    private static final class Forms {
        static boolean supported(org.bukkit.plugin.Plugin plugin, Player player) {
            return plugin instanceof SpigotMasterGAL && ((SpigotMasterGAL)plugin).supportsBedrockForms(player);
        }
    }

    static final class Prompt {
        final UUID token = UUID.randomUUID();
        final Consumer<String> reply;
        BukkitTask timer;
        Prompt(Consumer<String> reply) { this.reply = reply; }
    }

    @Override public void onEnable() {
        master = Bukkit.getPluginManager().getPlugin("SpigotMaster");
        if (master == null) master = Bukkit.getPluginManager().getPlugin("SpigotMasterGAL");
        Bukkit.getMessenger().registerIncomingPluginChannel(this,CHANNEL,this);
        Bukkit.getMessenger().registerOutgoingPluginChannel(this,CHANNEL);
        Bukkit.getPluginManager().registerEvents(this,this);
    }
    @Override public void onDisable() { sessions.clear(); }

    public void prompt(Player player, String title, String hint, Consumer<String> callback) {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Server thread required");
        if (!player.isOnline() || title.length()>80 || hint.length()>240) { callback.accept(null); return; }
        UUID id = player.getUniqueId();
        Prompt session = new Prompt(callback);
        Prompt previous = sessions.put(id,session);
        session.timer = Bukkit.getScheduler().runTaskLater(this, () -> finish(player,session,null), 2400L);
        if (previous != null) {
            previous.timer.cancel();
            previous.reply.accept(null);
            if (sessions.get(id) != session) return;
        }
        String prefix = cancelCommand(session.token) + " ";
        TextComponent link = new TextComponent("§b[点击输入] §f" + title + " §7" + hint);
        link.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,prefix));
        TextComponent cancel = new TextComponent(" §c[取消]");
        // A link in chat survives the prompt. Only the manually typed cancel
        // command should be allowed to dismiss whichever prompt is current.
        cancel.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cancelCommand(session.token)));
        player.spigot().sendMessage(link,cancel);
        if (master != null && master.isEnabled() && Forms.supported(master,player)) {
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream data = new DataOutputStream(bytes);
                data.writeByte(1);
                data.writeLong(session.token.getMostSignificantBits());
                data.writeLong(session.token.getLeastSignificantBits());
                data.writeUTF(title);
                data.writeUTF(hint);
                player.sendPluginMessage(this,CHANNEL,bytes.toByteArray());
            } catch (IOException impossible) { throw new AssertionError(impossible); }
        } else if (Bukkit.getPluginCommand("minecraft:dialog") != null ||
                Bukkit.getBukkitVersion().startsWith("26.")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "minecraft:dialog show " + playerTarget(player.getName()) + " " +
                dialog(title,hint,prefix));
        }
    }

    static String cancelCommand(UUID token) {
        return "/galtext " + token;
    }

    static String playerTarget(String name) {
        // Brigadier classifies a bare UUID as an entity, even for an online player.
        return "@a[name=" + quote(name) + ",limit=1]";
    }

    static String quote(String text) {
        return "\"" + text.replace("\\","\\\\").replace("\"","\\\"").replaceAll("\\p{Cntrl}"," ") + "\"";
    }
    static String dialog(String title,String hint,String prefix) {
        return "{type:'minecraft:confirmation',pause:false,title:" + quote(title)
            + ",inputs:[{type:'minecraft:text',key:'value',label:" + quote(hint) + ",max_length:180,width:280}]"
            + ",yes:{label:'继续',action:{type:'minecraft:dynamic/run_command',template:'" + prefix + "$(value)'}}"
            + ",no:{label:'取消',action:{type:'minecraft:run_command',command:'" + prefix.trim() + "'}}}";
    }

    @Override public void onPluginMessageReceived(String channel, Player player, byte[] packet) {
        Prompt session = sessions.get(player.getUniqueId());
        if (session == null || !CHANNEL.equals(channel) || packet.length > 1024) return;
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(packet));
            if (in.readByte()!=2 || !session.token.equals(new UUID(in.readLong(),in.readLong()))) return;
            String value = in.readUTF();
            if (in.available()==0) finish(player,session,value);
        } catch (IOException ignored) { }
    }

    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args) {
        if (!(sender instanceof Player)) return true;
        Player p = (Player)sender;
        Prompt session = sessions.get(p.getUniqueId());
        if (session == null) { p.sendMessage("§7输入已结束，请重新打开菜单。"); return true; }
        if (args.length == 1 && "cancel".equals(args[0])) finish(p,session,null);
        else if (args.length > 0 && session.token.toString().equals(args[0]))
            finish(p,session,String.join(" ",Arrays.copyOfRange(args,1,args.length)));
        else p.sendMessage("§7请点击当前输入提示，或用 /galtext cancel 取消。");
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String label,String[] args) {
        return Collections.emptyList();
    }

    private void finish(Player p,Prompt session,String value) {
        if (!sessions.remove(p.getUniqueId(),session)) return;
        session.timer.cancel();
        String text = value == null ? "" : value.trim();
        if (text.length()>180 || text.chars().anyMatch(Character::isISOControl)) {
            p.sendMessage("§c请使用 180 字以内的单行文本。");
            text = "";
        }
        final String answer = text.isEmpty() ? null : text;
        Bukkit.getScheduler().runTask(this, () -> {
            if (p.isOnline() && !sessions.containsKey(p.getUniqueId())) session.reply.accept(answer);
        });
    }

    @EventHandler public void quit(PlayerQuitEvent e) {
        Prompt old = sessions.remove(e.getPlayer().getUniqueId());
        if (old != null) old.timer.cancel();
    }
}
