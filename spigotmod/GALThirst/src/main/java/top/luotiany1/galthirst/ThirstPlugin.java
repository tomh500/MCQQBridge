package top.luotiany1.galthirst;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import com.google.gson.Gson;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.Keyed;
import org.bukkit.block.data.Levelled;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.CauldronLevelChangeEvent;
import org.bukkit.event.entity.EntityExhaustionEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.util.RayTraceResult;
import top.luotiany1.mcqq.crossplay.GalApi;
import top.luotiany1.mcqq.crossplay.GalMenu;
import top.luotiany1.mcqq.crossplay.SpigotMasterGAL;

public final class ThirstPlugin extends JavaPlugin implements Listener {
    private static final int FULL = 20;
    private static final int CONTAINER_STACK_SIZE = 64;
    private static final int CANTEEN_SERVINGS = 5;
    private static final int EXHAUSTION_STEP = 20000;
    private static final java.util.Set<String> ARID_BIOMES = java.util.Set.of("desert", "badlands", "eroded_badlands",
            "wooded_badlands", "savanna", "savanna_plateau", "windswept_savanna");
    private static final int[] NAUSEA = {10, 3, 0, 0};
    private static final int[] POISON = {2, 0, 0, 0};
    private static final String[] QUALITY = {"污水", "微浊水", "可饮用水", "净化水"};
    private static final String[] QUALITY_ID = {"dirty", "slightly_dirty", "acceptable", "purified"};
    private static final String STATE_ACTION = "galthirst:state";
    private static final String HUD_ACTION = "galthirst:hud";
    private static final Map<String, String> HUD_SPRITES = Map.of("full", "galthirst:hud/full",
            "half", "galthirst:hud/half", "empty", "galthirst:hud/empty", "marker", "galthirst:hud/reserve");
    private static final Gson JSON = new Gson();
    private NamespacedKey stateKey;
    private NamespacedKey disabledKey;
    private NamespacedKey toggleAfterKey;
    private NamespacedKey purityKey;
    private NamespacedKey itemKey;
    private NamespacedKey servingsKey;
    private NamespacedKey filterUsesKey;
    private final List<NamespacedKey> recipes = new ArrayList<>();
    private byte[] catalog;
    private SpigotMasterGAL bridge;
    private GalApi<Player> api;
    private MasterHooks hooks;
    private record RegenRate(int original, int applied) {}
    private final Map<java.util.UUID, RegenRate> regenRates = new java.util.HashMap<>();
    private final Map<java.util.UUID, Integer> blockedRegenTicks = new java.util.HashMap<>();

    @Override
    public void onEnable() {
        stateKey = new NamespacedKey(this, "hydration");
        disabledKey = key("disabled");
        toggleAfterKey = key("toggle_after");
        purityKey = new NamespacedKey(this, "purity");
        itemKey = new NamespacedKey(this, "item_id");
        servingsKey = new NamespacedKey(this, "servings");
        filterUsesKey = key("filter_uses");
        var master = getServer().getPluginManager().getPlugin("SpigotMaster");
        if (master == null) master = getServer().getPluginManager().getPlugin("SpigotMasterGAL");
        if (!(master instanceof SpigotMasterGAL compatible)) {
            throw new IllegalStateException("SpigotMaster is required (legacy SpigotMasterGAL is also supported)");
        }
        bridge = compatible;
        api = bridge.api();
        hooks = new MasterHooks(api);
        registerRecipes();
        catalog = buildCatalog(false);
        byte[] clientCatalog = buildCatalog(true);
        if (getConfig().getBoolean("testing.export-catalog", false)) {
            try {
                java.nio.file.Files.write(getDataFolder().toPath().resolve("catalog.json"), clientCatalog);
            } catch (java.io.IOException error) {
                getLogger().warning("Cannot export catalog: " + error.getMessage());
            }
        }
        var templates = new java.util.LinkedHashMap<String, ItemStack>();
        for (ItemStack item : catalogItems()) templates.put(item.getItemMeta().getItemModel().toString(), item);
        bridge.items().register(this, templates, stack -> {
            var meta = stack.getItemMeta();
            return meta != null && meta.hasItemModel() ? meta.getItemModel().toString() : null;
        });
        hooks.request(STATE_ACTION, (player, payload) -> payload.length == 0 ? snapshot(player) : null);
        hooks.request("galthirst:catalog", (player, payload) -> payload.length == 0 ? catalog.clone() : null);
        if (bridge.sdk().enabled())
            bridge.sdk().content().onReadyCatalog(clientCatalog, buildCatalog(true, true),
                    player -> isEnabled() && player.isOnline());
        api.onReady(player -> { if (isEnabled()) publish(player); });
        hooks.capture();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getOnlinePlayers().forEach(this::updateRegeneration);
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    @Override
    public void onDisable() {
        getServer().getOnlinePlayers().forEach(this::restoreRegeneration);
        blockedRegenTicks.clear();
        if (hooks != null) hooks.close();
        recipes.forEach(getServer()::removeRecipe);
        recipes.clear();
    }

    private void registerRecipes() {
        ItemStack vanillaWater = new ItemStack(Material.POTION);
        PotionMeta meta = (PotionMeta) vanillaWater.getItemMeta();
        meta.setBasePotionType(PotionType.WATER);
        vanillaWater.setItemMeta(meta);
        ItemStack stackableWater = vanillaWater.clone();
        normalizeContainer(stackableWater);
        RecipeChoice water = new RecipeChoice.ExactChoice(vanillaWater, stackableWater,
                bottle(0), bottle(1), bottle(2));
        add(new FurnaceRecipe(key("boil_water"), bottle(3), water, 0, 200));
        add(new CampfireRecipe(key("campfire_water"), bottle(3), water, 0, 600));
        add(new ShapelessRecipe(key("clay_bowl"), ceramic("clay_bowl", -1, 0))
                .addIngredient(3, Material.CLAY_BALL));
        add(new FurnaceRecipe(key("terracotta_bowl"), ceramic("terracotta_bowl", -1, 0),
                new RecipeChoice.ExactChoice(ceramic("clay_bowl", -1, 0)), 0, 200));
        add(new ShapedRecipe(key("canteen"), ceramic("canteen", -1, 0))
                .shape("L L", " L ").setIngredient('L', Material.LEATHER));
        ItemStack cups = ceramic("cup", -1, 0);
        cups.setAmount(4);
        add(new ShapedRecipe(key("cup"), cups)
                .shape("P ", "PP").setIngredient('P', new RecipeChoice.MaterialChoice(Tag.PLANKS)));
        add(filterRecipe("sand_filter", Material.STRING));
        add(filterRecipe("charcoal_filter", Material.CHARCOAL));
        add(new ShapelessRecipe(key("restore_filter"), ceramic("sand_filter", -1, 0))
                .addIngredient(Material.STRING)
                .addIngredient(new RecipeChoice.ExactChoice(ceramic("dirty_filter", -1, 0))));
        List<ItemStack> filters = new ArrayList<>();
        for (String id : List.of("sand_filter", "charcoal_filter")) {
            for (int used = 0; used < filterLife(id); used++) filters.add(filterItem(id, used));
        }
        var usableFilters = new RecipeChoice.ExactChoice(filters);
        add(new ShapelessRecipe(key("filter_water_bottle"), bottle(3))
                .addIngredient(water).addIngredient(usableFilters));
        var filledCups = new RecipeChoice.ExactChoice(
                ceramic("cup", 0, 1), ceramic("cup", 1, 1), ceramic("cup", 2, 1));
        add(new ShapelessRecipe(key("filter_water_cup"), ceramic("cup", 3, 1))
                .addIngredient(filledCups).addIngredient(usableFilters));
    }

    private ShapedRecipe filterRecipe(String id, Material center) {
        return new ShapedRecipe(key(id), ceramic(id, -1, 0)).shape(" S ", "SCS", " S ")
                .setIngredient('S', Material.STICK).setIngredient('C', center);
    }

    private NamespacedKey key(String id) {
        return new NamespacedKey(this, id);
    }

    private <T extends Recipe & Keyed> void add(T recipe) {
        if (!getServer().addRecipe(recipe)) {
            throw new IllegalStateException("Could not register " + recipe.getKey());
        }
        recipes.add(recipe.getKey());
    }

    private byte[] buildCatalog(boolean client) {
        return buildCatalog(client, !client);
    }

    private byte[] buildCatalog(boolean client, boolean legacy) {
        List<Map<String, Object>> entries = new ArrayList<>();
        for (NamespacedKey id : recipes) {
            Recipe recipe = Objects.requireNonNull(getServer().getRecipe(id), id.toString());
            if (legacy && (recipe instanceof ShapedRecipe || id.getKey().startsWith("filter_water_"))) {
                continue;
            }
            List<RecipeChoice> choices;
            String type;
            int ticks = 0;
            if (recipe instanceof CookingRecipe<?> cooking) {
                choices = List.of(cooking.getInputChoice());
                type = cooking instanceof CampfireRecipe ? "campfire" : "smelting";
                ticks = cooking.getCookingTime();
            } else if (recipe instanceof ShapedRecipe shaped) {
                type = "crafting_shaped";
                choices = new ArrayList<>(9);
                var pattern = shaped.getShape();
                var keys = shaped.getChoiceMap();
                for (int row = 0; row < 3; row++) {
                    for (int column = 0; column < 3; column++) {
                        choices.add(row < pattern.length && column < pattern[row].length()
                                ? keys.get(pattern[row].charAt(column)) : null);
                    }
                }
            } else if (recipe instanceof ShapelessRecipe shapeless) {
                choices = shapeless.getChoiceList();
                type = "crafting_shapeless";
            } else {
                throw new IllegalStateException("Unsupported catalog recipe " + id);
            }
            var inputs = choices.stream().map(choice -> describeChoice(choice, client)).toList();
            var output = describe(recipe.getResult(), client);
            entries.add(client ? Map.of("id", id.toString(), "type", type, "ticks", ticks, "label", switch (type) {
                case "smelting" -> "熔炉 · " + ticks / 20 + " 秒";
                case "campfire" -> "营火 · " + ticks / 20 + " 秒";
                case "crafting_shaped" -> "工作台 · 有序";
                default -> "工作台 · 无序";
            }, "inputs", inputs, "output", output) : Map.of("id", id.toString(), "type", type, "ticks", ticks,
                    "inputs", inputs, "output", output));
        }
        var items = catalogItems().stream().map(item -> describe(item, client)).toList();
        byte[] bytes = JSON.toJson(Map.of("version", 1, "namespace", "galthirst", "items", items, "recipes", entries))
                .getBytes(StandardCharsets.UTF_8);
        if (legacy && bytes.length > 8192) {
            throw new IllegalStateException("Legacy GAL recipe catalog exceeds 8 KiB");
        }
        getLogger().info("Verified " + entries.size() + " registered recipes, " + (legacy ? "legacy catalog " : "client SDK catalog ")
                + bytes.length + " bytes");
        return bytes;
    }

    private List<ItemStack> catalogItems() {
        List<ItemStack> items = new ArrayList<>();
        for (int purity = 0; purity <= 3; purity++) {
            items.add(bottle(purity));
            items.add(ceramic("terracotta_bowl", purity, 1));
            items.add(ceramic("cup", purity, 1));
            items.add(ceramic("canteen", purity, CANTEEN_SERVINGS));
        }
        for (String id : List.of("clay_bowl", "terracotta_bowl", "cup", "canteen", "sand_filter", "charcoal_filter", "dirty_filter")) {
            items.add(ceramic(id, -1, 0));
        }
        return items;
    }

    private List<Map<String, Object>> describeChoice(RecipeChoice choice, boolean client) {
        if (choice == null) return List.of();
        if (choice instanceof RecipeChoice.ExactChoice exact) {
            // Wear variants have the same recipe viewer identity.
            return exact.getChoices().stream().map(item -> describe(item, client)).distinct().toList();
        }
        return ((RecipeChoice.MaterialChoice) choice).getChoices().stream()
                .map(material -> describe(new ItemStack(material), client)).toList();
    }

    private Map<String, Object> describe(ItemStack item, boolean client) {
        var data = new java.util.LinkedHashMap<String, Object>();
        data.put("item", item.getType().getKey().toString());
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof PotionMeta potion && potion.getBasePotionType() == PotionType.WATER) {
            data.put("potion", "minecraft:water");
        }
        if (meta != null && meta.hasItemModel()) {
            data.put("id", meta.getItemModel().toString());
            data.put("name", ChatColor.stripColor(meta.getDisplayName()));
            data.put("name_color", "aqua");
            var tags = meta.getPersistentDataContainer();
            var identity = tags.get(itemKey, PersistentDataType.STRING);
            Integer purity = tags.get(purityKey, PersistentDataType.INTEGER);
            Integer servings = tags.get(servingsKey, PersistentDataType.INTEGER);
            if (client) {
                Map<String, Object> persistent = new java.util.LinkedHashMap<>();
                persistent.put(itemKey.toString(), identity);
                if (purity != null) persistent.put(purityKey.toString(), purity);
                if (servings != null) persistent.put(servingsKey.toString(), servings);
                data.put("pdc", persistent);
            } else {
                data.put("tag", identity);
                if (purity != null) data.put("purity", purity);
                if (servings != null) data.put("servings", servings);
            }
        }
        if (meta != null && meta.hasMaxStackSize()) data.put("max_stack", meta.getMaxStackSize());
        if (item.getAmount() != 1) {
            data.put("count", item.getAmount());
        }
        return data;
    }

    record Hydration(int thirst, int reserve, int exhaustion) {
        Hydration spend(int millipoints) {
            int total = exhaustion + millipoints;
            int spent = total / EXHAUSTION_STEP;
            return new Hydration(Math.max(0, thirst - Math.max(0, spent - reserve)),
                    Math.max(0, reserve - spent), total % EXHAUSTION_STEP);
        }

        Hydration restore(int amount, int reserveGain) {
            int restored = Math.min(FULL, thirst + amount);
            return new Hydration(restored, Math.min(restored, reserve + reserveGain), exhaustion);
        }
    }

    private boolean disabled(Player player) {
        return player.getPersistentDataContainer().has(disabledKey, PersistentDataType.BYTE);
    }

    private Hydration read(Player player) {
        int[] saved = player.getPersistentDataContainer().get(stateKey, PersistentDataType.INTEGER_ARRAY);
        if (saved == null || saved.length != 3) {
            return new Hydration(FULL, 5, 0);
        }
        int thirst = Math.clamp(saved[0], 0, FULL);
        return new Hydration(thirst, Math.clamp(saved[1], 0, thirst), Math.clamp(saved[2], 0, EXHAUSTION_STEP - 1));
    }

    private void write(Player player, Hydration state) {
        player.getPersistentDataContainer().set(stateKey, PersistentDataType.INTEGER_ARRAY,
                new int[]{state.thirst(), state.reserve(), state.exhaustion()});
        updateRegeneration(player);
    }

    private boolean active(Player player) {
        return !disabled(player) && !player.isDead() && (player.getGameMode() == GameMode.SURVIVAL
                || player.getGameMode() == GameMode.ADVENTURE);
    }

    private byte[] snapshot(Player player) {
        Hydration state = read(player);
        String json = String.format(java.util.Locale.ROOT,
                "{\"active\":%b,\"thirst\":%d,\"max\":%d,\"reserve\":%d}",
                active(player), state.thirst(), FULL, state.reserve());
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private void publish(Player player) {
        byte[] state = snapshot(player);
        api.sendEvent(player, STATE_ACTION, state);
        api.sendEvent(player, HUD_ACTION, state);
        var hud = bridge.sdk().content();
        if (hud.supportsStatus(player)) {
            if (!active(player)) hud.hide(player, "galthirst:water");
            else {
                Hydration water = read(player);
                hud.row(player, "galthirst:water", 10, water.thirst(), water.reserve(), HUD_SPRITES);
            }
        }
    }

    private void showBar(Player player) {
        if (!active(player)) return;
        if (bridge.sdk().content().supportsStatus(player) || api.canSendEvent(player, HUD_ACTION)) {
            return;
        }
        int thirst = read(player).thirst();
        String bar = "§b" + "◆".repeat((thirst + 1) / 2) + "§8" + "◇".repeat((FULL - thirst) / 2);
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                TextComponent.fromLegacyText(bar + " §f" + thirst + "/" + FULL));
    }

    private void tick() {
        for (Player player : getServer().getOnlinePlayers()) {
            normalizeInventory(player.getInventory());
            normalizeInventory(player.getOpenInventory().getTopInventory());
            ItemStack cursor = player.getItemOnCursor();
            if (normalizeContainer(cursor)) player.setItemOnCursor(cursor);
            updateRegeneration(player);
            if (!active(player) || afk(player)) {
                showBar(player);
                publish(player);
                continue;
            }
            Difficulty difficulty = player.getWorld().getDifficulty();
            Location location = player.getLocation();
            World world = player.getWorld();
            boolean drinkingRain = location.getPitch() <= -80 && world.hasStorm()
                    && location.getBlock().getTemperature() >= 0.15
                    && world.getHighestBlockAt(location, HeightMap.MOTION_BLOCKING).getY() < location.getBlockY();
            if (difficulty == Difficulty.PEACEFUL || drinkingRain) {
                Hydration state = read(player);
                int thirst = Math.min(FULL, state.thirst() + 1);
                int reserve = Math.min(thirst, state.reserve() + (drinkingRain ? 1 : 0));
                int exhaustion = difficulty == Difficulty.PEACEFUL ? 0 : state.exhaustion();
                write(player, new Hydration(thirst, reserve, exhaustion));
            }
            if (difficulty != Difficulty.PEACEFUL) {
                if (player.hasPotionEffect(PotionEffectType.NAUSEA)) {
                    exhaust(player, 0.3);
                }
                if (read(player).thirst() == 0 && player.getHealth() > 10 && player.getTicksLived() % 200 < 20) {
                    player.damage(1, DamageSource.builder(DamageType.DRY_OUT).build());
                }
            }
            if (active(player)) {
                if (player.isSprinting() && read(player).thirst() <= 2) player.setSprinting(false);
                showBar(player);
            }
            publish(player);
        }
    }

    private boolean normalizeContainer(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        Material type = item.getType();
        if (type != Material.BRICK && type != Material.POTION
                && type != Material.SPLASH_POTION && type != Material.LINGERING_POTION) return false;
        ItemMeta meta = item.getItemMeta();
        String id = meta == null ? null : meta.getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        if (("sand_filter".equals(id) || "charcoal_filter".equals(id)) && meta.hasMaxStackSize()
                && meta.getMaxStackSize() == 1) {
            int used = meta.getPersistentDataContainer().getOrDefault(filterUsesKey, PersistentDataType.INTEGER, 0);
            item.setItemMeta(filterItem(id, used).getItemMeta());
            return true;
        }
        boolean water = meta instanceof PotionMeta potion && potion.getBasePotionType() == PotionType.WATER;
        if (!water && !List.of("water_bottle", "clay_bowl", "terracotta_bowl", "cup", "canteen")
                .contains(id == null ? "" : id)) return false;
        if (meta.hasMaxStackSize() && meta.getMaxStackSize() == CONTAINER_STACK_SIZE) return false;
        meta.setMaxStackSize(CONTAINER_STACK_SIZE);
        item.setItemMeta(meta);
        return true;
    }

    private void normalizeInventory(Inventory inventory) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (normalizeContainer(item)) inventory.setItem(slot, item);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        normalizeInventory(event.getInventory());
        normalizeInventory(event.getPlayer().getInventory());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        // Apply after the vanilla transaction, which can overwrite slot changes during the event.
        getServer().getScheduler().runTask(this, () -> {
            normalizeInventory(event.getView().getTopInventory());
            normalizeInventory(event.getWhoClicked().getInventory());
            ItemStack cursor = event.getWhoClicked().getItemOnCursor();
            if (normalizeContainer(cursor)) event.getWhoClicked().setItemOnCursor(cursor);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        ItemStack item = event.getEntity().getItemStack();
        if (normalizeContainer(item)) event.getEntity().setItemStack(item);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        ItemStack item = event.getItem().getItemStack();
        if (normalizeContainer(item)) event.getItem().setItemStack(item);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExhaustion(EntityExhaustionEvent event) {
        if (event.getEntity() instanceof Player player && active(player)) {
            exhaust(player, event.getExhaustion());
        }
    }

    private boolean afk(Player player) {
        var essentials = getServer().getPluginManager().getPlugin("Essentials");
        if (essentials == null || !essentials.isEnabled()) return false;
        try {
            Object user = essentials.getClass().getMethod("getUser", Player.class).invoke(essentials, player);
            return (boolean) user.getClass().getMethod("isAfk").invoke(user);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot read Essentials AFK status", failure);
        }
    }

    private void exhaust(Player player, double amount) {
        if (afk(player) || player.getWorld().getDifficulty() == Difficulty.PEACEFUL || amount <= 0 || !Double.isFinite(amount)) {
            return;
        }
        Hydration state = read(player);
        double multiplier = player.getWorld().getEnvironment() == World.Environment.NETHER ? 1.8 : 1.2;
        if (player.getWorld().getTime() >= 13000) {
            multiplier *= 0.9;
        }
        NamespacedKey biome = player.getLocation().getBlock().getBiome().getKey();
        boolean onLand = !player.isInWater();
        if (onLand && biome.equals(NamespacedKey.minecraft("desert"))) {
            multiplier *= 1.25;
        }
        multiplier *= consumptionScale(biome, onLand);
        if (player.hasPotionEffect(PotionEffectType.FIRE_RESISTANCE)) {
            multiplier *= 0.5;
        }
        write(player, state.spend((int) Math.round(Math.min(80, amount * multiplier) * 1000)));
    }

    static double consumptionScale(NamespacedKey biome, boolean onLand) {
        return 1.60 * (onLand && biome.getNamespace().equals(NamespacedKey.MINECRAFT) && ARID_BIOMES.contains(biome.getKey())
                ? 1.45 : 1.0);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSprint(PlayerToggleSprintEvent event) {
        if (event.isSprinting() && active(event.getPlayer()) && read(event.getPlayer()).thirst() <= 2) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRegen(EntityRegainHealthEvent event) {
        if (event.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
                && event.getEntity() instanceof Player player && active(player)
                && read(player).thirst() < 4) {
            event.setCancelled(true);
            blockedRegenTicks.put(player.getUniqueId(), player.getTicksLived());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRegenExhaustion(EntityExhaustionEvent event) {
        if (event.getExhaustionReason() != EntityExhaustionEvent.ExhaustionReason.REGEN
                || !(event.getEntity() instanceof Player player)) return;
        Integer blockedTick = blockedRegenTicks.remove(player.getUniqueId());
        // The core charges food exhaustion even when its preceding heal was cancelled.
        if (blockedTick != null && blockedTick == player.getTicksLived()) event.setCancelled(true);
    }

    private void updateRegeneration(Player player) {
        Hydration water = read(player);
        if (!active(player) || water.thirst() == FULL && water.reserve() > 0) {
            restoreRegeneration(player);
            return;
        }
        RegenRate previous = regenRates.get(player.getUniqueId());
        int current = player.getSaturatedRegenRate();
        int original = previous != null && current == previous.applied() ? previous.original() : current;
        int applied = Math.max(original, player.getUnsaturatedRegenRate());
        regenRates.put(player.getUniqueId(), new RegenRate(original, applied));
        player.setSaturatedRegenRate(applied);
    }

    private void restoreRegeneration(Player player) {
        RegenRate previous = regenRates.remove(player.getUniqueId());
        if (previous != null && player.getSaturatedRegenRate() == previous.applied()) {
            player.setSaturatedRegenRate(previous.original());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        updateRegeneration(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        restoreRegeneration(event.getPlayer());
        blockedRegenTicks.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        if (!disabled(event.getPlayer())) write(event.getPlayer(), new Hydration(FULL, 5, 0));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCollect(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        Action action = event.getAction();
        ItemStack held = event.getItem();
        EquipmentSlot hand = event.getHand();
        if (!active(player) || hand == null
                || (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK)
                || held == null || event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        String container = identity(held);
        ItemStack offhand = player.getInventory().getItemInOffHand();
        boolean reusable = "terracotta_bowl".equals(container) || "cup".equals(container) || "canteen".equals(container);
        int servings = reusable ? held.getItemMeta().getPersistentDataContainer()
                .getOrDefault(servingsKey, PersistentDataType.INTEGER, 0) : 0;
        boolean waterBottle = held.getType() == Material.POTION && held.getItemMeta() instanceof PotionMeta potion
                && potion.getBasePotionType() == PotionType.WATER;
        String filter = identity(offhand);
        boolean charcoal = "charcoal_filter".equals(filter);
        if (hand == EquipmentSlot.HAND && player.isSneaking()
                && (waterBottle || servings > 0) && (charcoal || "sand_filter".equals(filter))) {
            event.setCancelled(true);
            int purity = purity(held.getItemMeta(), 0);
            if (purity < 3) {
                int improved = 3;
                replaceOne(player, hand, waterBottle ? bottle(improved) : ceramic(container, improved, servings));
                useFilter(player, offhand);
            }
            return;
        }
        if (servings > 0) {
            event.setCancelled(true);
            int purity = purity(held.getItemMeta(), 0);
            replaceOne(player, hand, ceramic(container, servings == 1 ? -1 : purity, servings - 1));
            player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1, 1);
            drinkWater(player, purity, "canteen".equals(container) ? 6 : 8);
            return;
        }
        if (!reusable && held.getType() != Material.GLASS_BOTTLE) {
            return;
        }
        RayTraceResult hit = player.rayTraceBlocks(4.5, FluidCollisionMode.ALWAYS);
        Block water = hit == null ? null : hit.getHitBlock();
        if (water == null || (water.getType() != Material.WATER && water.getType() != Material.WATER_CAULDRON)) {
            return;
        }
        int purity = water.getY() >= 100 || water.getY() <= 48 ? 1 : 0;
        if (water.getType() == Material.WATER_CAULDRON) {
            if (action == Action.RIGHT_CLICK_BLOCK && event.useInteractedBlock() == Event.Result.DENY) {
                event.setCancelled(true);
                return;
            }
            Levelled level = (Levelled) water.getBlockData();
            // Vanilla cauldrons cannot store bottle components. Treat their output as untreated.
            purity = 0;
            BlockState replacement = water.getState();
            if (level.getLevel() == 1) {
                replacement.setType(Material.CAULDRON);
            } else {
                level.setLevel(level.getLevel() - 1);
                replacement.setBlockData(level);
            }
            var change = new CauldronLevelChangeEvent(water, player,
                    CauldronLevelChangeEvent.ChangeReason.BOTTLE_FILL, replacement);
            ItemStack expectedHand = held.clone();
            int expectedLevel = ((Levelled) water.getBlockData()).getLevel();
            getServer().getPluginManager().callEvent(change);
            if (change.isCancelled() || water.getType() != Material.WATER_CAULDRON
                    || ((Levelled) water.getBlockData()).getLevel() != expectedLevel
                    || !expectedHand.equals(player.getInventory().getItem(hand))
                    || change.getNewLevel() != expectedLevel - 1
                    || !replacement.update(true)) {
                event.setCancelled(true);
                return;
            }
        } else if (water.getBlockData() instanceof Levelled level && level.getLevel() > 0) {
            purity++;
        }
        event.setCancelled(true);
        ItemStack filled = reusable ? ceramic(container, purity, "canteen".equals(container) ? CANTEEN_SERVINGS : 1) : bottle(purity);
        replaceOne(player, hand, filled);
        player.playSound(player.getLocation(), Sound.ITEM_BOTTLE_FILL, 1, 1);
    }

    static int filterLife(String id) {
        return "charcoal_filter".equals(id) ? 16 : 8;
    }

    private ItemStack filterItem(String id, int used) {
        int left = filterLife(id) - used;
        if (left <= 0) return ceramic("dirty_filter", -1, 0);
        ItemStack item = ceramic(id, -1, 0);
        if (used > 0) {
            ItemMeta meta = item.getItemMeta();
            meta.getPersistentDataContainer().set(filterUsesKey, PersistentDataType.INTEGER, used);
            meta.setLore(List.of(ChatColor.GRAY + "剩余过滤次数 " + left + "/" + filterLife(id)));
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack wear(ItemStack filter) {
        int used = filter.getItemMeta().getPersistentDataContainer()
                .getOrDefault(filterUsesKey, PersistentDataType.INTEGER, 0);
        return filterItem(identity(filter), used + 1);
    }

    private void useFilter(Player player, ItemStack filter) {
        ItemStack worn = wear(filter);
        // Keep the active filter in the offhand until spent.
        if (filter.getAmount() == 1 || "dirty_filter".equals(identity(worn))) {
            replaceOne(player, EquipmentSlot.OFF_HAND, worn);
        } else {
            ItemStack rest = filter.clone();
            rest.setAmount(filter.getAmount() - 1);
            player.getInventory().setItemInOffHand(worn);
            returnToBag(player, rest);
        }
    }

    private void returnToBag(Player player, ItemStack item) {
        PlayerInventory bag = player.getInventory();
        int empty = -1;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = bag.getItem(slot);
            if (stack == null || stack.getType().isAir()) {
                if (empty < 0) empty = slot;
            } else if (stack.isSimilar(item) && stack.getAmount() < stack.getMaxStackSize()) {
                int moved = Math.min(item.getAmount(), stack.getMaxStackSize() - stack.getAmount());
                stack.setAmount(stack.getAmount() + moved);
                bag.setItem(slot, stack);
                if (moved == item.getAmount()) return;
                item.setAmount(item.getAmount() - moved);
            }
        }
        if (empty >= 0) bag.setItem(empty, item);
        else player.getWorld().dropItemNaturally(player.getLocation(), item);
    }

    private void replaceOne(Player player, EquipmentSlot hand, ItemStack filled) {
        PlayerInventory inventory = player.getInventory();
        ItemStack held = inventory.getItem(hand);
        if (held.getAmount() == 1) {
            inventory.setItem(hand, filled);
        } else {
            ItemStack remainder = held.clone();
            remainder.setAmount(held.getAmount() - 1);
            inventory.setItem(hand, remainder);
            returnToBag(player, filled);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFilterCraft(CraftItemEvent event) {
        if (!(event.getRecipe() instanceof Keyed recipe)
                || !recipe.getKey().getNamespace().equals(getName().toLowerCase(java.util.Locale.ROOT))
                || !recipe.getKey().getKey().startsWith("filter_water_")
                || !(event.getWhoClicked() instanceof Player player)) return;
        // Vanilla would consume one whole filter per result, including shift-click batches.
        event.setCancelled(true);
        if (!event.isLeftClick() && !event.isRightClick()) return;
        CraftingInventory grid = event.getInventory();
        ItemStack[] matrix = grid.getMatrix();
        int tool = -1, water = -1;
        for (int i = 0; i < matrix.length; i++) {
            if (matrix[i] == null || matrix[i].getType().isAir()) continue;
            String id = identity(matrix[i]);
            if ("sand_filter".equals(id) || "charcoal_filter".equals(id)) tool = i;
            else water = i;
        }
        if (tool < 0 || water < 0) return;
        ItemStack result = event.getRecipe().getResult();
        ItemStack cursor = player.getItemOnCursor();
        boolean shift = event.isShiftClick();
        if (!shift && !cursor.getType().isAir()
                && (!cursor.isSimilar(result) || cursor.getAmount() >= result.getMaxStackSize())) return;

        int count = 0;
        do {
            if (shift && !player.getInventory().addItem(result.clone()).isEmpty()) break;
            ItemStack worn = wear(matrix[tool]);
            if (matrix[tool].getAmount() == 1) {
                matrix[tool] = worn;
            } else {
                matrix[tool].setAmount(matrix[tool].getAmount() - 1);
                returnToBag(player, worn);
            }
            count++;
            if (matrix[water].getAmount() == 1) matrix[water] = null;
            else matrix[water].setAmount(matrix[water].getAmount() - 1);
        } while (shift && matrix[water] != null && !"dirty_filter".equals(identity(matrix[tool])));
        if (count == 0) return;
        if (!shift) {
            result.setAmount(cursor.getType().isAir() ? 1 : cursor.getAmount() + 1);
            player.setItemOnCursor(result);
        }
        grid.setMatrix(matrix);
        player.updateInventory();
    }

    private ItemStack bottle(int purity) {
        ItemStack item = new ItemStack(Material.POTION);
        PotionMeta meta = (PotionMeta) item.getItemMeta();
        meta.setBasePotionType(PotionType.WATER);
        mark(meta, "water_bottle", QUALITY[purity], purity);
        meta.setMaxStackSize(CONTAINER_STACK_SIZE);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack ceramic(String id, int purity, int servings) {
        String name = switch (id) {
            case "clay_bowl" -> "生陶碗";
            case "terracotta_bowl" -> "陶碗";
            case "cup" -> "木杯";
            case "canteen" -> "水壶";
            case "sand_filter" -> "滤网";
            case "charcoal_filter" -> "木炭滤网";
            case "dirty_filter" -> "脏滤网";
            default -> throw new IllegalArgumentException(id);
        };
        ItemStack item = new ItemStack(Material.BRICK);
        ItemMeta meta = item.getItemMeta();
        mark(meta, id, purity < 0 ? name : name + " · " + QUALITY[purity], purity);
        if (purity >= 0) {
            meta.getPersistentDataContainer().set(servingsKey, PersistentDataType.INTEGER, servings);
        }
        item.setItemMeta(meta);
        normalizeContainer(item);
        return item;
    }

    private void mark(ItemMeta meta, String id, String name, int purity) {
        meta.setDisplayName(ChatColor.AQUA + name);
        meta.setItemModel(key(purity < 0 ? id : id + "_" + QUALITY_ID[purity]));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, id);
        if (purity >= 0) {
            meta.getPersistentDataContainer().set(purityKey, PersistentDataType.INTEGER, purity);
        }
    }

    private String identity(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        return meta == null ? null : meta.getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
    }

    private int purity(ItemMeta meta, int fallback) {
        return Math.clamp(meta.getPersistentDataContainer().getOrDefault(
                purityKey, PersistentDataType.INTEGER, fallback), 0, 3);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBrew(BrewEvent event) {
        for (int slot = 0; slot < Math.min(3, event.getResults().size()); slot++) {
            ItemStack source = event.getContents().getItem(slot);
            ItemStack result = event.getResults().get(slot);
            if (source == null || result == null || source.getType() == result.getType()
                    || !(source.getItemMeta() instanceof PotionMeta input) || input.getBasePotionType() != PotionType.WATER
                    || !(result.getItemMeta() instanceof PotionMeta output) || output.getBasePotionType() != PotionType.WATER) {
                continue;
            }
            output.getPersistentDataContainer().set(purityKey, PersistentDataType.INTEGER, purity(input, 0));
            result.setItemMeta(output);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrink(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (!active(player)) {
            return;
        }
        if (item.getType() == Material.POTION && item.getItemMeta() instanceof PotionMeta meta
                && meta.getBasePotionType() == PotionType.WATER) {
            drinkWater(player, purity(meta, 0), 8);
        } else if (item.getType() == Material.MILK_BUCKET) {
            drink(player, 5, 3);
        } else if (item.getType() == Material.MELON_SLICE) {
            drink(player, 2, 1);
        }
    }

    private void drinkWater(Player player, int purity, int restored) {
        drink(player, restored, Math.round(restored * 0.33f * 2));
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (random.nextInt(100) < NAUSEA[purity]) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 60, 0));
            player.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 60, 0));
        }
        if (random.nextInt(100) < POISON[purity]) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 40, 0));
        }
    }

    private void drink(Player player, int restored, int reserve) {
        write(player, read(player).restore(restored, reserve));
        publish(player);
        showBar(player);
    }

    public String hydrationStatus(Player player) {
        Hydration state = read(player);
        return (disabled(player) ? "饮水玩法已关闭 · 已保留" : "") + "口渴值 " + state.thirst() + "/" + FULL
                + " · 解渴储备 " + state.reserve() + "/" + FULL;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("请在游戏内使用 /thirst。");
            return true;
        }
        if (args.length == 1 && List.of("on", "off", "toggle").contains(args[0].toLowerCase(java.util.Locale.ROOT))) {
            boolean off = args[0].equalsIgnoreCase("toggle") ? !disabled(player) : args[0].equalsIgnoreCase("off");
            if (off == disabled(player)) {
                player.sendMessage(off ? "饮水玩法已经关闭，原口渴值已保留。" : "饮水玩法已经开启。");
                return true;
            }
            long now = System.currentTimeMillis();
            long remaining = player.getPersistentDataContainer().getOrDefault(toggleAfterKey, PersistentDataType.LONG, 0L) - now;
            if (remaining > 0) {
                player.sendMessage("请等待 " + ((remaining + 999) / 1000) + " 秒后再切换饮水玩法。");
                return true;
            }
            write(player, read(player));
            if (off) {
                player.getPersistentDataContainer().set(disabledKey, PersistentDataType.BYTE, (byte) 1);
            } else player.getPersistentDataContainer().remove(disabledKey);
            player.getPersistentDataContainer().set(toggleAfterKey, PersistentDataType.LONG, now + 60_000L);
            updateRegeneration(player);
            publish(player);
            if (!off) showBar(player);
            player.sendMessage(off ? "饮水玩法已关闭，原口渴值已保留。60 秒后可用 /thirst on 恢复。"
                    : "饮水玩法已开启，继续使用保留的口渴值。60 秒后可再次切换。");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("refill")) {
            if (!player.hasPermission("galthirst.refill")) {
                player.sendMessage("你没有补满水分的权限。");
                return true;
            }
            write(player, new Hydration(FULL, FULL, 0));
            publish(player);
            showBar(player);
            player.sendMessage("已补满水分和解渴储备。");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("recipes")) {
            player.discoverRecipes(recipes);
            player.sendMessage("已解锁饮水配方。可在配方书中查看。");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("items")) {
            player.sendMessage("玻璃瓶、木杯和水壶可取水。副手拿滤网时潜行右键净化。也可在工作台净化水瓶或木杯，普通滤网能用 8 次，木炭滤网 16 次。");
            player.sendMessage("水壶用 3 张皮革裁成 V 形，背包中用 3 块木板摆成 L 形制作 4 个木杯。四根木棍围住线或木炭可制作滤网。");
            if (canClaim(player)) {
                player.sendMessage("/thirst give <ID> 可领取测试物品：");
                catalogItems().forEach(item -> player.sendMessage(item.getItemMeta().getItemModel().getKey()
                        + " — " + item.getItemMeta().getDisplayName()));
            }
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            if (!canClaim(player)) {
                player.sendMessage("此服只允许管理员领取测试物品。使用 /thirst items 查看制作方法。");
                return true;
            }
            for (ItemStack item : catalogItems()) {
                var model = item.getItemMeta().getItemModel();
                if (args[1].equalsIgnoreCase(model.getKey()) || args[1].equalsIgnoreCase(model.toString())) {
                    player.getInventory().addItem(item).values().forEach(overflow ->
                            player.getWorld().dropItemNaturally(player.getLocation(), overflow));
                    player.sendMessage("已领取 " + item.getItemMeta().getDisplayName());
                    return true;
                }
            }
            player.sendMessage("这个物品 ID 不存在。使用 /thirst items 查看目录。");
            return true;
        }
        if (args.length != 0) {
            return false;
        }
        Hydration state = read(player);
        String status = hydrationStatus(player) + (disabled(player) ? " · /thirst on 开启" : " · /thirst off 关闭");
        String help = "用木杯、玻璃瓶、空陶碗或空水壶取水。瓶装水可用熔炉或营火净化，"
                + "副手拿滤网潜行右键即可净化。饮用未净化的水可能引起不适。";
        GalMenu menu = new GalMenu("饮水", status + "\n" + help, List.of(new GalMenu.Button("关闭")));
        Runnable fallback = () -> player.sendMessage(status + "\n" + help);
        bridge.sdk().menu(player, menu, result -> {
            if (result == GalMenu.UNAVAILABLE && player.isOnline()) fallback.run();
        }, fallback);
        return true;
    }

    private boolean canClaim(Player player) {
        return player.hasPermission("galthirst.test");
    }
}
