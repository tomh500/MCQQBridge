package top.luotiany1.dimensions;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Slab;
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
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/** Preserves the identity of inert catalog blocks carried by vanilla building materials. */
final class CatalogBlocks implements Listener {
    private final JavaPlugin plugin;
    private final boolean packEnabled;
    private final NamespacedKey itemKey;
    private final Set<Material> carriers;

    CatalogBlocks(JavaPlugin plugin, boolean packEnabled) {
        this.packEnabled = packEnabled;
        this.plugin = plugin;
        itemKey = new NamespacedKey(plugin, "catalog_item_v1");
        carriers = LunarBlockCatalog.entries().stream()
                .filter(LunarBlockCatalog.Entry::decorativePlacement)
                .map(LunarBlockCatalog.Entry::carrier)
                .collect(Collectors.toUnmodifiableSet());
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    void unregister() {
        HandlerList.unregisterAll(this);
    }

    ItemStack item(String id, int amount) {
        var entry = decorativeEntry(id);
        if (entry == null || amount < 1 || amount > entry.carrier().getMaxStackSize()) {
            return null;
        }
        return taggedItem(entry, new ItemStack(entry.carrier(), amount));
    }

    String idAt(Block block) {
        var entry = placedEntry(block, block.getType());
        return entry == null ? null : entry.id();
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
        Material type = block.getType();
        if (carriers.contains(type) || carriers.contains(event.getBlockReplacedState().getType())) {
            setMarker(block, itemEntry(event.getItemInHand(), type));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreakWithoutDrops(BlockBreakEvent event) {
        Block block = event.getBlock();
        Material formerType = block.getType();
        if (!event.isDropItems() && placedEntry(block, formerType) != null) {
            // BlockDropItemEvent is skipped when another listener suppresses drops.
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                        && block.getType() != formerType && idAt(block) == null) {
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

        setMarker(block, null);
        if (event.isCancelled()) {
            return;
        }
        for (var entity : event.getItems()) {
            ItemStack drop = entity.getItemStack();
            if (drop.getType() == formerType && !drop.hasItemMeta()) {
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
        if (item == null || item.getType() != type || !carriers.contains(type) || !item.hasItemMeta()) {
            return null;
        }
        var data = item.getItemMeta().getPersistentDataContainer();
        return data.has(itemKey, PersistentDataType.STRING)
                ? entryForCarrier(data.get(itemKey, PersistentDataType.STRING), type) : null;
    }

    private ItemStack taggedItem(LunarBlockCatalog.Entry entry, ItemStack item) {
        var meta = item.getItemMeta();
        meta.setDisplayName(entry.displayName());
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
        var key = markerKey(block);
        return data.has(key, PersistentDataType.STRING)
                ? entryForCarrier(data.get(key, PersistentDataType.STRING), type) : null;
    }

    private void setMarker(Block block, LunarBlockCatalog.Entry entry) {
        var data = block.getChunk().getPersistentDataContainer();
        var key = markerKey(block);
        if (entry != null) {
            data.set(key, PersistentDataType.STRING, entry.id());
        } else if (data.has(key)) {
            data.remove(key);
        }
    }

    private NamespacedKey markerKey(Block block) {
        int position = (block.getY() << 8) | ((block.getZ() & 15) << 4) | (block.getX() & 15);
        return new NamespacedKey(plugin, "catalog_block_v1/" + position);
    }

    private static LunarBlockCatalog.Entry decorativeEntry(String id) {
        return id == null ? null : LunarBlockCatalog.find(id)
                .filter(LunarBlockCatalog.Entry::decorativePlacement).orElse(null);
    }

    private static LunarBlockCatalog.Entry entryForCarrier(String id, Material type) {
        var entry = decorativeEntry(id);
        return entry != null && entry.carrier() == type ? entry : null;
    }
}
