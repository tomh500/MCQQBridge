package top.luotiany1.dimensions;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

public final class EarthCargoTest {
    private static final class Stack extends ItemStack {
        private final int variant;
        Stack(int variant, int amount) {
            this.variant = variant;
            setAmount(amount);
        }
        @Override public Material getType() { return Material.STONE; }
        @Override public int getMaxStackSize() { return 64; }
        @Override public boolean isSimilar(ItemStack other) {
            return other instanceof Stack stack && stack.variant == variant;
        }
        @Override public ItemStack clone() { return new Stack(variant, getAmount()); }
    }

    public static void main(String[] args) {
        check(EarthCargo.landedSize(null) == 54);
        check(EarthCargo.landedSize(Integer.MAX_VALUE) == 54);
        for (int slots : new int[]{18, 36, 54}) check(EarthCargo.landedSize(slots) == slots);
        for (var suffix : new String[]{"", "_prefueled", "_72cargo"}) {
            check(EarthCargo.slots("legacy_rocket_tier1" + suffix) == 0);
        }
        check(EarthCargo.slots(null) == 0);
        for (int size : new int[]{18, 36, 54}) {
            check(EarthCargo.slots("legacy_rocket_tier1_" + size + "cargo") == size);
        }
        int fuel = 12000, rocket = 0;
        for (int i = 0; i < 34; i++) {
            int amount = EarthCargo.transfer(fuel, 1000 - rocket);
            check(amount == (i == 33 ? 10 : 30));
            fuel -= amount;
            rocket += amount;
        }
        check(fuel == 11000 && rocket == 1000 && EarthCargo.transfer(fuel, 0) == 0);
        check(EarthCargo.transfer(0, 10) == 0 && EarthCargo.transfer(3, 10) == 3);
        int tank = 1000;
        for (int tick = 1; tick <= 1014; tick++) if (RocketPlatform.burnTick(tick)) tank--;
        check(tank == 662 && EarthCargo.dispense(tank, 0, true) == 0);
        int recovered = EarthCargo.dispense(tank, 0, false);
        check(recovered == 662 && EarthCargo.dispense(tank - recovered, 0, false) == 0);
        ItemStack[] vehicle = {new Stack(3, 1), null};
        ItemStack[] backpack = {new Stack(2, 64)};
        check(!EarthCargo.move(vehicle, 0, backpack, 1) && vehicle[0].getAmount() == 1);
        backpack[0] = null;
        check(EarthCargo.move(vehicle, 0, backpack, 1));
        check(!EarthCargo.move(vehicle, 0, backpack, 1) && backpack[0].getAmount() == 1);
        var initial = new Stack(1, 6);
        ItemStack[] from = {initial};
        ItemStack[] to = {null, new Stack(1, 62), new Stack(2, 20)};
        check(EarthCargo.move(from, 0, to, 1));
        check(initial.getAmount() == 6 && from[0].getAmount() == 5 && to[1].getAmount() == 63);
        check(EarthCargo.move(from, 0, to, 64));
        check(from[0] == null && to[0].getAmount() == 4 && to[1].getAmount() == 64 && to[2].getAmount() == 20);
        ItemStack[] full = {new Stack(1, 64), new Stack(2, 12)};
        check(!EarthCargo.move(to, 0, full, 64) && to[0].getAmount() == 4);
        full[0].setAmount(63);
        check(EarthCargo.move(to, 0, full, 64) && to[0].getAmount() == 3 && full[0].getAmount() == 64);
        System.out.println("PASS cargo sizes, fuel batching, item identity, overflow and limited transfer");
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
}
