package top.luotiany1.dimensions;

import java.util.Arrays;

public final class EarthFluidsTest {
    public static void main(String[] args) {
        check(EarthFlow.nextLevel(0, false, false) == 1);
        check(EarthFlow.nextLevel(1, false, false) == 2);
        check(EarthFlow.nextLevel(2, false, false) == -1);
        check(EarthFlow.nextLevel(2, true, true) == 1);
        check(EarthFlow.nextLevel(0, false, true) == -1);
        int mb = 0;
        for (int extraction = 1; extraction <= 5; extraction++) {
            mb = EarthFluids.nextFill(mb);
            check(mb == extraction * 200);
        }
        check(EarthFluids.nextFill(mb) == -1 && EarthFluids.nextFill(1) == -1 && EarthFluids.nextFill(-200) == -1);
        int plains = 0, desert = 0;
        for (int i = -500; i < 500; i++) {
            var field = EarthFluids.field(12345, i, 8, 1.8, "plains");
            if (EarthFluids.field(12345, i, 8, 1.8, "desert") != null) desert++;
            check(EarthFluids.field(12345, i, 8, 0, "plains") == null);
            if (field == null) continue;
            plains++;
            check(field.equals(EarthFluids.field(12345, i, 8, 1.8, "plains")));
            check(field.y() >= 17 && field.y() <= 30 && field.radius() >= 3 && field.radius() <= 7);
            check(field.contains(field.radius(), 0, 0) && !field.contains(field.radius(), 1, 0));
            check(!field.contains(0, field.radius() - 1, 0));
        }
        check(plains > 200 && plains < 350 && desert > plains);

        var generator = new EarthFluids.Machine(0);
        generator.burn = 320;
        generator.generate(100);
        check(generator.energy == 0 && generator.heat == 30000);
        generator.generate(1000);
        check(generator.energy >= 15000 && generator.burn == 0 && generator.heat == 0);
        var restored = EarthFluids.Machine.read(generator.encode(), 2000);
        check(Arrays.equals(generator.encode(), restored.encode()));
        restored.generate(1000000000);
        check(restored.energy == generator.energy);

        var refinery = new EarthFluids.Machine(0);
        refinery.oil = 1000;
        refinery.energy = EarthFluids.BATTERY;
        refinery.refine(1);
        check(refinery.fuel == 0);
        refinery.refine(2);
        refinery.refine(2);
        check(refinery.fuel == 1 && refinery.energy == 14880);
        refinery.refine(3000);
        check(refinery.oil == 875 && refinery.fuel == 125 && refinery.energy == 0);
        refinery.energy = 105000;
        refinery.refine(4749);
        check(refinery.oil == 1 && refinery.fuel == 999);
        refinery.refine(4750);
        check(refinery.oil == 0 && refinery.fuel == 1000 && refinery.energy == 0);
        refinery.oil = 1000;
        refinery.fuel = 23999;
        refinery.energy = 15000;
        refinery.refine(10000);
        check(refinery.oil == 999 && refinery.fuel == 24000 && refinery.energy == 14880);
        System.out.println("PASS flow levels, fractional extraction, oil fields, generator, refinery capacity and power");
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }
}
