package top.luotiany1.dimensions;

import java.util.HashSet;
import java.util.List;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.Vector;

public final class EarthWearTest {
    public static void main(String[] args) {
        assert EarthWear.armor("core_sensor_glasses").equals(new EarthWear.Armor(EquipmentSlot.HEAD, 0, 2200));
        assert EarthWear.detectable("diamond_ore") && EarthWear.detectable("moon_cheese_ore");
        assert EarthWear.detectable("earth_tin_ore") && !EarthWear.detectable("emerald_ore");
        assert !EarthWear.detectable(null);
        check("helmet", EquipmentSlot.HEAD, 3, 330);
        check("chestplate", EquipmentSlot.CHEST, 8, 480);
        check("leggings", EquipmentSlot.LEGS, 6, 450);
        check("boots", EquipmentSlot.FEET, 3, 390);
        for (String id : List.of("core_steel_axe", "legacy_heavy_duty_sword", "legacy_oxygen_gear",
                "legacy_oxygen_mask", "core_oxygen_tank_heavy", "legacy_parachute_unknown")) {
            if (EarthWear.armor(id) != null || EarthWear.color(id) != null || !EarthWear.apply(id, 4, null))
                throw new AssertionError(id);
        }
        var colors = new HashSet<String>();
        for (String color : EarthRecipeBook.COLORS) {
            String id = "legacy_parachute_" + switch (color) {
                case "magenta" -> "pink_meta_9";
                case "pink" -> "pink_meta_11";
                default -> color;
            };
            if (!color.equals(EarthWear.color(id)) || EarthWear.apply(id, 2, null) || !colors.add(color))
                throw new AssertionError(id);
        }
        if (colors.size() != 16 || !"white".equals(EarthWear.color("core_parachute"))
                || EarthWear.color(null) != null || EarthWear.armor(null) != null)
            throw new AssertionError("parachute variants");
        var falling = new Vector(.2, -1.2, -.4);
        if (!EarthWear.brake(falling).equals(new Vector(.1, -.5, -.2))
                || EarthWear.brake(new Vector(0, -.1, 0)).getY() != -.1)
            throw new AssertionError("descent speed");
        System.out.println("EarthWearTest OK");
    }

    private static void check(String name, EquipmentSlot slot, int armor, int durability) {
        var expected = new EarthWear.Armor(slot, armor, durability);
        for (String id : List.of("core_steel_" + name, "legacy_heavy_duty_" + name)) {
            if (!expected.equals(EarthWear.armor(id)) || EarthWear.apply(id, 2, null))
                throw new AssertionError(id);
        }
    }
}
