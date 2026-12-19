package top.luotiany1.dimensions;

import java.util.List;
import java.util.function.Supplier;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.consumable.ConsumableComponent;

final class GalacticAttributes {
    record Food(int nutrition, float saturation, boolean canned) {}
    record Tier(int durability, float speed, double damage, int enchantability, int harvest) {}

    static Food food(String id) {
        // Modern components store absolute saturation, i.e. 2 * nutrition * old modifier.
        return switch (id) {
            case "core_cheese_curd" -> new Food(1, 0.2f, false);
            case "legacy_dehydrated_apple" -> new Food(8, 4.8f, true);
            case "legacy_dehydrated_carrot" -> new Food(8, 9.6f, true);
            case "legacy_dehydrated_melon" -> new Food(4, 2.4f, true);
            case "legacy_dehydrated_potato" -> new Food(2, 1.2f, true);
            default -> null;
        };
    }

    static Tier tier(String object) {
        if (object.startsWith("core_steel_")) return new Tier(768, 5, 2, 8, 3);
        if (object.startsWith("mars_desh_")) return new Tier(1024, 5, 2.5, 8, 4);
        if (object.startsWith("asteroids_titanium_")) return new Tier(520, 8, 3, 10, 5);
        return null;
    }

    static boolean accepts(String object, Material carrier) {
        if (tier(object) == null) return carrier == Material.PAPER;
        String kind = object.substring(object.lastIndexOf('_') + 1);
        return carrier == switch (kind) {
            case "axe" -> Material.DIAMOND_AXE;
            case "sword" -> Material.DIAMOND_SWORD;
            case "pickaxe", "slime" -> Material.DIAMOND_PICKAXE;
            case "spade" -> Material.DIAMOND_SHOVEL;
            case "hoe" -> Material.DIAMOND_HOE;
            default -> Material.PAPER;
        };
    }

    static void apply(String id, String object, Material carrier, ItemMeta meta, Supplier<ItemStack> can) {
        Food meal = food(id);
        if (meal != null) {
            var food = meta.getFood();
            food.setNutrition(meal.nutrition());
            food.setSaturation(meal.saturation());
            food.setCanAlwaysEat(false);
            meta.setFood(food);
            var use = meta.getConsumable();
            use.setAnimation(ConsumableComponent.Animation.EAT);
            use.setConsumeSeconds(1.6f);
            meta.setConsumable(use);
            if (meal.canned()) meta.setUseRemainder(can.get());
        }
        if (carrier == Material.PAPER) return;
        Tier tier = tier(object);
        ((Damageable) meta).setMaxDamage(tier.durability());
        meta.setEnchantable(tier.enchantability());
        var blocks = switch (carrier) {
            case DIAMOND_AXE -> Tag.MINEABLE_AXE;
            case DIAMOND_PICKAXE -> Tag.MINEABLE_PICKAXE;
            case DIAMOND_SHOVEL -> Tag.MINEABLE_SHOVEL;
            case DIAMOND_HOE -> Tag.MINEABLE_HOE;
            default -> null;
        };
        if (blocks != null) {
            var tool = meta.getTool();
            tool.setRules(List.of());
            tool.setDefaultMiningSpeed(1);
            tool.setDamagePerBlock(1);
            tool.addRule(blocks, tier.speed(), true);
            meta.setTool(tool);
            meta.setLore(List.of("采掘等级 " + tier.harvest() + " · 效率 " + tier.speed()));
        }
        // Old weapon bonus is added to the player's base damage. Keep modern swing timing.
        double bonus = switch (carrier) {
            case DIAMOND_SWORD -> 4 + tier.damage();
            case DIAMOND_AXE -> 3 + tier.damage();
            case DIAMOND_PICKAXE -> 2 + tier.damage();
            case DIAMOND_SHOVEL -> 1 + tier.damage();
            default -> 0;
        };
        double speed = switch (carrier) {
            case DIAMOND_SWORD -> -2.4;
            case DIAMOND_AXE, DIAMOND_SHOVEL -> -3;
            case DIAMOND_PICKAXE -> -2.8;
            default -> 0;
        };
        modifier(meta, Attribute.ATTACK_DAMAGE, "base_attack_damage", bonus);
        modifier(meta, Attribute.ATTACK_SPEED, "base_attack_speed", speed);
    }

    private static void modifier(ItemMeta meta, Attribute attribute, String key, double value) {
        meta.addAttributeModifier(attribute, new AttributeModifier(NamespacedKey.minecraft(key), value,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
    }
}
