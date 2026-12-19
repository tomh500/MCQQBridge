package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerRecipeBookClickEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.CraftingRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;

// Spigot's placement event is non-cancellable. Its native pass may stack distinct custom
// ingredients by carrier. Only repair our own exact recipes after that pass completes.
final class RecipeBookPlacement implements Listener {
    private final DimensionPlugin plugin;
    private final String namespace;
    private final Map<UUID, Object> pending = new HashMap<>();

    RecipeBookPlacement(DimensionPlugin plugin) {
        this.plugin = plugin;
        namespace = new NamespacedKey(plugin, "earth").getNamespace();
    }

    @EventHandler
    public void click(InventoryClickEvent event) { pending.remove(event.getWhoClicked().getUniqueId()); }

    @EventHandler
    public void drag(InventoryDragEvent event) { pending.remove(event.getWhoClicked().getUniqueId()); }

    @EventHandler
    public void close(InventoryCloseEvent event) { pending.remove(event.getPlayer().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void place(PlayerRecipeBookClickEvent event) {
        var player = event.getPlayer();
        UUID id = player.getUniqueId();
        pending.remove(id);
        if (!(event.getRecipe() instanceof CraftingRecipe recipe)
                || !recipe.getKey().getNamespace().equals(namespace)
                || player.getGameMode() == GameMode.SPECTATOR || !DimensionPlugin.canPlay(player)) return;
        var view = player.getOpenInventory();
        if (!(view.getTopInventory() instanceof CraftingInventory inventory)) return;
        var matrix = inventory.getMatrix();
        RecipeChoice[] slots = layout(recipe, matrix.length);
        if (slots == null) return;
        var types = new ArrayList<ItemStack>();
        var before = capture(types, matrix, player.getInventory().getStorageContents());
        var token = new Object();
        pending.put(id, token);
        boolean shift = event.isShiftClick();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!pending.remove(id, token) || !player.isOnline() || player.getOpenInventory() != view
                    || player.getGameMode() == GameMode.SPECTATOR || !DimensionPlugin.canPlay(player)) return;
            var current = capture(types, inventory.getMatrix(), player.getInventory().getStorageContents());
            if (!before.totals().equals(current.totals())) return;
            boolean[][] accepts = new boolean[slots.length][];
            for (int i = 0; i < slots.length; i++) {
                if (slots[i] == null) continue;
                accepts[i] = new boolean[types.size()];
                for (int t = 0; t < types.size(); t++) accepts[i][t] = slots[i].test(types.get(t));
            }
            int target = shift ? 99 : before.matchingCount(accepts) + 1;
            var placed = before.fill(accepts, target);
            if (placed == null) {
                // Native ghost recipes with an empty grid need no intervention.
                if (Arrays.stream(current.grid).allMatch(java.util.Objects::isNull)) return;
                placed = before;
            }
            if (current.matchingCount(accepts) >= placed.matchingCount(accepts)
                    && current.matchingCount(accepts) > 0) return;
            if (Arrays.equals(current.grid, placed.grid) || !current.totals().equals(placed.totals())) return;
            player.getInventory().setStorageContents(expand(types, placed.storage));
            inventory.setMatrix(expand(types, placed.grid));
            player.updateInventory();
        });
    }

    private static RecipeChoice[] layout(CraftingRecipe recipe, int size) {
        if (size != 4 && size != 9) return null;
        int width = size == 4 ? 2 : 3;
        var slots = new RecipeChoice[size];
        if (recipe instanceof ShapedRecipe shaped) {
            var rows = shaped.getShape();
            var choices = shaped.getChoiceMap();
            if (rows.length > width || rows[0].length() > width) return null;
            int offset = width == 3 ? (rows.length == 1 ? width : 0) + (rows[0].length() == 1 ? 1 : 0) : 0;
            for (int y = 0; y < rows.length; y++) {
                for (int x = 0; x < rows[y].length(); x++) slots[offset + y * width + x] = choices.get(rows[y].charAt(x));
            }
        } else if (recipe instanceof ShapelessRecipe shapeless) {
            var choices = shapeless.getChoiceList();
            if (choices.size() > size) return null;
            choices.toArray(slots);
        } else return null;
        for (var choice : slots) if (choice != null && !(choice instanceof RecipeChoice.ExactChoice)) return null;
        return slots;
    }

    private static State capture(List<ItemStack> types, ItemStack[] matrix, ItemStack[] storage) {
        return new State(group(types, matrix), group(types, storage));
    }

    private static Pile[] group(List<ItemStack> types, ItemStack[] items) {
        Pile[] result = new Pile[items.length];
        for (int i = 0; i < items.length; i++) {
            var item = items[i];
            if (item == null || item.getType().isAir() || item.getAmount() <= 0) continue;
            int type = 0;
            while (type < types.size() && !item.isSimilar(types.get(type))) type++;
            if (type == types.size()) {
                var copy = item.clone();
                copy.setAmount(1);
                types.add(copy);
            }
            result[i] = new Pile(type, item.getAmount(), item.getMaxStackSize());
        }
        return result;
    }

    private static ItemStack[] expand(List<ItemStack> types, Pile[] piles) {
        var items = new ItemStack[piles.length];
        for (int i = 0; i < piles.length; i++) {
            if (piles[i] == null) continue;
            items[i] = types.get(piles[i].type).clone();
            items[i].setAmount(piles[i].count);
        }
        return items;
    }

    record Pile(int type, int count, int limit) {
        Pile with(int amount) { return amount == 0 ? null : new Pile(type, amount, limit); }
    }

    record State(Pile[] grid, Pile[] storage) {
        Map<Integer, Integer> totals() {
            var totals = new HashMap<Integer, Integer>();
            for (var items : List.of(grid, storage))
                for (var item : items) if (item != null) totals.merge(item.type, item.count, Integer::sum);
            return totals;
        }

        int matchingCount(boolean[][] accepts) {
            int min = Integer.MAX_VALUE;
            for (int i = 0; i < grid.length; i++) {
                if ((grid[i] == null) != (accepts[i] == null)) return 0;
                if (grid[i] == null) continue;
                if (!accepts[i][grid[i].type]) return 0;
                min = Math.min(min, grid[i].count);
            }
            return min == Integer.MAX_VALUE ? 0 : min;
        }

        State fill(boolean[][] accepts, int target) {
            var totals = totals();
            int max = totals.values().stream().mapToInt(Integer::intValue).max().orElse(0);
            for (int n = Math.min(max, target); n > 0; n--) {
                var old = grid.clone();
                var bag = storage.clone();
                var result = new Pile[grid.length];
                var left = new HashMap<>(totals);
                // All supported choice sets are either identical or disjoint (wool, copper).
                for (int i = 0; i < grid.length; i++) {
                    if (accepts[i] == null) continue;
                    Pile chosen = take(old, bag, left, accepts[i], n);
                    if (chosen == null) break;
                    result[i] = chosen;
                }
                var planned = new State(result, bag);
                if (planned.matchingCount(accepts) != n) continue;
                for (var item : old) if (item != null && !returnToBag(bag, item)) return null;
                return planned;
            }
            return null;
        }

        private static Pile take(Pile[] old, Pile[] bag, Map<Integer, Integer> left, boolean[] accepts, int n) {
            Pile chosen = null;
            int remaining = n;
            for (var items : List.of(old, bag)) {
                for (int i = 0; i < items.length; i++) {
                    var item = items[i];
                    if (item == null || !accepts[item.type] || item.limit < n || left.get(item.type) < n) continue;
                    if (chosen == null) chosen = item;
                    if (chosen.type != item.type) continue;
                    int used = Math.min(remaining, item.count);
                    items[i] = item.with(item.count - used);
                    remaining -= used;
                    if (remaining == 0) {
                        left.merge(item.type, -n, Integer::sum);
                        return chosen.with(n);
                    }
                }
            }
            return null;
        }

        private static boolean returnToBag(Pile[] bag, Pile item) {
            int remaining = item.count;
            int free = -1;
            for (int i = 0; i < bag.length; i++) {
                if (bag[i] == null) {
                    if (free < 0) free = i;
                } else if (bag[i].type == item.type) {
                    int moved = Math.min(remaining, Math.max(0, item.limit - bag[i].count));
                    bag[i] = item.with(bag[i].count + moved);
                    remaining -= moved;
                    if (remaining == 0) return true;
                }
            }
            if (free < 0) return false;
            bag[free] = item.with(remaining);
            return true;
        }
    }
}
