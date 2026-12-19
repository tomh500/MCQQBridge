package top.luotiany1.dimensions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import top.luotiany1.dimensions.EarthRecipeBook.Plan;

public final class EarthRecipeBookTest {
    private static void check(boolean ok, Object message) {
        if (!ok) throw new AssertionError(message);
    }

    private static String[] layout(Plan plan) {
        String[] slots = new String[9];
        if (plan.shape().isEmpty()) {
            for (int i = 0; i < plan.inputs().size(); i++) slots[i] = plan.inputs().get(i);
        } else {
            String[] rows = plan.shape().split("/");
            for (int y = 0; y < rows.length; y++) {
                check(rows[y].length() == rows[0].length(), plan);
                for (int x = 0; x < rows[y].length(); x++) {
                    char c = rows[y].charAt(x);
                    if (c != '.') slots[y * 3 + x] = plan.inputs().get(c - 'A');
                }
            }
        }
        return slots;
    }

    public static void main(String[] args) throws Exception {
        Set<String> catalog = new HashSet<>(Set.of("WOOL", "pressure_hatch_controller"));
        for (String line : Files.readAllLines(Path.of("src/main/resources/compatibility-items.csv"))) {
            catalog.add(line.split(",")[1]);
        }
        for (var e : LunarBlockCatalog.entries()) catalog.add(e.id());
        for (Material material : Material.values()) catalog.add(material.name());
        for (var group : List.of(EarthRecipeBook.TABLE, EarthRecipeBook.FURNACE,
                EarthRecipeBook.COMPRESSOR, EarthRecipeBook.CIRCUITS)) {
            for (var plan : group) {
                check(catalog.contains(plan.output()) && catalog.containsAll(plan.inputs()), plan);
                if (group == EarthRecipeBook.CIRCUITS) {
                    String[] slots = plan.inputs().toArray(String[]::new);
                    check(EarthRecipeBook.machine(true, slots) == plan, plan);
                    slots[2] = "PAPER";
                    check(EarthRecipeBook.machine(true, slots) == null, plan);
                    continue;
                }
                String[] slots = layout(plan);
                check(plan.matches(slots), plan);
                if (group == EarthRecipeBook.COMPRESSOR) check(EarthRecipeBook.machine(false, slots) == plan, plan);
                if (group == EarthRecipeBook.TABLE) {
                    for (var other : group) check(other == plan || !other.matches(slots), plan + " vs " + other);
                }
                slots[0] = "PAPER";
                check(!plan.matches(slots), plan);
            }
        }
        String[] plating = {null, null, null, "legacy_compressed_bronze", "legacy_compressed_aluminum",
                "legacy_compressed_steel", "legacy_compressed_bronze", "legacy_compressed_aluminum", "legacy_compressed_steel"};
        check(EarthRecipeBook.machine(false, plating).amount() == 2, "mirrored plating");
        check(EarthRecipeBook.CIRCUITS.stream().map(Plan::amount).toList().equals(List.of(9, 3, 1)), "yield");
        System.out.println("Verified table=" + EarthRecipeBook.TABLE.size() + ", furnace=" + EarthRecipeBook.FURNACE.size()
                + ", compressor=" + EarthRecipeBook.COMPRESSOR.size() + ", circuits=" + EarthRecipeBook.CIRCUITS.size());
    }
}
