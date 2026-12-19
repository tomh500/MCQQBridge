package top.luotiany1.dimensions;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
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

    private void install(NamespacedKey key, Recipe recipe, Plan plan) {
        if (!Bukkit.addRecipe(recipe)) throw new IllegalStateException("Cannot register " + key);
        registered.put(key, plan);
    }

    private ItemStack stack(String id, int amount) {
        return Character.isUpperCase(id.charAt(0)) ? new ItemStack(Material.valueOf(id), amount)
                : plugin.earthItem(id, amount);
    }

    private RecipeChoice choice(String id) {
        if (id.equals("WOOL")) {
            return new RecipeChoice.ExactChoice(EarthRecipeBook.COLORS.stream()
                    .map(color -> stack(color.toUpperCase(Locale.ROOT) + "_WOOL", 1)).toList());
        }
        return new RecipeChoice.ExactChoice(stack(id, 1));
    }

    private static String[] identify(DimensionPlugin plugin, ItemStack[] matrix, boolean anyWool) {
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
                String type = stack.getType().name();
                ids[i] = anyWool && type.endsWith("_WOOL") ? "WOOL" : type;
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
        String[] ids = identify(plugin, slots, false);
        Plan plan = ids == null ? null : EarthRecipeBook.machine(circuit, ids);
        return plan == null ? null : plugin.earthItem(plan.output(), plan.amount());
    }

    private boolean blocked(Recipe recipe, ItemStack[] matrix, org.bukkit.entity.HumanEntity player) {
        if (!(recipe instanceof Keyed keyed)) return false;
        Plan plan = registered.get(keyed.getKey());
        if (plan == null) return false;
        if (!DimensionPlugin.canPlay(player)) return true;
        String[] ids = identify(plugin, matrix, plan.inputs().contains("WOOL"));
        return ids == null || !plan.matches(ids);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void prepare(PrepareItemCraftEvent event) {
        if (blocked(event.getRecipe(), event.getInventory().getMatrix(), event.getView().getPlayer())) {
            event.getInventory().setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void craft(CraftItemEvent event) {
        if (blocked(event.getRecipe(), event.getInventory().getMatrix(), event.getWhoClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void automated(CrafterCraftEvent event) {
        if (event.getRecipe() instanceof Keyed keyed && registered.containsKey(keyed.getKey())) event.setCancelled(true);
    }

    @EventHandler
    public void disable(PluginDisableEvent event) {
        if (event.getPlugin() == plugin) registered.keySet().forEach(Bukkit::removeRecipe);
    }
}
