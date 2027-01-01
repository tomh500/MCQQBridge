package top.luotiany1.dimensions;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Crafter;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import top.luotiany1.dimensions.EarthRecipeBook.Plan;

final class EarthRecipes implements Listener {
    private final DimensionPlugin plugin;
    private final Map<NamespacedKey, Plan> registered = new HashMap<>();

    EarthRecipes(DimensionPlugin plugin) {
        this.plugin = plugin;
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getPluginManager().registerEvents(new RecipeBookPlacement(plugin), plugin);
        Map<String, Integer> variants = new HashMap<>();
        for (Plan plan : EarthRecipeBook.TABLE) {
            String name = plan.output().toLowerCase(Locale.ROOT);
            int variant = variants.merge(name, 1, Integer::sum);
            NamespacedKey key = new NamespacedKey(plugin, "earth/" + name + (variant == 1 ? "" : "_" + variant));
            ItemStack result = stack(plan.output(), plan.amount());
            if (plan.shape().isEmpty()) {
                var recipe = new ShapelessRecipe(key, result);
                for (String id : plan.inputs()) recipe.addIngredient(choice(id));
                install(key, recipe, plan);
            } else {
                var recipe = new ShapedRecipe(key, result);
                recipe.shape(plan.shape().replace('.', ' ').split("/"));
                for (int i = 0; i < plan.inputs().size(); i++) {
                    recipe.setIngredient((char) ('A' + i), choice(plan.inputs().get(i)));
                }
                install(key, recipe, plan);
            }
        }
        for (Plan plan : EarthRecipeBook.FURNACE) {
            String id = plan.inputs().getFirst();
            NamespacedKey key = new NamespacedKey(plugin, "earth/smelt_" + id);
            float xp = id.equals("legacy_meteor_throwable") ? 0.1f : 1f;
            install(key, new FurnaceRecipe(key, stack(plan.output(), plan.amount()), choice(id), xp, 200), plan);
        }
    }

    void discover(org.bukkit.entity.Player player) {
        player.discoverRecipes(registered.keySet());
    }

    private void install(NamespacedKey key, Recipe recipe, Plan plan) {
        if (!Bukkit.addRecipe(recipe)) throw new IllegalStateException("Cannot register " + key);
        registered.put(key, plan);
    }

    private ItemStack stack(String id, int amount) {
        return Character.isUpperCase(id.charAt(0)) ? new ItemStack(Material.valueOf(id), amount)
                : plugin.earthItem(id, amount);
    }

    private RecipeChoice choice(String id) {
        if (id.equals("COPPER_INGOT")) {
            return new RecipeChoice.ExactChoice(stack(id, 1), stack("legacy_ingot_copper", 1));
        }
        if (id.equals("WOOL")) {
            return new RecipeChoice.ExactChoice(EarthRecipeBook.COLORS.stream()
                    .map(color -> stack(color.toUpperCase(Locale.ROOT) + "_WOOL", 1)).toList());
        }
        return new RecipeChoice.ExactChoice(stack(id, 1));
    }

    private static String[] identify(DimensionPlugin plugin, ItemStack[] matrix) {
        String[] ids = new String[matrix.length];
        for (int i = 0; i < matrix.length; i++) {
            ItemStack stack = matrix[i];
            if (stack == null || stack.getType().isAir()) continue;
            String id = plugin.earthId(stack);
            if (id != null) {
                if (!stack.isSimilar(plugin.earthItem(id, 1))) return null;
                ids[i] = id;
            } else {
                if (stack.hasItemMeta()) return null;
                ids[i] = stack.getType().name();
            }
        }
        return ids;
    }

    static ItemStack compress(DimensionPlugin plugin, ItemStack[] grid) {
        return process(plugin, grid, false);
    }

    static ItemStack fabricate(DimensionPlugin plugin, ItemStack[] slots) {
        return process(plugin, slots, true);
    }

    private static ItemStack process(DimensionPlugin plugin, ItemStack[] slots, boolean circuit) {
        if (slots.length != (circuit ? 5 : 9)) return null;
        String[] ids = identify(plugin, slots);
        Plan plan = ids == null ? null : EarthRecipeBook.machine(circuit, ids);
        return plan == null ? null : plugin.earthItem(plan.output(), plan.amount());
    }

    private boolean tagged(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return false;
        var meta = stack.getItemMeta();
        return meta.getPersistentDataContainer().getKeys().stream()
                .anyMatch(key -> key.getNamespace().equals("shenggaladimensions"));
    }

    private boolean usesCarrier(ItemStack[] matrix) {
        for (ItemStack item : matrix) if (tagged(item)) return true;
        return false;
    }

    // Vanilla may choose a carrier recipe first, e.g. three smooth stone blocks for a slab.
    private Plan resolve(Recipe recipe, ItemStack[] matrix, org.bukkit.entity.HumanEntity player) {
        if (!DimensionPlugin.canPlay(player)) return null;
        Plan plan = recipe instanceof Keyed keyed ? registered.get(keyed.getKey()) : null;
        String[] ids = identify(plugin, matrix);
        if (ids == null) return null;
        if (plan != null) return plan.matches(ids) ? plan : null;
        return EarthRecipeBook.lookup(ids);
    }

    private boolean managed(Recipe recipe, ItemStack[] matrix) {
        if (!(recipe instanceof Keyed keyed)) return recipe != null && usesCarrier(matrix);
        if (registered.containsKey(keyed.getKey())) return true;
        return keyed.getKey().getNamespace().equals(NamespacedKey.MINECRAFT) && usesCarrier(matrix);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void prepare(PrepareItemCraftEvent event) {
        var inventory = event.getInventory();
        if (!managed(event.getRecipe(), inventory.getMatrix())) return;
        var plan = resolve(event.getRecipe(), inventory.getMatrix(), event.getView().getPlayer());
        if (plan == null) inventory.setResult(null);
        else if (inventory.getResult() != null) inventory.setResult(stack(plan.output(), plan.amount()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void craft(CraftItemEvent event) {
        var matrix = event.getInventory().getMatrix();
        if (!managed(event.getRecipe(), matrix)) return;
        var plan = resolve(event.getRecipe(), matrix, event.getWhoClicked());
        if (plan == null || !stack(plan.output(), plan.amount()).equals(event.getCurrentItem())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void automated(CrafterCraftEvent event) {
        if (registered.containsKey(event.getRecipe().getKey())
                || (event.getBlock().getState() instanceof Crafter crafter && usesCarrier(crafter.getInventory().getContents()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void smelt(FurnaceSmeltEvent event) {
        if (tagged(event.getSource()) && !tagged(event.getResult())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void stonecut(InventoryClickEvent event) {
        if (event.getInventory().getType() == InventoryType.STONECUTTER
                && event.getSlotType() == InventoryType.SlotType.RESULT && tagged(event.getInventory().getItem(0))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void disable(PluginDisableEvent event) {
        if (event.getPlugin() == plugin) registered.keySet().forEach(Bukkit::removeRecipe);
    }
}
