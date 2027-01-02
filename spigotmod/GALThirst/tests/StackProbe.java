import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionType;

/** Runs on the existing development server, without creating players or changing world state. */
public final class StackProbe {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    static Object call(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }
    public static void run(String report) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("GALThirst");
        Bukkit.getScheduler().runTask(plugin, () -> {
            try {
                verify(plugin);
                Files.writeString(Path.of(report), "PASS: catalog, all container states, old items, native waters, exact recipes, both hands and overflow\n");
            } catch (Throwable error) {
                try { Files.writeString(Path.of(report), "FAIL: " + error + "\n" + Arrays.toString(error.getStackTrace())); }
                catch (Exception ignored) { error.printStackTrace(); }
            }
        });
    }
    static ItemStack ceramic(Object plugin, String id, int purity, int servings) throws Exception {
        return (ItemStack) call(plugin, "ceramic", new Class<?>[]{String.class, int.class, int.class}, id, purity, servings);
    }
    static void verify(Object plugin) throws Exception {
        List<ItemStack> catalog = (List<ItemStack>) call(plugin, "catalogItems", new Class<?>[0]);
        for (ItemStack item : catalog) {
            String id = item.getItemMeta().getPersistentDataContainer().get(
                    new NamespacedKey("galthirst", "item_id"), org.bukkit.persistence.PersistentDataType.STRING);
            check(item.getMaxStackSize() == 64, "catalog stack " + id);
        }
        String json = new String((byte[]) call(plugin, "buildCatalog", new Class<?>[]{boolean.class}, true),
                java.nio.charset.StandardCharsets.UTF_8);
        check(!json.contains("\"max_stack\":1"), "client catalog must not force single items");
        var recipes = com.google.gson.JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("recipes");
        check(recipes.size() == 11, "incomplete SDK recipes");
        Set<String> filters = new HashSet<>();
        for (var row : recipes) {
            var recipe = row.getAsJsonObject();
            var output = recipe.getAsJsonObject("output").getAsJsonObject("pdc");
            if (output == null || !"sand_filter".equals(output.get("galthirst:item_id").getAsString())) continue;
            filters.add(recipe.get("id").getAsString());
            if (!"crafting_shaped".equals(recipe.get("type").getAsString())) continue;
            var grid = recipe.getAsJsonArray("inputs");
            check(grid.size() == 9, "filter grid");
            for (int i = 0; i < 9; i++) {
                var cell = grid.get(i).getAsJsonArray();
                if (i != 4 && i % 2 == 0) check(cell.size() == 0, "filter corner");
                else check(cell.get(0).getAsJsonObject().get("item").getAsString()
                        .equals(i == 4 ? "minecraft:string" : "minecraft:stick"), "filter slot " + i);
            }
        }
        check(filters.equals(Set.of("galthirst:sand_filter", "galthirst:restore_filter")), "filter recipes " + filters);
        for (String id : List.of("clay_bowl", "terracotta_bowl", "cup", "canteen")) {
            check(ceramic(plugin, id, -1, 0).getMaxStackSize() == 64, "empty " + id);
            if (id.equals("clay_bowl")) continue;
            for (int quality = 0; quality < 4; quality++) {
                for (int servings = 1; servings <= (id.equals("canteen") ? 5 : 1); servings++) {
                    ItemStack item = ceramic(plugin, id, quality, servings);
                    check(item.getMaxStackSize() == 64, "filled " + id);
                    ItemStack legacy = item.clone();
                    ItemMeta meta = legacy.getItemMeta();
                    meta.setMaxStackSize(1);
                    legacy.setItemMeta(meta);
                    call(plugin, "normalizeContainer", new Class<?>[]{ItemStack.class}, legacy);
                    check(legacy.isSimilar(item), "legacy migration preserves contents");
                }
            }
        }
        for (Material type : List.of(Material.POTION, Material.SPLASH_POTION, Material.LINGERING_POTION)) {
            ItemStack item = new ItemStack(type);
            PotionMeta meta = (PotionMeta) item.getItemMeta();
            meta.setBasePotionType(PotionType.WATER);
            item.setItemMeta(meta);
            call(plugin, "normalizeContainer", new Class<?>[]{ItemStack.class}, item);
            check(item.getMaxStackSize() == 64, "native water " + type);
            meta.setBasePotionType(PotionType.HEALING);
            meta.setMaxStackSize(null);
            item.setItemMeta(meta);
            check(!(boolean) call(plugin, "normalizeContainer", new Class<?>[]{ItemStack.class}, item), "leave other potions");
        }
        ItemStack bottle = (ItemStack) call(plugin, "bottle", new Class<?>[]{int.class}, 0);
        CookingRecipe<?> boil = (CookingRecipe<?>) Bukkit.getRecipe(new NamespacedKey("galthirst", "boil_water"));
        check(boil.getInputChoice().test(bottle), "boil stackable bottle");
        ItemStack vanilla = new ItemStack(Material.POTION);
        PotionMeta vanillaMeta = (PotionMeta) vanilla.getItemMeta();
        vanillaMeta.setBasePotionType(PotionType.WATER);
        vanilla.setItemMeta(vanillaMeta);
        check(boil.getInputChoice().test(vanilla), "boil old vanilla bottle");
        call(plugin, "normalizeContainer", new Class<?>[]{ItemStack.class}, vanilla);
        check(boil.getInputChoice().test(vanilla), "boil new vanilla bottle");
        ShapedRecipe cups = (ShapedRecipe) Bukkit.getRecipe(new NamespacedKey("galthirst", "cup"));
        check(cups.getResult().getAmount()==4, "cup yield");
        var cupGrid = java.util.stream.StreamSupport.stream(recipes.spliterator(),false)
                .map(row -> row.getAsJsonObject()).filter(row -> "galthirst:cup".equals(row.get("id").getAsString()))
                .findFirst().orElseThrow().getAsJsonArray("inputs");
        for (int i=0;i<9;i++) {
            var options = cupGrid.get(i).getAsJsonArray();
            if (i==0 || i==3 || i==4) check(options.size()>0 && options.get(0).getAsJsonObject().get("item").getAsString().endsWith("_planks"),"cup plank");
            else check(options.size()==0,"cup empty cell");
        }
        for (String kind : List.of("sand_filter", "charcoal_filter")) {
            ItemStack tool = ceramic(plugin, kind, -1, 0);
            for (int n = 0; n < (kind.equals("sand_filter") ? 8 : 16); n++) {
                for (String type : List.of("cup", "bottle")) {
                    ShapelessRecipe recipe = (ShapelessRecipe) Bukkit.getRecipe(new NamespacedKey("galthirst","filter_water_"+type));
                    ItemStack current = tool;
                    check(recipe.getChoiceList().stream().anyMatch(choice -> choice.test(current)), "filter wear " + n);
                }
                check(tool.getMaxStackSize()==64, "filter stack");
                tool = (ItemStack)call(plugin,"wear",new Class<?>[]{ItemStack.class},tool);
            }
            check(tool.isSimilar(ceramic(plugin, "dirty_filter", -1, 0)), "spent filter");
        }
        ItemStack full = ceramic(plugin, "canteen", 3, 5);
        ItemStack partial = ceramic(plugin, "canteen", 3, 4);
        check(!full.isSimilar(partial), "different serving counts stay separate");
        check(!full.isSimilar(ceramic(plugin, "canteen", 0, 5)), "different quality stays separate");
        for (EquipmentSlot hand : List.of(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND)) {
            for (int amount : new int[]{1, 64}) {
                for (boolean packed : new boolean[]{false, true}) {
                    Inventory bag = Bukkit.createInventory(null, 36);
                    if (packed) for (int slot = 0; slot < 36; slot++) bag.setItem(slot, new ItemStack(Material.STONE, 64));
                    int heldSlot = hand == EquipmentSlot.HAND ? 0 : 35;
                    ItemStack held = full.clone();
                    held.setAmount(amount);
                    bag.setItem(heldSlot, held);
                    List<ItemStack> dropped = new ArrayList<>();
                    PlayerInventory inventory = (PlayerInventory) Proxy.newProxyInstance(PlayerInventory.class.getClassLoader(),
                            new Class<?>[]{PlayerInventory.class}, (proxy, method, args) -> {
                        if (method.getName().equals("getItem") && args[0] instanceof EquipmentSlot) return bag.getItem(heldSlot);
                        if (method.getName().equals("setItem") && args[0] instanceof EquipmentSlot) {
                            bag.setItem(heldSlot, (ItemStack) args[1]); return null;
                        }
                        if (method.getName().equals("getItem")) return bag.getItem((Integer) args[0]);
                        if (method.getName().equals("setItem")) {
                            bag.setItem((Integer) args[0], (ItemStack) args[1]); return null;
                        }
                        return method.invoke(bag, args);
                    });
                    World world = (World) Proxy.newProxyInstance(World.class.getClassLoader(), new Class<?>[]{World.class},
                            (proxy, method, args) -> {
                                if (method.getName().equals("dropItemNaturally")) { dropped.add((ItemStack) args[1]); return null; }
                                throw new UnsupportedOperationException(method.getName());
                            });
                    Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                            (proxy, method, args) -> switch (method.getName()) {
                                case "getInventory" -> inventory;
                                case "getWorld" -> world;
                                case "getLocation" -> new Location(world, 0, 0, 0);
                                default -> throw new UnsupportedOperationException(method.getName());
                            });
                    call(plugin, "replaceOne", new Class<?>[]{Player.class, EquipmentSlot.class, ItemStack.class},
                            player, hand, partial.clone());
                    int remaining = 0, changed = 0;
                    for (ItemStack item : bag.getContents()) {
                        if (item != null && item.isSimilar(full)) remaining += item.getAmount();
                        if (item != null && item.isSimilar(partial)) changed += item.getAmount();
                    }
                    for (ItemStack item : dropped) if (item.isSimilar(partial)) changed += item.getAmount();
                    check(remaining == amount - 1 && changed == 1, "replace exactly one " + hand + "/" + amount + "/" + packed);
                }
            }
        }
    }
}
