package top.luotiany1.dimensions;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import top.luotiany1.mcqq.crossplay.GalMenu;

final class EarthBuggy implements Listener {
    static final String SCHEMATIC = "legacy_schematic_moon_buggy";
    static final String BASE = "legacy_moon_buggy";
    static final String FUEL = "legacy_fuel_canister_full";
    static final int TANK = 1000;
    private final DimensionPlugin plugin;
    private final NamespacedKey model, owner, fuel, cargo;
    private final Map<UUID, Driver> drivers = new HashMap<>();
    private final Map<UUID, Hold> holds = new HashMap<>();

    EarthBuggy(DimensionPlugin plugin) {
        this.plugin = plugin;
        model = new NamespacedKey(plugin, "buggy_model");
        owner = new NamespacedKey(plugin, "buggy_owner");
        fuel = new NamespacedKey(plugin, "buggy_fuel");
        cargo = new NamespacedKey(plugin, "buggy_cargo");
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> drivers.values().removeIf(d -> !d.tick()), 1, 1);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> holds.values().removeIf(hold ->
                !hold.vanilla && (!hold.player.isOnline() || !hold.buggy.isValid()
                        || hold.buggy.getWorld().getGameTime() - hold.lastUse >= 1200)), 20, 20);
    }

    static int capacity(String id) {
        if (id == null) return -1;
        return switch (id) {
            case BASE -> 0;
            case BASE + "_18cargo" -> 18;
            case BASE + "_36cargo" -> 36;
            case BASE + "_54cargo" -> 54;
            default -> -1;
        };
    }

    static Map<String, Integer> requirements(int modules) {
        if (modules < 0 || modules > 3) throw new IllegalArgumentException("Invalid buggy storage");
        return Map.of("legacy_heavy_plating_tier1", 11, "legacy_buggy_material_seat", 1,
                "legacy_buggy_material_wheel", 4, "legacy_buggy_material_storage", modules);
    }

    private boolean allowed(Player p) {
        return p.isOnline() && !p.isDead() && DimensionPlugin.canPlay(p)
                && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.CREATIVE);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void use(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND
                || event.useInteractedBlock() == Event.Result.DENY || event.useItemInHand() == Event.Result.DENY) return;
        Player p = event.getPlayer();
        Block block = event.getClickedBlock();
        String id = plugin.earthId(event.getItem());
        if (p.isSneaking() && SCHEMATIC.equals(id) && "flight_assembly_bench".equals(plugin.earthBlocks().idAt(block))) {
            event.setCancelled(true);
            if (allowed(p)) plugin.openActions(p, "月球车装配", "重型板 ×11、座椅 ×1、车轮 ×4，每个货舱增加 18 格",
                    List.of(new GalMenu.Button("无货舱"), new GalMenu.Button("1 个货舱"),
                            new GalMenu.Button("2 个货舱"), new GalMenu.Button("3 个货舱")),
                    List.of(Material.MINECART, Material.CHEST, Material.CHEST, Material.CHEST),
                    modules -> assemble(p, block, modules), true);
            return;
        }
        if (capacity(id) < 0 || event.getBlockFace() != BlockFace.UP) return;
        event.setCancelled(true);
        if (!allowed(p) || p.isInsideVehicle()) return;
        var location = block.getLocation().add(.5, 1, .5);
        if (!block.getType().isSolid() || !location.getBlock().isPassable()
                || !block.getRelative(0, 2, 0).isPassable()
                || !block.getWorld().getNearbyEntities(location, .45, .8, .45).isEmpty()) {
            p.sendMessage("请在空旷的地面上放置月球车。");
            return;
        }
        location.setYaw(p.getLocation().getYaw());
        ItemStack hand = p.getInventory().getItemInMainHand().clone();
        int reserve = Math.clamp(hand.getItemMeta().getPersistentDataContainer()
                .getOrDefault(fuel, PersistentDataType.INTEGER, 0), 0, TANK);
        var vehicle = p.getWorld().spawn(location, ArmorStand.class, stand -> {
            stand.setVisible(false);
            stand.setPersistent(true);
            stand.setInvulnerable(true);
            stand.setSmall(true);
            stand.setBasePlate(false);
            stand.setCustomName("月球车");
            stand.setCustomNameVisible(true);
            stand.getEquipment().setHelmet(plugin.earthItem(id, 1));
            stand.getEquipment().setHelmetDropChance(0);
            for (var lock : ArmorStand.LockType.values()) stand.addEquipmentLock(EquipmentSlot.HEAD, lock);
            var data = stand.getPersistentDataContainer();
            data.set(model, PersistentDataType.STRING, id);
            data.set(owner, PersistentDataType.STRING, p.getUniqueId().toString());
            data.set(fuel, PersistentDataType.INTEGER, reserve);
        });
        if (!vehicle.isValid()) return;
        if (!hand.equals(p.getInventory().getItemInMainHand())) {
            vehicle.remove();
            return;
        }
        hand.setAmount(hand.getAmount() - 1);
        p.getInventory().setItemInMainHand(hand);
        p.sendMessage("月球车已部署。右击整备，燃料 " + reserve + " mB。");
    }

    private void assemble(Player p, Block block, int modules) {
        if (!allowed(p) || p.getWorld() != block.getWorld() || p.getLocation().distanceSquared(block.getLocation()) > 36
                || !"flight_assembly_bench".equals(plugin.earthBlocks().idAt(block))
                || !SCHEMATIC.equals(plugin.earthId(p.getInventory().getItemInMainHand()))) return;
        var contents = p.getInventory().getStorageContents();
        for (var entry : requirements(modules).entrySet()) {
            int count = entry.getValue();
            var example = plugin.earthItem(entry.getKey(), 1);
            for (int i = 0; count > 0 && i < contents.length; i++) {
                var item = contents[i];
                if (!example.isSimilar(item)) continue;
                int used = Math.min(count, item.getAmount());
                count -= used;
                // Never mutate live stacks before every component is accounted for.
                contents[i] = item.clone();
                contents[i].setAmount(item.getAmount() - used);
                if (contents[i].getAmount() == 0) contents[i] = null;
            }
            if (count > 0) {
                p.sendMessage("月球车零件不足，需要重型板 11、座椅 1、车轮 4、储物模块 " + modules + "。");
                return;
            }
        }
        ItemStack output = plugin.earthItem(outputId(modules), 1);
        p.getInventory().setStorageContents(contents);
        plugin.giveItem(p, output);
    }

    static String outputId(int modules) {
        if (modules < 0 || modules > 3) throw new IllegalArgumentException("Invalid buggy storage");
        return BASE + (modules == 0 ? "" : "_" + modules * 18 + "cargo");
    }

    private String vehicle(ArmorStand stand) {
        return stand.getPersistentDataContainer().get(model, PersistentDataType.STRING);
    }

    @EventHandler public void protect(PlayerArmorStandManipulateEvent event) {
        if (vehicle(event.getRightClicked()) != null) event.setCancelled(true);
    }

    @EventHandler public void damage(EntityDamageEvent event) {
        if (event.getEntity() instanceof ArmorStand stand && vehicle(stand) != null) event.setCancelled(true);
    }

    private int reserve(ArmorStand stand) {
        return Math.clamp(stand.getPersistentDataContainer().getOrDefault(fuel, PersistentDataType.INTEGER, 0), 0, TANK);
    }

    private boolean owns(Player p, ArmorStand stand) {
        return allowed(p) && stand.isValid() && p.getWorld() == stand.getWorld()
                && p.getUniqueId().toString().equals(stand.getPersistentDataContainer().get(owner, PersistentDataType.STRING))
                && p.getLocation().distanceSquared(stand.getLocation()) <= 36;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void interact(PlayerInteractAtEntityEvent event) {
        if (!(event.getRightClicked() instanceof ArmorStand stand) || capacity(vehicle(stand)) < 0) return;
        event.setCancelled(true);
        Player p = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || !owns(p, stand)) return;
        // StorageMenu has no close callback. A new interaction supersedes that view only.
        var previous = holds.get(stand.getUniqueId());
        if (previous != null && !previous.vanilla) holds.remove(stand.getUniqueId(), previous);
        int size = capacity(vehicle(stand));
        plugin.openActions(p,"月球车", "燃料 " + reserve(stand) + " / 1000 mB，货舱 " + size + " 格",
                List.of(new GalMenu.Button("驾驶"),new GalMenu.Button("加注一罐燃料"),
                        new GalMenu.Button("打开货舱"),new GalMenu.Button("回收月球车")),
                List.of(Material.MINECART, Material.BLAZE_POWDER, Material.CHEST, Material.HOPPER), choice -> {
                    if (!owns(p, stand) || !stand.getPassengers().isEmpty() || holds.containsKey(stand.getUniqueId())) return;
                    switch (choice) {
                        case 0 -> {
                            if (reserve(stand) <= 0) p.sendMessage("请先加注燃料。");
                            else if (!p.isInsideVehicle() && stand.addPassenger(p)) {
                                drivers.put(stand.getUniqueId(), new Driver(p,stand));
                                p.sendMessage("前后键加减速，左右键转向，潜行下车。");
                            }
                        }
                        case 1 -> refuel(p,stand);
                        case 2 -> openHold(p,stand,size);
                        case 3 -> recover(p,stand);
                    }
                }, true);
    }

    private void refuel(Player p, ArmorStand stand) {
        if (reserve(stand) != 0) {
            p.sendMessage("请用完剩余燃料后再加注整罐燃料。");
            return;
        }
        var inventory = p.getInventory();
        var full = plugin.earthItem(FUEL, 1);
        var contents = inventory.getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            if (!full.isSimilar(contents[i])) continue;
            var rest = contents[i];
            rest.setAmount(rest.getAmount() - 1);
            inventory.setItem(i, rest.getAmount() == 0 ? null : rest);
            stand.getPersistentDataContainer().set(fuel, PersistentDataType.INTEGER, TANK);
            plugin.giveItem(p,plugin.earthItem("legacy_liquid_canister_empty",1));
            p.sendMessage("已加注燃料 1000 mB。");
            return;
        }
        p.sendMessage("需要一罐满燃料。");
    }

    private void recover(Player p, ArmorStand stand) {
        if (stand.getPersistentDataContainer().has(cargo)) {
            p.sendMessage("请先清空货舱。");
            return;
        }
        ItemStack item = plugin.earthItem(vehicle(stand),1);
        int remaining = reserve(stand);
        if (remaining > 0) {
            var meta = item.getItemMeta();
            meta.getPersistentDataContainer().set(fuel,PersistentDataType.INTEGER,remaining);
            meta.setLore(List.of("剩余燃料 " + remaining + " mB"));
            item.setItemMeta(meta);
        }
        stand.remove();
        plugin.giveItem(p,item);
    }

    static double speed(double previous, int throttle) {
        return Math.clamp((previous + .01 * throttle) * .98, -.5, .5);
    }

    static int interval(double squaredSpeed) {
        return squaredSpeed <= 1e-6 ? 0 : (int)(2 / squaredSpeed) + 1;
    }

    private final class Driver {
        final Player p;
        final ArmorStand stand;
        int ticks;
        double speed;
        float yaw;
        Driver(Player p, ArmorStand stand) {
            this.p = p;
            this.stand = stand;
            yaw = stand.getLocation().getYaw();
        }

        boolean tick() {
            if (!owns(p,stand) || !stand.equals(p.getVehicle()) || reserve(stand) <= 0) {
                if (stand.equals(p.getVehicle())) p.leaveVehicle();
                return false;
            }
            var input = p.getCurrentInput();
            yaw += 1.5f * (Boolean.compare(input.isRight(),input.isLeft()));
            speed = EarthBuggy.speed(speed, Boolean.compare(input.isForward(),input.isBackward()));
            if (Math.abs(speed) < .001) speed = 0;
            int period = interval(speed * speed);
            ticks++;
            if (period > 0 && ticks % period == 0) {
                int next = reserve(stand) - 1;
                stand.getPersistentDataContainer().set(fuel,PersistentDataType.INTEGER,next);
                if (next == 0) p.sendMessage("月球车燃料已耗尽。");
            }
            double radians = Math.toRadians(yaw);
            stand.setRotation(yaw,0);
            var velocity = new Vector(-Math.sin(radians) * speed, stand.getVelocity().getY(), Math.cos(radians) * speed);
            if (stand.isOnGround() && speed != 0) {
                var ahead = stand.getLocation().add(velocity.clone().setY(0).normalize().multiply(.65)).getBlock();
                if (!ahead.isPassable() && ahead.getRelative(BlockFace.UP).isPassable()
                        && ahead.getRelative(0,2,0).isPassable()) velocity.setY(.45);
            }
            stand.setVelocity(velocity);
            return true;
        }
    }

    private void openHold(Player p, ArmorStand buggy, int size) {
        if (size <= 0) {
            p.sendMessage("此车没有货舱。");
            return;
        }
        if (capacity(vehicle(buggy)) != size) return;
        var hold = new Hold(p, buggy, size);
        if (holds.putIfAbsent(buggy.getUniqueId(), hold) != null) return;
        new StorageMenu(plugin, p, "月球车货舱", "容量 " + size + " 格 · 驾驶或回收前需关闭货舱", true,
                () -> !hold.vanilla && valid(hold), () -> read(hold),
                (take, slot, expected, limit) -> transfer(hold, take, slot, expected, limit),
                () -> fallback(hold)).open();
    }

    private boolean valid(Hold hold) {
        if (!plugin.isEnabled() || holds.get(hold.buggy.getUniqueId()) != hold
                || !owns(hold.player, hold.buggy) || !hold.buggy.getPassengers().isEmpty()
                || capacity(vehicle(hold.buggy)) != hold.inventory.getSize()) return false;
        hold.lastUse = hold.buggy.getWorld().getGameTime();
        return true;
    }

    private ItemStack[] read(Hold hold) {
        var data = hold.buggy.getPersistentDataContainer();
        if (!data.has(cargo)) return new ItemStack[hold.inventory.getSize()];
        if (!data.has(cargo, PersistentDataType.BYTE_ARRAY)) return null;
        return decode(data.get(cargo, PersistentDataType.BYTE_ARRAY), hold.inventory.getSize());
    }

    static ItemStack[] decode(byte[] bytes, int size) {
        var saved = new YamlConfiguration();
        var items = new ItemStack[size];
        try {
            saved.loadFromString(new String(bytes, StandardCharsets.UTF_8));
            if (saved.getKeys(false).isEmpty()) return null;
            for (String key : saved.getKeys(false)) {
                int slot = Integer.parseInt(key);
                var item = saved.getItemStack(key);
                if (slot < 0 || slot >= size || !Integer.toString(slot).equals(key) || item == null
                        || item.getType() == Material.AIR || item.getAmount() < 1) return null;
                items[slot] = item;
            }
            return items;
        } catch (InvalidConfigurationException | RuntimeException failure) {
            return null;
        }
    }

    private void fallback(Hold hold) {
        if (!valid(hold) || hold.vanilla) return;
        var items = read(hold);
        if (items == null) {
            holds.remove(hold.buggy.getUniqueId(), hold);
            hold.player.sendMessage("货舱数据无法读取，原库存已保留。");
            return;
        }
        hold.inventory.setContents(items);
        hold.vanilla = true;
        if (hold.player.openInventory(hold.inventory) == null) holds.remove(hold.buggy.getUniqueId(), hold);
    }

    static boolean move(ItemStack[] from, int slot, ItemStack expected, ItemStack[] to, int limit) {
        return slot >= 0 && slot < from.length && from[slot] != null && from[slot].equals(expected)
                && EarthCargo.move(from, slot, to, limit);
    }

    private void transfer(Hold hold, boolean take, int slot, ItemStack expected, int limit) {
        if (hold.vanilla || !valid(hold)) return;
        var items = read(hold);
        if (items == null) return;
        var bag = hold.player.getInventory().getStorageContents();
        if (!move(take ? items : bag, slot, expected, take ? bag : items, limit)) return;
        var bytes = encode(items);
        if (bytes != null && !Arrays.equals(items, decode(bytes, items.length))) {
            hold.player.sendMessage("无法保存货舱物品，转移已取消。");
            return;
        }
        write(hold, bytes);
        hold.player.getInventory().setStorageContents(bag);
    }

    private static final class Hold implements InventoryHolder {
        final Player player;
        final ArmorStand buggy;
        final Inventory inventory;
        boolean vanilla;
        long lastUse;
        Hold(Player player, ArmorStand buggy, int size) {
            this.player = player;
            this.buggy = buggy;
            inventory = Bukkit.createInventory(this,size,"月球车货舱");
        }
        public Inventory getInventory() { return inventory; }
    }

    @EventHandler public void click(InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof Hold hold
                && (event.getWhoClicked() != hold.player || !hold.vanilla || !valid(hold))) event.setCancelled(true);
    }

    @EventHandler public void drag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Hold hold
                && (event.getWhoClicked() != hold.player || !hold.vanilla || !valid(hold))) event.setCancelled(true);
    }

    @EventHandler public void close(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof Hold hold) || event.getPlayer() != hold.player
                || !hold.vanilla || !holds.remove(hold.buggy.getUniqueId(),hold)) return;
        write(hold, encode(hold.inventory.getContents()));
    }

    static byte[] encode(ItemStack[] items) {
        var saved = new YamlConfiguration();
        for (int i = 0; i < items.length; i++) {
            if (items[i] != null && items[i].getType() != Material.AIR) saved.set(Integer.toString(i), items[i]);
        }
        return saved.getKeys(false).isEmpty() ? null : saved.saveToString().getBytes(StandardCharsets.UTF_8);
    }

    private void write(Hold hold, byte[] bytes) {
        var data = hold.buggy.getPersistentDataContainer();
        if (bytes == null) data.remove(cargo);
        else data.set(cargo, PersistentDataType.BYTE_ARRAY, bytes);
    }

    @EventHandler public void unload(ChunkUnloadEvent event) {
        if (holds.isEmpty()) return;
        for (var hold : List.copyOf(holds.values())) {
            if (hold.buggy.getLocation().getChunk().equals(event.getChunk())) closeHold(hold);
        }
    }

    private void closeHold(Hold hold) {
        for (var viewer : List.copyOf(hold.inventory.getViewers())) viewer.closeInventory();
        if (holds.remove(hold.buggy.getUniqueId(), hold) && hold.vanilla) write(hold, encode(hold.inventory.getContents()));
    }

    @EventHandler public void disable(PluginDisableEvent event) {
        if (event.getPlugin() != plugin) return;
        for (var hold : List.copyOf(holds.values())) closeHold(hold);
        for (var driver : drivers.values()) driver.stand.eject();
        drivers.clear();
    }
}
