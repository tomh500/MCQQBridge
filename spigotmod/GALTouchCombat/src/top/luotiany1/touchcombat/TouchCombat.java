package top.luotiany1.touchcombat;

import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class TouchCombat extends JavaPlugin implements Listener {
    private static final Identifier SPEED = Identifier.parse("galtouchcombat:attack_speed");
    private static final AttributeModifier FAST = new AttributeModifier(SPEED, 1024, AttributeModifier.Operation.ADD_VALUE);
    private final Set<UUID> active = new HashSet<>();
    private final Map<Material,Double> baseDamage = new EnumMap<>(Material.class);
    private Plugin devices;
    private Method eligible;
    private NamespacedKey javaMode;
    private boolean warned;

    @Override public void onEnable() {
        javaMode = new NamespacedKey(this, "java_mode");
        devices = getServer().getPluginManager().getPlugin("GALDevice");
        try {
            eligible = Objects.requireNonNull(devices).getClass().getMethod("eligible", Player.class);
        } catch (NoSuchMethodException failure) {
            throw new IllegalStateException("Missing GALDevice.eligible(Player)", failure);
        }
        getServer().getPluginManager().registerEvents(this,this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) sync(p);
        }, 1, 1);
    }

    private boolean verified(Player p) {
        if (!devices.isEnabled() || !p.isOnline()) return false;
        try { return Boolean.TRUE.equals(eligible.invoke(devices,p)); }
        catch (ReflectiveOperationException | RuntimeException failure) {
            if (!warned) getLogger().warning("GALDevice unavailable, reverting to Java combat");
            warned = true;
            return false;
        }
    }

    public boolean selectedJava(Player p) {
        return p.getPersistentDataContainer().has(javaMode,PersistentDataType.BYTE);
    }

    private boolean shouldApply(Player p) {
        return !p.isDead() && p.getGameMode() != GameMode.SPECTATOR
                && CombatRules.enabled(verified(p),selectedJava(p));
    }

    private boolean sync(Player p) {
        if (!shouldApply(p)) {
            remove(p);
            return false;
        }
        // Both editions enforce a separate cooldown on spear jabs.
        if (p.getInventory().getItemInMainHand().getType().name().endsWith("_SPEAR")) {
            remove(p);
            return false;
        }
        var speed = ((CraftPlayer)p).getHandle().getAttribute(Attributes.ATTACK_SPEED);
        if (speed == null) return false;
        if (!speed.hasModifier(SPEED)) speed.addTransientModifier(FAST);
        active.add(p.getUniqueId());
        return true;
    }

    private void remove(Player p) {
        if (!active.remove(p.getUniqueId())) return;
        var speed = ((CraftPlayer)p).getHandle().getAttribute(Attributes.ATTACK_SPEED);
        if (speed != null) speed.removeModifier(SPEED);
    }

    @Override public void onDisable() { getServer().getOnlinePlayers().forEach(this::remove); }
    @EventHandler public void quit(PlayerQuitEvent e) { remove(e.getPlayer()); }
    @EventHandler public void death(PlayerDeathEvent e) { remove(e.getEntity()); }
    @EventHandler public void disable(PluginDisableEvent e) {
        if (e.getPlugin() == devices) getServer().getOnlinePlayers().forEach(this::remove);
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void swap(PlayerSwapHandItemsEvent e) {
        var next = e.getMainHandItem();
        if (next != null && next.getType().name().endsWith("_SPEAR")) remove(e.getPlayer());
    }

    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void held(PlayerItemHeldEvent e) {
        var next = e.getPlayer().getInventory().getItem(e.getNewSlot());
        if (next != null && next.getType().name().endsWith("_SPEAR")) remove(e.getPlayer());
    }

    private double vanillaDamage(Material material) {
        return 1 + material.getDefaultAttributeModifiers(EquipmentSlot.HAND).get(Attribute.ATTACK_DAMAGE)
            .stream().mapToDouble(org.bukkit.attribute.AttributeModifier::getAmount).sum();
    }

    @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=true)
    public void melee(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity)) return;
        if (DamageType.SPEAR.equals(e.getDamageSource().getDamageType())) {
            if (!shouldApply(p) || e.getDamageSource().getDirectEntity() != p || p.isHandRaised()) return;
            ItemStack spear = p.getInventory().getItemInMainHand();
            if (!spear.getType().name().endsWith("_SPEAR")
                    || (spear.hasItemMeta() && spear.getItemMeta().hasAttributeModifiers())) return;
            // Bedrock jabs add one HP. The velocity-based charge attack uses the raised hand.
            double adjusted = CombatRules.adjusted(e.getDamage(),1,2,spear.getEnchantmentLevel(Enchantment.SHARPNESS),false);
            if (adjusted != e.getDamage()) e.setDamage(adjusted);
            return;
        }
        if (!active.contains(p.getUniqueId()) || !sync(p)) return;
        if (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
            e.setCancelled(true);
            return;
        }
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || !DamageType.PLAYER_ATTACK.equals(e.getDamageSource().getDamageType())
                || e.getDamageSource().getDirectEntity() != p) return;
        var handle = ((CraftPlayer)p).getHandle();
        if (handle.isAutoSpinAttack()) return;
        ItemStack item = p.getInventory().getItemInMainHand();
        int target = CombatRules.bedrockDamage(item.getType().name());
        if (target == 0 || (item.hasItemMeta() && item.getItemMeta().hasAttributeModifiers())) return;
        boolean critical = handle.fallDistance > 0 && !handle.onGround() && !handle.onClimbable()
            && !handle.isInWater() && !handle.isMobilityRestricted() && !handle.isPassenger() && !handle.isSprinting();
        double vanilla = baseDamage.computeIfAbsent(item.getType(),this::vanillaDamage);
        EntityType type = e.getEntity().getType();
        int matching = Tag.ENTITY_TYPES_SENSITIVE_TO_SMITE.isTagged(type) ? item.getEnchantmentLevel(Enchantment.SMITE) : 0;
        if (Tag.ENTITY_TYPES_SENSITIVE_TO_BANE_OF_ARTHROPODS.isTagged(type))
            matching += item.getEnchantmentLevel(Enchantment.BANE_OF_ARTHROPODS);
        int impaling = item.getType() == Material.TRIDENT ? item.getEnchantmentLevel(Enchantment.IMPALING) : 0;
        int javaLevel = matching + (Tag.ENTITY_TYPES_SENSITIVE_TO_IMPALING.isTagged(type) ? impaling : 0);
        int bedrockLevel = matching + (impaling > 0 && ((org.bukkit.craftbukkit.entity.CraftEntity)e.getEntity())
                .getHandle().isInWaterOrRain() ? impaling : 0);
        double amount = CombatRules.adjusted(e.getDamage(),vanilla,target,item.getEnchantmentLevel(Enchantment.SHARPNESS),
                critical,javaLevel,bedrockLevel);
        if (amount != e.getDamage()) e.setDamage(amount);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p) || !verified(p)) {
            if (sender instanceof Player player) remove(player);
            sender.sendMessage("仅已确认使用非 Windows 基岩版触屏输入的玩家可以切换。");
            return true;
        }
        if (args.length > 1) return false;
        if (args.length == 1) {
            if (args[0].equalsIgnoreCase("java")) p.getPersistentDataContainer().set(javaMode,PersistentDataType.BYTE,(byte)1);
            else if (args[0].equalsIgnoreCase("bedrock")) p.getPersistentDataContainer().remove(javaMode);
            else return false;
            sync(p);
        }
        p.sendMessage("近战偏好 §a" + (selectedJava(p) ? "Java" : "基岩触屏") + "§r  /touchcombat java | bedrock");
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!(sender instanceof Player p) || args.length != 1 || !verified(p)) return List.of();
        return List.of("java","bedrock").stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }
}
