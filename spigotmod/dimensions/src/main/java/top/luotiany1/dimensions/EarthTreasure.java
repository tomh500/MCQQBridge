package top.luotiany1.dimensions;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Each half owns 27 slots in its chunk. A player's open menu is only a snapshot. */
final class EarthTreasure implements Listener {
    static final int SLOTS = 27;
    private static final int MAX_BYTES = 512 * 1024;
    private static final List<BlockFace> SIDES = List.of(BlockFace.NORTH, BlockFace.SOUTH,
            BlockFace.EAST, BlockFace.WEST);
    private final DimensionPlugin plugin;

    EarthTreasure(DimensionPlugin plugin) { this.plugin = plugin; }

    void register() { Bukkit.getPluginManager().registerEvents(this, plugin); }

    static int tier(String id) {
        return switch (id) {
            case "expedition_cache_basic" -> 1;
            case "expedition_cache_mid" -> 2;
            case "expedition_cache_high" -> 3;
            case null, default -> 0;
        };
    }

    static boolean matches(int tier, String id) {
        // 3.0.12.504 registers only the Core and Mars keys.
        return tier == 1 && ("legacy_tier1_key".equals(id) || "core_key".equals(id))
                || tier == 2 && "mars_key".equals(id);
    }

    private NamespacedKey key(Block block, String field) {
        int pos = (block.getY() << 8) | ((block.getZ() & 15) << 4) | (block.getX() & 15);
        return new NamespacedKey(plugin, "treasure_v1/" + field + "/" + pos);
    }

    private boolean unlocked(Block block, int tier) {
        return block.getChunk().getPersistentDataContainer().getOrDefault(key(block, "open"),
                PersistentDataType.INTEGER, 0) == tier;
    }

    private static boolean loaded(Block block) {
        return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    private Block partner(Block block, String id) {
        Block result = null;
        for (var face : SIDES) {
            var next = block.getRelative(face);
            if (!loaded(next) || !id.equals(plugin.earthBlocks().idAt(next))) continue;
            if (result != null) return null;
            result = next;
        }
        return result;
    }

    private List<Block> halves(Block block, String id) {
        var other = partner(block, id);
        if (other == null || !block.equals(partner(other, id))) return List.of(block);
        return block.getX() < other.getX() || block.getZ() < other.getZ()
                ? List.of(block, other) : List.of(other, block);
    }

    private static boolean usable(Player player, Block block) {
        return player.isOnline() && !player.isDead() && player.getGameMode() != GameMode.SPECTATOR
                && DimensionPlugin.canPlay(player) && player.getWorld() == block.getWorld() && loaded(block)
                && player.getLocation().distanceSquared(block.getLocation().add(0.5, 0.5, 0.5)) <= 64;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void interact(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        var block = event.getClickedBlock();
        String id = plugin.earthBlocks().idAt(block);
        int tier = tier(id);
        if (tier == 0) return;
        var player = event.getPlayer();
        if (player.isSneaking() && event.hasItem() && event.getItem().getType().isBlock()) return;
        event.setCancelled(true);
        if (!usable(player, block)) return;
        var blocks = halves(block, id);
        if (blocks.stream().anyMatch(half -> !unlocked(half, tier))) {
            var hand = player.getInventory().getItemInMainHand();
            if (!matches(tier, plugin.earthId(hand)) || hand.getAmount() < 1) {
                player.sendMessage("补给箱已上锁，需要 " + tier + " 级遗迹钥匙。");
                return;
            }
            if (player.getGameMode() != GameMode.CREATIVE) {
                hand.setAmount(hand.getAmount() - 1);
                player.getInventory().setItemInMainHand(hand.getAmount() == 0 ? null : hand);
            }
            for (var half : blocks) half.getChunk().getPersistentDataContainer()
                    .set(key(half, "open"), PersistentDataType.INTEGER, tier);
            player.sendMessage("补给箱已解锁。");
            return;
        }
        for (var half : blocks) {
            if (half.getY() + 1 < half.getWorld().getMaxHeight()
                    && half.getRelative(BlockFace.UP).getType().isOccluding()) return;
        }
        var menu = new Menu(player, block, blocks, id);
        new StorageMenu(plugin, player, LunarBlockCatalog.find(id).orElseThrow().displayName(),
                tier + " 级补给箱 · " + blocks.size() * SLOTS + " 格", true,
                () -> valid(menu), () -> read(blocks),
                (take, slot, expected, limit) -> transfer(menu, take, slot, expected, limit),
                () -> fallback(menu)).open();
    }

    private boolean valid(Menu menu) {
        if (!usable(menu.player, menu.origin)) return false;
        for (var block : menu.blocks) {
            if (!loaded(block) || !menu.id.equals(plugin.earthBlocks().idAt(block))
                    || !unlocked(block, tier(menu.id)) || block.getY() + 1 < block.getWorld().getMaxHeight()
                    && block.getRelative(BlockFace.UP).getType().isOccluding()) return false;
        }
        return menu.blocks.equals(halves(menu.origin, menu.id));
    }

    private void fallback(Menu menu) {
        var player = menu.player;
        var items = read(menu.blocks);
        if (items == null) {
            player.sendMessage("补给箱数据读取失败，已保留原库存。");
            return;
        }
        menu.inventory.setContents(items);
        player.openInventory(menu.inventory);
    }

    private static final class Menu implements InventoryHolder {
        final Player player;
        final Block origin;
        final List<Block> blocks;
        final String id;
        final Inventory inventory;

        Menu(Player player, Block origin, List<Block> blocks, String id) {
            this.player = player;
            this.origin = origin;
            this.blocks = blocks;
            this.id = id;
            inventory = Bukkit.createInventory(this, blocks.size() * SLOTS,
                    LunarBlockCatalog.find(id).orElseThrow().displayName());
        }

        public Inventory getInventory() { return inventory; }
    }

    private ItemStack[] read(List<Block> blocks) {
        var result = new ItemStack[blocks.size() * SLOTS];
        for (int i = 0; i < blocks.size(); i++) {
            var block = blocks.get(i);
            var data = block.getChunk().getPersistentDataContainer();
            var key = key(block, "items");
            if (!data.has(key)) continue;
            if (!data.has(key, PersistentDataType.BYTE_ARRAY)) return null;
            var items = decode(data.get(key, PersistentDataType.BYTE_ARRAY));
            if (items == null) return null;
            System.arraycopy(items, 0, result, i * SLOTS, SLOTS);
        }
        return result;
    }

    static ItemStack[] decode(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) return null;
        var yaml = new YamlConfiguration();
        var items = new ItemStack[SLOTS];
        try {
            yaml.loadFromString(new String(bytes, StandardCharsets.UTF_8));
            if (yaml.getKeys(false).isEmpty()) return null;
            for (var key : yaml.getKeys(false)) {
                int slot = Integer.parseInt(key);
                var stack = yaml.getItemStack(key);
                if (slot < 0 || slot >= SLOTS || !key.equals(Integer.toString(slot)) || stack == null
                        || stack.getType() == Material.AIR || stack.getAmount() < 1
                        || stack.getAmount() > stack.getMaxStackSize()) return null;
                items[slot] = stack;
            }
            return items;
        } catch (InvalidConfigurationException | RuntimeException invalid) {
            return null;
        }
    }

    static byte[] encode(ItemStack[] items) {
        var yaml = new YamlConfiguration();
        for (int i = 0; i < items.length; i++) if (items[i] != null) yaml.set(Integer.toString(i), items[i]);
        if (yaml.getKeys(false).isEmpty()) return new byte[0];
        try {
            var bytes = yaml.saveToString().getBytes(StandardCharsets.UTF_8);
            return Arrays.equals(items, decode(bytes)) ? bytes : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Menu) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void click(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Menu menu)) return;
        event.setCancelled(true);
        var player = menu.player;
        if (player != event.getWhoClicked() || !usable(player, menu.origin) || event.getClickedInventory() == null
                || !event.getCursor().getType().isAir() || !(event.isLeftClick() || event.isRightClick())) return;
        if (event.getRawSlot() < 0) return;
        transfer(menu, event.getClickedInventory() == menu.inventory, event.getSlot(),
                event.getCurrentItem(), event.isRightClick() ? 1 : Integer.MAX_VALUE);
    }

    private void transfer(Menu menu, boolean take, int slot, ItemStack expected, int limit) {
        if (!valid(menu)) return;
        var player = menu.player;
        var items = read(menu.blocks);
        if (items == null) return;
        if (player.getOpenInventory().getTopInventory().getHolder() == menu
                && !Arrays.equals(items, menu.inventory.getContents())) {
            menu.inventory.setContents(items);
            return;
        }
        var bag = player.getInventory().getStorageContents();
        var from = take ? items : bag;
        if (slot < 0 || slot >= from.length || from[slot] == null || !from[slot].equals(expected)) return;
        if (!EarthCargo.move(from, slot, take ? bag : items, limit)) {
            player.sendMessage("目标库存没有可用空间。");
            return;
        }

        // Validate both halves before changing either chunk or the player's inventory.
        var encoded = new byte[menu.blocks.size()][];
        for (int i = 0; i < encoded.length; i++) {
            encoded[i] = encode(Arrays.copyOfRange(items, i * SLOTS, (i + 1) * SLOTS));
            if (encoded[i] == null) {
                player.sendMessage("补给箱无法保存这些物品，转移已取消。");
                return;
            }
        }
        for (int i = 0; i < encoded.length; i++) {
            var block = menu.blocks.get(i);
            var data = block.getChunk().getPersistentDataContainer();
            var key = key(block, "items");
            if (encoded[i].length == 0) data.remove(key);
            else data.set(key, PersistentDataType.BYTE_ARRAY, encoded[i]);
        }
        player.getInventory().setStorageContents(bag);
        menu.inventory.setContents(items);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protect(BlockBreakEvent event) {
        var block = event.getBlock();
        if (tier(plugin.earthBlocks().idAt(block)) == 0) return;
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE
                || block.getChunk().getPersistentDataContainer().has(key(block, "items"))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void remove(BlockBreakEvent event) {
        var block = event.getBlock();
        if (tier(plugin.earthBlocks().idAt(block)) != 0) {
            block.getChunk().getPersistentDataContainer().remove(key(block, "open"));
        }
    }
}
