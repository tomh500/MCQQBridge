package top.luotiany1.dimensions;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

public final class EarthGrappleTest {
    private static final class StringStack extends ItemStack {
        final boolean tagged;
        StringStack(boolean tagged, int count) {
            this.tagged = tagged;
            setAmount(count);
        }
        @Override public Material getType() { return Material.STRING; }
        @Override public boolean hasItemMeta() { return tagged; }
    }

    public static void main(String[] args) {
        var bag = new ItemStack[]{null, new StringStack(true, 1), new StringStack(false, 0)};
        check(EarthGrapple.stringSlot(bag) == -1);
        bag[2].setAmount(1);
        check(EarthGrapple.stringSlot(bag) == 2);
        check(!EarthGrapple.canFire(false, false, -1));
        check(EarthGrapple.canFire(false, false, 0));
        check(EarthGrapple.canFire(true, false, -1));
        check(EarthGrapple.canFire(false, true, -1));
        check(!EarthGrapple.recover(false, 7, 1));
        check(!EarthGrapple.recover(true, 6, 1));
        check(!EarthGrapple.recover(true, 7, 10));
        check(EarthGrapple.recover(true, 7, 9.99));
        double traveled = 0;
        for (int tick = 0; tick < 14; tick++) {
            double amount = EarthGrapple.step(traveled);
            check(amount == (tick < 13 ? 3 : 1));
            traveled += amount;
        }
        check(traveled == 40 && EarthGrapple.step(traveled) == 0);
        Vector player = new Vector(-5, 3, 9), anchor = new Vector(11, 35, 1);
        check(EarthGrapple.pull(player, anchor).equals(new Vector(1, 2, -.5)));
        check(anchor.equals(new Vector(11, 35, 1)) && player.equals(new Vector(-5, 3, 9)));
        check(!EarthGrapple.apply(EarthGrapple.ID, 2, null));
        System.out.println("PASS grapple ammo, pickup delay, maximum range and pull vector");
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }
}
