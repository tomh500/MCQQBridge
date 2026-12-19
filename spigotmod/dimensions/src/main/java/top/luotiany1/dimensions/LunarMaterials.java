package top.luotiany1.dimensions;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.player.PlayerRecipeDiscoverEvent;
import org.bukkit.entity.Player;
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
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.world.ChunkPopulateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.persistence.PersistentDataType;

/** Server-side identities for lunar blocks and items carried by vanilla materials. */
final class LunarMaterials implements Listener {
    enum Mineral {
        COPPER(1, Material.COPPER_ORE, Material.RAW_COPPER, "月面铜矿", "月面粗铜", "lunar_copper_sample"),
        TIN(2, Material.DEEPSLATE_IRON_ORE, Material.RAW_IRON, "月面锡矿", "月面粗锡", "lunar_tin_sample"),
        CRYSTAL(3, Material.DEEPSLATE_LAPIS_ORE, Material.AMETHYST_SHARD, "辉月晶矿", "辉月晶屑", "lunar_crystal_shard");

        private final int id;
        private final Material carrier;
        private final Material sampleCarrier;
        private final String oreName;
        private final String sampleName;
        private final String sampleModel;

        Mineral(int id, Material carrier, Material sampleCarrier, String oreName, String sampleName, String sampleModel) {
            this.id = id;
            this.carrier = carrier;
            this.sampleCarrier = sampleCarrier;
            this.oreName = oreName;
            this.sampleName = sampleName;
            this.sampleModel = sampleModel;
        }

        Material carrier() {
            return carrier;
        }
    }

    private static final int LAMP_ID = 4;
    private static final int ROCK_ID = 5;
    private static final List<BlockFace> NEIGHBORS = List.of(BlockFace.UP, BlockFace.DOWN,
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST);
    static final Material LAMP = Material.PEARLESCENT_FROGLIGHT;
    private static final String LAMP_NAME = "月面勘测灯";
    private static final int ID_BITS = 3;
    private static final int ID_MASK = (1 << ID_BITS) - 1;

    private final DimensionPlugin plugin;
    private int publishedRecipes;
    private final NamespacedKey blockKey;
    private final NamespacedKey itemKey;
    private final NamespacedKey compatibilityKey;
    private final NamespacedKey lampRecipeKey;
    private final java.util.Map<NamespacedKey, List<ItemStack>> inputs = new java.util.LinkedHashMap<>();
    private final boolean packEnabled;
    private CatalogDisplays displays;

    void displays(CatalogDisplays displays) { this.displays = displays; }

    static String oreModel(int id) {
        return switch (id) {
            case 1 -> "lunar_copper_ore";
            case 2 -> "lunar_tin_ore";
            case 3 -> "lunar_crystal_ore";
            case LAMP_ID -> "survey_lamp";
            default -> null;
        };
    }

    String placedOre(Block block) {
        return oreModel(markedId(block, block.getType()));
    }

    String pickBlockId(Block block) {
        if (block.getType() == Material.BROWN_MUSHROOM_BLOCK && (isMarked(block)
                || block.getWorld().getGenerator() instanceof LunarGenerator
                && block.getBlockData().getAsString().equals(LunarGenerator.ROCK_STATE))) return "lunar_breccia";
        return placedOre(block);
    }

    void restoreOres(Chunk chunk) {
        if (displays == null) return;
        for (int marker : readMarkers(chunk)) {
            int id = marker & ID_MASK;
            if (oreModel(id) == null) continue;
            int pos = marker >> ID_BITS;
            int y = pos >> 8;
            if (y < chunk.getWorld().getMinHeight() || y >= chunk.getWorld().getMaxHeight()) continue;
            Block block = chunk.getBlock(pos & 15, y, (pos >> 4) & 15);
            if (carrierId(block.getType()) == id) displays.updateOre(block, oreModel(id));
        }
    }

    LunarMaterials(DimensionPlugin plugin, boolean packEnabled) {
        this.plugin = plugin;
        this.packEnabled = packEnabled;
        blockKey = new NamespacedKey(plugin, "lunar_blocks_v1");
        itemKey = new NamespacedKey(plugin, "lunar_material");
        compatibilityKey = new NamespacedKey(plugin, "compat_item_id_v1");
        lampRecipeKey = new NamespacedKey(plugin, "survey_lamp");
    }

    void register(ItemStack padComponents) {
        var recipe = new ShapelessRecipe(lampRecipeKey, lampItem());
        for (Mineral mineral : Mineral.values()) {
            recipe.addIngredient(new RecipeChoice.ExactChoice(sampleItem(mineral)));
        }
        if (!Bukkit.addRecipe(recipe)) {
            throw new IllegalStateException("Cannot register " + lampRecipeKey);
        }
        inputs.put(lampRecipeKey, Arrays.stream(Mineral.values()).map(this::sampleItem).toList());
        if (plugin.getConfig().getBoolean("testing.simplified-recipes", false)) {
            registerRecipe("flight_platform_parts", padComponents, "IRON_BLOCK IRON_INGOT IRON_INGOT");
            for (Part part : Part.values()) {
                registerRecipe(part.id(), partItem(part), part.recipe);
            }
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private void registerRecipe(String id, ItemStack result, String specification) {
        var key = new NamespacedKey(plugin, id);
        var recipe = new ShapelessRecipe(key, result);
        List<ItemStack> ingredients = new java.util.ArrayList<>();
        for (String ingredient : specification.split(" ")) {
            ItemStack stack = ingredient.startsWith("#") ? item(ingredient.substring(1), 1)
                    : new ItemStack(Material.valueOf(ingredient));
            ingredients.add(java.util.Objects.requireNonNull(stack, ingredient));
            recipe.addIngredient(new RecipeChoice.ExactChoice(stack));
        }
        if (!Bukkit.addRecipe(recipe)) throw new IllegalStateException("Cannot register " + key);
        inputs.put(key, List.copyOf(ingredients));
    }

    void unregister() {
        HandlerList.unregisterAll(this);
        inputs.keySet().forEach(Bukkit::removeRecipe);
        inputs.clear();
    }

    @EventHandler
    public void onChunkPopulate(ChunkPopulateEvent event) {
        Chunk chunk = event.getChunk();
        if (!(chunk.getWorld().getGenerator() instanceof LunarGenerator)) {
            if (chunk.getWorld().getName().equals(plugin.getConfig().getString("prospecting.world-name", ""))) {
                populateOverworldOre(chunk);
            }
            return;
        }
        Map<Integer, Integer> positions = new HashMap<>();
        for (int marker : readMarkers(chunk)) {
            positions.put(marker >> ID_BITS, marker);
        }
        LunarGenerator.MineralVisitor mark = (localX, y, localZ, mineral) -> {
            if (chunk.getBlock(localX, y, localZ).getType() == mineral.carrier()) {
                int position = position(localX, y, localZ);
                positions.put(position, encode(position, mineral.id));
            }
        };
        long seed = chunk.getWorld().getSeed();
        LunarGenerator.visitNaturalMinerals(seed, chunk.getX(), chunk.getZ(), mark);
        LunarGenerator.visitExposedMinerals(chunk.getWorld().getName(), seed, chunk.getX(), chunk.getZ(), mark);
        writeMarkers(chunk, positions.values().stream().mapToInt(Integer::intValue).toArray());
        restoreOres(chunk);
    }

    private void populateOverworldOre(Chunk chunk) {
        long seed = chunk.getWorld().getSeed() ^ (chunk.getX() * 341873128712L) ^ (chunk.getZ() * 132897987541L);
        var random = new java.util.SplittableRandom(seed);
        if (random.nextInt(4) != 0) {
            return;
        }
        int x = random.nextInt(3, 13);
        int y = random.nextInt(-38, -10);
        int z = random.nextInt(3, 13);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (Math.abs(dx) + Math.abs(dz) > 1) {
                    continue;
                }
                Block block = chunk.getBlock(x + dx, y, z + dz);
                if (block.getType() == Material.DEEPSLATE) {
                    block.setType(Mineral.TIN.carrier(), false);
                    setMarker(block, Mineral.TIN.id);
                }
            }
        }
    }

    List<Block> markedTin(Chunk chunk) {
        return Arrays.stream(readMarkers(chunk)).filter(marker -> (marker & ID_MASK) == Mineral.TIN.id)
                .mapToObj(marker -> {
                    int position = marker >> ID_BITS;
                    return chunk.getBlock(position & 15, position >> 8, (position >> 4) & 15);
                }).filter(block -> block.getType() == Mineral.TIN.carrier()).toList();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (event.canBuild()) refreshRockFaces(block, event.getPlayer());
        int carrierId = carrierId(block.getType());
        if (carrierId == 0 || !event.canBuild()) {
            return;
        }
        int itemId = itemId(event.getItemInHand());
        if (carrierId == ROCK_ID && itemId == ROCK_ID) {
            block.setBlockData(Bukkit.createBlockData(LunarGenerator.ROCK_STATE), false);
        }
        setMarker(block, itemId == carrierId ? carrierId : 0);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (isMarked(block) && !DimensionPlugin.canPlay(event.getPlayer())) {
            event.setCancelled(true);
            return;
        }
        if (!block.getBlockData().getAsString().equals(LunarGenerator.ROCK_STATE)
                || (!(block.getWorld().getGenerator() instanceof LunarGenerator) && !isMarked(block))) {
            return;
        }
        if (event.isDropItems() && event.getPlayer().getGameMode() != GameMode.CREATIVE
                && event.getPlayer().getInventory().getItemInMainHand().getType().name().endsWith("_PICKAXE")) {
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), rockItem());
        }
        event.setDropItems(false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreakWithoutDrops(BlockBreakEvent event) {
        refreshRockFaces(event.getBlock(), event.getPlayer());
        if ((!event.isDropItems() || event.getPlayer().getGameMode() == GameMode.CREATIVE)
                && markedId(event.getBlock(), event.getBlock().getType()) != 0) {
            setMarker(event.getBlock(), 0);
        }
    }

    // Vanilla neighbor updates and client prediction can both alter mushroom faces.
    private void refreshRockFaces(Block origin, org.bukkit.entity.Player player) {
        var world = origin.getWorld();
        var candidates = new java.util.ArrayList<Block>();
        for (BlockFace face : NEIGHBORS) {
            int x = origin.getX() + face.getModX();
            int y = origin.getY() + face.getModY();
            int z = origin.getZ() + face.getModZ();
            if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) continue;
            Block block = world.getBlockAt(x, y, z);
            if (block.getType() == Material.BROWN_MUSHROOM_BLOCK && (isMarked(block)
                    || world.getGenerator() instanceof LunarGenerator
                    && block.getBlockData().getAsString().equals(LunarGenerator.ROCK_STATE))) {
                candidates.add(block);
            }
        }
        if (candidates.isEmpty()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            var rock = Bukkit.createBlockData(LunarGenerator.ROCK_STATE);
            for (Block block : candidates) {
                if (!world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                        || block.getType() != Material.BROWN_MUSHROOM_BLOCK) continue;
                if (!block.getBlockData().equals(rock)) block.setBlockData(rock, false);
                if (player.isOnline() && player.getWorld() == world) player.sendBlockChange(block.getLocation(), rock);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(BlockDropItemEvent event) {
        Block block = event.getBlock();
        Material formerType = event.getBlockState().getType();
        int id = markedId(block, formerType);
        if (id == 0 || block.getType() == formerType) {
            return;
        }
        setMarker(block, 0);
        if (event.isCancelled()) {
            return;
        }
        for (var entity : event.getItems()) {
            ItemStack original = entity.getItemStack();
            if (id == ROCK_ID) {
                continue;
            }
            if (id == LAMP_ID) {
                if (original.getType() == LAMP) {
                    entity.setItemStack(lampItem());
                }
                continue;
            }
            Mineral mineral = mineralById(id);
            if (original.getType() == mineral.carrier()) {
                entity.setItemStack(oreItem(mineral));
            } else if (original.getType() == vanillaDrop(mineral)) {
                ItemStack sample = sampleItem(mineral);
                sample.setAmount(original.getAmount());
                entity.setItemStack(sample);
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
    public void onEntityMoveBlock(EntityChangeBlockEvent event) {
        if (isMarked(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        if (isManaged(event.getRecipe()) && (!DimensionPlugin.canPlay(event.getView().getPlayer())
                || !matches(event.getRecipe(), event.getInventory().getMatrix()))) {
            event.getInventory().setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (isManaged(event.getRecipe()) && (!DimensionPlugin.canPlay(event.getView().getPlayer())
                || !matches(event.getRecipe(), event.getInventory().getMatrix()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event) {
        // Automated crafters have no authenticated player while access is restricted.
        if (isManaged(event.getRecipe())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDiscover(PlayerRecipeDiscoverEvent event) {
        if (inputs.containsKey(event.getRecipe()) && !DimensionPlugin.canPlay(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    private boolean isManaged(Recipe recipe) {
        return recipe instanceof Keyed keyed && inputs.containsKey(keyed.getKey());
    }

    private boolean matches(Recipe recipe, ItemStack[] slots) {
        // Match one slot at a time, including duplicate materials. A vanilla carrier is insufficient.
        var remaining = new java.util.ArrayList<>(inputs.get(((Keyed) recipe).getKey()));
        for (ItemStack item : slots) {
            if (item == null || item.getType().isAir()) continue;
            int index = 0;
            while (index < remaining.size() && !remaining.get(index).isSimilar(item)) index++;
            if (index == remaining.size()) return false;
            remaining.remove(index);
        }
        return remaining.isEmpty();
    }

    enum Part {
        PLATE(10, "压缩金属板", "IRON_INGOT IRON_INGOT COPPER_INGOT"),
        CIRCUIT(11, "基础晶圆", "REDSTONE GOLD_NUGGET REPEATER"),
        NOSE(12, "火箭鼻锥", "#plate REDSTONE_TORCH"),
        FIN(13, "火箭尾翼", "#plate IRON_NUGGET IRON_NUGGET"),
        ENGINE(14, "一级火箭引擎", "#plate #circuit PISTON FLINT_AND_STEEL"),
        ROCKET(15, "一级火箭", "#nose #engine #plate #plate #plate #fin #fin #fin #fin"),
        FUEL(16, "燃料罐", "COAL CHARCOAL GLASS_BOTTLE"),
        LIGHT_TANK(17, "轻型氧气罐", "GLASS_BOTTLE #plate LIME_WOOL"),
        MEDIUM_TANK(18, "中型氧气罐", "#light_tank #lunar_tin_sample ORANGE_WOOL"),
        HEAVY_TANK(19, "重型氧气罐", "#medium_tank #lunar_copper_sample RED_WOOL"),
        MASK(20, "氧气面罩", "GLASS_PANE IRON_HELMET"),
        GEAR(21, "供氧装置", "#circuit #plate LEATHER"),
        ROCKET_T2(22, "二级火箭", "#rocket #engine #plate #plate #fin"),
        ROCKET_T3(23, "三级火箭", "#rocket_t2 #engine #plate #plate #fin"),
        CARGO_ROCKET(24, "货运火箭", "#rocket_t2 CHEST CHEST #plate");

        final int code;
        final String name;
        final String recipe;
        Part(int code, String name, String recipe) {
            this.code = code;
            this.name = name;
            this.recipe = recipe;
        }
        String id() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    ItemStack partItem(Part part) {
        return taggedItem(Material.PAPER, part.code, part.name, "航天部件 · /space guide", part.id());
    }

    int find(Player player, Part part) {
        ItemStack[] items = player.getInventory().getStorageContents();
        for (int i = 0; i < items.length; i++) if (partOf(items[i]) == part) return i;
        return -1;
    }

    Part partOf(ItemStack item) {
        if (item == null || item.getType() != Material.PAPER || !item.hasItemMeta()) return null;
        var data = item.getItemMeta().getPersistentDataContainer();
        String legacy = data.get(compatibilityKey, PersistentDataType.STRING);
        if (legacy != null) return switch (legacy) {
            case "legacy_oxygen_mask" -> Part.MASK;
            case "legacy_oxygen_gear" -> Part.GEAR;
            case "legacy_oxygen_tank_light_full" -> Part.LIGHT_TANK;
            case "legacy_oxygen_tank_medium_full" -> Part.MEDIUM_TANK;
            case "legacy_oxygen_tank_heavy_full" -> Part.HEAVY_TANK;
            default -> null;
        };
        int code = data.getOrDefault(itemKey, PersistentDataType.INTEGER, 0);
        for (Part part : Part.values()) if (part.code == code) return part;
        return null;
    }

    void discover(Player player) {
        player.discoverRecipes(inputs.keySet());
    }

    private List<?> catalogRecipes(boolean compact) {
        return inputs.keySet().stream().filter(key -> !compact || key.equals(lampRecipeKey)).map(key -> {
            var registered = (ShapelessRecipe) java.util.Objects.requireNonNull(Bukkit.getRecipe(key));
            var choices = registered.getChoiceList().stream().map(choice -> {
                if (choice instanceof RecipeChoice.ExactChoice exact) {
                    return exact.getChoices().stream().map(this::describe).toList();
                }
                throw new IllegalStateException("Unexpected material-only recipe " + key);
            }).toList();
            return Map.of("id", key.toString(), "label", "工作台 · 无序",
                    "inputs", choices, "output", describe(registered.getResult()));
        }).toList();
    }

    int publishedRecipes() { return publishedRecipes; }

    List<byte[]> catalogPages(CreativeOrder.Catalog<ItemStack> catalog, java.util.Set<String> creative) {
        var ordered = catalog.entries().entrySet().stream().map(entry ->
                catalogEntry(entry.getKey(), describe(entry.getValue()), creative.contains(entry.getKey()))).toList();
        var recipes = new java.util.ArrayList<Object>(catalogRecipes(false));
        recipes.addAll(EarthCatalogRecipes.build(plugin, this::describe));
        publishedRecipes = recipes.size();
        return pages(itemKey.getNamespace(), ordered, catalog.blockCount(), recipes);
    }

    static Map<String, Object> catalogEntry(String key, Map<String, Object> data, boolean creative) {
        if (!key.equals(data.get("id"))) {
            throw new IllegalStateException("Catalog model mismatch for " + key + ": " + data.get("id"));
        }
        if (creative) return data;
        var searchable = new java.util.LinkedHashMap<>(data);
        searchable.put("creative", false);
        return searchable;
    }

    static List<byte[]> pages(String namespace, List<?> items, int blocks, List<?> recipes) {
        var gson = new com.google.gson.Gson();
        var frames = new java.util.ArrayList<Map<String, Object>>();
        int item = 0, recipe = 0;
        do {
            if (frames.size() == 16) throw new IllegalArgumentException("Catalog exceeds 16 pages");
            int endItem = Math.min(items.size(), item + 96);
            int endRecipe = Math.min(recipes.size(), recipe + 32);
            var frame = new java.util.LinkedHashMap<String, Object>();
            frame.put("version", 1);
            frame.put("namespace", namespace);
            frame.put("page", frames.size());
            frame.put("pages", 16);
            frame.put("block_count", blocks);
            frame.put("blocks_title", "星系方块");
            frame.put("items_title", "星系物品");
            while (true) {
                frame.put("items", items.subList(item, endItem));
                frame.put("recipes", recipes.subList(recipe, endRecipe));
                if (fitsCatalog(gson.toJson(frame).getBytes(java.nio.charset.StandardCharsets.UTF_8), false)) break;
                if (endRecipe > recipe && endItem > item) endRecipe = recipe;
                else if (endRecipe - recipe > 1) endRecipe = recipe + (endRecipe - recipe) / 2;
                else if (endItem - item > 1) endItem = item + (endItem - item) / 2;
                else throw new IllegalArgumentException("Oversized catalog entry");
            }
            frames.add(frame);
            item = endItem;
            recipe = endRecipe;
        } while (item < items.size() || recipe < recipes.size());
        frames.forEach(frame -> frame.put("pages", frames.size()));
        return frames.stream().map(frame -> gson.toJson(frame).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toList();
    }

    byte[] catalog(boolean compact, Map<String, ItemStack> templates) {
        var items = templates.values().stream().limit(compact ? 8 : 128).map(this::describe).toList();
        var recipes = catalogRecipes(compact);
        var gson = new com.google.gson.Gson();
        for (int count = items.size(); ; count = Math.max(0, count - 8)) {
            byte[] json = gson.toJson(Map.of("version", 1, "namespace", itemKey.getNamespace(),
                    "items", items.subList(0, count), "recipes", recipes))
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if (fitsCatalog(json, compact)) return json;
            if (count == 0) throw new IllegalStateException("Lunar recipe catalog exceeds the GAL frame budget");
        }
    }

    private static boolean fitsCatalog(byte[] json, boolean compact) {
        int limit = top.luotiany1.mcqq.crossplay.GalPacket.MAX_PAYLOAD;
        if (json.length <= limit) return true;
        if (compact || json.length > 65_536) return false;
        var output = new java.io.ByteArrayOutputStream();
        try (var gzip = new java.util.zip.GZIPOutputStream(output)) {
            gzip.write(json);
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
        return output.size() <= limit;
    }

    private Map<String, Object> describe(ItemStack stack) {
        var meta = stack.getItemMeta();
        String carrier = stack.getType().getKey().toString();
        if (meta == null || !meta.hasItemModel()) return Map.of("item", carrier, "count", stack.getAmount());
        var tags = meta.getPersistentDataContainer();
        var pdc = new java.util.LinkedHashMap<String, Object>();
        for (var key : tags.getKeys()) {
            if (!key.getNamespace().equals(itemKey.getNamespace())) continue;
            if (tags.has(key, PersistentDataType.STRING)) pdc.put(key.toString(), tags.get(key, PersistentDataType.STRING));
            if (tags.has(key, PersistentDataType.INTEGER)) pdc.put(key.toString(), tags.get(key, PersistentDataType.INTEGER));
        }
        return Map.of("item", carrier, "id", meta.getItemModel().toString(), "count", stack.getAmount(),
                "name", meta.getDisplayName(), "pdc", pdc, "max_stack", stack.getMaxStackSize());
    }

    private int itemId(ItemStack item) {
        var meta = item.getItemMeta();
        return meta == null ? 0
                : meta.getPersistentDataContainer().getOrDefault(itemKey, PersistentDataType.INTEGER, 0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSamplePickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && DimensionPlugin.canPlay(player)) {
            ItemStack stack = event.getItem().getItemStack();
            int id = -itemId(stack);
            if (id >= 1 && id <= 3 && stack.getType() == mineralById(id).sampleCarrier
                    && event.getRemaining() < stack.getAmount()) {
                player.discoverRecipe(lampRecipeKey);
            }
        }
    }

    private ItemStack sampleItem(Mineral mineral) {
        return taggedItem(mineral.sampleCarrier, -mineral.id, mineral.sampleName,
                "三种月面原料各一份，无序合成月面勘测灯。", mineral.sampleModel);
    }

    private ItemStack lampItem() {
        return taggedItem(LAMP, LAMP_ID, LAMP_NAME, "放置后持续照明，拆下可回收。", "survey_lamp");
    }

    private ItemStack rockItem() {
        return taggedItem(Material.BROWN_MUSHROOM_BLOCK, ROCK_ID, "月壤角砾岩", "用镐开采。", "lunar_breccia");
    }

    static List<String> itemIds() {
        var ids = new java.util.ArrayList<>(List.of("lunar_breccia", "lunar_copper_sample", "lunar_tin_sample", "lunar_crystal_shard",
                "lunar_copper_ore", "lunar_tin_ore", "lunar_crystal_ore", "survey_lamp"));
        for (Part part : Part.values()) ids.add(part.id());
        return List.copyOf(ids);
    }

    ItemStack item(String id, int amount) {
        ItemStack item = switch (id) {
            case "lunar_breccia" -> rockItem();
            case "survey_lamp" -> lampItem();
            case "lunar_copper_sample" -> sampleItem(Mineral.COPPER);
            case "lunar_tin_sample" -> sampleItem(Mineral.TIN);
            case "lunar_crystal_shard" -> sampleItem(Mineral.CRYSTAL);
            case "lunar_copper_ore" -> oreItem(Mineral.COPPER);
            case "lunar_tin_ore" -> oreItem(Mineral.TIN);
            case "lunar_crystal_ore" -> oreItem(Mineral.CRYSTAL);
            default -> Arrays.stream(Part.values()).filter(part -> part.id().equals(id))
                    .findFirst().map(this::partItem).orElse(null);
        };
        if (item != null) {
            item.setAmount(amount);
        }
        return item;
    }

    private ItemStack oreItem(Mineral mineral) {
        return taggedItem(mineral.carrier(), mineral.id, mineral.oreName, "可放置。用非精准采集镐获得原料。",
                oreModel(mineral.id));
    }

    private ItemStack taggedItem(Material carrier, int id, String name, String lore) {
        return taggedItem(carrier, id, name, lore, null);
    }

    private ItemStack taggedItem(Material carrier, int id, String name, String lore, String model) {
        var item = new ItemStack(carrier);
        var meta = item.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(List.of(lore));
        if (packEnabled && model != null) {
            meta.setItemModel(new NamespacedKey(plugin, model));
        }
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.INTEGER, id);
        item.setItemMeta(meta);
        return item;
    }

    private static Material vanillaDrop(Mineral mineral) {
        return switch (mineral) {
            case COPPER -> Material.RAW_COPPER;
            case TIN -> Material.RAW_IRON;
            case CRYSTAL -> Material.LAPIS_LAZULI;
        };
    }

    private static Mineral mineralById(int id) {
        return switch (id) {
            case 1 -> Mineral.COPPER;
            case 2 -> Mineral.TIN;
            case 3 -> Mineral.CRYSTAL;
            default -> throw new IllegalArgumentException("Unknown mineral ID " + id);
        };
    }

    private static int carrierId(Material carrier) {
        return switch (carrier) {
            case COPPER_ORE -> Mineral.COPPER.id;
            case DEEPSLATE_IRON_ORE -> Mineral.TIN.id;
            case DEEPSLATE_LAPIS_ORE -> Mineral.CRYSTAL.id;
            case PEARLESCENT_FROGLIGHT -> LAMP_ID;
            case BROWN_MUSHROOM_BLOCK -> ROCK_ID;
            default -> 0;
        };
    }

    private boolean isMarked(Block block) {
        return markedId(block, block.getType()) != 0;
    }

    private int markedId(Block block, Material material) {
        int id = carrierId(material);
        if (id == 0) {
            return 0;
        }
        int expected = encode(position(block.getX(), block.getY(), block.getZ()), id);
        for (int marker : readMarkers(block.getChunk())) {
            if (marker == expected) {
                return marker & ID_MASK;
            }
        }
        return 0;
    }

    private void setMarker(Block block, int id) {
        if (displays != null) displays.updateOre(block, oreModel(id));
        Chunk chunk = block.getChunk();
        int position = position(block.getX(), block.getY(), block.getZ());
        int[] markers = readMarkers(chunk);
        for (int i = 0; i < markers.length; i++) {
            if ((markers[i] >> ID_BITS) == position) {
                if (id == 0) {
                    markers[i] = markers[markers.length - 1];
                    writeMarkers(chunk, Arrays.copyOf(markers, markers.length - 1));
                } else {
                    markers[i] = encode(position, id);
                    writeMarkers(chunk, markers);
                }
                return;
            }
        }
        if (id != 0) {
            int[] updated = Arrays.copyOf(markers, markers.length + 1);
            updated[markers.length] = encode(position, id);
            writeMarkers(chunk, updated);
        }
    }

    private int[] readMarkers(Chunk chunk) {
        int[] markers = chunk.getPersistentDataContainer().get(blockKey, PersistentDataType.INTEGER_ARRAY);
        return markers == null ? new int[0] : markers;
    }

    private void writeMarkers(Chunk chunk, int[] markers) {
        var data = chunk.getPersistentDataContainer();
        if (markers.length == 0) {
            data.remove(blockKey);
        } else {
            data.set(blockKey, PersistentDataType.INTEGER_ARRAY, markers);
        }
    }

    private static int position(int x, int y, int z) {
        // X and Z are chunk-local. Arithmetic right shift preserves negative heights.
        return (y << 8) | ((z & 15) << 4) | (x & 15);
    }

    private static int encode(int position, int id) {
        return (position << ID_BITS) | id;
    }
}
