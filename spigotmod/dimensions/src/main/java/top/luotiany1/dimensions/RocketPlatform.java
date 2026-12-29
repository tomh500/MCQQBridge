package top.luotiany1.dimensions;

import java.util.List;
import java.util.UUID;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import top.luotiany1.mcqq.crossplay.GalCanvas;
import top.luotiany1.mcqq.crossplay.GalMenu;
import static top.luotiany1.dimensions.LunarMaterials.Part;

/** The interaction entity owns the saved state. Its visual is saved as a passenger. */
final class RocketPlatform implements Listener {
    static final String PAD_ID = "flight_platform_parts";
    static final double PAD_HEIGHT = 3.0 / 16;
    static final double ROCKET_BASE = 0.4;
    private final DimensionPlugin plugin;
    private final LunarMaterials materials;
    private final CatalogBlocks blocks;
    private final NamespacedKey tierKey;
    private final NamespacedKey ownerKey;
    private final NamespacedKey fuelKey;
    private final NamespacedKey fuelMb;
    private final NamespacedKey modelKey;
    private final NamespacedKey recoveryKey;
    private final EarthCargo cargo;
    private final java.util.Map<UUID, Flight> flights = new java.util.HashMap<>();
    private final java.util.Set<UUID> parachuting = new java.util.HashSet<>();

    RocketPlatform(DimensionPlugin plugin, LunarMaterials materials, CatalogBlocks blocks) {
        this.plugin = plugin;
        this.materials = materials;
        this.blocks = blocks;
        tierKey = new NamespacedKey(plugin, "deployed_rocket");
        ownerKey = new NamespacedKey(plugin, "rocket_owner");
        fuelKey = new NamespacedKey(plugin, "rocket_fuel");
        fuelMb = new NamespacedKey(plugin, "rocket_fuel_mb");
        modelKey = new NamespacedKey(plugin, "rocket_item_id");
        recoveryKey = new NamespacedKey(plugin, "flight_recovery");
        blocks.padOccupiedBy(center -> rocketAt(center) != null);
        cargo = new EarthCargo(plugin, this);
        Bukkit.getPluginManager().registerEvents(cargo, plugin);
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (var world : Bukkit.getWorlds()) world.getEntitiesByClass(Interaction.class).forEach(this::align);
        });
    }

    static boolean padCarrier(Material type) {
        return type == Material.IRON_TRAPDOOR || type == Material.POLISHED_DEEPSLATE;
    }

    // Legacy rockets stand at y + 1, flat pads at y + 3/16. Both share the same block.
    static int padY(double y) {
        return (int) Math.floor(y - PAD_HEIGHT);
    }

    private static Block platformBlock(Location location) {
        return location.getWorld().getBlockAt(location.getBlockX(), padY(location.getY()), location.getBlockZ());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void restoreRockets(EntitiesLoadEvent event) {
        for (var entity : event.getEntities()) {
            if (entity instanceof Interaction rocket && tier(rocket) != null) {
                Bukkit.getScheduler().runTask(plugin, () -> align(rocket));
            }
        }
    }

    private void align(Interaction rocket) {
        if (!rocket.isValid() || busy(rocket)) return;
        Part part = tier(rocket);
        if (part == null) return;
        var location = rocket.getLocation();
        var center = platformBlock(location);
        var passengers = rocket.getPassengers();
        if (passengers.stream().anyMatch(passenger -> !(passenger instanceof ItemDisplay))) return;
        if (center.getType() == Material.IRON_TRAPDOOR
                && Math.abs(location.getY() - center.getY() - ROCKET_BASE) >= 0.0001
                && PAD_ID.equals(blocks.idAt(center))) {
            passengers.forEach(rocket::removePassenger);
            rocket.teleport(rocketLocation(center));
            passengers.forEach(rocket::addPassenger);
        }
        // A save during ascent contains the pad entity but not the temporary seat carrying its model.
        if (passengers.isEmpty() && PAD_ID.equals(blocks.idAt(center))) {
            ItemDisplay display = spawnModel(rocket, part);
            if (!rocket.addPassenger(display)) display.remove();
        }
    }

    static int capacity(Part part) {
        return switch (part) {
            case ROCKET -> 1;
            case ROCKET_T2, CARGO_ROCKET -> 2;
            case ROCKET_T3 -> 3;
            default -> 0;
        };
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlatformUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND
                || !canUse(event.getPlayer())) return;
        Block clicked = event.getClickedBlock();
        if (!PAD_ID.equals(blocks.idAt(clicked))) return;
        Player player = event.getPlayer();
        Block center = blocks.padCenter(clicked);
        if (center == null) {
            if (rocketPart(event.getItem()) == Part.ROCKET) {
                event.setCancelled(true);
                player.sendMessage("请用九块航行平台组件铺成同一高度的 3×3 平台。");
            }
            return;
        }
        var rocket = rocketAt(center);
        if (rocket != null) {
            event.setCancelled(true);
            open(player, rocket);
            return;
        }
        Part tier = rocketPart(event.getItem());
        if (tier == null || capacity(tier) == 0) return;
        event.setCancelled(true);
        if (!center.getRelative(BlockFace.UP).getType().isAir()
                || !center.getRelative(0, 2, 0).getType().isAir()
                || !center.getRelative(0, 3, 0).getType().isAir()) {
            player.sendMessage("请清空平台中心上方三格。");
            return;
        }
        deploy(player, center, tier);
    }

    private Part rocketPart(ItemStack item) {
        String id = plugin.earthId(item);
        return tierOne(id)
                ? Part.ROCKET : materials.partOf(item);
    }

    static boolean tierOne(String id) {
        return "core_rocket_tier1".equals(id) || "legacy_rocket_tier1".equals(id)
                || "legacy_rocket_tier1_prefueled".equals(id) || id != null && EarthCargo.slots(id) > 0;
    }

    static String tierOneName(String id) {
        if ("legacy_rocket_tier1_prefueled".equals(id)) return "一级火箭 · 已加满燃料";
        int slots = EarthCargo.slots(id);
        return slots == 0 ? "一级火箭" : "一级火箭 · " + slots + " 格货舱";
    }

    private ItemStack model(Interaction rocket, Part part) {
        String id = rocket.getPersistentDataContainer().getOrDefault(modelKey, PersistentDataType.STRING, part.id());
        return plugin.earthItem(id, 1);
    }

    private ItemDisplay spawnModel(Interaction rocket, Part tier) {
        return plugin.spawnDisplay("rocket_display", rocket.getLocation(), entity -> {
            entity.setInvulnerable(true);
            entity.setBillboard(Display.Billboard.VERTICAL);
            ItemStack model = model(rocket, tier);
            entity.setItemStack(model.getItemMeta().hasItemModel() ? model : new ItemStack(Material.FIREWORK_ROCKET));
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
        });
    }

    static int restoredFuel(boolean prefilled, int stored, int maximum) {
        return prefilled ? maximum : Math.clamp(stored, 0, maximum);
    }

    private ItemStack recoveredItem(Interaction rocket, Part part) {
        var item = model(rocket, part);
        int remaining = fuel(rocket, part);
        if (remaining > 0) {
            var meta = item.getItemMeta();
            meta.getPersistentDataContainer().set(fuelMb, PersistentDataType.INTEGER, remaining);
            var lore = new java.util.ArrayList<String>();
            if (meta.hasLore()) lore.addAll(meta.getLore());
            lore.add("燃料 " + remaining + " / " + capacity(part) * 1000 + " mB");
            meta.setLore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    private void deploy(Player player, Block center, Part tier) {
        int slot = player.getInventory().getHeldItemSlot();
        ItemStack held = player.getInventory().getItem(slot);
        if (held == null || rocketPart(held) != tier) return;
        ItemStack snapshot = held.clone();
        String itemId = plugin.earthId(held);
        if (itemId == null) return;
        boolean prefilled = itemId.equals("legacy_rocket_tier1_prefueled");
        int stored = held.getItemMeta().getPersistentDataContainer().getOrDefault(fuelMb, PersistentDataType.INTEGER, 0);
        Location location = rocketLocation(center);
        var world = center.getWorld();
        var rocket = world.spawn(location, Interaction.class, entity -> {
            entity.setPersistent(true);
            entity.setInvulnerable(true);
            entity.setInteractionWidth(0.9f);
            entity.setInteractionHeight(2.0f);
            var data = entity.getPersistentDataContainer();
            data.set(tierKey, PersistentDataType.STRING, tier.id());
            data.set(ownerKey, PersistentDataType.STRING, player.getUniqueId().toString());
            data.set(modelKey, PersistentDataType.STRING, prefilled ? "legacy_rocket_tier1" : itemId);
            setFuel(entity, restoredFuel(prefilled, stored, capacity(tier) * 1000));
        });
        if (!rocket.isValid()) return;
        ItemDisplay display = null;
        try {
            display = spawnModel(rocket, tier);
            if (!display.isValid() || !rocket.addPassenger(display)) {
                remove(rocket, display);
                player.sendMessage("火箭部署失败，物品已保留。");
                return;
            }
        } catch (RuntimeException error) {
            remove(rocket, display);
            throw error;
        }
        if (!snapshot.equals(player.getInventory().getItem(slot))) {
            remove(rocket, display);
            return;
        }
        if (player.getGameMode() != GameMode.CREATIVE) take(player, slot);
        player.sendMessage("已部署" + tier.name + "。右击火箭或平台中心整备。");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRocketUse(PlayerInteractAtEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !(event.getRightClicked() instanceof Interaction rocket)
                || tier(rocket) == null) return;
        event.setCancelled(true);
        if (canUse(event.getPlayer())) open(event.getPlayer(), rocket);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void retainOccupiedPad(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!PAD_ID.equals(blocks.idAt(block))) return;
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (rocketAt(block.getRelative(x, 0, z)) != null) {
                    event.setCancelled(true);
                    event.getPlayer().sendMessage("请先回收平台上的火箭。");
                    return;
                }
            }
        }
    }

    private void open(Player player, Interaction rocket) {
        Part part = tier(rocket);
        int reserve = fuel(rocket, part);
        UUID id = rocket.getUniqueId();
        if (busy(rocket)) return;
        var buttons = new java.util.ArrayList<>(List.of(
                new GalMenu.Button("加注一罐燃料", "textures/ui/shenggaladimensions/fuel.png"),
                new GalMenu.Button("乘坐并点火", "textures/ui/shenggaladimensions/rocket.png"),
                new GalMenu.Button("回收火箭", "textures/ui/shenggaladimensions/rocket.png")));
        var icons = new java.util.ArrayList<>(List.of(Material.BLAZE_POWDER, Material.FIREWORK_ROCKET, Material.CHEST));
        if (slots(rocket) > 0) {
            buttons.add(new GalMenu.Button("货舱 · " + slots(rocket) + " 格", "textures/ui/shenggaladimensions/rocket.png"));
            icons.add(Material.BARREL);
        }
        plugin.openActions(player, part.name + "整备", "燃料 " + reserve + " / " + capacity(part) * 1000 + " mB",
                buttons, icons, choice -> {
            if (!(Bukkit.getEntity(id) instanceof Interaction current) || !current.isValid()
                    || current.getWorld() != player.getWorld()
                    || !canUse(player) || player.getLocation().distanceSquared(current.getLocation()) > 36) return;
            if (!player.getUniqueId().toString().equals(current.getPersistentDataContainer()
                    .get(ownerKey, PersistentDataType.STRING))) {
                player.sendMessage("只有部署者可以整备或回收这枚火箭。");
                return;
            }
            if (busy(current)) return;
            if (choice == 0) refuel(player, current, part);
            else if (choice == 1) board(player, current);
            else if (choice == 2) recover(player, current, part);
            else if (choice == 3 && slots(current) > 0) cargo.open(player, current);
        }, true);
    }

    private void refuel(Player player, Interaction rocket, Part part) {
        int current = fuel(rocket, part);
        if (current == capacity(part) * 1000) {
            player.sendMessage("燃料已经加满。");
            return;
        }
        int slot = -1;
        var contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            if (EarthFluids.fuelVolume(plugin, contents[i]) > 0) {
                slot = i;
                break;
            }
        }
        boolean canister = slot >= 0;
        boolean bucket = false;
        boolean hasBucket = false;
        if (!canister) {
            for (int i = 0; i < contents.length; i++) {
                if (!"core_bucket_fuel".equals(plugin.earthId(contents[i]))) continue;
                hasBucket = true;
                if (capacity(part) * 1000 - current >= 1000) {
                    bucket = true;
                    slot = i;
                }
                break;
            }
        }
        if (slot < 0) slot = materials.find(player, Part.FUEL);
        if (slot < 0) {
            player.sendMessage(hasBucket ? "余量不足以倒入整桶燃料，请用燃料罐或加注机。"
                    : "背包里没有可用的燃料罐或燃料桶。");
            return;
        }
        int volume = canister ? EarthFluids.fuelVolume(plugin, contents[slot]) : 1000;
        int total = Math.min(capacity(part) * 1000, current + volume);
        int remaining = volume - (total - current);
        take(player, slot);
        if (canister) plugin.giveItem(player, EarthFluids.fuelContainer(plugin, remaining));
        else if (bucket) plugin.giveItem(player, new ItemStack(Material.BUCKET));
        else cargo.credit(player, remaining);
        setFuel(rocket, total);
        player.sendMessage("已加注燃料 " + total + " / " + capacity(part) * 1000 + " mB。");
    }

    private void recover(Player player, Interaction rocket, Part part) {
        if (cargo.loaded(rocket)) {
            player.sendMessage("请先清空货舱。");
            return;
        }
        var item = recoveredItem(rocket, part);
        for (var passenger : rocket.getPassengers()) {
            if (passenger instanceof ItemDisplay) passenger.remove();
        }
        rocket.remove();
        plugin.giveItem(player, item);
    }

    private int fuel(Interaction rocket, Part part) {
        var data = rocket.getPersistentDataContainer();
        int legacy = Math.clamp(data.getOrDefault(fuelKey, PersistentDataType.INTEGER, 0), 0, capacity(part));
        return Math.clamp(data.getOrDefault(fuelMb, PersistentDataType.INTEGER, legacy * 1000),
                0, capacity(part) * 1000);
    }

    private void setFuel(Interaction rocket, int amount) {
        var data = rocket.getPersistentDataContainer();
        data.remove(fuelKey);
        data.set(fuelMb, PersistentDataType.INTEGER, amount);
    }

    int slots(Interaction rocket) {
        return EarthCargo.slots(rocket.getPersistentDataContainer().get(modelKey, PersistentDataType.STRING));
    }

    int fuelSpace(Interaction rocket) {
        var part = tier(rocket);
        return capacity(part) * 1000 - fuel(rocket, part);
    }

    void fill(Interaction rocket, int amount) {
        if (amount <= 0 || amount > fuelSpace(rocket)) throw new IllegalArgumentException("Invalid rocket fuel");
        setFuel(rocket, fuel(rocket, tier(rocket)) + amount);
    }

    boolean available(Player player, Interaction rocket) {
        return rocket.isValid() && rocket.getWorld() == player.getWorld() && canUse(player)
                && owns(player, rocket) && !busy(rocket) && tier(rocket) != null
                && player.getLocation().distanceSquared(rocket.getLocation()) <= 64;
    }

    Interaction attached(Player player, Block machine) {
        for (var face : List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)) {
            for (int offset = -1; offset <= 1; offset++) {
                var center = machine.getRelative(face.getModX() * 2 + face.getModZ() * offset,
                        0, face.getModZ() * 2 + face.getModX() * offset);
                if (!center.getWorld().isChunkLoaded(center.getX() >> 4, center.getZ() >> 4)
                        || !PAD_ID.equals(blocks.idAt(center))) continue;
                var rocket = rocketAt(center);
                if (rocket != null && available(player, rocket) && complete(center)) return rocket;
            }
        }
        return null;
    }

    private void take(Player player, int slot) {
        ItemStack held = player.getInventory().getItem(slot);
        held.setAmount(held.getAmount() - 1);
        player.getInventory().setItem(slot, held.getAmount() > 0 ? held : null);
    }

    private Part tier(Interaction rocket) {
        String id = rocket.getPersistentDataContainer().get(tierKey, PersistentDataType.STRING);
        for (Part part : Part.values()) if (part.id().equals(id) && capacity(part) > 0) return part;
        return null;
    }

    private boolean complete(Block center) {
        return center.equals(blocks.padCenter(center));
    }

    private Interaction rocketAt(Block center) {
        return center.getWorld().getNearbyEntities(rocketLocation(center), 0.45, 1, 0.45).stream()
                .filter(Interaction.class::isInstance).map(Interaction.class::cast)
                .filter(rocket -> rocket.isValid() && tier(rocket) != null
                        && center.equals(platformBlock(rocket.getLocation())))
                .findFirst().orElse(null);
    }

    private static Location rocketLocation(Block center) {
        return center.getLocation().add(0.5, ROCKET_BASE, 0.5);
    }

    private static boolean canUse(Player player) {
        return DimensionPlugin.canPlay(player)
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.CREATIVE);
    }

    void launchNearby(Player player) {
        var rocket = player.getNearbyEntities(4, 3, 4).stream().filter(Interaction.class::isInstance)
                .map(Interaction.class::cast).filter(r -> tier(r) == Part.ROCKET && owns(player, r))
                .min(java.util.Comparator.comparingDouble(r -> r.getLocation().distanceSquared(player.getLocation())));
        rocket.ifPresentOrElse(r -> board(player, r), () -> player.sendMessage("请在平台上部署一级火箭并加注燃料。"));
    }

    private boolean owns(Player player, Interaction rocket) {
        return player.getUniqueId().toString().equals(rocket.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING));
    }

    private boolean busy(Interaction rocket) {
        return flights.values().stream().anyMatch(f -> f.rocket.equals(rocket));
    }

    private void board(Player player, Interaction rocket) {
        if (!canUse(player) || !owns(player, rocket) || busy(rocket) || player.isInsideVehicle()
                || player.isGliding() || flights.containsKey(player.getUniqueId())) return;
        if (player.getPersistentDataContainer().has(recoveryKey, PersistentDataType.STRING)) {
            recover(player);
            return;
        }
        if (!plugin.moonAvailable()) {
            player.sendMessage("月面暂不可用，请稍后再发射。火箭和燃料已保留。");
            return;
        }
        Location pad = rocket.getLocation();
        Block center = platformBlock(pad);
        if (!plugin.earthWorld(pad.getWorld()) || tier(rocket) != Part.ROCKET || !complete(center)
                || center.getWorld().getHighestBlockYAt(center.getX(), center.getZ()) > center.getY()) {
            player.sendMessage("一级火箭需要地球上的完整露天平台。");
            return;
        }
        if (cargo.loaded(rocket) && cargo.pending(player)) {
            cargo.claim(player);
            return;
        }
        if (fuel(rocket, Part.ROCKET) <= 0) {
            player.sendMessage("请先加注燃料。");
            return;
        }
        var flight = new Flight(player, rocket);
        if (!flight.seat.isValid() || !flight.seat.addPassenger(player)) {
            flight.seat.remove();
            return;
        }
        player.getPersistentDataContainer().set(recoveryKey, PersistentDataType.STRING,
                FlightRecovery.at(flight.pad).encode());
        player.saveData();
        flights.put(player.getUniqueId(), flight);
        flight.runTaskTimer(plugin, 1L, 1L);
    }

    void abort(Player player) {
        parachuting.remove(player.getUniqueId());
        Flight flight = flights.get(player.getUniqueId());
        if (flight != null) flight.finish(false);
    }

    @EventHandler
    public void respawn(org.bukkit.event.player.PlayerRespawnEvent event) {
        var player = event.getPlayer();
        parachuting.remove(player.getUniqueId());
        player.getPersistentDataContainer().remove(recoveryKey);
    }

    void recover(Player player) {
        var data = player.getPersistentDataContainer();
        var point = FlightRecovery.decode(data.get(recoveryKey, PersistentDataType.STRING));
        if (point == null) {
            data.remove(recoveryKey);
            return;
        }
        if (plugin.isLunar(player.getWorld()) || player.isDead()) {
            data.remove(recoveryKey);
            return;
        }
        if (returnToGround(player, point.location(Bukkit.getWorld(point.world())))) {
            player.sendMessage("上次飞行中断，已安全返回地球。请检查平台上的火箭和货物。");
        }
    }

    private boolean returnToGround(Player player, Location pad) {
        var target = plugin.safeReturn(pad);
        if (target == null || !plugin.teleport(player, target)) {
            player.addPotionEffect(new org.bukkit.potion.PotionEffect(
                    org.bukkit.potion.PotionEffectType.SLOW_FALLING, 3600, 0));
            player.sendMessage("安全返回暂不可用，请重新登录或联系管理员。");
            return false;
        }
        player.getPersistentDataContainer().remove(recoveryKey);
        return true;
    }

    // The crate can stop descending before the pilot lands. Its lifetime cannot own the checkpoint.
    private void trackLanding(Player pilot) {
        UUID id = pilot.getUniqueId();
        World earth = pilot.getWorld();
        parachuting.add(id);
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!parachuting.contains(id) || FlightRecovery.endDescent(pilot, earth, recoveryKey)) {
                parachuting.remove(id);
                task.cancel();
            }
        }, 1L, 1L);
    }

    void close() {
        for (Flight flight : List.copyOf(flights.values())) flight.finish(false);
        for (UUID id : List.copyOf(parachuting)) {
            var player = Bukkit.getPlayer(id);
            if (player != null) recover(player);
        }
        parachuting.clear();
    }

    static boolean burnTick(int ascentTicks) {
        return ascentTicks > 0 && ascentTicks % 3 == 0;
    }

    private static final int IGNITION = 400, ACCELERATION = 150, ORBIT_Y = 1200;

    static double ascentSpeed(int tick) {
        return Math.min(tick / (double) ACCELERATION, 1.0) + 0.08;
    }

    static double exhaustY(double y, double verticalMotion) {
        return y - 2.0 - verticalMotion;
    }

    static int ascentPercent(double startY, double y) {
        if (y >= ORBIT_Y) return 100;
        if (y <= startY) return 0;
        return Math.min(99, (int) (100 * (y - startY) / (ORBIT_Y - startY)));
    }

    static int ascentSeconds(int nextTick, double y) {
        // Only the initial ramp needs simulation. Cruise speed is constant.
        int ticks = 0;
        while (nextTick < ACCELERATION && y < ORBIT_Y) {
            y += ascentSpeed(nextTick++);
            ticks++;
        }
        if (y < ORBIT_Y) ticks += (int) Math.ceil((ORBIT_Y - y) / ascentSpeed(ACCELERATION));
        return (ticks + 19) / 20;
    }

    enum Target {
        MOON("月球着陆", Material.END_STONE, ""),
        EARTH("地球返航", Material.GRASS_BLOCK, ""),
        SUN("太阳", Material.SUNFLOWER, "恒星 · 无法着陆"),
        MERCURY("水星", Material.STONE, "内行星 · 航线未开放"),
        VENUS("金星", Material.YELLOW_TERRACOTTA, "内行星 · 航线未开放"),
        MARS("火星", Material.RED_SAND, "需要二级火箭 · 航线未开放"),
        ASTEROID("小行星带", Material.COBBLESTONE, "需要三级火箭 · 航线未开放"),
        JUPITER("木星", Material.ORANGE_TERRACOTTA, "气态巨行星 · 无法着陆"),
        SATURN("土星", Material.SANDSTONE, "气态巨行星 · 无法着陆"),
        URANUS("天王星", Material.CYAN_TERRACOTTA, "冰巨星 · 无法着陆"),
        NEPTUNE("海王星", Material.BLUE_TERRACOTTA, "冰巨星 · 无法着陆"),
        IO("木卫一", Material.YELLOW_CONCRETE, "木星卫星 · 航线未开放"),
        EUROPA("木卫二", Material.ICE, "木星卫星 · 航线未开放"),
        GANYMEDE("木卫三", Material.TUFF, "木星卫星 · 航线未开放"),
        CALLISTO("木卫四", Material.BASALT, "木星卫星 · 航线未开放");

        final GalMenu.Button button;
        final Material icon;
        final String detail;

        Target(String label, Material icon, String detail) {
            this.button = new GalMenu.Button(label, "textures/ui/shenggaladimensions/starmap/"
                    + name().toLowerCase(java.util.Locale.ROOT) + ".png");
            this.icon = icon;
            this.detail = detail;
        }

        static final List<Target> ALL = List.of(values());
        static final List<GalMenu.Button> BUTTONS = ALL.stream().map(t -> t.button).toList();
        static final List<Material> ICONS = ALL.stream().map(t -> t.icon).toList();

        // GuiCelestialSelection uses 200 ticks per radian for planets and 2 for satellites.
        // Keep the original phases and relative radii, expanding the satellites for selection.
        private GalCanvas.Node planet(double distance, double phase, double year, int size) {
            int x = (int) Math.round(80 * distance * Math.sin(phase));
            int y = (int) Math.round(-80 * distance * Math.cos(phase));
            int color = this == MARS ? 0xAAAB4545 : 0x701AE699;
            return new GalCanvas.Node(ordinal(), 0, x, y, size, (int) Math.round(Math.TAU * 200 * year), color);
        }

        private GalCanvas.Node satellite(int radius, int period, int size) {
            return new GalCanvas.Node(ordinal(), 3, radius, 0, size,
                    (int) Math.round(Math.TAU * 2 * period), 0x999ACDE4);
        }

        static final GalCanvas MAP = new GalCanvas(480, 260, 0xFF060F21, List.of(
                new GalCanvas.Node(SUN.ordinal(), -1, 0, 0, 30, 0, 0),
                MERCURY.planet(.5, 1.45, .24096386, 10),
                VENUS.planet(.75, 2, .6152793, 14),
                EARTH.planet(1, 0, 1, 18),
                MARS.planet(1.25, .1667, 1.881161, 12),
                ASTEROID.planet(1.375, java.util.concurrent.ThreadLocalRandom.current().nextDouble(Math.TAU), 45, 10),
                JUPITER.planet(1.5, Math.PI, 11.861994, 22),
                SATURN.planet(1.75, 5.45, 29.463308, 20),
                URANUS.planet(2, 1.38, 84.06353, 16),
                NEPTUNE.planet(2.25, 1, 164.84119, 16),
                MOON.satellite(-32, 100, 13),
                // A space station belongs here only when the pilot has an accessible destination.
                // Only artwork is present for these four moons in the 1.7 reference.
                new GalCanvas.Node(IO.ordinal(), 6, -36, -14, 9, 0, 0),
                new GalCanvas.Node(EUROPA.ordinal(), 6, -21, 10, 9, 0, 0),
                new GalCanvas.Node(GANYMEDE.ordinal(), 6, 21, -10, 9, 0, 0),
                new GalCanvas.Node(CALLISTO.ordinal(), 6, 36, 14, 9, 0, 0)));
    }

    // Keep the persistent pad entity as the sole owner of the rocket until landing succeeds.
    private final class Flight extends org.bukkit.scheduler.BukkitRunnable {
        final Player pilot;
        final Interaction rocket;
        final Location pad;
        final org.bukkit.entity.ArmorStand seat;
        final ItemDisplay display;
        int ticks;
        boolean inOrbit;
        Location drop;
        ItemDisplay crate;
        int delay;

        Flight(Player pilot, Interaction rocket) {
            this.pilot = pilot;
            this.rocket = rocket;
            pad = rocketLocation(platformBlock(rocket.getLocation()));
            display = rocket.getPassengers().stream().filter(ItemDisplay.class::isInstance)
                    .map(ItemDisplay.class::cast).findFirst().orElse(null);
            seat = pad.getWorld().spawn(pad, org.bukkit.entity.ArmorStand.class, entity -> {
                entity.setVisible(false);
                entity.setPersistent(false);
                entity.setInvulnerable(true);
                entity.setSmall(true);
                entity.setCollidable(false);
            });
        }

        private boolean valid() {
            return pilot.isOnline() && !pilot.isDead() && canUse(pilot) && seat.isValid() && rocket.isValid()
                    && seat.equals(pilot.getVehicle()) && pilot.getWorld().equals(pad.getWorld());
        }

        private void status(String message) {
            if (pilot.isOnline()) pilot.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(message));
        }

        @Override public void run() {
            if (drop != null) {
                descend();
                return;
            }
            if (!valid() || (!inOrbit && ++ticks > 2600)) {
                finish(false);
                return;
            }
            if (inOrbit) return;
            if (ticks <= IGNITION) {
                int interval = Math.max(1, (IGNITION - ticks) / 100);
                if (java.util.concurrent.ThreadLocalRandom.current().nextInt(interval) == 0) {
                    pad.getWorld().spawnParticle(org.bukkit.Particle.FLAME, pad.getX(),
                            pad.getY() + 0.1, pad.getZ(), 4, 0.45, 0.04, 0.45, 0.01);
                }
                if (ticks % 20 == 1) {
                    int seconds = (IGNITION - ticks + 20) / 20;
                    pilot.sendTitle(Integer.toString(seconds), "一级火箭 · 点火", 0, 18, 2);
                    status("点火倒计时 " + seconds + " 秒 · 高度 " + seat.getLocation().getBlockY() + " m");
                }
                if (ticks == IGNITION) {
                    var center = platformBlock(pad);
                    if (!complete(center) || pad.getWorld().getHighestBlockYAt(center.getX(), center.getZ()) > center.getY()
                            || fuel(rocket, Part.ROCKET) <= 0) {
                        finish(false);
                        return;
                    }
                    if (display != null) {
                        rocket.removePassenger(display);
                        if (!seat.addPassenger(display)) rocket.addPassenger(display);
                    }
                }
                return;
            }
            var position = seat.getLocation();
            if (position.getY() >= ORBIT_Y) {
                inOrbit = true;
                seat.setGravity(false);
                seat.setVelocity(new org.bukkit.util.Vector());
                status("已入轨 100% · 高度 " + position.getBlockY() + " m · 请选择目的地");
                starMap("地球轨道 · 一级火箭");
                return;
            }
            int ascent = ticks - IGNITION;
            if (burnTick(ascent)) {
                int left = fuel(rocket, Part.ROCKET) - 1;
                setFuel(rocket, Math.max(0, left));
                if (left <= 0) {
                    pilot.sendMessage("燃料耗尽，已中止飞行。");
                    finish(false);
                    return;
                }
            }
            if (ascent % 5 == 1) status("升空 " + ascentPercent(pad.getY(), position.getY())
                    + "% · 高度 " + position.getBlockY() + " m · 距入轨约 "
                    + ascentSeconds(ascent, position.getY()) + " 秒");
            if (ticks % 2 == 0) {
                pad.getWorld().spawnParticle(org.bukkit.Particle.FLAME, position.getX(),
                        exhaustY(position.getY(), seat.getVelocity().getY()), position.getZ(),
                        9, 0.3, 0.05, 0.3, 0.02);
            }
            seat.setVelocity(new org.bukkit.util.Vector(0, ascentSpeed(ascent), 0));
        }

        private void starMap(String detail) {
            plugin.openActions(pilot, new GalMenu("星空图 · 太阳系", detail, Target.BUTTONS, Target.MAP),
                    Target.ICONS, this::choose, true);
        }

        private void choose(int choice) {
            if (flights.get(pilot.getUniqueId()) != this || !inOrbit || drop != null || !valid()) return;
            if (choice == GalMenu.CLOSED || choice == GalMenu.UNAVAILABLE) {
                finish(false);
                pilot.sendMessage("星图已关闭，火箭和货物已保留在发射平台。");
                return;
            }
            if (choice < 0 || choice >= Target.ALL.size()) return;
            Target target = Target.ALL.get(choice);
            switch (target) {
                case MOON -> { finish(true); return; }
                case EARTH -> { }
                default -> {
                    starMap(target.button.label + " · " + target.detail);
                    return;
                }
            }
            seat.eject();
            seat.remove();
            if (display != null && display.isValid()) {
                display.teleport(pad);
                rocket.addPassenger(display);
            }
            var entry = pad.clone();
            entry.setY(Math.min(250, pad.getWorld().getMaxHeight() - 2));
            boolean chute = plugin.earthWear().equipped(pilot)
                    && entry.getY() > pad.getWorld().getHighestBlockYAt(entry);
            if (chute && plugin.teleport(pilot, entry)) {
                trackLanding(pilot);
                plugin.earthWear().arrive(pilot);
            } else {
                if (!returnToGround(pilot, pad)) {
                    flights.remove(pilot.getUniqueId(), this);
                    cancel();
                    return;
                }
                pilot.sendMessage("未开伞，已安全返回地面。");
            }
            var random = java.util.concurrent.ThreadLocalRandom.current();
            drop = pad.clone().add(random.nextDouble(-5, 5), 0, random.nextDouble(-5, 5));
            drop.setY(Math.min(230, pad.getWorld().getMaxHeight() - 1));
            status("已返回地球 · 补给箱即将降落");
            pilot.sendMessage("补给箱即将降落。");
        }

        private void descend() {
            var world = drop.getWorld();
            if (!pilot.isOnline() || pilot.isDead() || pilot.getWorld() != world || !canUse(pilot)
                    || !rocket.isValid() || !world.isChunkLoaded(drop.getBlockX() >> 4, drop.getBlockZ() >> 4)
                    || drop.getY() < world.getMinHeight() + 1) {
                finish(false);
                return;
            }
            if (++delay < 20) return;
            if (delay == 20) {
                var item = plugin.earthItem("descent_supply_case", 1);
                if (item == null || !drop.getBlock().getType().isAir()) {
                    finish(false);
                    return;
                }
                crate = world.spawn(drop, ItemDisplay.class, entity -> {
                    entity.setPersistent(false);
                    entity.setInvulnerable(true);
                    entity.setItemStack(item);
                    entity.setTeleportDuration(1);
                });
            }
            var target = drop.getBlock();
            if (target.getRelative(BlockFace.DOWN).getType().isAir()) {
                drop.subtract(0, .25, 0);
                crate.teleport(drop);
                if (delay % 5 == 0) world.spawnParticle(org.bukkit.Particle.CLOUD, drop, 3, .35, .1, .35, 0);
                return;
            }
            if (!cargo.land(pilot, target, rocket, model(rocket, Part.ROCKET), fuel(rocket, Part.ROCKET))) {
                finish(false);
                return;
            }
            flights.remove(pilot.getUniqueId(), this);
            cancel();
            crate.remove();
            RocketPlatform.remove(rocket, display);
            pilot.sendMessage("补给箱已降落：" + target.getX() + " " + target.getY() + " " + target.getZ());
        }

        void finish(boolean moon) {
            if (!flights.remove(pilot.getUniqueId(), this)) return;
            cancel();
            if (crate != null) crate.remove();
            boolean land = moon && inOrbit && valid();
            seat.eject();
            seat.remove();
            if (land && plugin.landOnMoon(pilot, pad)) {
                pilot.getPersistentDataContainer().remove(recoveryKey);
                status("飞行完成 · 已抵达月球");
                var result = recoveredItem(rocket, Part.ROCKET);
                cargo.deliver(pilot, rocket);
                RocketPlatform.remove(rocket, display);
                plugin.giveItem(pilot, result);
                return;
            }
            if (display != null && display.isValid() && rocket.isValid() && !rocket.equals(display.getVehicle())) {
                display.teleport(pad);
                rocket.addPassenger(display);
            }
            if (drop != null) {
                status("补给箱降落中止 · 货物已保留");
                pilot.sendMessage("补给箱未能降落，火箭和货物已保留在平台。");
                return;
            }
            status(ticks <= IGNITION ? "点火中止" : "飞行中止");
            if (pilot.isOnline() && !pilot.isDead() && pilot.getWorld().equals(pad.getWorld())) {
                returnToGround(pilot, pad);
            }
        }
    }

    private static void remove(Interaction rocket, ItemDisplay display) {
        if (display != null) display.remove();
        rocket.remove();
    }
}
