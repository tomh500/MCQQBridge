package top.luotiany1.dimensions;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.configuration.serialization.SerializableAs;
import org.bukkit.inventory.ItemStack;

public final class EarthTreasureTest {
    @SerializableAs("OfflineTreasureItem")
    public static final class Stack extends ItemStack {
        final String tag;
        Stack(String tag, int amount) {
            this.tag = tag;
            setAmount(amount);
        }
        @Override public Material getType() { return Material.STONE; }
        @Override public int getMaxStackSize() { return 64; }
        @Override public boolean isSimilar(ItemStack other) {
            return other instanceof Stack stack && tag.equals(stack.tag);
        }
        @Override public ItemStack clone() { return new Stack(tag, getAmount()); }
        @Override public Map<String, Object> serialize() { return Map.of("tag", tag, "amount", getAmount()); }
        public static Stack deserialize(Map<String, Object> data) {
            return new Stack((String) data.get("tag"), (int) data.get("amount"));
        }
    }

    public static void main(String[] args) {
        check(EarthTreasure.tier(null) == 0 && EarthTreasure.tier("descent_supply_case") == 0);
        check(EarthTreasure.tier("expedition_cache_basic") == 1);
        check(EarthTreasure.tier("expedition_cache_mid") == 2);
        check(EarthTreasure.tier("expedition_cache_high") == 3);
        check(EarthTreasure.matches(1, "legacy_tier1_key") && EarthTreasure.matches(1, "core_key"));
        check(EarthTreasure.matches(2, "mars_key") && !EarthTreasure.matches(2, "core_key"));
        check(!EarthTreasure.matches(1, "mars_key") && !EarthTreasure.matches(1, null));
        check(!EarthTreasure.matches(3, "mars_key") && !EarthTreasure.matches(3, "asteroids_key"));
        ConfigurationSerialization.registerClass(Stack.class);
        try {
            var items = new ItemStack[EarthTreasure.SLOTS];
            check(items.length == 27 && EarthTreasure.encode(items).length == 0);
            items[0] = new Stack("alloy", 5);
            items[26] = new Stack("schematic", 1);
            var bytes = EarthTreasure.encode(items);
            var current = EarthTreasure.decode(bytes);
            check(Arrays.equals(items, current));
            ItemStack[] bag = {new Stack("alloy", 63)};
            check(EarthCargo.move(current, 0, bag, 64));
            var saved = EarthTreasure.decode(EarthTreasure.encode(current));
            check(!Arrays.equals(items, saved));
            check(saved[0].getAmount() == 4 && bag[0].getAmount() == 64);
            check(!EarthCargo.move(saved, 26, bag, 1) && saved[26].getAmount() == 1);
            items[0].setAmount(65);
            check(EarthTreasure.encode(items) == null);
            check(EarthTreasure.decode("1: broken".getBytes(StandardCharsets.UTF_8)) == null);
            check(EarthTreasure.decode(new byte[524289]) == null);
        } finally {
            ConfigurationSerialization.unregisterClass(Stack.class);
        }
        System.out.println("PASS treasure keys, inventory round trip, stale views, overflow and invalid data");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
