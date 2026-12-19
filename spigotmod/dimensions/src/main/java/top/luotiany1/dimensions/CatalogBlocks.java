package top.luotiany1.dimensions;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Preserves the identity of catalog blocks carried by vanilla building materials. */
final class CatalogBlocks implements Listener {
    static final String MARKER_PREFIX = "catalog_block_v1/";
    private static final String OLD_COPPER = "earth_copper_ore";
    private final CatalogDisplays displays;
    private final DimensionPlugin plugin;
    private final java.util.Map<Block, EarthOres.Drop> pendingDrops = new java.util.HashMap<>();
    private final boolean packEnabled;
    private final NamespacedKey itemKey;
    private final Set<Material> carriers;
    private final Set<Block> restoring = new java.util.LinkedHashSet<>();
    private final LaunchPads<Block> pads = new LaunchPads<>() {
        Block relative(Block block, int dx, int dz) { return block.getRelative(dx, 0, dz); }
        boolean loaded(Block block) { return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4); }
        boolean part(Block block) { return RocketPlatform.PAD_ID.equals(idAt(block)); }
        void remove(Block block) { removeMarked(block, RocketPlatform.PAD_ID); }
        private NamespacedKey key(Block block) {
            return padLinkKey(plugin, block);
        }
        Byte link(Block block) {
            var data = block.getChunk().getPersistentDataContainer();
            var key = key(block);
            return data.has(key, PersistentDataType.BYTE) ? data.get(key, PersistentDataType.BYTE) : null;
        }
        void link(Block block, Byte value) {
            var data = block.getChunk().getPersistentDataContainer();
            boolean wasCenter = Byte.valueOf((byte) 4).equals(link(block));
            if (value == null) data.remove(key(block));
            else data.set(key(block), PersistentDataType.BYTE, value);
            if (displays != null && wasCenter != Byte.valueOf((byte) 4).equals(value) && part(block)) {
                displays.update(block, markerKey(plugin, block), LunarBlockCatalog.find(RocketPlatform.PAD_ID).orElseThrow());
            }
        }
    };

    Block padCenter(Block component) { return pads.center(component); }
    void padOccupiedBy(java.util.function.Predicate<Block> occupied) { pads.occupied = occupied; }

    CatalogBlocks(DimensionPlugin plugin, boolean packEnabled) {
        this.packEnabled = packEnabled;
        this.plugin = plugin;
        itemKey = new NamespacedKey(plugin, "catalog_item_v1");
        displays = packEnabled ? new CatalogDisplays(plugin, itemKey.getNamespace()) : null;
        carriers = LunarBlockCatalog.entries().stream()
                .map(LunarBlockCatalog.Entry::placedCarrier)
                .collect(Collectors.toCollection(() -> java.util.EnumSet.noneOf(Material.class)));
        carriers.addAll(EarthLighting.ALTERNATES);
        carriers.add(Material.POLISHED_DEEPSLATE);
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (var world : Bukkit.getWorlds()) for (var chunk : world.getLoadedChunks()) restoreMarkers(chunk);
        if (displays != null) displays.register();
    }

    @EventHandler
    public void loadMarkers(ChunkLoadEvent event) {
        if (!event.isNewChunk()) restoreMarkers(event.getChunk());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        migrateCopper(event.getPlayer().getInventory());
    }

    @EventHandler(ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getInventory().getLocation() != null
                || event.getInventory().getType() == org.bukkit.event.inventory.InventoryType.ENDER_CHEST) {
            migrateCopper(event.getInventory());
        }
    }

    private void migrateCopper(org.bukkit.inventory.Inventory inventory) {
        for (var slot : inventory.all(Material.SMOOTH_STONE).entrySet()) {
            var item = slot.getValue();
            if (item.hasItemMeta() && OLD_COPPER.equals(item.getItemMeta().getPersistentDataContainer()
                    .get(itemKey, PersistentDataType.STRING))) {
                inventory.setItem(slot.getKey(), new ItemStack(Material.COPPER_ORE, item.getAmount()));
            }
        }
    }

    private void restoreMarkers(Chunk chunk) {
        var data = chunk.getPersistentDataContainer();
        if (data.isEmpty()) return;
        for (var key : data.getKeys()) {
            if (!key.getNamespace().equals(itemKey.getNamespace()) || !key.getKey().startsWith(MARKER_PREFIX)
                    || !data.has(key, PersistentDataType.STRING)) continue;
            String id = data.get(key, PersistentDataType.STRING);
            boolean oldCopper = OLD_COPPER.equals(id);
            if (!oldCopper && !RocketPlatform.PAD_ID.equals(id)) continue;
            int pos;
            try {
                pos = Integer.parseInt(key.getKey().substring(MARKER_PREFIX.length()));
            } catch (NumberFormatException malformed) {
                continue;
            }
            int y = pos >> 8;
            if (y < chunk.getWorld().getMinHeight() || y >= chunk.getWorld().getMaxHeight()) continue;
            var block = chunk.getBlock(pos & 15, y, (pos >> 4) & 15);
            if (!key.equals(markerKey(plugin, block))) continue;
            if (oldCopper) {
                if (block.getType() == Material.SMOOTH_STONE) block.setType(Material.COPPER_ORE, false);
                data.remove(key);
            } else if (RocketPlatform.padCarrier(block.getType())) {
                normalizePad(block);
                if (restoring.isEmpty()) Bukkit.getScheduler().runTask(plugin, this::assembleRestored);
                restoring.add(block);
            }
        }
    }

    private void assembleRestored() {
        var iterator = restoring.iterator();
        for (int budget = 16; budget > 0 && iterator.hasNext(); budget--) {
            var block = iterator.next();
            iterator.remove();
            padCenter(block);
        }
        if (!restoring.isEmpty()) Bukkit.getScheduler().runTask(plugin, this::assembleRestored);
    }

    static boolean flatten(TrapDoor door) {
        if (door.getHalf() == Bisected.Half.BOTTOM && !door.isPowered() && !door.isOpen()) return false;
        door.setHalf(Bisected.Half.BOTTOM);
        door.setOpen(false);
        door.setPowered(false);
        return true;
    }

    private static void normalizePad(Block block) {
        if (!RocketPlatform.padCarrier(block.getType())) return;
        boolean legacy = block.getType() == Material.POLISHED_DEEPSLATE;
        var door = (TrapDoor) (legacy ? Material.IRON_TRAPDOOR.createBlockData() : block.getBlockData());
        if (flatten(door) || legacy) block.setBlockData(door, false);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void lockPlatform(BlockRedstoneEvent event) {
        var block = event.getBlock();
        if (block.getType() == Material.IRON_TRAPDOOR && RocketPlatform.PAD_ID.equals(idAt(block))) {
            event.setNewCurrent(0);
        }
    }

    void unregister() {
        HandlerList.unregisterAll(this);
        if (displays != null) displays.unregister();
    }

    ItemStack item(String id, int amount) {
        var entry = LunarBlockCatalog.find(id).orElse(null);
        if (entry == null || amount < 1 || amount > entry.placedCarrier().getMaxStackSize()) {
            return null;
        }
        return taggedItem(entry, new ItemStack(entry.placedCarrier(), amount));
    }

    String idAt(Block block) {
        var entry = placedEntry(block, block.getType());
        return entry == null ? null : entry.id();
    }

    void removeMarked(Block block, String id) {
        if (!block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                || id == null || !id.equals(idAt(block))) return;
        setMarker(block, null);
        block.setType(Material.AIR, false);
        if (displays != null) displays.refreshNeighbours(block);
    }

    void setLighting(Block block, String from, String to, org.bukkit.block.data.BlockData data) {
        if (!from.equals(idAt(block)) || !EarthLighting.matches(to, data.getMaterial())) return;
        boolean sensor = EarthLighting.SENSOR.equals(from);
        if (!from.equals(to)) setMarker(block, LunarBlockCatalog.find(to).orElseThrow());
        block.setBlockData(data, sensor);
    }

    boolean landCase(Block block, org.bukkit.entity.Player owner) {
        var entry = LunarBlockCatalog.find("descent_supply_case").orElseThrow();
        if (!block.getType().isAir() || !block.getWorld().getWorldBorder().isInside(block.getLocation())
                || !block.getWorld().getNearbyEntities(new org.bukkit.util.BoundingBox(
                    block.getX(), block.getY(), block.getZ(), block.getX()+1, block.getY()+1, block.getZ()+1),
                    e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty()) return false;
        var before = block.getState();
        var stack = plugin.earthItem(entry.id(), 1);
        if (stack == null) return false;
        block.setType(entry.placedCarrier(), false);
        var event = new BlockPlaceEvent(block, before, block.getRelative(0, -1, 0), stack, owner, true,
                org.bukkit.inventory.EquipmentSlot.HAND);
        try {
            org.bukkit.Bukkit.getPluginManager().callEvent(event);
            if (!event.isCancelled() && event.canBuild() && entry.id().equals(idAt(block))) return true;
            return false;
        } finally {
            if (event.isCancelled() || !event.canBuild() || !entry.id().equals(idAt(block))) {
                if (block.getType() == entry.placedCarrier()) {
                    setMarker(block, null);
                    before.update(true, false);
                }
            }
        }
    }

    void generateOre(Block block, EarthOres.Ore ore) {
        if (block.getType() != Material.STONE) return;
        var entry = LunarBlockCatalog.find(ore.id).orElseThrow();
        block.setType(entry.placedCarrier(), false);
        setMarker(block, entry);
    }

    void setFluid(Block block, String id) {
        if (id == null && !isFluid(idAt(block))) return;
        if (id != null && !isFluid(id)) throw new IllegalArgumentException("Unknown fluid " + id);
        var entry = id == null ? null : LunarBlockCatalog.find(id).orElseThrow();
        block.setType(entry == null ? Material.AIR : entry.placedCarrier(), false);
        setMarker(block, entry);
        if (displays != null) displays.refreshNeighbours(block);
    }

    static boolean isFluid(String id) {
        return "unrefined_feedstock".equals(id) || "liquid_propellant".equals(id);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void preventMixedSlabs(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        var replaced = event.getBlockReplacedState();
        if (!event.canBuild() || !carriers.contains(block.getType()) || replaced.getType() != block.getType()
                || !(replaced.getBlockData() instanceof Slab before) || before.getType() == Slab.Type.DOUBLE
                || !(block.getBlockData() instanceof Slab after) || after.getType() != Slab.Type.DOUBLE) {
            return;
        }

        var placed = placedEntry(block, replaced.getType());
        var incoming = itemEntry(event.getItemInHand(), block.getType());
        if (!Objects.equals(placed, incoming)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("不同身份的半砖不能叠在同一格。");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!event.canBuild()) {
            return;
        }
        Block block = event.getBlockPlaced();
        if (displays != null) displays.refreshNeighbours(block);
        Material type = block.getType();
        if (carriers.contains(type) || carriers.contains(event.getBlockReplacedState().getType())) {
            var item = event.getItemInHand();
            var entry = itemEntry(item, type);
            if (entry == null && item.getType() == Material.TORCH && !item.hasItemMeta()
                    && EarthLighting.normal(type) && plugin.isLunar(block.getWorld())) {
                entry = LunarBlockCatalog.find(EarthLighting.WARM).orElseThrow();
            }
            if (entry != null && RocketPlatform.PAD_ID.equals(entry.id())) normalizePad(block);
            setMarker(block, entry);
            if (entry != null && RocketPlatform.PAD_ID.equals(entry.id())) padCenter(block);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protect(BlockBreakEvent event) {
        String id = idAt(event.getBlock());
        if (id != null && !DimensionPlugin.canPlay(event.getPlayer())) {
            event.setCancelled(true);
            return;
        }
        if (RocketPlatform.PAD_ID.equals(id) && !pads.canBreak(event.getBlock())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("请等待平台全部加载，并先回收平台上的火箭。");
            return;
        }
        var ore = EarthOres.Ore.find(id);
        if (ore != null) {
            event.setExpToDrop(0);
            if (!ore.harvestable(event.getPlayer().getInventory().getItemInMainHand().getType())) {
                event.setDropItems(false);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Material formerType = block.getType();
        var entry = placedEntry(block, formerType);
        if (displays != null) displays.afterBreak(block);
        if (entry != null) {
            // Snapshot before vanilla durability consumption can break the pickaxe.
            var ore = EarthOres.Ore.find(entry.id());
            if (ore != null && event.isDropItems() && event.getPlayer().getGameMode() != org.bukkit.GameMode.CREATIVE) {
                var tool = event.getPlayer().getInventory().getItemInMainHand();
                if (ore.harvestable(tool.getType())) pendingDrops.put(block, ore.harvest(tool));
            }
            // The drop event may be skipped in creative mode, with unsuitable tools or when drops are suppressed.
            Bukkit.getScheduler().runTask(plugin, () -> {
                pendingDrops.remove(block);
                if (block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                        && block.getType() != formerType && idAt(block) == null) {
                    if (RocketPlatform.PAD_ID.equals(entry.id())) pads.dismantle(block);
                    setMarker(block, null);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(BlockDropItemEvent event) {
        Block block = event.getBlock();
        Material formerType = event.getBlockState().getType();
        var entry = placedEntry(block, formerType);
        if (entry == null || block.getType() == formerType) {
            return;
        }

        int padCount = RocketPlatform.PAD_ID.equals(entry.id()) ? pads.dismantle(block) : 0;
        setMarker(block, null);
        var result = pendingDrops.remove(block);
        if (event.isCancelled()) {
            return;
        }
        if (EarthOres.Ore.find(entry.id()) != null) {
            if (result == null) {
                event.getItems().clear();
                return;
            }
            for (var entity : event.getItems()) {
                if (entity.getItemStack().getType() == formerType && !entity.getItemStack().hasItemMeta()) {
                    entity.setItemStack(plugin.earthItem(result.id(), result.count()));
                }
            }
            return;
        }
        for (var entity : event.getItems()) {
            ItemStack drop = entity.getItemStack();
            if (RocketPlatform.PAD_ID.equals(entry.id()) && drop.getType() == formerType && !drop.hasItemMeta()) {
                entity.setItemStack(item(entry.id(), padCount));
                return;
            } else if (EarthLighting.matches(entry.id(), formerType)
                    && drop.getType() == EarthLighting.dropped(formerType) && !drop.hasItemMeta()) {
                entity.setItemStack(item(entry.id(), drop.getAmount()));
            } else if (drop.getType() == formerType && !drop.hasItemMeta()) {
                // Native drops preserve tool requirements and the count of both halves of a double slab.
                entity.setItemStack(taggedItem(entry, drop.clone()));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplosion(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isMarked);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplosion(EntityExplodeEvent event) {
        event.blockList().removeIf(this::isMarked);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(this::isMarked)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(this::isMarked)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (isMarked(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    private boolean isMarked(Block block) {
        return idAt(block) != null;
    }

    private LunarBlockCatalog.Entry itemEntry(ItemStack item, Material type) {
        if (item == null || item.getType() != EarthLighting.dropped(type) || !carriers.contains(type) || !item.hasItemMeta()) {
            return null;
        }
        var data = item.getItemMeta().getPersistentDataContainer();
        return data.has(itemKey, PersistentDataType.STRING)
                ? entryForCarrier(data.get(itemKey, PersistentDataType.STRING), type) : null;
    }

    private ItemStack taggedItem(LunarBlockCatalog.Entry entry, ItemStack item) {
        var meta = item.getItemMeta();
        meta.setDisplayName(entry.displayName());
        if (entry.source().metadata() >= 0 || !entry.decorativePlacement()) {
            meta.setLore(java.util.List.of(entry.scope()));
        }
        if (packEnabled) meta.setItemModel(new NamespacedKey(plugin, entry.id()));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, entry.id());
        item.setItemMeta(meta);
        return item;
    }

    private LunarBlockCatalog.Entry placedEntry(Block block, Material type) {
        if (!carriers.contains(type)) {
            return null;
        }
        var data = block.getChunk().getPersistentDataContainer();
        var key = markerKey(plugin, block);
        return data.has(key, PersistentDataType.STRING)
                ? entryForCarrier(data.get(key, PersistentDataType.STRING), type) : null;
    }

    private void setMarker(Block block, LunarBlockCatalog.Entry entry) {
        var data = block.getChunk().getPersistentDataContainer();
        var key = markerKey(plugin, block);
        if (entry != null) {
            data.set(key, PersistentDataType.STRING, entry.id());
        } else if (data.has(key)) {
            data.remove(key);
        }
        if (displays != null) displays.update(block, key, entry);
    }

    static NamespacedKey markerKey(org.bukkit.plugin.Plugin plugin, Block block) {
        return new NamespacedKey(plugin, MARKER_PREFIX + position(block));
    }

    static NamespacedKey padLinkKey(org.bukkit.plugin.java.JavaPlugin plugin, Block block) {
        return new NamespacedKey(plugin, "pad_link_v1/" + position(block));
    }

    private static int position(Block block) {
        return (block.getY() << 8) | ((block.getZ() & 15) << 4) | (block.getX() & 15);
    }

    private static LunarBlockCatalog.Entry entryForCarrier(String id, Material type) {
        var entry = LunarBlockCatalog.find(id).orElse(null);
        return entry != null && (entry.placedCarrier() == type || EarthLighting.matches(id, type)
                || RocketPlatform.PAD_ID.equals(id) && RocketPlatform.padCarrier(type)) ? entry : null;
    }
}
