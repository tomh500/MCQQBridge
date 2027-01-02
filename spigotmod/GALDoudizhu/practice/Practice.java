package top.luotiany1.ddz.practice;

import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.*;
import java.util.*;
import java.util.logging.Level;
import net.minecraft.server.v1_12_R1.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.craftbukkit.v1_12_R1.*;
import org.bukkit.craftbukkit.v1_12_R1.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class Practice extends JavaPlugin implements Listener {
  private Plugin ddz;
  private Player owner;
  private Object table;
  private final List<Bot> bots = new ArrayList<>();
  private boolean selftest;
  private int age, moves;
  private Object lastRound;
  private int lastRevision = -1, delay;

  public void onEnable() {
    ddz = getServer().getPluginManager().getPlugin("GALDoudizhu");
    getServer().getPluginManager().registerEvents(this, this);
    getServer().getScheduler().runTaskTimer(this, () -> {
      try { tick(); } catch (Exception e) { getLogger().log(Level.SEVERE, "Practice stopped", e); stop(); }
    }, 1, 1);
  }

  static Object field(Object target, String name) throws Exception {
    Field f = target.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(target);
  }
  static Object invoke(Object target, String name, Object... args) throws Exception {
    for (Method m : target.getClass().getDeclaredMethods()) if (m.getName().equals(name) && m.getParameterCount() == args.length) {
      m.setAccessible(true);
      try { return m.invoke(target, args); } catch (InvocationTargetException e) { throw new IllegalStateException(e.getCause()); }
    }
    throw new NoSuchMethodException(name);
  }
  @SuppressWarnings("unchecked") Map<Player, Object> users() throws Exception { return (Map<Player, Object>) field(ddz, "users"); }

  public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
    if (!(sender instanceof ConsoleCommandSender)) return true;
    try {
      if (args.length == 1 && args[0].equals("stop")) { stop(); sender.sendMessage("DDZ_PRACTICE_STOPPED"); return true; }
      if (!bots.isEmpty()) throw new IllegalStateException("Practice already active");
      if (args.length == 1 && args[0].equals("selftest")) {
        selftest = true;
        Map<?, ?> tables = (Map<?, ?>) field(ddz, "tables");
        for (Object t : tables.values()) if (((List<?>) field(t, "list")).isEmpty()) { table = t; break; }
        if (table == null) throw new IllegalStateException("No empty existing table");
        addBots(3);
      } else if (args.length == 2 && args[0].equals("start")) {
        owner = Bukkit.getPlayerExact(args[1]);
        if (owner == null) throw new IllegalStateException("Player not in lobby");
        Object user = users().get(owner);
        if (user == null) throw new IllegalStateException("Player must sit at an existing table first");
        table = field(user, "table");
        if (field(table, "game") != null || ((List<?>) field(table, "list")).size() != 1) throw new IllegalStateException("Table is not waiting for two players");
        addBots(2);
        for (Bot b : bots) show(b);
        owner.sendMessage("§a两个陪练已入座，轮到你时请用鼠标选牌和点击按钮。");
      } else throw new IllegalArgumentException("ddzpractice start <seated player> | stop | selftest");
      age = moves = 0; lastRound = null; lastRevision = -1;
      sender.sendMessage("DDZ_PRACTICE_READY bots=" + bots.size());
    } catch (Exception e) { getLogger().log(Level.WARNING, "Practice command failed", e); stop(); }
    return true;
  }

  private void addBots(int count) throws Exception {
    Location l = (Location) field(table, "loc");
    for (int i = 0; i < count; i++) {
      Location p = l.clone().add(i == 1 ? -1.1 : 1.9, 1, i == 2 ? -1.1 : 1.9);
      p.setDirection(l.clone().add(.5, 1, .5).subtract(p).toVector());
      Bot bot = new Bot(p, "DDZ_Bot" + (i + 1)); bots.add(bot);
      invoke(table, "join", bot);
      if (!users().containsKey(bot)) throw new IllegalStateException("Bot join rejected");
    }
  }

  private void tick() throws Exception {
    if (bots.isEmpty()) return;
    if (++age > (selftest ? 1200 : 20 * 60 * 45) || (!selftest && (owner == null || !owner.isOnline()))) { stop(); return; }
    Object game = field(table, "game");
    if (game == null) {
      if (lastRound != null) {
        if (selftest) { getLogger().info("SELFTEST_PASS moves=" + moves); stop(); }
        else if (age % 100 == 0) { stop(); }
      }
      return;
    }
    int turn = (int) field(game, "turn");
    int revision = (int) field(table, "revision");
    if (game != lastRound || revision != lastRevision) { lastRound = game; lastRevision = revision; delay = selftest ? 1 : 45; }
    if (--delay != 0) return;
    List<?> list = (List<?>) field(table, "list");
    Object user = list.get(turn);
    if (!bots.contains(field(user, "p"))) return;
    int boss = (int) field(game, "boss");
    if (boss < 0) {
      int declines = (int) field(game, "declines");
      invoke(table, "action", user, selftest || declines >= 2 ? 4 : 3);
    } else {
      invoke(table, "action", user, 2);
      invoke(table, "action", user, ((BitSet) field(user, "selected")).isEmpty() ? 1 : 0);
    }
    moves++;
  }

  private void show(Bot bot) {
    EntityPlayer e = bot.getHandle();
    send(owner, new PacketPlayOutPlayerInfo(PacketPlayOutPlayerInfo.EnumPlayerInfoAction.ADD_PLAYER, e));
    send(owner, new PacketPlayOutNamedEntitySpawn(e));
    send(owner, new PacketPlayOutEntityHeadRotation(e, (byte) (e.yaw * 256 / 360)));
  }
  private static void send(Player p, Packet<?> packet) { ((CraftPlayer) p).getHandle().playerConnection.sendPacket(packet); }
  private void stop() {
    for (Bot bot : new ArrayList<>(bots)) {
      try {
        Object user = users().get(bot);
        if (user != null) invoke(table, "action", user, 6);
        if (owner != null && owner.isOnline()) {
          send(owner, new PacketPlayOutEntityDestroy(bot.getEntityId()));
          send(owner, new PacketPlayOutPlayerInfo(PacketPlayOutPlayerInfo.EnumPlayerInfoAction.REMOVE_PLAYER, bot.getHandle()));
        }
      } catch (Exception e) { getLogger().log(Level.WARNING, "Bot cleanup failed", e); }
      bot.connected = false;
      ((EmbeddedChannel) bot.getHandle().playerConnection.networkManager.channel).finishAndReleaseAll();
    }
    bots.clear(); owner = null; table = lastRound = null; selftest = false;
  }
  public void onDisable() { stop(); }
  @EventHandler public void quit(PlayerQuitEvent e) { if (e.getPlayer() == owner) stop(); }

  // Packet-only practice opponents have no listener socket, login session or player data.
  private static final class Bot extends CraftPlayer {
    boolean connected = true;
    Bot(Location l, String name) {
      super((CraftServer) Bukkit.getServer(), create(l, name));
    }
    static EntityPlayer create(Location l, String name) {
      MinecraftServer server = ((CraftServer) Bukkit.getServer()).getServer();
      WorldServer world = ((CraftWorld) l.getWorld()).getHandle();
      EntityPlayer p = new EntityPlayer(server, world, new GameProfile(UUID.randomUUID(), name), new PlayerInteractManager(world));
      p.setPositionRotation(l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch()); p.onGround = true;
      NetworkManager network = new NetworkManager(EnumProtocolDirection.SERVERBOUND);
      EmbeddedChannel channel = new EmbeddedChannel(); channel.pipeline().addLast("packet_handler", new ChannelInboundHandlerAdapter()); network.channel = channel;
      p.playerConnection = new PlayerConnection(server, network, p) { @Override public void sendPacket(Packet<?> packet) {} };
      return p;
    }
    @Override public boolean isOnline() { return connected; }
    @Override public void sendPluginMessage(Plugin plugin, String channel, byte[] message) {}
  }
}
