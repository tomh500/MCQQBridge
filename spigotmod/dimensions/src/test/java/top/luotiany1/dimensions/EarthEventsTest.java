package top.luotiany1.dimensions;

import java.util.HashSet;
import java.util.Locale;
import java.util.UUID;

public final class EarthEventsTest {
    public static void main(String[] args) {
        var colors = new HashSet<String>();
        for (String color : EarthRecipeBook.COLORS) {
            String id = EarthEvents.dye(color.toUpperCase(Locale.ROOT) + "_DYE");
            if (!("legacy_flag_" + color).equals(id) || !EarthEvents.isFlag(id) || !colors.add(id))
                throw new AssertionError(color);
        }
        if (colors.size() != 16 || !EarthEvents.isFlag("legacy_flag_american")
                || EarthEvents.isFlag(null) || EarthEvents.isFlag("legacy_flag_unknown")
                || EarthEvents.dye("BONE_MEAL") != null || EarthEvents.dye("UNKNOWN_DYE") != null)
            throw new AssertionError("flag variants");
        var keys = new HashSet<String>();
        for (int x = -16; x < 0; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y : new int[]{-64, 0, 319}) {
                    String key = EarthEvents.channel(x, y, z);
                    if (!keys.add(key) || !key.equals(EarthEvents.channel(x + 16, y, z - 16)))
                        throw new AssertionError(key);
                }
            }
        }
        UUID id = UUID.randomUUID();
        if (!id.equals(EarthEvents.parse(id.toString())) || EarthEvents.parse(null) != null
                || EarthEvents.parse("1-1-1-1-1") != null || EarthEvents.parse("x".repeat(36)) != null)
            throw new AssertionError("invalid target");
        System.out.println("EarthEventsTest OK");
    }
}
