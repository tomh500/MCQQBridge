package top.luotiany1.dimensions;

import java.util.List;
import java.util.HashMap;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.IntConsumer;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.data.type.Bed;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.EventPriority;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.mvplugins.multiverse.core.MultiverseCoreApi;
import org.mvplugins.multiverse.core.world.LoadedMultiverseWorld;
import org.mvplugins.multiverse.core.world.WorldManager;
import org.mvplugins.multiverse.core.world.options.CreateWorldOptions;
import org.mvplugins.multiverse.core.world.options.LoadWorldOptions;
import top.luotiany1.mcqq.crossplay.GalMenu;
import top.luotiany1.mcqq.crossplay.SpigotMaster;
import top.luotiany1.mcqq.crossplay.GalRegistry;

public final class DimensionPlugin extends JavaPlugin implements Listener {
    private static final String DEFAULT_WORLD_NAME = "shenggala_lunar_field";
    private static final String GENERATOR = "ShengGalaDimensions:lunar";
    public static boolean canPlay(CommandSender sender) {
        return !sender.hasPermission(SpaceAccess.DENY_PLAY);
    }
    private static final String ADMIN = SpaceAccess.ADMIN;
    private final Map<UUID, Location> pendingLaunches = new HashMap<>();

    org.bukkit.entity.ItemDisplay spawnDisplay(String id, Location at,
            java.util.function.Consumer<org.bukkit.entity.ItemDisplay> init) {
        var display = (org.bukkit.entity.ItemDisplay) master.entities().spawn(
                new NamespacedKey(this, id).toString(), at);
        try {
            init.accept(display);
            return display;
        } catch (RuntimeException | Error failure) {
            display.remove();
            throw failure;
        }
    }

    private static SpaceAccess access(CommandSender sender) {
        return SpaceAccess.fromPermissions(sender.hasPermission(SpaceAccess.DENY_PLAY),
                sender.hasPermission(SpaceAccess.DENY_DEBUG), sender.hasPermission(ADMIN));
    }
    private static final String TITLE = "圣旮旯 · 航行终端";
    private static final String[] LABELS = {"维度状态", "平台发射", "安全返回"};
    private final LunarGenerator generator = new LunarGenerator();
    private NamespacedKey originKey;
    private AttributeModifier gravity;
    private SpigotMaster master;
    private World lunar;
    private LunarMaterials materials;
    private CatalogBlocks blocks;
    private UtilityBlocks utilityBlocks;
    private String worldName;
    private LunarLifeSupport lifeSupport;
    private LunarEquipment equipment;
    private RocketPlatform rocketPlatform;
    private EarthWear earthWear;
    private EarthRecipes earthRecipes;
    private final java.util.Set<UUID> recipeBookSynced = new java.util.HashSet<>();
    private EarthGuide earthGuide;
    private CompatibilityItems compatibilityItems;
    private List<String> catalogIds = List.of();
    private final Map<String, Material> earthCarriers = new HashMap<>();
    private NamespacedKey catalogKey;
    private NamespacedKey compatibilityKey;
    private String earthName;

    @Override
    public void onEnable() {
        originKey = new NamespacedKey(this, "return_point");
        gravity = new AttributeModifier(new NamespacedKey(this, "lunar_gravity"), -0.60,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY);
        master = (SpigotMaster) Bukkit.getPluginManager().getPlugin("SpigotMaster");
        master.api().onReady(this::publishStatus);
        boolean packEnabled = LunarResourcePack.register(this, master);
        worldName = getConfig().getString("dimension.world-name", DEFAULT_WORLD_NAME);
        if (!worldName.matches("shenggala_lunar_[a-z0-9_]+")) {
            getLogger().warning("Ignored an invalid dimension.world-name.");
            worldName = DEFAULT_WORLD_NAME;
        }
        Bukkit.getPluginManager().registerEvents(this, this);
        materials = new LunarMaterials(this, packEnabled);
        blocks = new CatalogBlocks(this, packEnabled);
        blocks.register();
        materials.register(blocks.item(RocketPlatform.PAD_ID, 3));
        equipment = new LunarEquipment(this, materials);
        rocketPlatform = new RocketPlatform(this, materials, blocks);
        Bukkit.getPluginManager().registerEvents(equipment, this);
        Bukkit.getPluginManager().registerEvents(rocketPlatform, this);
        utilityBlocks = new UtilityBlocks(this, packEnabled);
        utilityBlocks.register();
        compatibilityItems = new CompatibilityItems(this, packEnabled);
        catalogIds = availableIds();
        var templates = new java.util.LinkedHashMap<String, ItemStack>();
        for (String id : catalogIds) templates.put(new NamespacedKey(this, id).toString(), testBlockItem(id, 1));
        catalogKey = new NamespacedKey(this, "catalog_item_v1");
        compatibilityKey = new NamespacedKey(this, "compat_item_id_v1");
        earthName = getConfig().getString("earth.world-name", Bukkit.getWorlds().getFirst().getName());
        templates.forEach((key, stack) -> earthCarriers.put(key.substring(key.indexOf(':') + 1), stack.getType()));
        new EarthOres(this).register();
        new CreativePick(this).register();
        new EarthFluids(this).register();
        earthRecipes = new EarthRecipes(this);
        earthRecipes.register();
        new EarthOxygen(this).register();
        new EarthElectrolyzer(this).register();
        new EarthCryogenics(this).register();
        new EarthGasMachines(this).register();
        new EarthGrapple(this).register();
        new EarthLighting(this).register();
        new EarthMachines(this).register();
        new EarthBuggy(this).register();
        new EarthEvents(this).register();
        earthWear = new EarthWear(this);
        earthWear.register();
        new EarthTreasure(this).register();
        new EarthCheese(this).register();
        earthGuide = new EarthGuide(this);
        var blockIds = new LinkedHashSet<String>();
        blockIds.add("lunar_breccia");
        for (var entry : LunarBlockCatalog.entries()) {
            blockIds.add(entry.id());
            entry.existingFeatures().forEach(feature -> blockIds.add(feature.key().getKey()));
        }
        var entries = new java.util.ArrayList<GalRegistry.Entry>();
        for (String id : catalogIds) {
            var key = new NamespacedKey(this, id).toString();
            var kind = blockIds.contains(id) ? GalRegistry.Kind.BLOCK : GalRegistry.Kind.ITEM;
            entries.add(new GalRegistry.Entry(kind, key, templates.get(key).getType().getKey().toString()));
        }
        for (String id : List.of("rocket_display", "flag_display")) {
            var key = new NamespacedKey(this, id).toString();
            var type = org.bukkit.entity.EntityType.ITEM_DISPLAY;
            master.entities().register(this, key, type, entity -> entity.setPersistent(true));
            entries.add(new GalRegistry.Entry(GalRegistry.Kind.ENTITY, key, type.getKey().toString()));
        }
        var manifest = new GalRegistry(entries);
        master.registry().register(this, manifest);
        getLogger().info("Registry entries=" + manifest.entries().size() + " sha256=" + manifest.digest());
        var priority = CreativeOrder.select(catalogKey.getNamespace(), templates);
        var spaceItems = new SpaceItems(priority);
        Bukkit.getPluginManager().registerEvents(spaceItems, this);
        master.items().register(this, templates, stack -> {
            var meta = stack.getItemMeta();
            return meta != null && meta.hasItemModel() ? meta.getItemModel().toString() : null;
        }, this::canGive, spaceItems::canCreate);
        if (packEnabled && master.sdk().enabled()) {
            byte[] catalog = materials.catalog(false, priority);
            if (getConfig().getBoolean("testing.export-catalog", false)) {
                try {
                    java.nio.file.Files.write(getDataFolder().toPath().resolve("catalog.json"), catalog);
                } catch (java.io.IOException ex) {
                    getLogger().warning("Cannot export catalog: " + ex.getMessage());
                }
            }
            var searchable = CreativeOrder.catalog(manifest, templates, priority);
            compatibilityItems.removeDuplicateBases(catalogKey.getNamespace(), searchable.entries(), priority.keySet());
            var pages = materials.catalogPages(searchable, priority.keySet());
            master.sdk().content().onReadyPages(pages, catalog, materials.catalog(true, templates),
                    player -> isEnabled() && player.isOnline() && DimensionPlugin.canPlay(player));
            getLogger().info("Lunar client catalog: " + searchable.entries().size() + " entries, "
                    + priority.size() + " creative, " + pages.size()
                    + " pages, " + materials.publishedRecipes() + " recipes, legacy bytes=" + catalog.length);
        }
        master.programs().register(this, LunarLifeSupport.TELEMETRY, player -> DimensionPlugin.canPlay(player));
        lifeSupport = new LunarLifeSupport(this, master, materials);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            // A permission can be revoked in the middle of a session or after a world change.
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (!isLunar(player.getWorld())) continue;
                if (!DimensionPlugin.canPlay(player)) evacuate(player);
                else if (player.getWorld().equals(lunar) && lifeSupport.tick(player)) returnHome(player);
            }
        }, 20L, 20L);
        Bukkit.getScheduler().runTask(this, this::openWorld);
    }

    @Override
    public ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
        return "lunar".equals(id) ? generator : null;
    }

    private void openWorld() {
        WorldManager worlds = MultiverseCoreApi.get().getWorldManager();
        var registration = worlds.getWorld(worldName);
        boolean registered = registration.isDefined();
        LoadedMultiverseWorld managed = worlds.getLoadedWorld(worldName).getOrNull();
        if (managed == null) {
            var result = registered
                    ? worlds.loadWorld(LoadWorldOptions.world(registration.get()))
                    : worlds.createWorld(CreateWorldOptions.worldName(worldName).seed(426735L)
                            .environment(World.Environment.NORMAL).generateStructures(false).generator(GENERATOR)
                            .useSpawnAdjust(false).worldPropertyString("auto-load", "false"));
            if (result.isFailure()) {
                getLogger().severe("Multiverse could not open " + worldName + " (" + result.getFailureReason() + ")");
                return;
            }
            managed = result.get();
        }
        World world = managed.getBukkitWorld().getOrNull();
        if (world == null || !worldName.equals(world.getName()) || !(world.getGenerator() instanceof LunarGenerator)) {
            getLogger().severe("Multiverse returned a world with an unexpected name or generator for " + worldName);
            return;
        }
        managed.setAutoLoad(false).get();
        world.setSpawnLocation(LunarGenerator.arrival(world));
        world.setGameRule(GameRule.ADVANCE_TIME, false);
        world.setGameRule(GameRule.ADVANCE_WEATHER, false);
        world.setGameRule(GameRule.SPAWN_MOBS, false);
        world.setTime(18000);
        lunar = world;
        for (Player player : Bukkit.getOnlinePlayers()) {
            checkWorld(player);
            publishStatus(player);
        }
        getLogger().info("Lunar field " + (registered ? "reused" : "created") + " " + world.getKey()
                + " uid=" + world.getUID());
    }

    @Override
    public void onDisable() {
        if (rocketPlatform != null) rocketPlatform.close();
        if (utilityBlocks != null) {
            utilityBlocks.unregister();
        }
        if (blocks != null) {
            blocks.unregister();
        }
        if (materials != null) {
            materials.unregister();
        }
        if (gravity != null) {
            Bukkit.getOnlinePlayers().forEach(player -> updateGravity(player, false));
        }
    }

    /** GALHub calls this entry point directly, without granting command access. */
    public void openGameplay(Player player, String action) {
        if (!isEnabled() || !player.isOnline() || !canPlay(player)) return;
        switch (action) {
            case "terminal" -> openConsole(player, true);
            case "gear" -> equipment.open(player);
            case "oxygen" -> lifeSupport.report(player);
            case "guide" -> {
                discoverRecipes(player);
                earthGuide.open(player, 0);
                player.sendMessage("铺设 3×3 航行平台，手持一级火箭右击中心，整备后发射。");
            }
            case "return" -> returnHome(player);
            default -> { }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String action = args.length == 0 ? "" : args[0];
        if (!access(sender).privileged()) {
            sender.sendMessage("此指令仅限管理员。请从 /cd 进入星系探索。");
            return true;
        }
        if ("prospect".equalsIgnoreCase(action)) {
            return prospect(sender, args);
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("请使用有航行权限的玩家账号。");
            return true;
        }
        if (args.length == 0) {
            openConsole(player, true);
        } else if ("give".equalsIgnoreCase(args[0])) {
            return giveBlock(player, args);
        } else if (args.length == 1) {
            switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
                case "status" -> perform(player, 0);
                case "enter" -> perform(player, 1);
                case "launch" -> launch(player);
                case "gear" -> equipment.open(player);
                case "oxygen" -> lifeSupport.report(player);
                case "guide" -> {
                    discoverRecipes(player);
                    player.sendMessage("已解锁航天配方。使用压缩机加工金属，在 NASA 工作台组装一级火箭。");
                    player.sendMessage("用航行平台组件铺 3×3，手持火箭右击中心可部署。右击火箭可整备。");
                    player.sendMessage("用 /space gear 或手持太空装备右击穿戴。装备栏里的面罩、供氧装置和副手气瓶可补氧。");
                    player.sendMessage("月面着陆区补气。/space oxygen 查看余量，/space return 安全返回。");
                }
                case "return" -> perform(player, 2);
                case "gal" -> openConsole(player, true);
                case "vanilla" -> openConsole(player, false);
                case "chat" -> {
                    player.sendMessage(status(player));
                    player.sendMessage("/space launch — 发射    /space return — 返回    /space status — 查看状态");
                }
                case "blocks" -> showBlockCatalog(player);
                case "items" -> player.openInventory(new ItemCatalog(0).getInventory());
                case "mine" -> visitProspectingSite(player);
                default -> { return false; }
            }
        } else {
            return false;
        }
        return true;
    }

    private boolean giveBlock(Player player, String[] args) {
        if (!canGive(player)) {
            player.sendMessage("你没有领取测试物品的权限。");
            return true;
        }
        if (args.length < 2 || args.length > 3) {
            player.sendMessage("/space give <物品 ID> [数量]，使用 /space items 查看物品目录。");
            return true;
        }
        int amount = 1;
        if (args.length == 3) {
            try {
                amount = Integer.parseInt(args[2]);
            } catch (NumberFormatException invalid) {
                amount = 0;
            }
        }
        if (amount < 1 || amount > 64) {
            player.sendMessage("数量应为 1 至 64。");
            return true;
        }
        ItemStack item = testBlockItem(args[1], 1);
        if (item == null) {
            player.sendMessage("该物品暂不可领取。使用 /space items 查看目录。");
            return true;
        }
        if (amount > item.getMaxStackSize()) {
            player.sendMessage("该物品每次最多领取 " + item.getMaxStackSize() + " 件。");
            return true;
        }
        item.setAmount(amount);
        giveItem(player, item);
        player.sendMessage("已领取 " + args[1] + " × " + amount + "。");
        return true;
    }

    private boolean canGive(Player player) {
        return access(player).privileged();
    }

    void giveItem(Player player, ItemStack item) {
        for (ItemStack overflow : player.getInventory().addItem(item).values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), overflow);
        }
    }

    private boolean prospect(CommandSender sender, String[] args) {
        World world = Bukkit.getWorld(getConfig().getString("prospecting.world-name", ""));
        if (world == null) {
            sender.sendMessage("主世界勘探尚未启用。");
            return true;
        }
        if (args.length == 3 && sender.hasPermission(ADMIN)) {
            try {
                int x = Integer.parseInt(args[1]);
                int z = Integer.parseInt(args[2]);
                if (Math.abs((long) x) > 100_000 || Math.abs((long) z) > 100_000) {
                    sender.sendMessage("勘探坐标超出开发服测试范围。");
                    return true;
                }
                var deposits = materials.markedTin(world.getChunkAt(x >> 4, z >> 4));
                deposits.forEach(block -> sendOre(sender, block));
                if (deposits.isEmpty()) {
                    sender.sendMessage("该区块没有已登记的锡矿。");
                }
            } catch (NumberFormatException invalid) {
                sender.sendMessage("/space prospect <方块 X> <方块 Z>");
            }
            return true;
        }
        if (args.length != 1 || (sender instanceof Player player && !DimensionPlugin.canPlay(player))) {
            return false;
        }
        Location origin = sender instanceof Player player && player.getWorld().equals(world)
                ? player.getLocation() : world.getSpawnLocation();
        var found = java.util.Arrays.stream(world.getLoadedChunks()).flatMap(chunk -> materials.markedTin(chunk).stream())
                .min(Comparator.comparingDouble(block -> block.getLocation().distanceSquared(origin)));
        if (found.isPresent()) {
            sendOre(sender, found.get());
        } else {
            sender.sendMessage("已加载区块没有登记的锡矿。锡矿只在启用后的新区块自然生成。");
        }
        return true;
    }

    private static void sendOre(CommandSender sender, org.bukkit.block.Block block) {
        sender.sendMessage("自然锡矿 " + block.getWorld().getName() + " X " + block.getX()
                + " Y " + block.getY() + " Z " + block.getZ());
    }

    private void visitProspectingSite(Player player) {
        World world = Bukkit.getWorld(getConfig().getString("prospecting.world-name", ""));
        if (!getConfig().getBoolean("testing.allow-item-claims") || world == null
                || !getConfig().isInt("prospecting.sample-x") || !getConfig().isInt("prospecting.sample-z")) {
            player.sendMessage("此服未配置测试矿点传送。");
            return;
        }
        int x = getConfig().getInt("prospecting.sample-x");
        int z = getConfig().getInt("prospecting.sample-z");
        var deposits = materials.markedTin(world.getChunkAt(x >> 4, z >> 4));
        if (deposits.isEmpty()) {
            player.sendMessage("测试矿脉已采完。使用 /space prospect 查询其他矿点。");
            return;
        }
        var surface = world.getHighestBlockAt(x, z, org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Location destination = safe(surface.getLocation().add(0.5, 1, 0.5));
        if (destination == null || !teleport(player, destination)) {
            player.sendMessage("矿点上方找不到安全落脚处。");
        }
        deposits.forEach(block -> sendOre(player, block));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 0) return List.of();
        SpaceAccess rights = access(sender);
        if (!rights.privileged()) return List.of();
        List<String> choices = args.length == 1
                ? List.of("status", "guide", "launch", "gear", "oxygen", "enter", "return", "gal", "vanilla", "chat", "blocks", "items", "give", "prospect", "mine")
                : args.length == 2 && "give".equalsIgnoreCase(args[0]) ? catalogIds : List.of();
        return choices.stream()
                .filter(value -> value.startsWith(args[args.length - 1].toLowerCase(java.util.Locale.ROOT)))
                .toList();
    }

    private void showBlockCatalog(Player player) {
        var entries = LunarBlockCatalog.entries();
        player.sendMessage("旧方块登记目录共 " + entries.size() + " 项。已可领取的方块 ID：");
        var ids = new LinkedHashSet<String>();
        for (var entry : entries) {
            ids.add(entry.id());
            entry.existingFeatures().forEach(feature -> ids.add(feature.key().getKey()));
        }
        ids.stream().filter(id -> testBlockItem(id, 1) != null).forEach(player::sendMessage);
    }

    boolean earthWorld(World world) {
        return world.getEnvironment() == World.Environment.NORMAL && world.getName().equals(earthName);
    }

    CatalogBlocks earthBlocks() { return blocks; }
    EarthWear earthWear() { return earthWear; }

    ItemStack earthItem(String id, int amount) {
        return Objects.requireNonNull(testBlockItem(id, amount), "Missing item " + id);
    }

    LunarMaterials lunarMaterials() { return materials; }

    String pickBlockId(org.bukkit.block.Block block) {
        String id = utilityBlocks.idAt(block);
        if (id == null) id = blocks.idAt(block);
        return id != null ? id : materials.pickBlockId(block);
    }

    String earthId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        var pdc = item.getItemMeta().getPersistentDataContainer();
        String id = pdc.get(catalogKey, PersistentDataType.STRING);
        if (id == null) id = pdc.get(compatibilityKey, PersistentDataType.STRING);
        if (id == null) id = utilityBlocks.itemId(item);
        if (RocketPlatform.PAD_ID.equals(id) && RocketPlatform.padCarrier(item.getType())) return id;
        if (id != null) return earthCarriers.get(id) == item.getType() ? id : null;
        var part = materials.partOf(item);
        return part == null ? null : part.id();
    }

    private ItemStack testBlockItem(String id, int amount) {
        ItemStack item = utilityBlocks.item(id, amount);
        if (item == null) item = blocks.item(id, amount);
        if (item == null) item = materials.item(id, amount);
        return item != null ? item : compatibilityItems.item(id, amount);
    }

    private List<String> availableIds() {
        var ids = new LinkedHashSet<>(LunarMaterials.itemIds());
        for (var entry : LunarBlockCatalog.entries()) {
            ids.add(entry.id());
            entry.existingFeatures().forEach(feature -> ids.add(feature.key().getKey()));
        }
        ids.addAll(compatibilityItems.ids());
        return ids.stream().filter(id -> testBlockItem(id, 1) != null).toList();
    }

    private void openConsole(Player player, boolean galMenu) {
        String icons = "textures/ui/shenggaladimensions/";
        var buttons = List.of(new GalMenu.Button(LABELS[0], icons + "status.png"),
                new GalMenu.Button(LABELS[1], icons + "moon.png"),
                new GalMenu.Button(LABELS[2], icons + "return.png"));
        openActions(player, TITLE, status(player), buttons,
                List.of(Material.COMPASS, Material.FIREWORK_ROCKET, Material.RECOVERY_COMPASS),
                index -> {
                    if (index == 1) launch(player);
                    else perform(player, index);
                }, galMenu);
    }

    void machineMenu(Player player, GalMenu menu, IntConsumer result, Runnable vanilla) {
        master.sdk().menu(player, menu, result, vanilla);
    }

    void openActions(Player player, String title, String description, List<GalMenu.Button> buttons,
                     List<Material> icons, IntConsumer action, boolean useGal) {
        openActions(player, new GalMenu(title, description, buttons), icons, action, useGal);
    }

    void openActions(Player player, GalMenu menu, List<Material> icons, IntConsumer action, boolean useGal) {
        UUID world = player.getWorld().getUID();
        IntConsumer choose = index -> {
            boolean closed = menu.canvas != null && (index == GalMenu.CLOSED || index == GalMenu.UNAVAILABLE);
            if (isEnabled() && player.isOnline() && DimensionPlugin.canPlay(player)
                    && player.getWorld().getUID().equals(world)
                    && (closed || (index >= 0 && index < menu.buttons.size()))) {
                action.accept(index);
            }
        };
        Runnable vanilla = () -> {
            if (isEnabled() && player.isOnline() && DimensionPlugin.canPlay(player)
                    && player.getWorld().getUID().equals(world)) {
                player.openInventory(new ActionMenu(menu, icons, choose).getInventory());
            }
        };
        if (!useGal) {
            vanilla.run();
            return;
        }
        master.sdk().menu(player, menu, choose, vanilla);
    }

    private void perform(Player player, int index) {
        switch (index) {
            case 0 -> player.sendMessage(status(player));
            case 1 -> enter(player, false);
            case 2 -> returnHome(player);
            case GalMenu.UNAVAILABLE -> player.sendMessage("终端超时，请从 /cd 重新打开航行终端。");
            default -> { }
        }
    }

    private String status(Player player) {
        if (lunar == null) {
            return "月面试验区尚未加载。";
        }
        return isLunar(player.getWorld())
                ? "当前位于月面试验区。选择安全返回即可返航。"
                : "月面试验区可用。请在发射平台整备火箭。";
    }

    private void publishStatus(Player player) {
        if (isEnabled() && player.isOnline() && DimensionPlugin.canPlay(player)) {
            master.notifyToClient(player, "shenggala_dimensions", "server", "Status", Map.of(
                    "version", 1,
                    "available", lunar != null,
                    "world", player.getWorld().getKey().toString(),
                    "inLunarField", isLunar(player.getWorld())));
        }
    }
    private void launch(Player player) {
        rocketPlatform.launchNearby(player);
    }

    boolean landOnMoon(Player player, Location pad) {
        enter(player, true);
        if (!isLunar(player.getWorld())) return false;
        remember(player, pad);
        return true;
    }

    boolean moonAvailable() { return lunar != null; }

    private void enter(Player player, boolean launch) {
        if (!access(player).canTravel(true, false, launch)) return;
        if (lunar == null || isLunar(player.getWorld()) || player.isDead()
                || player.isInsideVehicle() || player.isGliding()) {
            player.sendMessage("当前无法进入月面试验区。");
            return;
        }
        Location destination = safe(LunarGenerator.arrival(lunar));
        Location origin = player.getLocation();
        if (destination == null) return;
        if (launch) pendingLaunches.put(player.getUniqueId(), destination.clone());
        try {
            if (!teleport(player, destination)) {
                player.sendMessage("无法抵达安全着陆点。");
                return;
            }
        } finally {
            if (launch) pendingLaunches.remove(player.getUniqueId());
        }
        remember(player, origin);
        player.sendMessage("已着陆月球。着陆点可补氧，从 /cd 星系探索查看氧量或返回。");
    }

    private void returnHome(Player player) {
        if (!isLunar(player.getWorld())) {
            player.sendMessage("当前不在月面试验区。");
            return;
        }
        Location destination = returnLocation(player);
        if (destination == null || !teleport(player, destination)) {
            player.sendMessage("当前没有可用的安全返回点，请稍后重试。");
            return;
        }
        player.sendMessage("已安全返回。");
    }

    private Location returnLocation(Player player) {
        Location origin = remembered(player);
        Location destination = origin == null || isLunar(origin.getWorld()) ? null : safe(origin);
        if (destination != null) {
            return destination;
        }
        for (World world : Bukkit.getWorlds()) {
            if (!isLunar(world) && (destination = safe(world.getSpawnLocation())) != null) {
                return destination;
            }
        }
        return null;
    }

    Location safe(Location location) {
        var safety = MultiverseCoreApi.get().getBlockSafety();
        if (safety.canSpawnAtLocationSafely(location)) {
            return location;
        }
        return safety.findSafeSpawnLocation(location, 8, 8);
    }

    private boolean teleport(Player player, Location target) {
        if (!player.teleport(target) || !Objects.equals(player.getWorld(), target.getWorld())) {
            return false;
        }
        player.setVelocity(new Vector());
        player.setFallDistance(0);
        return true;
    }

    private void remember(Player player, Location point) {
        String value = "%s,%s,%s,%s,%s,%s".formatted(point.getWorld().getUID(), point.getX(), point.getY(),
                point.getZ(), point.getYaw(), point.getPitch());
        player.getPersistentDataContainer().set(originKey, PersistentDataType.STRING, value);
    }

    private Location remembered(Player player) {
        String value = player.getPersistentDataContainer().get(originKey, PersistentDataType.STRING);
        if (value == null) {
            return null;
        }
        String[] parts = value.split(",", -1);
        if (parts.length != 6) {
            return null;
        }
        try {
            World world = Bukkit.getWorld(UUID.fromString(parts[0]));
            if (world == null) {
                return null;
            }
            Location point = new Location(world, Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                    Double.parseDouble(parts[3]), Float.parseFloat(parts[4]), Float.parseFloat(parts[5]));
            point.checkFinite();
            return point;
        } catch (IllegalArgumentException invalidPoint) {
            return null;
        }
    }

    boolean isLunar(World world) {
        return world != null && SpaceAccess.restricted(world.getName(), world.getGenerator() instanceof LunarGenerator);
    }

    private void updateGravity(Player player, boolean inLunarField) {
        var attribute = player.getAttribute(Attribute.GRAVITY);
        if (attribute == null) {
            return;
        }
        boolean applied = attribute.getModifiers().stream().anyMatch(mod -> gravity.getKey().equals(mod.getKey()));
        if (inLunarField && !applied) {
            attribute.addModifier(gravity);
        } else if (!inLunarField && applied) {
            attribute.removeModifier(gravity);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location to = event.getTo();
        if (to == null || !isLunar(to.getWorld())) return;
        Player player = event.getPlayer();
        boolean launch = event.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN
                && to.equals(pendingLaunches.get(player.getUniqueId()));
        if (!access(player).canTravel(true, player.getWorld().equals(to.getWorld()), launch)) {
            event.setCancelled(true);
            player.sendMessage("月面试验区暂未开放直达传送。");
        }
    }

    // Spigot gives portals a separate HandlerList.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        onTeleport(event);
    }

    private void evacuate(Player player) {
        if (!player.isOnline() || player.isDead() || !isLunar(player.getWorld()) || DimensionPlugin.canPlay(player)) return;
        updateGravity(player, false);
        Location destination = returnLocation(player);
        if (destination == null || !teleport(player, destination)) {
            player.kickPlayer("月面试验区未开放且安全返回点暂时不可用，请联系管理员。");
        }
    }

    private void checkWorld(Player player) {
        boolean moon = isLunar(player.getWorld());
        boolean allowed = moon && DimensionPlugin.canPlay(player);
        updateGravity(player, allowed);
        if (moon && !allowed) Bukkit.getScheduler().runTask(this, () -> evacuate(player));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        compatibilityItems.refreshNames(event.getPlayer().getInventory());
        rocketPlatform.recover(event.getPlayer());
        checkWorld(event.getPlayer());
    }

    private void discoverRecipes(Player player) {
        materials.discover(player);
        earthRecipes.discover(player);
        recipeBookSynced.add(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorkbenchOpen(org.bukkit.event.inventory.InventoryOpenEvent event) {
        if (event.getInventory().getType() == org.bukkit.event.inventory.InventoryType.WORKBENCH
                && event.getPlayer() instanceof Player player && canPlay(player)
                && !recipeBookSynced.contains(player.getUniqueId())) {
            discoverRecipes(player);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onStorageOpen(org.bukkit.event.inventory.InventoryOpenEvent event) {
        var inventory = event.getInventory();
        if (inventory.getLocation() != null || inventory.getType() == org.bukkit.event.inventory.InventoryType.ENDER_CHEST) {
            compatibilityItems.refreshNames(inventory);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        recipeBookSynced.remove(event.getPlayer().getUniqueId());
        rocketPlatform.abort(event.getPlayer());
        updateGravity(event.getPlayer(), false);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        checkWorld(player);
        if (isLunar(event.getFrom()) && !isLunar(player.getWorld())) {
            player.getPersistentDataContainer().remove(originKey);
            lifeSupport.leave(player);
        }
        publishStatus(player);
    }

    private boolean offEarth(World world) {
        return world != null && !earthWorld(world) && (isLunar(world)
                || getConfig().getStringList("dimension.additional-space-worlds").contains(world.getName()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpaceBed(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK
                || !(event.getClickedBlock().getBlockData() instanceof Bed bed)) return;
        Player player = event.getPlayer();
        if (!offEarth(player.getWorld()) || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
        var hands = player.getInventory();
        if (player.isSneaking() && (!hands.getItemInMainHand().getType().isAir()
                || !hands.getItemInOffHand().getType().isAir())) return;
        event.setCancelled(true);
        var clicked = event.getClickedBlock();
        var head = bed.getPart() == Bed.Part.HEAD ? clicked : clicked.getRelative(bed.getFacing());
        var foot = head.getRelative(bed.getFacing().getOppositeFace());
        if (!(head.getBlockData() instanceof Bed top) || top.getPart() != Bed.Part.HEAD
                || !(foot.getBlockData() instanceof Bed bottom) || bottom.getPart() != Bed.Part.FOOT
                || top.getFacing() != bottom.getFacing() || head.getType() != foot.getType()) return;
        head.setType(Material.AIR, false);
        foot.setType(Material.AIR, true);
        head.getWorld().createExplosion(head.getLocation().add(.5, .5, .5), 5F, true, true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (!offEarth(player.getWorld()) && !offEarth(event.getRespawnLocation().getWorld())) return;
        World earth = Bukkit.getWorld(earthName);
        if (earth == null || offEarth(earth)) earth = Bukkit.getWorlds().getFirst();
        // Spigot resolves the bed exit and returns null for a missing or obstructed spawn.
        Location personal = player.getRespawnLocation();
        if (personal != null && earth.equals(personal.getWorld())) {
            event.setRespawnLocation(personal);
            return;
        }
        Location spawn = earth.getSpawnLocation();
        event.setRespawnLocation(Objects.requireNonNullElse(safe(spawn), spawn));
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof ItemCatalog catalog) {
            event.setCancelled(true);
            int slot = event.getRawSlot();
            if (!(event.getWhoClicked() instanceof Player player) || !DimensionPlugin.canPlay(player)) return;
            if ((slot == ItemCatalog.PREVIOUS && catalog.page > 0)
                    || (slot == ItemCatalog.NEXT && catalog.page + 1 < catalog.pages)) {
                int target = slot == ItemCatalog.NEXT ? catalog.page + 1 : catalog.page - 1;
                Bukkit.getScheduler().runTask(this, () -> {
                    if (player.isOnline() && DimensionPlugin.canPlay(player) && player.getOpenInventory().getTopInventory().getHolder() == catalog) {
                        player.openInventory(new ItemCatalog(target).getInventory());
                    }
                });
            } else if (slot >= 0 && slot < catalog.visible.size() && canGive(player)) {
                giveItem(player, testBlockItem(catalog.visible.get(slot), 1));
            }
            return;
        }
        if (!(event.getView().getTopInventory().getHolder() instanceof ActionMenu menu)) {
            return;
        }
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= menu.options || menu.used || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        menu.used = true;
        Bukkit.getScheduler().runTask(this, () -> {
            if (player.getOpenInventory().getTopInventory().getHolder() == menu) {
                menu.notifyClose = false;
                player.closeInventory();
                menu.choose.accept(slot);
            }
        });
    }

    @EventHandler
    public void onActionClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof ActionMenu menu && menu.notifyClose && isEnabled()) {
            menu.notifyClose = false;
            Bukkit.getScheduler().runTask(this, () -> menu.choose.accept(GalMenu.CLOSED));
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof ActionMenu
                || event.getView().getTopInventory().getHolder() instanceof ItemCatalog) {
            event.setCancelled(true);
        }
    }

    private final class ItemCatalog implements InventoryHolder {
        static final int PAGE_SIZE = 45;
        static final int PREVIOUS = 45;
        static final int NEXT = 53;
        private final int page;
        private final int pages;
        private final List<String> visible;
        private final Inventory inventory;

        private ItemCatalog(int page) {
            this.page = page;
            pages = Math.max(1, (catalogIds.size() + PAGE_SIZE - 1) / PAGE_SIZE);
            visible = catalogIds.subList(page * PAGE_SIZE, Math.min((page + 1) * PAGE_SIZE, catalogIds.size()));
            inventory = Bukkit.createInventory(this, 54, "星系物品目录 " + (page + 1) + "/" + pages);
            for (int slot = 0; slot < visible.size(); slot++) {
                inventory.setItem(slot, testBlockItem(visible.get(slot), 1));
            }
            if (page > 0) inventory.setItem(PREVIOUS, pageArrow("上一页"));
            if (page + 1 < pages) inventory.setItem(NEXT, pageArrow("下一页"));
        }

        private ItemStack pageArrow(String name) {
            ItemStack arrow = new ItemStack(Material.ARROW);
            var meta = arrow.getItemMeta();
            meta.setDisplayName(name);
            arrow.setItemMeta(meta);
            return arrow;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private static final class ActionMenu implements InventoryHolder {
        private final Inventory inventory;
        private final IntConsumer choose;
        private final int options;
        private boolean used;
        private boolean notifyClose;

        private ActionMenu(GalMenu menu, List<Material> icons, IntConsumer choose) {
            this.choose = choose;
            this.notifyClose = menu.canvas != null;
            this.options = menu.buttons.size();
            inventory = Bukkit.createInventory(this, ((options + 8) / 9) * 9, menu.title);
            for (int slot = 0; slot < options; slot++) {
                var item = new ItemStack(icons.get(slot));
                var meta = item.getItemMeta();
                meta.setDisplayName(menu.buttons.get(slot).label);
                if (!menu.content.isEmpty()) meta.setLore(menu.content.lines().toList());
                item.setItemMeta(meta);
                inventory.setItem(slot, item);
            }
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
