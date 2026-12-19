package top.luotiany1.dimensions;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

final class EarthOxygen implements Listener {
    static final String COMPRESSOR = "oxygen_compressor";
    private static final String COLLECTOR = "air_harvester";
    private static final String STORAGE = "oxygen_storage_module", BUBBLE = "air_distributor",
            SEALER = "air_regulator", DECOMPRESSOR = "oxygen_decompressor";
    static final BlockFace[] SIDES = {BlockFace.UP, BlockFace.DOWN, BlockFace.EAST,
            BlockFace.WEST, BlockFace.NORTH, BlockFace.SOUTH};
    static final int BREATH_TICKS = 9;
    private static final int PERIOD = 10;
    private final DimensionPlugin plugin;
    private final LinkedHashMap<Block, UUID> filling = new LinkedHashMap<>();
    private final LinkedHashMap<Block, Station> stations = new LinkedHashMap<>();
    private final LinkedHashMap<Block, Station> supplying = new LinkedHashMap<>();
    private final LinkedHashSet<Block> scans = new LinkedHashSet<>();
    private static EarthOxygen active;
    private int tick;

    private static final class Station {
        int radius, next, expires, rescan;
        Set<OxygenRoom.Cell> room = Set.of();
    }

    enum Tank {
        LIGHT("light", 900), MEDIUM("medium", 1800), HEAVY("heavy", 2700);
        final String empty, full, baseId;
        final int capacity;

        Tank(String size, int units) {
            String base = "legacy_oxygen_tank_" + size;
            baseId = "core_ox_tank_" + size;
            empty = base + "_empty";
            full = base + "_full";
            capacity = units * BREATH_TICKS;
        }

        static Tank find(String id) {
            for (var tank : values()) {
                if (tank.empty.equals(id) || tank.full.equals(id) || tank.baseId.equals(id)) return tank;
            }
            return null;
        }

        int damage(int ticks) {
            return (capacity - Math.clamp(ticks, 0, capacity)) / BREATH_TICKS;
        }

        void display(org.bukkit.inventory.meta.ItemMeta meta, int ticks) {
            meta.setMaxStackSize(1);
            var bar = (org.bukkit.inventory.meta.Damageable) meta;
            bar.setMaxDamage(capacity / BREATH_TICKS);
            bar.setDamage(damage(ticks));
            meta.setLore(java.util.List.of("氧气余量 " + Math.ceilDiv(ticks, BREATH_TICKS) + " / "
                    + capacity / BREATH_TICKS + " · " + Math.ceilDiv(ticks, 20) + " 秒"));
        }

        int ticks(DimensionPlugin plugin, ItemStack stack) {
            var id = plugin.earthId(stack);
            if (!full.equals(id) && !baseId.equals(id)) return 0;
            var data = stack.getItemMeta().getPersistentDataContainer();
            return Math.clamp(data.getOrDefault(new NamespacedKey(plugin, "oxygen_ticks"),
                    PersistentDataType.INTEGER, capacity), 0, capacity);
        }

        ItemStack item(DimensionPlugin plugin, int ticks) {
            if (ticks <= 0) return plugin.earthItem(empty, 1);
            var result = plugin.earthItem(full, 1);
            if (ticks >= capacity) return result;
            var meta = result.getItemMeta();
            meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "oxygen_ticks"),
                    PersistentDataType.INTEGER, ticks);
            meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "compat_legacy_metadata_v1"),
                    PersistentDataType.STRING, Integer.toString(damage(ticks)));
            display(meta, ticks);
            result.setItemMeta(meta);
            return result;
        }
    }

    EarthOxygen(DimensionPlugin plugin) { this.plugin = plugin; }

    void register() {
        active = this;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (var world : Bukkit.getWorlds()) for (var chunk : world.getLoadedChunks()) restore(chunk);
        Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1, 1);
    }

    static boolean breathable(Player player) {
        return breathable(player.getEyeLocation());
    }

    static boolean breathable(org.bukkit.Location eye) {
        if (active == null) return false;
        var cell = new OxygenRoom.Cell(eye.getBlockX(), eye.getBlockY(), eye.getBlockZ());
        for (var entry : active.supplying.entrySet()) {
            Block block = entry.getKey();
            var station = entry.getValue();
            if (block.getWorld() != eye.getWorld() || station.expires <= active.tick || !loaded(block)) continue;
            if (station.room.contains(cell) || OxygenRoom.inside(station.radius,
                    eye.getX() - block.getX() - .5, eye.getY() - block.getY() - .5,
                    eye.getZ() - block.getZ() - .5)) return true;
        }
        return false;
    }

    static int capacity(String id) {
        if (STORAGE.equals(id)) return 60000;
        if (BUBBLE.equals(id) || COLLECTOR.equals(id)) return 6000;
        if (DECOMPRESSOR.equals(id) || COMPRESSOR.equals(id)) return 1200;
        return SEALER.equals(id) ? 10000 : 0;
    }

    private static boolean automatic(String id) {
        return STORAGE.equals(id) || BUBBLE.equals(id) || SEALER.equals(id);
    }

    private static boolean loaded(Block block) {
        return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    private NamespacedKey index() { return new NamespacedKey(plugin, "oxygen_stations"); }

    private void remember(Block block, boolean add) {
        var data = block.getChunk().getPersistentDataContainer();
        int pos = (block.getY() << 8) | ((block.getX() & 15) << 4) | (block.getZ() & 15);
        int[] old = data.getOrDefault(index(), PersistentDataType.INTEGER_ARRAY, new int[0]);
        var positions = java.util.Arrays.stream(old).filter(i -> i != pos);
        if (add) positions = java.util.stream.IntStream.concat(positions, java.util.stream.IntStream.of(pos));
        int[] updated = positions.toArray();
        if (updated.length == 0) data.remove(index());
        else data.set(index(), PersistentDataType.INTEGER_ARRAY, updated);
    }

    @EventHandler
    public void load(ChunkLoadEvent event) { restore(event.getChunk()); }

    private void restore(Chunk chunk) {
        var positions = chunk.getPersistentDataContainer().get(index(), PersistentDataType.INTEGER_ARRAY);
        if (positions == null) return;
        for (int pos : positions) {
            int y = pos >> 8;
            if (y < chunk.getWorld().getMinHeight() || y >= chunk.getWorld().getMaxHeight()) continue;
            var block = chunk.getBlock((pos >> 4) & 15, y, pos & 15);
            stations.putIfAbsent(block, new Station());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (!event.canBuild()) return;
        String id = plugin.earthId(event.getItemInHand());
        if (capacity(id) == 0) return;
        Block block = event.getBlock();
        store(block, 0);
        if (automatic(id)) {
            remember(block, true);
            stations.put(block, new Station());
        }
    }

    // Handle full tanks before the general HIGHEST-priority equipment shortcut.
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void use(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        Block block = event.getClickedBlock();
        String id = plugin.earthBlocks().idAt(block);
        if (capacity(id) == 0 && !COMPRESSOR.equals(id)) return;
        Player player = event.getPlayer();
        if (player.isSneaking() && event.hasItem() && event.getItem().getType().isBlock()) return;
        event.setCancelled(true);
        if (!DimensionPlugin.canPlay(player) || player.getGameMode() == GameMode.SPECTATOR) return;
        if (automatic(id) && !stations.containsKey(block)) {
            remember(block, true);
            stations.put(block, new Station());
        }
        show(player, block, id);
    }

    static boolean transferable(String id, int ticks, int maxTicks, int buffer) {
        if (COMPRESSOR.equals(id)) return ticks < maxTicks;
        return (DECOMPRESSOR.equals(id) || STORAGE.equals(id)) && ticks >= BREATH_TICKS && buffer < capacity(id);
    }

    private void show(Player player, Block block, String id) {
        var menu = new EarthUtilityMenu();
        var station = stations.get(block);
        int buffer = stored(block, id);
        boolean powered = station != null && station.expires > tick;
        String info = "储氧槽 " + buffer + " / " + capacity(id) + " O₂\n" + switch (id) {
            case BUBBLE -> "输入 氧气管网、电网 · 输出 氧气泡\n"
                    + (powered ? "供氧中" : "已停止") + " · 半径 " + (station == null ? 0 : station.radius / 100.0) + " 格";
            case SEALER -> "输入 氧气管网、电网 · 输出 顶部通风口\n"
                    + (!powered ? "已停止" : station.room.isEmpty() ? "未密封或检测中" : "已密封 " + station.room.size() + " 格");
            case STORAGE -> "输入 氧气管网或主手氧气罐\n输出 氧气管网 · 自动储氧";
            case DECOMPRESSOR -> "输入 主手氧气罐、电网\n输出 氧气管网、余罐或空罐";
            case COMPRESSOR -> "输入 氧气管网、电网、主手氧气罐\n输出 充氧后的主手罐";
            default -> "输入 主世界空气、电网 · 输出 氧气管网\n"
                    + (plugin.earthWorld(block.getWorld()) ? "按需采集 · 每 100 gJ 收集 93 O₂" : "当前世界无法采集");
        };
        if (SEALER.equals(id) && powered && !scans.contains(block)) {
            menu.add("重新检测舱室密封", Material.IRON_DOOR, () -> {
                var current = stations.get(block);
                if (current != null && current.expires > tick) scans.add(block);
                show(player, block, id);
            });
        }
        if (COMPRESSOR.equals(id) || DECOMPRESSOR.equals(id) || STORAGE.equals(id)) {
            var held = player.getInventory().getItemInMainHand();
            var tank = Tank.find(plugin.earthId(held));
            int ticks = tank == null ? 0 : tank.ticks(plugin, held);
            info += "\n主手槽 " + (tank == null ? "未放入氧气罐" : Math.ceilDiv(ticks, BREATH_TICKS)
                    + " / " + tank.capacity / BREATH_TICKS + " O₂");
            var owner = filling.get(block);
            if (player.getUniqueId().equals(owner)) {
                info += " · 输氧中";
                menu.add("暂停输氧", Material.LEVER, () -> {
                    filling.remove(block, player.getUniqueId());
                    show(player, block, id);
                });
            } else if (owner != null) {
                info += " · 设备使用中";
            } else if (tank != null && transferable(id, ticks, tank.capacity, buffer)) {
                menu.add(COMPRESSOR.equals(id) ? "为主手罐充氧" : "将罐内氧气注入储氧槽",
                        Material.GLASS_BOTTLE, () -> start(player, block, id));
            }
        }
        menu.open(plugin, player, block, id, info, () -> show(player, block, id));
    }

    private void start(Player player, Block block, String id) {
        var held = player.getInventory().getItemInMainHand();
        var tank = Tank.find(plugin.earthId(held));
        if (tank == null || !transferable(id, tank.ticks(plugin, held), tank.capacity, stored(block, id))) return;
        if (filling.containsValue(player.getUniqueId()) || filling.putIfAbsent(block, player.getUniqueId()) != null) {
            player.sendMessage("正在输氧。");
        }
        else player.sendMessage((COMPRESSOR.equals(id) ? "开始充氧" : "开始放氧") + "，保持手持氧气罐。切换物品可暂停。");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void broken(BlockBreakEvent event) {
        Block block = event.getBlock();
        filling.remove(block);
        String id = plugin.earthBlocks().idAt(block);
        if (capacity(id) != 0) store(block, 0);
        if (automatic(id)) {
            remember(block, false);
            stations.remove(block);
            supplying.remove(block);
            scans.remove(block);
        }
    }

    private NamespacedKey key(Block block) {
        return new NamespacedKey(plugin, "oxygen_buffer/" + (block.getX() & 15) + "/"
                + block.getY() + "/" + (block.getZ() & 15));
    }

    private int stored(Block block, String id) {
        return Math.clamp(block.getChunk().getPersistentDataContainer().getOrDefault(key(block),
                PersistentDataType.INTEGER, 0), 0, capacity(id));
    }

    private void store(Block block, int value) {
        var data = block.getChunk().getPersistentDataContainer();
        if (value == 0) data.remove(key(block));
        else data.set(key(block), PersistentDataType.INTEGER, value);
    }

    static boolean pipe(String id) {
        return "air_duct".equals(id) || "sealed_oxygen_pipe".equals(id) || "walkway_air_duct".equals(id)
                || id != null && id.startsWith("oxygen_pipe_");
    }

    private int draw(Block start, int need, boolean storage) {
        if (need <= 0) return 0;
        var seen = new HashSet<Block>();
        var queue = new ArrayDeque<Block>();
        seen.add(start);
        queue.add(start);
        var world = start.getWorld();
        int taken = 0;
        Block collector = null;
        while (!queue.isEmpty() && seen.size() <= 256) {
            Block block = queue.remove();
            for (var side : SIDES) {
                int y = block.getY() + side.getModY();
                if (y < world.getMinHeight() || y >= world.getMaxHeight()
                        || !world.isChunkLoaded((block.getX() + side.getModX()) >> 4,
                        (block.getZ() + side.getModZ()) >> 4)) continue;
                Block next = block.getRelative(side);
                if (!seen.add(next)) continue;
                String id = plugin.earthBlocks().idAt(next);
                if (pipe(id)) queue.add(next);
                else if (COLLECTOR.equals(id) && plugin.earthWorld(world)) collector = next;
                else if (EarthElectrolyzer.ID.equals(id)) {
                    taken += EarthElectrolyzer.drawOxygen(plugin, next, need - taken);
                    if (taken == need) return taken;
                } else if (DECOMPRESSOR.equals(id) || !storage && STORAGE.equals(id)) {
                    int amount = stored(next, id);
                    int used = Math.min(amount, need - taken);
                    if (used > 0) store(next, amount - used);
                    taken += used;
                    if (taken == need) return taken;
                }
            }
        }
        if (collector == null) return taken;
        int available = stored(collector, COLLECTOR);
        if (available < need - taken && EarthFluids.takeEnergy(plugin, collector, 10 * PERIOD)) available += 93;
        int used = Math.min(available, need - taken);
        store(collector, available - used);
        return taken + used;
    }

    static int intake(int remaining, int capacity) {
        return Math.clamp(Math.ceilDiv(capacity - remaining, BREATH_TICKS), 0, PERIOD * 2);
    }

    private void step() {
        tick++;
        supplying.values().removeIf(station -> station.expires <= tick);
        // Limit network searches and seal checks independently, even during chunk restores.
        for (int i = Math.min(4, stations.size()); i > 0; i--) {
            var entry = stations.pollFirstEntry();
            var block = entry.getKey();
            var station = entry.getValue();
            if (!loaded(block)) {
                scans.remove(block);
                continue;
            }
            if (station.next <= tick) {
                String id = plugin.earthBlocks().idAt(block);
                if (!automatic(id)) continue;
                station.next = tick + PERIOD;
                runStation(block, station, id);
            }
            stations.put(block, station);
        }
        if (!scans.isEmpty()) {
            Block block = scans.removeFirst();
            var station = stations.get(block);
            if (station != null && loaded(block) && station.expires > tick) {
                station.room = OxygenRoom.scan(block, plugin.earthBlocks());
                station.rescan = tick + 40;
            }
        }
        if (tick % PERIOD == 0) {
            for (int i = Math.min(4, filling.size()); i > 0; i--) {
                var entry = filling.pollFirstEntry();
                if (pump(entry.getKey(), Bukkit.getPlayer(entry.getValue()))) {
                    filling.put(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    private void runStation(Block block, Station station, String id) {
        int before = stored(block, id);
        boolean storage = STORAGE.equals(id);
        int amount = before + draw(block, Math.min(capacity(id) - before, storage ? 1000 : 200), storage);
        if (!storage) {
            boolean bubble = BUBBLE.equals(id);
            int cost = PERIOD * (bubble ? 8 : station.room.isEmpty() ? 12 : 2);
            boolean supplied = amount >= cost && EarthFluids.takeEnergy(plugin, block, PERIOD * (bubble ? 10 : 5));
            if (supplied) {
                amount -= cost;
                station.expires = tick + PERIOD + 1;
                supplying.put(block, station);
                if (!bubble && station.rescan <= tick) scans.add(block);
            } else {
                station.expires = 0;
                supplying.remove(block);
                station.room = Set.of();
                station.rescan = 0;
            }
            if (bubble) {
                station.radius = OxygenRoom.radius(station.radius, supplied, PERIOD);
                if (station.radius >= 100) {
                    double radius = station.radius / 100.0;
                    var center = block.getLocation().add(.5, .5, .5);
                    for (int i = 0; i < 12; i++) {
                        double angle = (tick + i * 30) * Math.PI / 180;
                        block.getWorld().spawnParticle(org.bukkit.Particle.END_ROD,
                                center.getX() + Math.cos(angle) * radius, center.getY(),
                                center.getZ() + Math.sin(angle) * radius, 1, 0, 0, 0, 0);
                    }
                }
            }
        }
        if (amount != before) store(block, amount);
    }

    private boolean pump(Block block, Player player) {
        if (player == null || player.isDead() || player.getGameMode() == GameMode.SPECTATOR
                || !DimensionPlugin.canPlay(player) || player.getWorld() != block.getWorld()
                || player.getLocation().distanceSquared(block.getLocation()) > 64
                || !loaded(block)) return false;
        String id = plugin.earthBlocks().idAt(block);
        if (!COMPRESSOR.equals(id) && !DECOMPRESSOR.equals(id) && !STORAGE.equals(id)) return false;
        var inventory = player.getInventory();
        var held = inventory.getItemInMainHand();
        var tank = Tank.find(plugin.earthId(held));
        if (tank == null) return false;
        int ticks = tank.ticks(plugin, held);
        int oxygen = stored(block, id);
        boolean charge = COMPRESSOR.equals(id);
        if (charge) {
            int amount = intake(ticks, tank.capacity);
            if (amount == 0) {
                player.sendMessage("氧气罐已满。");
                return false;
            }
            oxygen += draw(block, amount - oxygen, false);
            if (oxygen == 0) {
                player.sendMessage("管网缺氧，请检查收集机供电或储氧模块。");
                return false;
            }
            amount = Math.min(amount, oxygen);
            if (!EarthFluids.takeEnergy(plugin, block, 15 * ((amount + 1) / 2))) {
                store(block, oxygen);
                player.sendMessage("氧气压缩机供电不足。");
                return false;
            }
            store(block, oxygen - amount);
            ticks = Math.min(tank.capacity, ticks + amount * BREATH_TICKS);
        } else {
            int amount = Math.min(Math.min(ticks / BREATH_TICKS, capacity(id) - oxygen),
                    PERIOD * (STORAGE.equals(id) ? 100 : 1));
            if (amount == 0) {
                player.sendMessage(oxygen == capacity(id) ? "储氧空间已满。" : "氧气罐不足一个单位。");
                return false;
            }
            if (DECOMPRESSOR.equals(id) && !EarthFluids.takeEnergy(plugin, block, 10 * amount)) {
                player.sendMessage("氧气解压机供电不足。");
                return false;
            }
            store(block, oxygen + amount);
            ticks -= amount * BREATH_TICKS;
        }
        var remainder = held.clone();
        inventory.setItemInMainHand(tank.item(plugin, ticks));
        if (remainder.getAmount() > 1) {
            remainder.setAmount(remainder.getAmount() - 1);
            plugin.giveItem(player, remainder);
        }
        if (ticks == tank.capacity) player.sendMessage("充氧完成，可供氧 " + ticks / 20 + " 秒。");
        if (ticks == 0) player.sendMessage("放氧完成，已返还空罐。");
        return charge ? ticks < tank.capacity : ticks > 0;
    }
}
