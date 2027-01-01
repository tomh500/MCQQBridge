package top.luotiany1.dimensions;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.BiPredicate;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import top.luotiany1.mcqq.crossplay.GalMenu;

/** State and owned seal positions survive reloads without scanning world blocks. */
final class AirlockController implements Listener {
    static final int REDSTONE = 1, PROXIMITY = 2, INVERT = 4, HORIZONTAL = 8, MANUAL = 16;
    private static final int[] DISTANCES = {1, 2, 5, 10};
    private static final Material SEAL = Material.LIGHT_BLUE_STAINED_GLASS;
    private final DimensionPlugin plugin;
    private final UtilityBlocks blocks;
    private final LinkedHashMap<Block, Integer> controls = new LinkedHashMap<>();
    private final NamespacedKey index;
    private int tick;

    AirlockController(DimensionPlugin plugin, UtilityBlocks blocks) {
        this.plugin = plugin;
        this.blocks = blocks;
        index = new NamespacedKey(plugin, "airlocks");
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (var world : Bukkit.getWorlds()) for (var chunk : world.getLoadedChunks()) restore(chunk);
        Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1, 1);
    }

    private static int position(Block block) {
        return block.getY() << 8 | (block.getX() & 15) << 4 | (block.getZ() & 15);
    }

    private NamespacedKey key(Block block, String name) {
        return new NamespacedKey(plugin, "airlock/" + position(block) + "/" + name);
    }

    private void track(Block block, boolean add) {
        var data = block.getChunk().getPersistentDataContainer();
        int[] saved = data.getOrDefault(index, PersistentDataType.INTEGER_ARRAY, new int[0]);
        var positions = java.util.Arrays.stream(saved).filter(pos -> pos != position(block));
        if (add) {
            controls.put(block, tick);
            positions = java.util.stream.IntStream.concat(positions, java.util.stream.IntStream.of(position(block)));
        } else controls.remove(block);
        int[] updated = positions.toArray();
        if (updated.length == 0) data.remove(index);
        else data.set(index, PersistentDataType.INTEGER_ARRAY, updated);
    }

    @EventHandler
    public void load(ChunkLoadEvent event) { restore(event.getChunk()); }

    private void restore(Chunk chunk) {
        var saved = chunk.getPersistentDataContainer().get(index, PersistentDataType.INTEGER_ARRAY);
        if (saved == null) return;
        for (int pos : saved) {
            int y = pos >> 8;
            if (y >= chunk.getWorld().getMinHeight() && y < chunk.getWorld().getMaxHeight()) {
                controls.put(chunk.getBlock((pos >> 4) & 15, y, pos & 15), tick);
            }
        }
    }

    void place(Block control, Player owner) {
        control.getChunk().getPersistentDataContainer().set(key(control, "owner"),
                PersistentDataType.STRING, owner.getUniqueId().toString());
    }

    private int flags(Block control) {
        return control.getChunk().getPersistentDataContainer().getOrDefault(key(control, "flags"),
                PersistentDataType.INTEGER, 0);
    }

    boolean automatic(Block control) { return (flags(control) & (REDSTONE | PROXIMITY)) != 0; }

    static boolean closed(int flags, boolean powered, boolean nearby) {
        boolean signal = (flags & REDSTONE) != 0 && powered || (flags & PROXIMITY) != 0 && nearby;
        boolean normal = (flags & (REDSTONE | PROXIMITY)) == 0 ? (flags & MANUAL) != 0 : !signal;
        return normal != ((flags & INVERT) != 0);
    }

    static int distance(int flags) { return DISTANCES[flags >> 5 & 3]; }

    private boolean allowed(Block block, Player player) {
        if (!DimensionPlugin.canPlay(player) || !loaded(block) || player.getWorld() != block.getWorld()
                || player.getLocation().distanceSquared(block.getLocation()) > 64
                || !UtilityBlocks.CONTROLLER_ID.equals(blocks.idAt(block))) return false;
        var owner = block.getChunk().getPersistentDataContainer().get(key(block, "owner"), PersistentDataType.STRING);
        return owner == null || player.getUniqueId().toString().equals(owner);
    }

    private static GalMenu.Button button(String label) {
        return new GalMenu.Button(label, "textures/ui/shenggaladimensions/status.png");
    }

    void menu(Block control, Player player) {
        if (!allowed(control, player)) {
            player.sendMessage("仅放置者可设置气闸控制器。");
            return;
        }
        var data = control.getChunk().getPersistentDataContainer();
        String name = data.getOrDefault(key(control, "name"), PersistentDataType.STRING, "");
        int mode = flags(control);
        String status = previous(control) != null ? "已密封" : "未形成多格密封";
        plugin.openActions(player, "气闸控制器", status + " · 将控制器嵌入矩形框架，或放在双格门下半部旁。",
                List.of(button("手动开关并停用感应"), button("红石触发 · " + on(mode, REDSTONE)),
                        button("玩家感应 · " + on(mode, PROXIMITY)), button("感应距离 · " + distance(mode) + " 格"),
                        button("指定玩家 · " + (name.isEmpty() ? "所有人" : name)), button("反向触发 · " + on(mode, INVERT)),
                        button("安装方向 · " + ((mode & HORIZONTAL) == 0 ? "竖直" : "水平"))),
                List.of(Material.IRON_DOOR, Material.REDSTONE, Material.PLAYER_HEAD, Material.SPYGLASS,
                        Material.NAME_TAG, Material.REDSTONE_TORCH, Material.COMPASS), choice -> {
            if (!allowed(control, player) || flags(control) != mode) return;
            int updated = switch (choice) {
                case 0 -> (mode & HORIZONTAL) | (desired(control, mode) ? 0 : MANUAL);
                case 1 -> mode ^ REDSTONE;
                case 2 -> mode ^ PROXIMITY;
                case 3 -> (mode + 32) & 127;
                case 4 -> mode | PROXIMITY;
                case 5 -> mode ^ INVERT;
                case 6 -> mode ^ HORIZONTAL;
                default -> mode;
            };
            var current = control.getChunk().getPersistentDataContainer();
            if (choice == 4) {
                var names = Bukkit.getOnlinePlayers().stream().map(Player::getName).sorted().toList();
                int next = names.indexOf(name) + 1;
                if (!name.isEmpty() && (next == 0 || next == names.size())) current.remove(key(control, "name"));
                else if (!names.isEmpty()) current.set(key(control, "name"), PersistentDataType.STRING, names.get(next));
            }
            place(control, player);
            current.set(key(control, "flags"), PersistentDataType.INTEGER, updated);
            track(control, true);
            player.sendMessage(update(control, updated));
            if (choice != 0) Bukkit.getScheduler().runTask(plugin, () -> {
                if (allowed(control, player)) menu(control, player);
            });
        }, true);
    }

    private static String on(int mode, int flag) { return (mode & flag) != 0 ? "开" : "关"; }

    private boolean desired(Block control, int mode) {
        boolean nearby = false;
        if ((mode & PROXIMITY) != 0) {
            var name = control.getChunk().getPersistentDataContainer().getOrDefault(
                    key(control, "name"), PersistentDataType.STRING, "");
            int range = distance(mode);
            var center = control.getLocation().add(.5, .5, .5);
            nearby = !control.getWorld().getNearbyEntities(center, range, range, range,
                    entity -> entity instanceof Player player && DimensionPlugin.canPlay(player)
                            && (name.isEmpty() || name.equalsIgnoreCase(player.getName()))).isEmpty();
        }
        return closed(mode, (mode & REDSTONE) != 0 && (control.isBlockPowered() || control.isBlockIndirectlyPowered()), nearby);
    }

    private void step() {
        tick++;
        for (int i = Math.min(4, controls.size()); i > 0; i--) {
            var entry = controls.pollFirstEntry();
            var block = entry.getKey();
            if (!loaded(block)) continue;
            if (entry.getValue() > tick) {
                controls.put(block, entry.getValue());
                continue;
            }
            if (!UtilityBlocks.CONTROLLER_ID.equals(blocks.idAt(block))) continue;
            int mode = flags(block);
            if (automatic(block) || previous(block) != null || closed(mode, false, false)) update(block, mode, false);
            controls.put(block, tick + 10);
        }
    }

    record Point(int u, int v) {}
    record Frame(int plane, int left, int bottom, int right, int top) {
        boolean valid() {
            return plane >= 0 && plane <= 2 && left <= 0 && right >= 0 && bottom <= 0 && top >= 0
                    && left >= -22 && bottom >= -22 && right <= 22 && top <= 22
                    && right - left >= 2 && top - bottom >= 2 && right - left + top - bottom <= 24;
        }
        int[] save() { return new int[]{plane, left, bottom, right, top}; }
        List<Block> interior(Block control) {
            var result = new ArrayList<Block>();
            for (int u = left + 1; u < right; u++) for (int v = bottom + 1; v < top; v++) {
                result.add(relative(control, plane, u, v));
            }
            return result;
        }
    }

    static Frame find(int plane, BiPredicate<Integer, Integer> frame) {
        var queue = new ArrayDeque<Point>();
        var seen = new HashSet<Point>();
        var origin = new Point(0, 0);
        queue.add(origin);
        seen.add(origin);
        int left = 0, bottom = 0, right = 0, top = 0;
        while (!queue.isEmpty()) {
            var current = queue.remove();
            left = Math.min(left, current.u);
            right = Math.max(right, current.u);
            bottom = Math.min(bottom, current.v);
            top = Math.max(top, current.v);
            if (right - left + top - bottom > 24 || seen.size() > 48) return null;
            for (int du = -1; du <= 1; du++) for (int dv = -1; dv <= 1; dv++) {
                var next = new Point(current.u + du, current.v + dv);
                if (!seen.contains(next) && frame.test(next.u, next.v)) {
                    seen.add(next);
                    queue.add(next);
                }
            }
        }
        var result = new Frame(plane, left, bottom, right, top);
        if (!result.valid()) return null;
        for (int u = left; u <= right; u++) for (int v = bottom; v <= top; v++) {
            boolean edgeX = u == left || u == right;
            boolean edgeY = v == bottom || v == top;
            if (edgeX && edgeY) continue;
            if ((edgeX || edgeY) != seen.contains(new Point(u, v))) return null;
        }
        return result;
    }

    private static Block relative(Block control, int plane, int u, int v) {
        return control.getRelative(plane == 1 ? 0 : u, plane == 2 ? 0 : v, plane == 0 ? 0 : plane == 1 ? u : v);
    }

    private static boolean loaded(Block block) {
        return block.getY() >= block.getWorld().getMinHeight() && block.getY() < block.getWorld().getMaxHeight()
                && block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    private Frame find(Block control, int plane) {
        return find(plane, (u, v) -> {
            if (plane != 2 && (control.getY() + v < control.getWorld().getMinHeight()
                    || control.getY() + v >= control.getWorld().getMaxHeight())) return false;
            var next = relative(control, plane, u, v);
            return loaded(next) && next.getType() == Material.SMOOTH_STONE
                    && UtilityBlocks.FRAME_ID.equals(blocks.idAt(next));
        });
    }

    private Frame previous(Block control) {
        int[] saved = control.getChunk().getPersistentDataContainer().get(key(control, "frame"), PersistentDataType.INTEGER_ARRAY);
        if (saved == null || saved.length != 5) return null;
        var frame = new Frame(saved[0], saved[1], saved[2], saved[3], saved[4]);
        return frame.valid() ? frame : null;
    }

    private String identity(Block control) {
        return control.getX() + "/" + control.getY() + "/" + control.getZ();
    }

    boolean segment(Block block) {
        return block.getType() == SEAL && block.getChunk().getPersistentDataContainer().has(key(block, "seal"));
    }

    private boolean owned(Block block, String owner) {
        return owner.equals(block.getChunk().getPersistentDataContainer().get(key(block, "seal"), PersistentDataType.STRING));
    }

    boolean canRemove(Block control) {
        var frame = previous(control);
        return frame == null || frame.interior(control).stream().allMatch(AirlockController::loaded);
    }

    void remove(Block control) {
        var frame = previous(control);
        if (frame != null) clear(control, frame);
        track(control, false);
        var data = control.getChunk().getPersistentDataContainer();
        for (String field : List.of("flags", "owner", "name", "frame")) data.remove(key(control, field));
    }

    private boolean clear(Block control, Frame frame) {
        var parts = frame.interior(control);
        if (!parts.stream().allMatch(AirlockController::loaded)) return false;
        String owner = identity(control);
        for (var block : parts) if (owned(block, owner)) {
            if (block.getType() == SEAL) block.setType(Material.AIR, false);
            block.getChunk().getPersistentDataContainer().remove(key(block, "seal"));
        }
        control.getChunk().getPersistentDataContainer().remove(key(control, "frame"));
        control.getWorld().playSound(control.getLocation(), Sound.BLOCK_IRON_DOOR_OPEN, 1, 1);
        return true;
    }

    private String update(Block control, int mode) {
        return update(control, mode, true);
    }

    private String update(Block control, int mode, boolean manual) {
        boolean seal = desired(control, mode);
        var old = previous(control);
        var frame = (mode & HORIZONTAL) != 0 ? find(control, 2) : find(control, 0);
        if (frame == null && (mode & HORIZONTAL) == 0) frame = find(control, 1);
        if (old != null && (!seal || !old.equals(frame)) && !clear(control, old)) return "气闸区块尚未全部加载。";
        if (frame == null) {
            if ((manual || automatic(control)) && blocks.setLegacyDoor(control, !seal)) {
                return seal ? "双格气闸已关闭。" : "双格气闸已开启。";
            }
            return "请检查门口是否有人，或检查多格框架方向与完整性。";
        }
        if (!seal) return "气闸已开启。";
        if (frame.equals(old)) return "气闸已密封。";
        var parts = frame.interior(control);
        if (parts.stream().anyMatch(b -> !loaded(b) || !b.getType().isAir()
                || !control.getWorld().getWorldBorder().isInside(b.getLocation()))) return "气闸内部有障碍，无法密封。";
        var box = BoundingBox.of(parts.getFirst(), parts.getLast());
        if (!control.getWorld().getNearbyEntities(box, e -> e instanceof LivingEntity || e instanceof Vehicle).isEmpty()) {
            return "门口有人或载具，暂缓关闭。";
        }
        String owner = identity(control);
        for (var block : parts) {
            block.setType(SEAL, false);
            block.getChunk().getPersistentDataContainer().set(key(block, "seal"), PersistentDataType.STRING, owner);
        }
        control.getChunk().getPersistentDataContainer().set(key(control, "frame"), PersistentDataType.INTEGER_ARRAY, frame.save());
        control.getWorld().playSound(control.getLocation(), Sound.BLOCK_IRON_DOOR_CLOSE, 1, 1);
        return "气闸已密封。";
    }
}
