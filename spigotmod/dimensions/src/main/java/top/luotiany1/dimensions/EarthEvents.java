package top.luotiany1.dimensions;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import static org.bukkit.persistence.PersistentDataType.STRING;

final class EarthEvents implements Listener {
    private static final String MODULE = "legacy_frequency_module";
    private static final String NODE = "telemetry_node";
    private static final String FLAG = "legacy_flag_";
    private static final List<BlockFace> SIDES = List.of(BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH,
            BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
    private final DimensionPlugin plugin;
    private final Material nodeCarrier;
    private final NamespacedKey flag, owner, target;

    EarthEvents(DimensionPlugin plugin) {
        this.plugin = plugin;
        nodeCarrier = LunarBlockCatalog.find(NODE).orElseThrow().placedCarrier();
        flag = new NamespacedKey(plugin, "flag_type");
        owner = new NamespacedKey(plugin, "flag_owner");
        target = new NamespacedKey(plugin, "frequency_target");
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        new EarthMeteorChunk(plugin).register();
    }

    private static boolean allowed(Player player) {
        return (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.CREATIVE)
                && DimensionPlugin.canPlay(player);
    }

    static boolean isFlag(String id) {
        return id != null && id.startsWith(FLAG) && (id.equals(FLAG + "american")
                || EarthRecipeBook.COLORS.contains(id.substring(FLAG.length())));
    }

    static String dye(String material) {
        if (!material.endsWith("_DYE")) return null;
        String color = material.substring(0, material.length() - 4).toLowerCase(Locale.ROOT);
        return EarthRecipeBook.COLORS.contains(color) ? FLAG + color : null;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void use(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.useInteractedBlock() == Event.Result.DENY || event.useItemInHand() == Event.Result.DENY) return;
        Block base = event.getClickedBlock();
        Player player = event.getPlayer();
        String held = plugin.earthId(event.getItem());
        if (isFlag(held)) {
            event.setCancelled(true);
            if (allowed(player) && event.getBlockFace() == BlockFace.UP) plant(player, base, held);
            return;
        }
        String block = plugin.earthBlocks().idAt(base);
        if (!NODE.equals(block) && !"status_terminal".equals(block)) return;
        if (player.isSneaking() && !MODULE.equals(held) && event.hasItem()) return;
        event.setCancelled(true);
        if (!allowed(player)) return;
        if (NODE.equals(block)) {
            telemetry(player, base, MODULE.equals(held));
            return;
        }
        for (BlockFace side : SIDES) {
            int x = base.getX() + side.getModX(), z = base.getZ() + side.getModZ();
            if (!base.getWorld().isChunkLoaded(x >> 4, z >> 4)) continue;
            Block adjacent = base.getRelative(side);
            if (NODE.equals(plugin.earthBlocks().idAt(adjacent))) {
                telemetry(player, adjacent, false);
                return;
            }
        }
        player.sendMessage("终端旁没有遥测节点。");
    }

    private static void consume(Player player) {
        if (player.getGameMode() == GameMode.CREATIVE) return;
        var inventory = player.getInventory();
        ItemStack held = inventory.getItemInMainHand();
        held.setAmount(held.getAmount() - 1);
        inventory.setItemInMainHand(held);
    }

    private void plant(Player player, Block base, String id) {
        if (!base.getType().isSolid() || base.getY() + 2 >= base.getWorld().getMaxHeight()
                || !base.getRelative(BlockFace.UP).isEmpty() || !base.getRelative(BlockFace.UP, 2).isEmpty()) return;
        var at = base.getLocation().add(.5, 1, .5);
        if (!base.getWorld().getNearbyEntities(at.clone().add(0, 1, 0), .4, .95, .4,
                e -> e instanceof Interaction && e.getPersistentDataContainer().has(flag, STRING)).isEmpty()) return;
        Interaction pole = base.getWorld().spawn(at, Interaction.class, entity -> {
            entity.setInteractionWidth(.7f);
            entity.setInteractionHeight(2);
            entity.setResponsive(true);
            entity.getPersistentDataContainer().set(flag, STRING, id);
            entity.getPersistentDataContainer().set(owner, STRING, player.getUniqueId().toString());
        });
        if (!pole.isValid()) return;
        ItemDisplay display;
        try {
            display = plugin.spawnDisplay("flag_display", at, entity -> {
                entity.setItemStack(banner(id));
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                var transform = entity.getTransformation();
                transform.getScale().set(2);
                transform.getTranslation().y = -.6f;
                entity.setTransformation(transform);
            });
        } catch (RuntimeException failure) {
            pole.remove();
            throw failure;
        }
        if (!display.isValid() || !pole.addPassenger(display)) {
            display.remove();
            pole.remove();
            return;
        }
        display.setRotation(player.getLocation().getYaw() - 90, 0);
        consume(player);
        player.sendMessage("旗帜已放置。空手右键旋转，使用染料换色，潜行空手右键回收。");
    }

    private ItemStack banner(String id) {
        if (id.equals(FLAG + "american")) return plugin.earthItem(id, 1);
        return new ItemStack(Material.valueOf(id.substring(FLAG.length()).toUpperCase(Locale.ROOT) + "_BANNER"));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void interact(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Interaction pole)) return;
        var data = pole.getPersistentDataContainer();
        String id = data.get(flag, STRING);
        if (!isFlag(id)) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || !pole.isValid() || !allowed(player)
                || !player.getUniqueId().toString().equals(data.get(owner, STRING))) return;
        ItemStack item = player.getInventory().getItemInMainHand();
        ItemDisplay display = pole.getPassengers().stream().filter(ItemDisplay.class::isInstance)
                .map(ItemDisplay.class::cast).findFirst().orElse(null);
        if (item.getType().isAir() && player.isSneaking()) {
            data.remove(flag);
            if (display != null) display.remove();
            pole.remove();
            if (player.getGameMode() != GameMode.CREATIVE) plugin.giveItem(player, plugin.earthItem(id, 1));
        } else if (display != null && item.getType().isAir()) {
            display.setRotation(display.getLocation().getYaw() + 3, 0);
        } else if (display != null && !item.hasItemMeta()) {
            String next = dye(item.getType().name());
            if (next == null || next.equals(id)) return;
            display.setItemStack(banner(next));
            data.set(flag, STRING, next);
            consume(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void tag(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player) || !(event.getEntity() instanceof LivingEntity entity)
                || entity instanceof Player || !allowed(player)
                || (event.getCause() != EntityDamageByEntityEvent.DamageCause.ENTITY_ATTACK
                && event.getCause() != EntityDamageByEntityEvent.DamageCause.ENTITY_SWEEP_ATTACK)) return;
        ItemStack held = player.getInventory().getItemInMainHand();
        if (!MODULE.equals(plugin.earthId(held))) return;
        event.setCancelled(true);
        if (event.getCause() != EntityDamageByEntityEvent.DamageCause.ENTITY_ATTACK) return;
        var marked = held.clone();
        marked.setAmount(1);
        var meta = marked.getItemMeta();
        meta.getPersistentDataContainer().set(target, STRING, entity.getUniqueId().toString());
        marked.setItemMeta(meta);
        player.getInventory().setItemInMainHand(marked);
        if (held.getAmount() > 1) {
            held.setAmount(held.getAmount() - 1);
            plugin.giveItem(player, held);
        }
        player.sendMessage("已标记 " + entity.getName() + "，用频率模块右键遥测节点配对。");
    }

    static String channel(int x, int y, int z) {
        return "telemetry_" + (x & 15) + "_" + y + "_" + (z & 15);
    }

    private NamespacedKey channel(Block block) {
        return new NamespacedKey(plugin, channel(block.getX(), block.getY(), block.getZ()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void clear(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (block.getType() == nodeCarrier)
            block.getChunk().getPersistentDataContainer().remove(channel(block));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void reset(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (event.canBuild() && block.getType() == nodeCarrier)
            block.getChunk().getPersistentDataContainer().remove(channel(block));
    }

    static UUID parse(String id) {
        if (id == null || id.length() != 36) return null;
        try {
            UUID uuid = UUID.fromString(id);
            return uuid.toString().equals(id) ? uuid : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private void telemetry(Player player, Block node, boolean pair) {
        var data = node.getChunk().getPersistentDataContainer();
        var key = channel(node);
        String link = data.get(key, STRING);
        String prefix = player.getUniqueId() + "/";
        if (link != null && !link.startsWith(prefix)) {
            player.sendMessage("该节点已由其他玩家配对。");
            return;
        }
        if (pair) {
            if (player.isSneaking()) {
                data.remove(key);
                player.sendMessage("已清除配对。");
                return;
            }
            UUID id = parse(player.getInventory().getItemInMainHand().getItemMeta()
                    .getPersistentDataContainer().get(target, STRING));
            if (id == null) id = player.getUniqueId();
            link = prefix + id;
            data.set(key, STRING, link);
            player.sendMessage("遥测配对完成。潜行持频率模块右键可解绑。");
        }
        UUID id = link == null ? null : parse(link.substring(prefix.length()));
        if (id == null) {
            player.sendMessage("用频率模块左键标记生物后右键节点，空白模块可配对自己。");
            return;
        }
        Entity entity = Bukkit.getEntity(id);
        if (!(entity instanceof LivingEntity living) || !entity.isValid()
                || (entity instanceof Player && !player.getUniqueId().equals(id))) {
            player.sendMessage("遥测信号中断，目标未加载或已失效。");
            return;
        }
        player.sendMessage(String.format(Locale.ROOT, "遥测 · %s  生命 %.1f  速度 %.1f 格/秒  空气 %d 秒",
                living.getName(), living.getHealth(), living.getVelocity().length() * 20,
                Math.max(0, living.getRemainingAir()) / 20));
    }
}
