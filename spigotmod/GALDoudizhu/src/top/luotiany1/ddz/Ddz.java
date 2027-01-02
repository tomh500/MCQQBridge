package top.luotiany1.ddz;

import java.io.*;
import java.util.*;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.boss.*;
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
  final Set<Player> loaded = new HashSet<>();
  final Map<Player, PendingPack> pendingPacks = new HashMap<>();
  static final long PACK_RETRY = 11_000_000_000L;
  static final class PendingPack {
    final Table table;
    final long expires;
    long retryAt;
    int attempts = 1;
    boolean accepted;
    PendingPack(Table table, long now) {
      this.table = table;
      retryAt = now + PACK_RETRY;
      expires = now + 120_000_000_000L;
    }
  }
  SpigotMasterGAL master;
  int tick;

  @Override
  public void onEnable() {
    saveDefaultConfig();
    org.bukkit.plugin.Plugin bridge = Bukkit.getPluginManager().getPlugin("SpigotMaster");
    if (bridge == null) bridge = Bukkit.getPluginManager().getPlugin("SpigotMasterGAL");
    if (!(bridge instanceof SpigotMasterGAL) || !bridge.isEnabled()) {
      throw new IllegalStateException("斗地主需要已启用的 SpigotMaster");
    }
    master = (SpigotMasterGAL) bridge;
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
        if (isOak(l.getBlock())) tables.put(l, new Table(l));
      }
    }
    Bukkit.getPluginManager().registerEvents(this, this);
    Bukkit.getScheduler().runTaskTimer(
      this,
      () -> {
        tick++;
        pollPacks(System.nanoTime());
        for (Table t : new ArrayList<>(tables.values())) t.update();
      },
      5L,
      5L
    );
    getLogger().info(
      "已加载牌桌 " + tables.size() + "，牌面由 Gal SMP 统一分发"
    );
  }

  @Override
  public void onDisable() {
    pendingPacks.clear();
    for (Table t : tables.values()) {
      t.end("插件关闭");
      t.label.remove();
      t.info.remove();
    }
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

  @EventHandler
  public void resource(PlayerResourcePackStatusEvent e) {
    Player p = e.getPlayer();
    switch (e.getStatus()) {
      case ACCEPTED:
        PendingPack request = pendingPacks.get(p);
        if (request != null) request.accepted = true;
        break;
      case SUCCESSFULLY_LOADED:
        loaded.add(p);
        PendingPack pending = pendingPacks.remove(p);
        if (pending != null && tables.get(pending.table.loc) == pending.table && p.isOnline() && pending.table.near(p)) pending.table.join(p);
        break;
      default:
        loaded.remove(p);
        if (pendingPacks.remove(p) != null) p.sendMessage("§c扑克牌模型资源未能加载，尚未入座。再次右键牌桌可重试。");
        break;
    }
  }

  boolean art(Player p) {
    return loaded.contains(p);
  }

  void queuePack(Player p, Table table, long now) {
    PendingPack existing = pendingPacks.get(p);
    if (existing != null && existing.table == table) return;
    pendingPacks.put(p, new PendingPack(table, now));
    if (!p.performCommand("galpack")) pendingPacks.remove(p);
  }

  void pollPacks(long now) {
    for (var entry : new ArrayList<>(pendingPacks.entrySet())) {
      Player p = entry.getKey();
      PendingPack request = entry.getValue();
      if (!p.isOnline() || tables.get(request.table.loc) != request.table || !request.table.near(p)) {
        pendingPacks.remove(p);
      } else if (now >= request.expires || (!request.accepted && request.attempts >= 3 && now >= request.retryAt)) {
        pendingPacks.remove(p);
        p.sendMessage("§c扑克牌资源加载等待超时，尚未入座。右键牌桌可重试。");
      } else if (!request.accepted && now >= request.retryAt) {
        request.attempts++;
        request.retryAt = now + PACK_RETRY;
        p.performCommand("galpack");
      }
    }
  }

  final class User {

    final Table table;
    final Player p;
    final BitSet selected = new BitSet();
    Seat seat;
    Rack rack;
    long lastSwing;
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
      return table.game.cards.get(index());
    }

    List<Integer> picked() {
      return table.game.pick(selected, index());
    }

    void hint() {
      selected.clear();
      selected.or(table.game.hint(index()));
      if (selected.isEmpty()) p.sendMessage("§e没有能压过的牌，可跳过。");
      else p.sendMessage("§a提示已选中 " + Rules.text(picked().stream().map(Round::rank).toList()));
    }

    void bar() {
      if (seat == null || hand().isEmpty()) return;
      Round g = table.game;
      Slot aimed = rack.aim(seat.eyes(p));
      int cursor = aimed == null ? -1 : aimed.card();
      rack.draw(hand(), selected, cursor, g.options(index()));
      String msg = "§7左键点牌、点按钮 §8· §e已选 " + selected.cardinality() + " 张";
      p.spigot().sendMessage(
        ChatMessageType.ACTION_BAR,
        TextComponent.fromLegacyText(msg)
      );
    }

    void menu() {
      Round g = table.game;
      int[] opts = g == null ? new int[] { 6 } : g.options(index());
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
          g == null ? "满三人自动发牌" : "已选 " + Rules.text(picked().stream().map(Round::rank).toList()),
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
        table.labels(p, true);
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
    int revision;
    final TurnClock clock = new TurnClock();
    final BossBar timer = Bukkit.createBossBar(
      "斗地主",
      BarColor.GREEN,
      BarStyle.SOLID
    );
    int shown = -1;

    void countdown() {
      int seconds = clock.seconds(System.nanoTime());
      if (seconds == shown) return;
      shown = seconds;
      timer.setTitle(status() + "  ·  " + seconds + " 秒");
      timer.setProgress(seconds / (double) TurnClock.LIMIT);
      timer.setColor(
        seconds <= 5
          ? BarColor.RED
          : seconds <= 10
            ? BarColor.YELLOW
            : BarColor.GREEN
      );
      if (seconds > 0 && seconds <= 5) {
        Player p = list.get(game.turn).p;
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_HAT, .6f, 1.5f);
      }
    }

    void timeout() {
      User u = list.get(game.turn);
      int a = game.onTimeout(u.selected);
      say(u.p.getName() + " 超时，自动" + LABELS[a]);
      apply(u, a);
    }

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

    void labels(Player p, boolean visible) {
      if (!(p instanceof org.bukkit.craftbukkit.v1_12_R1.entity.CraftPlayer cp) || !p.isOnline()) return;
      var connection = cp.getHandle().playerConnection;
      for (ArmorStand stand : new ArmorStand[] { label, info }) {
        var entity = ((org.bukkit.craftbukkit.v1_12_R1.entity.CraftArmorStand) stand).getHandle();
        connection.sendPacket(visible
          ? new net.minecraft.server.v1_12_R1.PacketPlayOutSpawnEntityLiving(entity)
          : new net.minecraft.server.v1_12_R1.PacketPlayOutEntityDestroy(entity.getId()));
      }
    }

    boolean near(Player p) {
      return (
        p.getWorld() == loc.getWorld() &&
        p.getLocation().distanceSquared(loc.clone().add(.5, 1, .5)) <= 25
      );
    }

    void join(Player p) {
      if (users.containsKey(p)) {
        User seated = users.get(p);
        if (seated.seat != null) seated.bar();
        return;
      }
      if (tables.get(loc) != this || game != null || !near(p) || !isOak(loc.getBlock())) {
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
      if (!loaded.contains(p) && p instanceof org.bukkit.craftbukkit.v1_12_R1.entity.CraftPlayer && Bukkit.getPlayer(p.getUniqueId()) == p) {
        queuePack(p, this, System.nanoTime());
        p.sendMessage("§e正在加载扑克牌模型，加载完成后自动入座。若失败可再次右键牌桌重试。");
        return;
      }
      User u = new User(this, p);
      u.lastSwing = System.nanoTime();
      users.put(p, u);
      list.add(u);
      say(p.getName() + " 入座 · " + status() + " · 左键点牌和按钮 /ddz leave 退出");
      if (!loaded.contains(p)) master.requestResourcePack(p);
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
            who.seat = new Seat(who.p, Ddz.this, () -> {
              if (users.get(who.p) == who && who.seat != null) attack(who);
            });
            who.rack = new Rack(who.p, loc);
            labels(who.p, false);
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
        timer.addPlayer(u.p);
        u.selected.clear();

        u.p.sendMessage("§a对准浮空扑克牌左键选择或取消，左键点击图形按钮操作 · 每轮 25 秒");
      }
      advance();
    }

    void advance() {
      revision++;
      clock.restart(System.nanoTime());
      shown = -1;
      countdown();
      refresh();
      say(status() + " · " + game.table);
      for (User u : list) {
        u.bar();
        if (game.open[u.index()]) say(
          u.p.getName() + " 明牌 " + Round.faces(u.hand())
        );
      }
      Player p = list.get(game.turn).p;
      p.sendTitle(
        "",
        "§e" + (game.boss < 0 ? "请选择是否叫地主" : "轮到你出牌"),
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
      if (clock.seconds(System.nanoTime()) == 0) {
        timeout();
        return;
      }
      apply(u, a);
    }

    void apply(User u, int a) {
      int i = u.index();
      String name = u.p.getName();
      if (a == 5) {
        game.open[i] = true;
        say(name + " 明牌 " + Round.faces(u.hand()));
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
              (a == 4
                ? " 成为地主 · 底牌 " + Round.faces(game.bottom)
                : " 不叫")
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
            game.play(u.selected);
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
      if (!isOak(loc.getBlock())) {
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
          u.bar();
        }
      }
      if (game != null) {
        countdown();
        if (shown == 0) timeout();
      }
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
      timer.removeAll();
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
    if (op.equals("give") && admin(p)) {
      if (
        !p.getInventory().addItem(item(Material.WOOD, ITEM)).isEmpty()
      ) p.sendMessage("背包已满");
    } else if (op.equals("leave")) {
      if (pendingPacks.remove(p) != null) p.sendMessage("已取消等待入座");
      if (u != null) u.table.leave(u);
    } else if (op.equals("pack")) p.performCommand("galpack");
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
    } else if (u != null && op.equals("menu")) {
      if (u.seat != null) u.bar();
      else u.menu();
    }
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
    if (!admin(e.getPlayer())) {
      e.setCancelled(true);
      return;
    }
    Location l = e.getBlockPlaced().getLocation();
    Bukkit.getScheduler().runTask(this, () -> {
      if (isOak(l.getBlock()) && !tables.containsKey(l)) {
        tables.put(l, new Table(l));
        saveTables();
      }
    });
  }

  @SuppressWarnings("deprecation")
  static boolean isOak(Block block) {
    return block.getType() == Material.WOOD && block.getData() == 0;
  }

  boolean admin(Player p) {
    return p.isOp() || p.hasPermission("ddz.admin");
  }

  // Restrict the override to the registered oak table. Never grant global build or use.
  void dismantle(Table t, Player p) {
    if (!admin(p) || active(p) || !t.near(p) || tables.get(t.loc) != t) return;
    if (t.game != null) {
      p.sendMessage("§e正在对局，请结束后拆桌。");
      return;
    }
    Block block = t.loc.getBlock();
    if (!isOak(block)) return;
    block.setType(Material.AIR);
    removeTable(t);
    if (p.getGameMode() != GameMode.CREATIVE) for (ItemStack extra : p
      .getInventory()
      .addItem(item(Material.WOOD, ITEM))
      .values())
      p.getWorld().dropItemNaturally(t.loc, extra);
    p.sendMessage("§a已拆除斗地主牌桌");
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void broken(BlockBreakEvent e) {
    Table t = tables.get(e.getBlock().getLocation());
    if (t == null && !active(e.getPlayer())) return;
    e.setCancelled(true);
    if (t != null) dismantle(t, e.getPlayer());
  }

  void removeTable(Table t) {
    pendingPacks.entrySet().removeIf(entry -> {
      if (entry.getValue().table != t) return false;
      entry.getKey().sendMessage("牌桌已移除，已取消等待入座");
      return true;
    });
    t.end("牌桌已移除");
    t.label.remove();
    t.info.remove();
    tables.remove(t.loc, t);
    saveTables();
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void interact(PlayerInteractEvent e) {
    Player p = e.getPlayer();
    User u = users.get(p);
    if (active(p)) e.setCancelled(true);
    if (e.getHand() != EquipmentSlot.HAND) return;
    Action a = e.getAction();
    Table t =
      e.getClickedBlock() == null
        ? null
        : tables.get(e.getClickedBlock().getLocation());
    if (t != null && a == Action.LEFT_CLICK_BLOCK && !active(p)) {
      e.setCancelled(true);
      if (admin(p)) dismantle(t, p);
      else if (u == null) t.join(p);
      return;
    }
    if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;
    if (t == null && u == null && a == Action.RIGHT_CLICK_AIR) t = target(p);
    if (u != null) {
      e.setCancelled(true);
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

  // In adventure mode the client can send only a swing when it cannot mine the block.
  Table target(Player p) {
    if (tables.isEmpty()) return null;
    Block b = p.getTargetBlock(EnumSet.of(Material.AIR), 5);
    return b == null ? null : tables.get(b.getLocation());
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void swing(PlayerAnimationEvent e) {
    User u = users.get(e.getPlayer());
    if (e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
    if (u == null) {
      Player p = e.getPlayer();
      if (p.getGameMode() == GameMode.ADVENTURE && !admin(p)) {
        Table t = target(p);
        if (t != null) {
          e.setCancelled(true);
          t.join(p);
        }
      }
      return;
    }
    if (u.seat == null) return;
    e.setCancelled(true);
    attack(u);
  }

  void attack(User u) {
    long now = System.nanoTime();
    if (now - u.lastSwing < 100000000L) return;
    u.lastSwing = now;
    Slot hit = u.rack.aim(u.seat.eyes(u.p));
    if (hit == null) return;
    if (hit.action() >= 0) {
      u.table.action(u, hit.action());
      return;
    }
    u.selected.flip(hit.card());
    u.bar();
    u.p.playSound(
      u.p.getLocation(),
      Sound.UI_BUTTON_CLICK,
      .45f,
      u.selected.get(hit.card()) ? 1.6f : 1f
    );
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
    if (
      active(e.getEntity()) &&
      e.getFoodLevel() < ((Player) e.getEntity()).getFoodLevel()
    ) e.setCancelled(true);
  }

  @EventHandler
  public void drop(PlayerDropItemEvent e) {
    if (active(e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void entity(PlayerInteractEntityEvent e) {
    if (active(e.getPlayer())) {
      e.setCancelled(true);
      return;
    }
    if (
      e.getHand() != EquipmentSlot.HAND ||
      !e.getRightClicked().getScoreboardTags().contains(TAG)
    ) return;
    e.setCancelled(true);
    for (Table t : tables.values())
      if (
        e.getRightClicked().equals(t.label) ||
        e.getRightClicked().equals(t.info)
      ) {
        t.join(e.getPlayer());
        return;
      }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void teleport(PlayerTeleportEvent e) {
    depart(e.getPlayer());
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    depart(e.getPlayer());
    loaded.remove(e.getPlayer());
    pendingPacks.remove(e.getPlayer());
  }

  void depart(Player p) {
    pendingPacks.remove(p);
    User u = users.get(p);
    if (u != null) u.table.leave(u);
  }
}
