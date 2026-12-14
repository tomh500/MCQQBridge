package top.luotiany1.ddz;

import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.util.*;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import top.luotiany1.mcqq.crossplay.*;

public final class Ddz extends JavaPlugin implements Listener {

  static final String JOIN = "加入此局斗地主",
    ITEM = "§6斗地主牌桌",
    TAG = "gal_ddz_table";
  static final String[] LABELS = {
    "打出此牌",
    "跳过",
    "提示",
    "不叫",
    "叫地主",
    "明牌",
    "退出",
  };
  static final List<String> COMMANDS = Arrays.asList(
    "play",
    "pass",
    "hint",
    "no",
    "call",
    "show",
    "leave"
  );
  final Map<Location, Table> tables = new LinkedHashMap<>();
  final Map<Player, User> users = new HashMap<>();
  final Set<Player> modern = new HashSet<>();
  final Set<Player> loaded = new HashSet<>(),
    requested = new HashSet<>();
  SpigotMasterGAL master;
  HttpServer http;
  byte[] hash;
  int tick;

  @Override
  public void onEnable() {
    saveDefaultConfig();
    master = (SpigotMasterGAL) Bukkit.getPluginManager().getPlugin(
      "SpigotMasterGAL"
    );
    try (InputStream stream = getResource("ddz.zip")) {
      byte[] data = stream.readAllBytes();
      hash = MessageDigest.getInstance("SHA-1").digest(data);
      http = HttpServer.create(
        new InetSocketAddress(
          getConfig().getString("bind"),
          getConfig().getInt("port")
        ),
        8
      );
      http.createContext("/ddz.zip", exchange -> {
        try {
          exchange.getResponseHeaders().set("Content-Type", "application/zip");
          exchange.sendResponseHeaders(200, data.length);
          exchange.getResponseBody().write(data);
        } finally {
          exchange.close();
        }
      });
      http.start();
    } catch (Exception e) {
      getLogger().warning("本地资源包服务不可用 " + e);
    }
    for (String key : getConfig().getStringList("tables")) {
      String[] v = key.split(",");
      World w = Bukkit.getWorld(UUID.fromString(v[0]));
      if (w != null) {
        Location l = new Location(
          w,
          Integer.parseInt(v[1]),
          Integer.parseInt(v[2]),
          Integer.parseInt(v[3])
        );
        if (l.getBlock().getType() == Material.WOOD) tables.put(
          l,
          new Table(l)
        );
      }
    }
    Bukkit.getPluginManager().registerEvents(this, this);
    Bukkit.getScheduler().runTaskTimer(
      this,
      () -> {
        tick++;
        for (Table t : new ArrayList<>(tables.values())) t.update();
      },
      5L,
      5L
    );
    getLogger().info(
      "已加载牌桌 " +
        tables.size() +
        "，资源包 " +
        getConfig().getString("pack-url")
    );
  }

  @Override
  public void onDisable() {
    for (Table t : tables.values()) {
      t.end("插件关闭");
      t.label.remove();
      t.info.remove();
    }
    if (http != null) http.stop(0);
  }

  void saveTables() {
    List<String> keys = new ArrayList<>();
    for (Location l : tables.keySet())
      keys.add(
        l.getWorld().getUID() +
          "," +
          l.getBlockX() +
          "," +
          l.getBlockY() +
          "," +
          l.getBlockZ()
      );
    getConfig().set("tables", keys);
    saveConfig();
  }

  void pack(Player p) {
    if (hash == null) return;
    try {
      Class<?> via = Class.forName("com.viaversion.viaversion.api.Via");
      Object api = via.getMethod("getAPI").invoke(null);
      int protocol = (int) Class.forName("com.viaversion.viaversion.api.ViaAPI")
        .getMethod("getPlayerVersion", UUID.class)
        .invoke(api, p.getUniqueId());
      if (protocol >= 393) modern.add(p);
    } catch (ReflectiveOperationException ignored) {
      master.sdk().refresh(p);
    }
    requested.add(p);
    loaded.remove(p);
    p.setResourcePack(getConfig().getString("pack-url"), hash);
  }

  @EventHandler
  public void resource(PlayerResourcePackStatusEvent e) {
    Player p = e.getPlayer();
    switch (e.getStatus()) {
      case ACCEPTED:
        break;
      case SUCCESSFULLY_LOADED:
        if (requested.remove(p)) loaded.add(p);
        else loaded.remove(p);
        break;
      default:
        requested.remove(p);
        loaded.remove(p);
        break;
    }
  }

  boolean art(Player p) {
    String v = master.sdk().client(p).minecraft;
    return (
      loaded.contains(p) &&
      (modern.contains(p) ||
        v.matches("1\\.(1[3-9]|2[0-9])([.-].*)?") ||
        v.matches("2[6-9]\\..*"))
    );
  }

  final class User {

    final Table table;
    final Player p;
    final BitSet selected = new BitSet();
    Seat seat;
    Rack rack;
    boolean wheel;
    long lastSwing, wheelTime;
    int cursor;
    Inventory inv;
    int[] actions;
    int invRev;
    int menuId;

    User(Table t, Player p) {
      table = t;
      this.p = p;
    }

    int index() {
      return table.list.indexOf(this);
    }

    List<Integer> hand() {
      return table.game.hands.get(index());
    }

    List<Integer> picked() {
      List<Integer> out = new ArrayList<>();
      for (int i = 0; i < hand().size(); i++) if (selected.get(i)) out.add(
        hand().get(i)
      );
      return out;
    }

    void hint() {
      List<Integer> hint = Rules.hint(hand(), table.game.last);
      selected.clear();
      for (Integer r : hint) {
        int i = hand().indexOf(r);
        selected.set(selected.nextClearBit(i));
      }
      if (hint.isEmpty()) p.sendMessage("§e没有能压过的牌，可跳过。");
      else p.sendMessage("§a提示已选中 " + Rules.text(hint));
    }

    void bar() {
      if (seat == null) return;
      List<Integer> h = hand();
      if (h.isEmpty()) return;
      cursor = Math.floorMod(cursor, h.size());
      StringBuilder b = new StringBuilder();
      boolean icons = art(p);
      rack.draw(h, selected, cursor, icons);
      for (int i = 0; i < h.size(); i++) {
        int r = h.get(i);
        if (icons) {
          if (i == cursor && selected.get(i)) b.append("§e▸§f");
          b.append(
            (char) (0xe110 + r + (i == cursor ? 30 : selected.get(i) ? 15 : 0))
          );
        } else b.append(i == cursor ? "§b[" : selected.get(i) ? "§e" : "§f")
          .append(selected.get(i) ? "↑" : "")
          .append(Rules.NAMES[r])
          .append(i == cursor ? "]" : "")
          .append(" ");
      }
      p.spigot().sendMessage(
        ChatMessageType.ACTION_BAR,
        TextComponent.fromLegacyText(b.toString())
      );
    }

    void menu() {
      Round g = table.game;
      int[] opts =
        g == null
          ? new int[] { 6 }
          : g.turn != index()
            ? new int[] { 5, 6 }
            : g.boss < 0
              ? new int[] { 4, 3, 5, 6 }
              : new int[] { 0, 1, 2, 5, 6 };
      List<GalMenu.Button> buttons = new ArrayList<>();
      for (int a : opts)
        buttons.add(
          new GalMenu.Button(
            art(p) ? String.valueOf((char) (0xe100 + a)) : LABELS[a],
            art(p) ? "" : "textures/ddz/b" + a + ".png"
          )
        );
      int id = ++menuId,
        rev = table.revision;
      master.sdk().menu(
        p,
        new GalMenu(
          "斗地主 · " + table.status(),
          g == null ? "满三人自动发牌" : "已选 " + Rules.text(picked()),
          buttons
        ),
        i -> {
          if (
            i >= 0 &&
            i < opts.length &&
            users.get(p) == this &&
            menuId == id &&
            (opts[i] == 6 || table.revision == rev)
          ) table.action(this, opts[i]);
        },
        () -> {
          if (
            users.get(p) != this || id != menuId || table.revision != rev
          ) return;
          Inventory ui = Bukkit.createInventory(null, 9, "斗地主 · 操作");
          for (int i = 0; i < opts.length; i++) ui.setItem(
            2 + i,
            item(Material.PAPER, "§f" + LABELS[opts[i]])
          );
          p.openInventory(ui);
          inv = ui;
          actions = opts;
          invRev = rev;
        }
      );
    }

    void release() {
      if (seat != null) {
        seat.release();
        if (rack != null) rack.clear();
        seat = null;
      }
      if (
        inv != null && p.getOpenInventory().getTopInventory() == inv
      ) p.closeInventory();
      users.remove(p);
    }
  }

  final class Table {

    final Location loc;
    final List<User> list = new ArrayList<>();
    ArmorStand label, info;
    Round game;
    int deadline, revision;

    Table(Location l) {
      loc = l;
      for (Entity e : l
        .getWorld()
        .getNearbyEntities(l.clone().add(.5, 1, .5), .2, 1, .2))
        if (e.getScoreboardTags().contains(TAG)) e.remove();
      label = stand(1.42);
      info = stand(1.12);
      refresh();
    }

    ArmorStand stand(double y) {
      return loc
        .getWorld()
        .spawn(loc.clone().add(.5, y, .5), ArmorStand.class, a -> {
          a.setMarker(true);
          a.setVisible(false);
          a.setGravity(false);
          a.setInvulnerable(true);
          a.setCustomNameVisible(true);
          a.addScoreboardTag(TAG);
        });
    }

    String status() {
      if (game == null) return list.size() + "/3 等待入座";
      return (
        (game.boss < 0 ? "叫地主 · " : "轮到 ") +
        list.get(game.turn).p.getName()
      );
    }

    void refresh() {
      label.setCustomName(game == null ? "§e" + JOIN : "§e" + status());
      info.setCustomName(game == null ? "§f" + status() : "§f" + game.table);
    }

    boolean near(Player p) {
      return (
        p.getWorld() == loc.getWorld() &&
        p.getLocation().distanceSquared(loc.clone().add(.5, 1, .5)) <= 25
      );
    }

    void join(Player p) {
      if (users.containsKey(p)) {
        users.get(p).menu();
        return;
      }
      if (game != null || !near(p)) {
        p.sendMessage("请靠近空闲牌桌");
        return;
      }
      if (
        p.isInsideVehicle() ||
        p.isFlying() ||
        !p.isOnGround() ||
        p.getGameMode() == GameMode.SPECTATOR
      ) {
        p.sendMessage("请站稳后入座");
        return;
      }
      User u = new User(this, p);
      users.put(p, u);
      list.add(u);
      say(p.getName() + " 入座 · " + status() + " · 右键菜单 /ddz leave 退出");
      if (!loaded.contains(p) && !requested.contains(p)) pack(p);
      if (list.size() == 3) {
        for (User who : new ArrayList<>(list)) {
          if (
            !near(who.p) ||
            !who.p.isOnGround() ||
            who.p.isFlying() ||
            who.p.isInsideVehicle() ||
            who.p.getGameMode() == GameMode.SPECTATOR
          ) {
            leave(who);
            return;
          }
        }
        try {
          for (User who : list) {
            who.seat = new Seat(who.p);
            who.rack = new Rack(who.p, loc);
          }
        } catch (RuntimeException ex) {
          end("无法固定座位");
          getLogger().warning(ex.toString());
          return;
        }
        deal();
      }
      refresh();
    }

    void say(String s) {
      for (User u : list) u.p.sendMessage("§6[斗地主] §f" + s);
    }

    void deal() {
      game = new Round();
      for (User u : list) {
        u.cursor = 0;
        u.selected.clear();
        u.wheel = false;
        u.p.sendMessage(
          "§a对准牌或滚轮定位 · 攻击选牌 · 右键菜单 · F 叫地主/打出 · 潜行+F 不叫/跳过"
        );
      }
      advance();
    }

    void advance() {
      revision++;
      deadline = tick + 180;
      refresh();
      say(status() + " · " + game.table);
      for (User u : list) {
        u.bar();
        if (game.open[u.index()]) say(
          u.p.getName() + " 明牌 " + Rules.text(u.hand())
        );
      }
      Player p = list.get(game.turn).p;
      p.sendTitle(
        "",
        "§e" + (game.boss < 0 ? "F 叫地主  ·  潜行+F 不叫" : "轮到你出牌"),
        2,
        25,
        5
      );
      p.playSound(p.getLocation(), Sound.BLOCK_NOTE_PLING, 1, 1.2f);
    }

    void action(User u, int a) {
      if (a == 6) {
        leave(u);
        return;
      }
      if (game == null) return;
      int i = u.index();
      String name = u.p.getName();
      if (a == 5) {
        game.open[i] = true;
        say(name + " 明牌 " + Rules.text(u.hand()));
        return;
      }
      if (game.turn != i) {
        u.p.sendMessage("还没轮到你");
        return;
      }
      try {
        if (game.boss < 0) {
          if (a != 3 && a != 4) {
            u.p.sendMessage("请先叫地主或不叫");
            return;
          }
          game.bid(a == 4);
          say(
            name +
              (a == 4 ? " 成为地主 · 底牌 " + Rules.text(game.bottom) : " 不叫")
          );
          if (game.declines == 3) {
            say("无人叫地主，重新发牌");
            deal();
            return;
          }
          if (a == 4) u.selected.clear();
        } else {
          if (a == 2) {
            u.hint();
            u.bar();
            return;
          }
          if (a == 1) {
            game.pass();
            say(name + " 跳过");
          } else if (a == 0) {
            game.play(u.picked());
            say(
              name + " 打出 " + game.table + " · 剩 " + u.hand().size() + " 张"
            );
            if (u.hand().isEmpty()) {
              end(
                name + " 出完了！" + (game.boss == i ? "地主" : "农民") + "胜利"
              );
              return;
            }
          } else return;
          u.selected.clear();
        }
        advance();
      } catch (IllegalArgumentException ex) {
        u.p.sendMessage("§c" + ex.getMessage());
      }
    }

    void update() {
      if (
        !loc
          .getWorld()
          .isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)
      ) {
        if (!list.isEmpty()) end("牌桌已卸载");
        return;
      }
      if (loc.getBlock().getType() != Material.WOOD) {
        removeTable(this);
        return;
      }
      if (!label.isValid() || !info.isValid()) {
        label.remove();
        info.remove();
        for (Entity e : loc
          .getWorld()
          .getNearbyEntities(loc.clone().add(.5, 1, .5), .2, 1, .2))
          if (e.getScoreboardTags().contains(TAG)) e.remove();
        label = stand(1.42);
        info = stand(1.12);
        refresh();
      }
      for (User u : new ArrayList<>(list)) {
        if (
          !u.p.isOnline() ||
          !near(u.p) ||
          u.p.isInsideVehicle() ||
          u.p.isFlying()
        ) {
          leave(u);
          return;
        }
        if (u.seat != null) {
          u.p.setExhaustion(0);
          u.seat.sync(u.p);
          if (tick % 3 == 0) u.bar();
        }
      }
      if (game != null && tick >= deadline) end("本轮超时，牌局结束");
    }

    void leave(User u) {
      if (game != null) {
        end(u.p.getName() + " 离座，牌局结束");
        return;
      }
      list.remove(u);
      u.release();
      u.p.sendMessage("已离座");
      refresh();
    }

    void end(String msg) {
      say(msg);
      for (User u : list) u.release();
      list.clear();
      game = null;
      revision++;
      refresh();
    }
  }

  static ItemStack item(Material mat, String name) {
    ItemStack stack = new ItemStack(mat);
    ItemMeta meta = stack.getItemMeta();
    meta.setDisplayName(name);
    stack.setItemMeta(meta);
    return stack;
  }

  @Override
  public boolean onCommand(
    CommandSender sender,
    Command cmd,
    String alias,
    String[] args
  ) {
    if (!(sender instanceof Player)) {
      sender.sendMessage("请在游戏中执行");
      return true;
    }
    Player p = (Player) sender;
    User u = users.get(p);
    String op =
      args.length == 0
        ? u == null
          ? "join"
          : "menu"
        : args[0].toLowerCase(Locale.ROOT);
    if (op.equals("give") && p.hasPermission("ddz.admin")) {
      if (
        !p.getInventory().addItem(item(Material.WOOD, ITEM)).isEmpty()
      ) p.sendMessage("背包已满");
    } else if (op.equals("pack")) pack(p);
    else if (op.equals("join") && u == null) {
      Table t = tables
        .values()
        .stream()
        .filter(x -> x.game == null && x.near(p))
        .min(
          Comparator.comparingDouble(x ->
            x.loc.distanceSquared(p.getLocation())
          )
        )
        .orElse(null);
      if (t != null) t.join(p);
      else p.sendMessage("附近没有空闲牌桌。管理员用 /ddz give 领取后放置。");
    } else if (u != null && op.equals("menu")) u.menu();
    else if (u != null && COMMANDS.contains(op)) u.table.action(
      u,
      COMMANDS.indexOf(op)
    );
    else p.sendMessage(
      "/ddz join | menu | play | pass | hint | no | call | show | leave | pack | give"
    );
    return true;
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void place(BlockPlaceEvent e) {
    if (active(e.getPlayer())) {
      e.setCancelled(true);
      return;
    }
    if (!e.getItemInHand().isSimilar(item(Material.WOOD, ITEM))) return;
    if (!e.getPlayer().hasPermission("ddz.admin")) {
      e.setCancelled(true);
      return;
    }
    Location l = e.getBlockPlaced().getLocation();
    Bukkit.getScheduler().runTask(this, () -> {
      if (l.getBlock().getType() == Material.WOOD && !tables.containsKey(l)) {
        tables.put(l, new Table(l));
        saveTables();
      }
    });
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void broken(BlockBreakEvent e) {
    Location l = e.getBlock().getLocation();
    Table t = tables.get(l);
    if (active(e.getPlayer())) {
      e.setCancelled(true);
      return;
    }
    if (t == null) return;
    if (
      e.isCancelled() ||
      !e.getPlayer().hasPermission("ddz.admin") ||
      !e.getPlayer().isSneaking() ||
      !t.list.isEmpty()
    ) {
      e.setCancelled(true);
      return;
    }
    Bukkit.getScheduler().runTask(this, () -> {
      if (l.getBlock().getType() != Material.WOOD) removeTable(t);
    });
  }

  void removeTable(Table t) {
    t.end("牌桌已移除");
    t.label.remove();
    t.info.remove();
    tables.remove(t.loc);
    saveTables();
  }

  @EventHandler
  public void interact(PlayerInteractEvent e) {
    if (e.getHand() != EquipmentSlot.HAND) {
      if (active(e.getPlayer())) e.setCancelled(true);
      return;
    }
    Player p = e.getPlayer();
    User u = users.get(p);
    if (active(p)) e.setCancelled(true);
    if (
      e.getAction() != Action.RIGHT_CLICK_BLOCK &&
      e.getAction() != Action.RIGHT_CLICK_AIR
    ) return;
    Table t =
      e.getClickedBlock() == null
        ? null
        : tables.get(e.getClickedBlock().getLocation());
    if (u != null) {
      e.setCancelled(true);
      u.lastSwing = System.nanoTime();
      u.menu();
    } else if (t != null) {
      e.setCancelled(true);
      t.join(p);
    }
  }

  @EventHandler
  public void click(InventoryClickEvent e) {
    User u = users.get(e.getWhoClicked());
    if (u == null) return;
    if (u.seat != null) e.setCancelled(true);
    if (u.inv == null || e.getView().getTopInventory() != u.inv) return;
    e.setCancelled(true);
    int i = e.getRawSlot() - 2;
    if (i < 0 || i >= u.actions.length) return;
    int action = u.actions[i],
      id = u.menuId;
    Bukkit.getScheduler().runTask(this, () -> {
      if (
        users.get(u.p) == u &&
        id == u.menuId &&
        u.p.getOpenInventory().getTopInventory() == u.inv
      ) {
        u.p.closeInventory();
        if (action == 6 || u.invRev == u.table.revision) u.table.action(
          u,
          action
        );
      }
    });
  }

  @EventHandler
  public void drag(InventoryDragEvent e) {
    User u = users.get(e.getWhoClicked());
    if (
      u != null && (u.seat != null || e.getView().getTopInventory() == u.inv)
    ) e.setCancelled(true);
  }

  boolean active(Entity p) {
    User u = users.get(p);
    return u != null && u.seat != null;
  }

  @EventHandler
  public void scroll(PlayerItemHeldEvent e) {
    User u = users.get(e.getPlayer());
    if (u == null || u.seat == null) return;
    e.setCancelled(true);
    int delta = Math.floorMod(e.getNewSlot() - e.getPreviousSlot() + 4, 9) - 4;
    u.wheelTime = System.nanoTime();
    u.wheel = true;
    u.cursor += delta;
    u.bar();
  }

  @EventHandler
  public void swing(PlayerAnimationEvent e) {
    User u = users.get(e.getPlayer());
    if (
      u == null ||
      u.seat == null ||
      e.getAnimationType() != PlayerAnimationType.ARM_SWING
    ) return;
    e.setCancelled(true);
    attack(u);
  }

  void attack(User u) {
    long now = System.nanoTime();
    if (now - u.lastSwing < 100000000L) return;
    u.lastSwing = now;
    if (!u.wheel || System.nanoTime() - u.wheelTime > 2500000000L) {
      int aimed = u.rack.aim(u.seat.eyes(u.p));
      if (aimed < 0) return;
      u.cursor = aimed;
    }

    u.selected.flip(u.cursor);
    u.bar();
    u.p.playSound(
      u.p.getLocation(),
      Sound.UI_BUTTON_CLICK,
      .45f,
      u.selected.get(u.cursor) ? 1.6f : 1f
    );
  }

  @EventHandler
  public void swap(PlayerSwapHandItemsEvent e) {
    User u = users.get(e.getPlayer());
    if (u == null || u.seat == null) return;
    e.setCancelled(true);
    boolean skip = u.p.isSneaking();
    u.table.action(u, u.table.game.boss < 0 ? (skip ? 3 : 4) : skip ? 1 : 0);
  }

  @EventHandler
  public void damage(EntityDamageEvent e) {
    if (e instanceof EntityDamageByEntityEvent) {
      User source = users.get(((EntityDamageByEntityEvent) e).getDamager());
      if (source != null && source.seat != null) {
        e.setCancelled(true);
        attack(source);
        return;
      }
    }
    if (
      active(e.getEntity()) || e.getEntity().getScoreboardTags().contains(TAG)
    ) e.setCancelled(true);
  }

  @EventHandler
  public void food(FoodLevelChangeEvent e) {
    if (active(e.getEntity()) && e.getFoodLevel()<((Player)e.getEntity()).getFoodLevel()) e.setCancelled(true);
  }

  @EventHandler
  public void drop(PlayerDropItemEvent e) {
    if (active(e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler
  public void entity(PlayerInteractEntityEvent e) {
    if (active(e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void teleport(PlayerTeleportEvent e) {
    depart(e.getPlayer());
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    depart(e.getPlayer());
    modern.remove(e.getPlayer());
    loaded.remove(e.getPlayer());
    requested.remove(e.getPlayer());
  }

  void depart(Player p) {
    User u = users.get(p);
    if (u != null) u.table.leave(u);
  }
}
