package top.luotiany1.dimensions;

import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected.Half;
import org.bukkit.block.data.type.Door;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.Event.Result;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.block.NotePlayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

/** A pressure hatch whose two vanilla door halves share one saved identity. */
final class UtilityBlocks implements Listener {
    static final String FRAME_ID = "pressure_hatch_frame";
    static final String CONTROLLER_ID = "pressure_hatch_controller";
    private static final List<BlockFace> SIDES = List.of(
            BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

    private final DimensionPlugin plugin;
    private final AirlockController airlocks;
    private final boolean packEnabled;
    private final NamespacedKey itemKey;

    UtilityBlocks(DimensionPlugin plugin, boolean packEnabled) {
        this.packEnabled = packEnabled;
        this.plugin = plugin;
        itemKey = new NamespacedKey(plugin, "utility_item_v1");
        airlocks = new AirlockController(plugin, this);
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        airlocks.register();
    }

    void unregister() {
        HandlerList.unregisterAll(this);
        HandlerList.unregisterAll(airlocks);
    }

    ItemStack item(String id, int amount) {
        Material type = switch (id == null ? "" : id) {
            case FRAME_ID -> Material.IRON_DOOR;
            case CONTROLLER_ID -> Material.NOTE_BLOCK;
            default -> null;
        };
        if (type == null || amount < 1 || amount > type.getMaxStackSize()) {
            return null;
        }
        return tag(new ItemStack(type, amount), id);
    }

    String idAt(Block block) {
        if (block.getType() == Material.SMOOTH_STONE && FRAME_ID.equals(marker(block))) return FRAME_ID;
        if (block.getType() == Material.NOTE_BLOCK) {
            return CONTROLLER_ID.equals(marker(block)) ? CONTROLLER_ID : null;
        }
        if (block.getType() == Material.IRON_DOOR && block.getBlockData() instanceof Door door) {
            Block base = baseOf(block, door);
            return FRAME_ID.equals(marker(base)) && doorPair(base) != null ? FRAME_ID : null;
        }
        return null;
    }

    /** Marks an existing controller or a complete lower and upper door built by a structure. */
    boolean markExisting(Block block, String id) {
        if (CONTROLLER_ID.equals(id) && block.getType() == Material.NOTE_BLOCK) {
            setMarker(block, id);
            return true;
        }
        if (FRAME_ID.equals(id) && (block.getType() == Material.SMOOTH_STONE || doorPair(block) != null)) {
            setMarker(block, id);
            return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void checkPlacement(BlockPlaceEvent event) {
        if (itemId(event.getItemInHand()) != null && !DimensionPlugin.canPlay(event.getPlayer())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("你没有放置气闸部件的权限。");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!event.canBuild()) {
            return;
        }
        Block placed = event.getBlockPlaced();
        Material type = placed.getType();
        if (type == Material.IRON_DOOR || type == Material.NOTE_BLOCK || type == Material.SMOOTH_STONE
                || event.getBlockReplacedState().getType() == Material.IRON_DOOR
                || event.getBlockReplacedState().getType() == Material.NOTE_BLOCK) {
            setMarker(placed, null);
            String id = itemId(event.getItemInHand());
            if (markExisting(placed, id) && CONTROLLER_ID.equals(id)) {
                airlocks.place(placed, event.getPlayer());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void switchFrame(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR || event.getHand() != EquipmentSlot.HAND
                || !event.getPlayer().isSneaking() || !FRAME_ID.equals(itemId(event.getItem()))
                || !DimensionPlugin.canPlay(event.getPlayer())) return;
        event.setCancelled(true);
        var stack = event.getItem().clone();
        stack.setType(stack.getType() == Material.IRON_DOOR ? Material.SMOOTH_STONE : Material.IRON_DOOR);
        event.getPlayer().getInventory().setItemInMainHand(tag(stack, FRAME_ID));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Block control = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || control == null
                || event.useInteractedBlock() == Result.DENY || !CONTROLLER_ID.equals(idAt(control))) {
            return;
        }
        if (event.getPlayer().isSneaking() && event.hasItem()) {
            return;
        }
        event.setUseInteractedBlock(Result.DENY);
        event.setUseItemInHand(Result.DENY);
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        Player player = event.getPlayer();
        if (!DimensionPlugin.canPlay(player)) {
            player.sendMessage("你没有操作气闸的权限。");
            return;
        }
        DoorPair target = null;
        for (BlockFace face : SIDES) {
            Block adjacent = control.getRelative(face);
            if (!isLoaded(adjacent)) {
                player.sendMessage("相邻区块尚未加载，请稍后重试。");
                return;
            }
            if (adjacent.getType() == Material.IRON_DOOR && FRAME_ID.equals(idAt(adjacent))) {
                DoorPair pair = doorPair(adjacent);
                if (pair != null) {
                    if (target != null) {
                        player.sendMessage("控制器旁有多个气闸，请只保留一个相邻门框。");
                        return;
                    }
                    target = pair;
                }
            }
        }
        if (target == null || player.isSneaking() || airlocks.automatic(control)) {
            airlocks.menu(control, player);
            return;
        }
        if (!target.toggle()) {
            player.sendMessage("有人或载具在门口，气闸保持开启。");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRedstone(BlockRedstoneEvent event) {
        if (event.getBlock().getType() == Material.IRON_DOOR && FRAME_ID.equals(idAt(event.getBlock()))) {
            // The iron-door implementation copies this one value into both powered and open.
            Door door = (Door) event.getBlock().getBlockData();
            event.setNewCurrent(door.isOpen() ? 15 : 0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onNote(NotePlayEvent event) {
        if (CONTROLLER_ID.equals(idAt(event.getBlock()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void checkBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (airlocks.segment(block)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("请用气闸控制器开启密封片。");
        } else if (supportsFrame(block)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("请先拆卸支撑方块上的气闸门框。");
        } else if (idAt(block) != null && !DimensionPlugin.canPlay(event.getPlayer())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("你没有拆卸气闸部件的权限。");
        } else if (CONTROLLER_ID.equals(idAt(block)) && !airlocks.canRemove(block)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("气闸跨越未加载区块，请靠近另一侧后再拆卸。");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        String id = idAt(block);
        if (id == null) {
            return;
        }
        if (CONTROLLER_ID.equals(id)) airlocks.remove(block);
        Block marked = block.getBlockData() instanceof Door door ? baseOf(block, door) : block;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (isLoaded(marked) && idAt(marked) == null && id.equals(marker(marked))) {
                setMarker(marked, null);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(BlockDropItemEvent event) {
        Block block = event.getBlock();
        Material formerType = event.getBlockState().getType();
        String id = null;
        if (formerType == Material.IRON_DOOR && event.getBlockState().getBlockData() instanceof Door door
                && FRAME_ID.equals(marker(baseOf(block, door)))) {
            id = FRAME_ID;
        } else if (formerType == Material.NOTE_BLOCK && CONTROLLER_ID.equals(marker(block))) {
            id = CONTROLLER_ID;
        } else if (formerType == Material.SMOOTH_STONE && FRAME_ID.equals(marker(block))) {
            id = FRAME_ID;
        }
        if (id == null || event.isCancelled()) {
            return;
        }
        for (var entity : event.getItems()) {
            ItemStack drop = entity.getItemStack();
            if (drop.getType() == formerType && !drop.hasItemMeta()) {
                entity.setItemStack(tag(drop.clone(), id));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplosion(BlockExplodeEvent event) {
        event.blockList().removeIf(this::protectedBlock);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplosion(EntityExplodeEvent event) {
        event.blockList().removeIf(this::protectedBlock);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(this::protectedBlock)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(this::protectedBlock)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (protectedBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    private boolean protectedBlock(Block block) {
        return idAt(block) != null || supportsFrame(block) || airlocks.segment(block);
    }

    private boolean supportsFrame(Block block) {
        Block above = block.getRelative(BlockFace.UP);
        return above.getY() < block.getWorld().getMaxHeight() && above.getType() == Material.IRON_DOOR
                && FRAME_ID.equals(idAt(above))
                && ((Door) above.getBlockData()).getHalf() == Half.BOTTOM;
    }

    private ItemStack tag(ItemStack item, String id) {
        var meta = item.getItemMeta();
        if (FRAME_ID.equals(id)) {
            meta.setDisplayName(item.getType() == Material.IRON_DOOR ? "气闸门框 · 双格门" : "气闸门框 · 多格框架");
            meta.setLore(List.of("潜行对空右击切换双格门与多格框架"));
        } else meta.setDisplayName("气闸控制器");
        if (packEnabled) meta.setItemModel(new NamespacedKey(plugin, id));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    String itemId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        String id = item.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        return switch (item.getType()) {
            case IRON_DOOR, SMOOTH_STONE -> FRAME_ID.equals(id) ? id : null;
            case NOTE_BLOCK -> CONTROLLER_ID.equals(id) ? id : null;
            default -> null;
        };
    }

    private String marker(Block block) {
        return block.getChunk().getPersistentDataContainer().get(markerKey(block), PersistentDataType.STRING);
    }

    private void setMarker(Block block, String id) {
        var data = block.getChunk().getPersistentDataContainer();
        var key = markerKey(block);
        if (id != null) {
            data.set(key, PersistentDataType.STRING, id);
        } else if (data.has(key)) {
            data.remove(key);
        }
    }

    private NamespacedKey markerKey(Block block) {
        int position = (block.getY() << 8) | ((block.getZ() & 15) << 4) | (block.getX() & 15);
        return new NamespacedKey(plugin, "utility_block_v1/" + position);
    }

    private static boolean isLoaded(Block block) {
        return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    private static Block baseOf(Block block, Door door) {
        return door.getHalf() == Half.TOP ? block.getRelative(BlockFace.DOWN) : block;
    }

    private static DoorPair doorPair(Block lower) {
        if (lower.getY() < lower.getWorld().getMinHeight() || lower.getY() >= lower.getWorld().getMaxHeight() - 1
                || lower.getType() != Material.IRON_DOOR || !(lower.getBlockData() instanceof Door lowerState)
                || lowerState.getHalf() != Half.BOTTOM) {
            return null;
        }
        Block upper = lower.getRelative(BlockFace.UP);
        if (upper.getType() != Material.IRON_DOOR || !(upper.getBlockData() instanceof Door upperState)
                || upperState.getHalf() != Half.TOP || upperState.getFacing() != lowerState.getFacing()
                || upperState.getHinge() != lowerState.getHinge()) {
            return null;
        }
        return new DoorPair(lower, upper, lowerState, upperState);
    }

    boolean setLegacyDoor(Block control, boolean open) {
        DoorPair target = null;
        for (var side : SIDES) {
            Block next = control.getRelative(side);
            if (!isLoaded(next) || next.getType() != Material.IRON_DOOR || !FRAME_ID.equals(idAt(next))) continue;
            DoorPair pair = doorPair(next);
            if (pair == null) continue;
            if (target != null) return false;
            target = pair;
        }
        return target != null && (target.lowerState.isOpen() == open || target.toggle());
    }

    private record DoorPair(Block lower, Block upper, Door lowerState, Door upperState) {
        boolean toggle() {
            boolean open = !lowerState.isOpen();
            if (!open) {
                double x = lower.getX();
                double y = lower.getY();
                double z = lower.getZ();
                var doorway = new BoundingBox(x, y, z, x + 1, y + 2, z + 1);
                if (!lower.getWorld().getNearbyEntities(doorway,
                        entity -> entity instanceof LivingEntity || entity instanceof Vehicle).isEmpty()) {
                    return false;
                }
            }
            setOpen(lower, lowerState, open);
            setOpen(upper, upperState, open);
            lower.getWorld().playSound(lower.getLocation(), open ? Sound.BLOCK_IRON_DOOR_OPEN
                    : Sound.BLOCK_IRON_DOOR_CLOSE, 1, 1);
            return true;
        }

        private static void setOpen(Block block, Door state, boolean open) {
            state.setOpen(open);
            state.setPowered(open);
            block.setBlockData(state, false);
        }
    }
}
