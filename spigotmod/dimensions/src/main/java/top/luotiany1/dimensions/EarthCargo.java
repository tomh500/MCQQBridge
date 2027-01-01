package top.luotiany1.dimensions;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** A cargo view is only a preview. Each move commits to the rocket or chunk immediately. */
final class EarthCargo implements Listener {
    private static final String LOADER = "cargo_loader", UNLOADER = "cargo_unloader", FUEL = "propellant_transfer";
    private static final int BUFFER = 14, TANK = 12000, PERIOD = 15;
    private static final String CASE = "descent_supply_case";
    private static final int CASE_TANK = 5000;
    private final DimensionPlugin plugin;
    private final RocketPlatform platform;
    private final NamespacedKey cargo, pending, credit;
    private final LinkedHashMap<Block, Job> jobs = new LinkedHashMap<>();
    private int tick;
    private record Job(UUID operator, UUID rocket, String machine, int due) {}

    EarthCargo(DimensionPlugin plugin, RocketPlatform platform) {
        this.plugin = plugin;
        this.platform = platform;
        cargo = new NamespacedKey(plugin, "rocket_hold");
        pending = new NamespacedKey(plugin, "landed_hold");
        credit = new NamespacedKey(plugin, "recovered_fuel");
        Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1, 1);
    }

    static int slots(String id) {
        return switch (id) {
            case "legacy_rocket_tier1_18cargo" -> 18;
            case "legacy_rocket_tier1_36cargo" -> 36;
            case "legacy_rocket_tier1_54cargo" -> 54;
            case null, default -> 0;
        };
    }

    private NamespacedKey key(Block block, String name) {
        int pos = (block.getY() << 8) | ((block.getX() & 15) << 4) | (block.getZ() & 15);
        return new NamespacedKey(plugin, "rocket_dock/" + pos + "/" + name);
    }

    boolean loaded(Interaction rocket) { return rocket.getPersistentDataContainer().has(cargo); }
    boolean pending(Player player) { return player.getPersistentDataContainer().has(pending); }

    void deliver(Player player, Interaction rocket) {
        if (!loaded(rocket)) return;
        var data = rocket.getPersistentDataContainer();
        player.getPersistentDataContainer().set(pending, PersistentDataType.BYTE_ARRAY,
                data.get(cargo, PersistentDataType.BYTE_ARRAY));
        data.remove(cargo);
        player.sendMessage("货物已抵达。潜行时按交换主副手键领取，未取出的货物会保留。");
    }

    @EventHandler(ignoreCancelled = true)
    public void collect(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!player.isSneaking() || !pending(player) || !DimensionPlugin.canPlay(player)) return;
        event.setCancelled(true);
        claim(player);
    }

    void claim(Player player) {
        show(new Hold(player, null, null, 54, "着陆货物"));
    }

    void open(Player player, Interaction rocket) {
        show(new Hold(player, rocket, null, platform.slots(rocket), "火箭货舱"));
    }

    private final class Hold implements InventoryHolder {
        final Player player;
        final Interaction rocket;
        final Block machine;
        final int size;
        final Inventory inventory;
        final String title;
        Hold(Player player, Interaction rocket, Block machine, int size, String title) {
            this.player = player;
            this.rocket = rocket;
            this.machine = machine;
            this.size = size;
            this.title = title;
            inventory = Bukkit.createInventory(this, Math.ceilDiv(size, 9) * 9, title);
        }
        @Override public Inventory getInventory() { return inventory; }
        Store store() {
            if (machine != null) return size >= 18 ? landed(machine) : buffer(machine);
            if (rocket != null) return new Store(rocket.getPersistentDataContainer(), cargo, size);
            return new Store(player.getPersistentDataContainer(), pending, size);
        }
        boolean valid() {
            if (!player.isOnline() || player.isDead() || !DimensionPlugin.canPlay(player)
                    || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) return false;
            if (machine != null) return nearby(player, machine) && owns(player, machine)
                    && (size != BUFFER ? CASE.equals(plugin.earthBlocks().idAt(machine))
                            : freight(plugin.earthBlocks().idAt(machine)));
            return rocket == null || platform.available(player, rocket);
        }
    }

    private record Store(PersistentDataContainer data, NamespacedKey key, int size) {
        ItemStack[] read() {
            var items = new ItemStack[size];
            byte[] bytes = data.get(key, PersistentDataType.BYTE_ARRAY);
            if (bytes == null) return items;
            var yaml = new YamlConfiguration();
            try {
                yaml.loadFromString(new String(bytes, StandardCharsets.UTF_8));
                for (String slot : yaml.getKeys(false)) {
                    var stack = yaml.getItemStack(slot);
                    if (stack == null || stack.getAmount() <= 0 || stack.getType().isAir()) return null;
                    items[Integer.parseInt(slot)] = stack;
                }
                return items;
            } catch (InvalidConfigurationException | RuntimeException failure) {
                return null;
            }
        }
        void write(byte[] bytes) {
            if (bytes.length == 0) data.remove(key);
            else data.set(key, PersistentDataType.BYTE_ARRAY, bytes);
        }
    }

    private Store landed(Block block) {
        var data = block.getChunk().getPersistentDataContainer();
        return new Store(data, key(block, "landed"), landedSize(data.get(key(block, "hold_size"), PersistentDataType.INTEGER)));
    }

    static int landedSize(Integer saved) {
        // Older cases have no capacity marker and may contain items in slot 53.
        return saved != null && (saved == 18 || saved == 36) ? saved : 54;
    }

    boolean land(Player pilot, Block block, Interaction rocket, ItemStack model, int remaining) {
        if (model == null || remaining < 0 || remaining > CASE_TANK) return false;
        var state = block.getChunk().getPersistentDataContainer();
        if (state.has(key(block, "buffer")) || state.has(key(block, "landed")) || fuel(block) > 0) return false;
        var contents = new Store(rocket.getPersistentDataContainer(), cargo, platform.slots(rocket)).read();
        if (contents == null) return false;
        var payload = encode(contents);
        var vehicle = encode(new ItemStack[]{model});
        if (payload == null || vehicle == null || !plugin.earthBlocks().landCase(block, pilot)) return false;
        state.set(key(block, "owner"), PersistentDataType.STRING, pilot.getUniqueId().toString());
        buffer(block).write(vehicle);
        if (contents.length > 0) state.set(key(block, "hold_size"), PersistentDataType.INTEGER, contents.length);
        landed(block).write(payload);
        setFuel(block, remaining);
        return true;
    }

    private Store buffer(Block block) {
        return new Store(block.getChunk().getPersistentDataContainer(), key(block, "buffer"),
                CASE.equals(plugin.earthBlocks().idAt(block)) ? 2 : BUFFER);
    }

    private static byte[] encode(ItemStack[] items) {
        var yaml = new YamlConfiguration();
        for (int i = 0; i < items.length; i++) if (items[i] != null) yaml.set(Integer.toString(i), items[i]);
        if (yaml.getKeys(false).isEmpty()) return new byte[0];
        byte[] bytes = yaml.saveToString().getBytes(StandardCharsets.UTF_8);
        return bytes.length <= 512 * 1024 ? bytes : null;
    }

    private void show(Hold hold) {
        String info = hold.machine == null ? (hold.rocket == null ? "着陆货物 · 仅可取出" : "火箭货舱 · 随火箭运输")
                : hold.size >= 18 ? "降落补给箱 · 随箭货物 " + hold.size + " 格"
                : hold.size == 2 ? "补给箱 · 两格货物 · 返回主面板领取燃料"
                : LOADER.equals(plugin.earthBlocks().idAt(hold.machine))
                ? "输入货物 → 供电装入火箭" : "火箭 → 供电卸货至此";
        new StorageMenu(plugin, hold.player, hold.title, info, hold.machine != null || hold.rocket != null,
                hold::valid, () -> hold.store().read(),
                (take, slot, expected, limit) -> transfer(hold, take, slot, expected, limit),
                () -> fallback(hold)).open();
    }

    private void fallback(Hold hold) {
        if (!hold.valid()) return;
        var items = hold.store().read();
        if (items == null) {
            hold.player.sendMessage("货舱无法读取，原数据已保留。");
            return;
        }
        hold.inventory.setContents(items);
        hold.player.openInventory(hold.inventory);
        hold.player.sendMessage("点击物品转移整组，右击转移一件。");
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Hold) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void click(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Hold hold)) return;
        event.setCancelled(true);
        if (event.getWhoClicked() != hold.player || !hold.valid() || event.getClickedInventory() == null
                || !event.getCursor().getType().isAir() || !(event.isLeftClick() || event.isRightClick())) return;
        boolean take = event.getClickedInventory() == hold.inventory;
        if (!take && (hold.machine == null && hold.rocket == null || event.getSlot() >= 36)) return;
        transfer(hold, take, event.getSlot(), event.getCurrentItem(), event.isRightClick() ? 1 : Integer.MAX_VALUE);
    }

    private void transfer(Hold hold, boolean take, int slot, ItemStack expected, int limit) {
        if (!hold.valid() || !take && hold.machine == null && hold.rocket == null) return;
        var store = hold.store();
        var items = store.read();
        if (items == null) return;
        var bag = hold.player.getInventory().getStorageContents();
        if (slot < 0 || take && slot >= items.length || !take && slot >= bag.length) return;
        var from = take ? items : bag;
        if (from[slot] == null || !from[slot].equals(expected)) return;
        if (!move(from, slot, take ? bag : items, limit)) {
            hold.player.sendMessage("目标库存没有可用空间。");
            return;
        }
        var bytes = encode(items);
        if (bytes == null) {
            hold.player.sendMessage("物品数据过大，无法存入。");
            return;
        }
        store.write(bytes);
        hold.player.getInventory().setStorageContents(bag);
        hold.inventory.setContents(items);
    }

    static boolean move(ItemStack[] from, int slot, ItemStack[] to, int limit) {
        var stack = from[slot];
        if (stack == null || stack.getType() == Material.AIR || stack.getAmount() <= 0 || limit <= 0) return false;
        int left = stack.getAmount(), remaining = Math.min(limit, left);
        for (int pass = 0; pass < 2 && remaining > 0; pass++) {
            for (int i = 0; i < to.length && remaining > 0; i++) {
                var target = to[i];
                boolean empty = target == null || target.getType() == Material.AIR;
                if (empty != (pass == 1) || !empty && !stack.isSimilar(target)) continue;
                int count = empty ? 0 : target.getAmount();
                int n = Math.min(remaining, stack.getMaxStackSize() - count);
                if (n <= 0) continue;
                to[i] = stack.clone();
                to[i].setAmount(count + n);
                remaining -= n;
                left -= n;
            }
        }
        if (left == stack.getAmount()) return false;
        from[slot] = left == 0 ? null : stack.clone();
        if (left > 0) from[slot].setAmount(left);
        return true;
    }

    private static boolean freight(String id) { return LOADER.equals(id) || UNLOADER.equals(id); }
    private static boolean nearby(Player player, Block block) {
        return player != null && player.isOnline() && !player.isDead() && player.getWorld() == block.getWorld()
                && block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                && player.getLocation().distanceSquared(block.getLocation()) <= 64;
    }

    private boolean owns(Player player, Block block) {
        String owner = block.getChunk().getPersistentDataContainer().get(key(block, "owner"), PersistentDataType.STRING);
        return player.getUniqueId().toString().equals(owner);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void place(org.bukkit.event.block.BlockPlaceEvent event) {
        String id = plugin.earthId(event.getItemInHand());
        if (!event.canBuild() || !freight(id) && !FUEL.equals(id) && !CASE.equals(id)) return;
        Block block = event.getBlock();
        block.getChunk().getPersistentDataContainer().set(key(block, "owner"), PersistentDataType.STRING,
                event.getPlayer().getUniqueId().toString());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void breakDock(BlockBreakEvent event) {
        Block block = event.getBlock();
        String id = plugin.earthBlocks().idAt(block);
        if (!freight(id) && !FUEL.equals(id) && !CASE.equals(id)) return;
        var data = block.getChunk().getPersistentDataContainer();
        if (data.has(key(block, "buffer")) || data.has(key(block, "landed")) || fuel(block) > 0) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(CASE.equals(id) ? "请先取走补给箱货物并清空燃料。"
                    : "请先清空装卸机。潜行空手右击加注机可回收剩余燃料。");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void remove(org.bukkit.event.block.BlockBreakEvent event) {
        Block block = event.getBlock();
        String id = plugin.earthBlocks().idAt(block);
        if (!freight(id) && !FUEL.equals(id) && !CASE.equals(id)) return;
        jobs.remove(block);
        if (CASE.equals(id)) block.getChunk().getPersistentDataContainer().remove(key(block, "hold_size"));
        block.getChunk().getPersistentDataContainer().remove(key(block, "owner"));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void use(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        String id = plugin.earthBlocks().idAt(block);
        if (!freight(id) && !FUEL.equals(id) && !CASE.equals(id)) return;
        if (event.getHand() != EquipmentSlot.HAND) {
            if (CASE.equals(id)) event.setCancelled(true);
            return;
        }
        Player player = event.getPlayer();
        if (player.isSneaking() && event.hasItem() && event.getItem().getType().isBlock()) return;
        event.setCancelled(true);
        if (!DimensionPlugin.canPlay(player) || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
        var data = block.getChunk().getPersistentDataContainer();
        var owner = key(block, "owner");
        if (!data.has(owner)) data.set(owner, PersistentDataType.STRING, player.getUniqueId().toString());
        if (!owns(player, block)) {
            player.sendMessage("只有放置者能操作此装置。");
            return;
        }
        if (CASE.equals(id)) {
            casePanel(player, block);
            return;
        }
        if (FUEL.equals(id)) {
            if (player.isSneaking() && !event.hasItem()) {
                jobs.remove(block);
                credit(player, fuel(block));
                setFuel(block, 0);
                return;
            }
            if (!event.hasItem()) {
                fuelPanel(player, block);
                return;
            }
            refill(player, block);
        } else {
            show(new Hold(player, null, block, BUFFER, LOADER.equals(id) ? "货物装载机 · 14 格" : "货物卸载机 · 14 格"));
        }
        connect(player, block, id);
    }

    static int dispense(int available, int existing, boolean bucket) {
        if (available <= 0 || existing < 0 || existing >= 1000) return 0;
        if (bucket) return existing == 0 && available >= 1000 ? 1000 : 0;
        return Math.min(available, 1000 - existing);
    }

    private void casePanel(Player player, Block block) {
        var hold = new Hold(player, null, block, 2, "降落补给箱");
        if (!hold.valid()) return;
        var panel = new EarthUtilityMenu();
        panel.add("存取货物", Material.CHEST, () -> {
            if (hold.valid()) show(hold);
        });
        var chest = block.getChunk().getPersistentDataContainer();
        if (chest.has(key(block, "hold_size")) || chest.has(key(block, "landed"))) {
            panel.add("随箭货物", Material.BARREL, () -> {
                if (hold.valid()) show(new Hold(player, null, block, landed(block).size(), "随箭货物"));
            });
        }
        panel.add("向手中容器装填燃料", Material.BUCKET, () -> {
            if (!hold.valid()) return;
            var held = player.getInventory().getItemInMainHand();
            boolean bucket = held.getType() == Material.BUCKET && !held.hasItemMeta();
            int existing = EarthFluids.fuelVolume(plugin, held);
            int stored = fuel(block);
            int amount = dispense(stored, existing, bucket);
            if (amount == 0 || !bucket && existing == 0
                    && !"legacy_liquid_canister_empty".equals(plugin.earthId(held))) {
                player.sendMessage("请手持未满的燃料罐或空罐。空桶需要至少 1000 mB 燃料。");
                return;
            }
            var filled = bucket ? plugin.earthItem("core_bucket_fuel", 1)
                    : EarthFluids.fuelContainer(plugin, existing + amount);
            if (filled == null) return;
            setFuel(block, stored - amount);
            if (held.getAmount() == 1) player.getInventory().setItemInMainHand(filled);
            else {
                held.setAmount(held.getAmount() - 1);
                player.getInventory().setItemInMainHand(held);
                plugin.giveItem(player, filled);
            }
            casePanel(player, block);
        });
        var data = player.getPersistentDataContainer();
        panel.add("存入已回收燃料", Material.HOPPER, () -> {
            if (!hold.valid()) return;
            int stored = fuel(block);
            int available = data.getOrDefault(credit, PersistentDataType.INTEGER, 0);
            int amount = Math.min(CASE_TANK - stored, available);
            if (amount <= 0) return;
            if (amount == available) data.remove(credit);
            else data.set(credit, PersistentDataType.INTEGER, available - amount);
            setFuel(block, stored + amount);
            casePanel(player, block);
        });
        panel.open(plugin, player, block, CASE, "货物 2 格 · 燃料 " + fuel(block) + " / " + CASE_TANK
                + " mB\n可存入回收燃料 " + data.getOrDefault(credit, PersistentDataType.INTEGER, 0) + " mB",
                () -> casePanel(player, block));
    }

    private void fuelPanel(Player player, Block block) {
        if (!nearby(player, block) || !owns(player, block)) return;
        var panel = new EarthUtilityMenu();
        var rocket = platform.attached(player, block);
        int recovered = player.getPersistentDataContainer().getOrDefault(credit, PersistentDataType.INTEGER, 0);
        String info = "储罐 " + fuel(block) + " / " + TANK + " mB · 已回收 " + recovered + " mB\n"
                + (rocket == null ? "未连接 · 放在发射平台外侧同一高度" : "火箭还需 " + platform.fuelSpace(rocket) + " mB")
                + "\n输入燃料桶、燃料罐或连接炼油机 · 需要供电";
        panel.add("注入回收燃料并启动", Material.BUCKET, () -> {
            if (!owns(player, block)) return;
            refill(player, block);
            connect(player, block, FUEL);
        });
        panel.add("停止加注并回收余量", Material.HOPPER, () -> {
            if (!owns(player, block)) return;
            jobs.remove(block);
            credit(player, fuel(block));
            setFuel(block, 0);
            fuelPanel(player, block);
        });
        panel.open(plugin, player, block, FUEL, info, () -> fuelPanel(player, block));
    }

    private void connect(Player player, Block block, String id) {
        Interaction rocket = platform.attached(player, block);
        if (rocket == null || freight(id) && platform.slots(rocket) == 0) {
            player.sendMessage("将装置放在自己火箭的 3×3 平台外侧同一高度。装卸货物需要储物火箭。");
            return;
        }
        jobs.putIfAbsent(block, new Job(player.getUniqueId(), rocket.getUniqueId(), id, tick + PERIOD));
        player.sendMessage("已连接火箭，保持附近供电运行。");
    }

    void credit(Player player, int amount) {
        if (amount <= 0) return;
        var data = player.getPersistentDataContainer();
        data.set(credit, PersistentDataType.INTEGER, data.getOrDefault(credit, PersistentDataType.INTEGER, 0) + amount);
        player.sendMessage("回收燃料 " + amount + " mB，下次使用加注机自动存入。");
    }

    private int fuel(Block block) {
        return Math.clamp(block.getChunk().getPersistentDataContainer().getOrDefault(
                key(block, "fuel"), PersistentDataType.INTEGER, 0), 0, TANK);
    }

    private void setFuel(Block block, int amount) {
        var data = block.getChunk().getPersistentDataContainer();
        if (amount == 0) data.remove(key(block, "fuel"));
        else data.set(key(block, "fuel"), PersistentDataType.INTEGER, amount);
    }

    private void refill(Player player, Block block) {
        int stored = fuel(block);
        var data = player.getPersistentDataContainer();
        int recovered = data.getOrDefault(credit, PersistentDataType.INTEGER, 0);
        int used = Math.min(recovered, TANK - stored);
        if (used > 0) {
            stored += used;
            if (used == recovered) data.remove(credit);
            else data.set(credit, PersistentDataType.INTEGER, recovered - used);
        }
        var held = player.getInventory().getItemInMainHand();
        boolean bucket = "core_bucket_fuel".equals(plugin.earthId(held));
        int volume = bucket ? 1000 : EarthFluids.fuelVolume(plugin, held);
        int accepted = Math.min(volume, TANK - stored);
        if (accepted > 0 && (!bucket || accepted == volume)) {
            var empty = bucket ? new ItemStack(Material.BUCKET) : EarthFluids.fuelContainer(plugin, volume - accepted);
            held.setAmount(held.getAmount() - 1);
            player.getInventory().setItemInMainHand(held.getAmount() == 0 ? null : held);
            plugin.giveItem(player, empty);
            stored += accepted;
        }
        setFuel(block, stored);
        player.sendMessage("推进剂加注机 · " + stored + " / " + TANK + " mB");
    }

    private void step() {
        tick++;
        for (int i = Math.min(4, jobs.size()); i > 0; i--) {
            var entry = jobs.pollFirstEntry();
            var job = entry.getValue();
            var block = entry.getKey();
            if (job.due > tick) {
                jobs.put(block, job);
                continue;
            }
            var player = Bukkit.getPlayer(job.operator);
            if (!nearby(player, block) || !owns(player, block) || !job.machine.equals(plugin.earthBlocks().idAt(block))
                    || !(Bukkit.getEntity(job.rocket) instanceof Interaction rocket) || !platform.available(player, rocket)
                    || !rocket.equals(platform.attached(player, block))) continue;
            if (FUEL.equals(job.machine)) {
                int space = platform.fuelSpace(rocket);
                if (space <= 0) {
                    player.sendMessage("火箭燃料已满。");
                    continue;
                }
                int stored = fuel(block);
                if (stored == 0) {
                    stored = EarthFluids.drawFuel(plugin, block, TANK);
                    setFuel(block, stored);
                }
                int amount = transfer(stored, space);
                if (amount <= 0) {
                    player.sendMessage("请注入燃料或连接炼油机。");
                    continue;
                }
                if (!EarthFluids.takeEnergy(plugin, block, 30 * Math.ceilDiv(amount, 2))) {
                    player.sendMessage("加注机供电不足，请供电后重新启动。");
                    continue;
                }
                platform.fill(rocket, amount);
                setFuel(block, stored - amount);
            } else if (!freight(player, block, rocket, LOADER.equals(job.machine))) continue;
            jobs.put(block, new Job(job.operator, job.rocket, job.machine, tick + PERIOD));
        }
    }

    static int transfer(int stored, int space) {
        return Math.clamp(Math.min(stored, space), 0, PERIOD * 2);
    }

    private boolean freight(Player player, Block block, Interaction rocket, boolean loading) {
        var dock = buffer(block);
        var ship = new Store(rocket.getPersistentDataContainer(), cargo, platform.slots(rocket));
        var items = dock.read();
        var hold = ship.read();
        if (items == null || hold == null) return false;
        var from = loading ? items : hold;
        for (int i = 0; i < from.length; i++) {
            if (!move(from, i, loading ? hold : items, 1)) continue;
            byte[] a = encode(items), b = encode(hold);
            if (a == null || b == null) return false;
            if (!EarthFluids.takeEnergy(plugin, block, PERIOD * 45)) {
                player.sendMessage("装卸机供电不足，请供电后重新启动。");
                return false;
            }
            dock.write(a);
            ship.write(b);
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Hold view) {
                if (block.equals(view.machine)) view.inventory.setContents(items);
                if (rocket.equals(view.rocket)) view.inventory.setContents(hold);
            }
            return true;
        }
        return player.getOpenInventory().getTopInventory().getHolder() instanceof Hold view
                && block.equals(view.machine);
    }
}
