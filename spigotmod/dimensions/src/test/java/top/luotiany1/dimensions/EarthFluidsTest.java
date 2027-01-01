package top.luotiany1.dimensions;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;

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
        check(EarthFluids.nextFill(mb) == -1 && EarthFluids.nextFill(1001) == -1 && EarthFluids.nextFill(-200) == -1);
        for (int volume = 1; volume < EarthFluids.UNIT; volume++) {
            check(EarthFluids.nextFill(volume) == Math.min(volume + 200, EarthFluids.UNIT));
        }
        for (var roof : List.of(Material.SAND, Material.RED_SAND, Material.GRAVEL))
            check(!EarthFluids.allowsOilBelow(roof));
        for (var roof : List.of(Material.AIR, Material.STONE, Material.WATER))
            check(EarthFluids.allowsOilBelow(roof));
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
        check(EarthFluids.generatorInfo(generator).contains("220 tick"));
        generator.generate(1000);
        check(generator.energy >= 15000 && generator.burn == 0 && generator.heat == 0);
        var restored = EarthFluids.Machine.read(generator.encode(), 2000);
        check(Arrays.equals(generator.encode(), restored.encode()));
        restored.generate(1000000000);
        check(restored.energy == generator.energy);

        var dismantle = new EarthFluids.Machine(0);
        check(dismantle.tanksEmpty());
        check(dismantle.fillOil(1000, true) == 1000);
        dismantle.refine(2000);
        check(!dismantle.tanksEmpty() && dismantle.oil == 1000);
        dismantle.energy = 1000 * EarthFluids.COST + 1;
        dismantle.refine(2002);
        check(!dismantle.tanksEmpty() && dismantle.oil == 999 && dismantle.fuel == 1);
        check(dismantle.drainFuel(1000, false) == 1 && !dismantle.tanksEmpty());
        dismantle = EarthFluids.Machine.read(dismantle.encode(), 4000);
        dismantle.refine(4000);
        check(dismantle.oil == 0 && !dismantle.tanksEmpty());
        check(dismantle.drainFuel(1000, true) == 0 && !dismantle.tanksEmpty());
        check(dismantle.drainFuel(1000, false) == 999 && dismantle.tanksEmpty());
        check(dismantle.energy == 1);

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
        var status = EarthFluids.refineryInfo(refinery);
        check(status.contains("缺电") && status.contains("875 / 24000") && status.contains("125 / 24000"));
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
        check(EarthFluids.refineryInfo(refinery).startsWith("输出已满"));
        check(refinery.drainFuel(0, false) == 0 && refinery.drainFuel(-1, false) == 0);
        check(refinery.drainFuel(23999, false) == 23999);
        check(refinery.drainFuel(1000, true) == 0 && refinery.fuel == 1);
        check(refinery.drainFuel(1000, false) == 1 && refinery.fuel == 0);
        refinery.oil = 23871;
        check(refinery.fillOil(1000, true) == 0 && refinery.oil == 23871);
        int accepted = refinery.fillOil(1000, false);
        check(accepted == 129 && refinery.oil == 24000);
        check(EarthFluids.nextFill(1000 - accepted) == 1000);
        check(refinery.fillOil(871, false) == 0 && refinery.oil == 24000);
        refinery.fuel = 1200;
        check(refinery.drainFuel(175, false) == 175 && refinery.fuel == 1025);
        check(refinery.drainFuel(1000, true) == 1000 && refinery.fuel == 25);

        var pipes = Map.of(0, List.of(1, 2, 3, 4), 1, List.of(0, 2, 5), 2, List.of(0, 1, 5), 3, List.of(6));
        var types = Map.of(1, "sealed_liquidpipe_stone", 2, "sealed_liquidpipe_cobblestone", 3, "oxygen_pipe",
                4, "liquid_processor", 5, "liquid_processor", 6, "liquid_processor");
        var grid = EarthPower.trace(0, pipes::get, types::get, EarthFluids::pipe, "liquid_processor"::equals);
        check(grid.wires() == 2 && grid.sources().equals(List.of(4, 5)));
        check(EarthFluids.pipe(null) == 0 && EarthFluids.pipe("aluminum_wire") == 0);
        var oversized = EarthPower.trace(0, i -> List.of(i + 1, -1),
                i -> i < 0 ? "liquid_processor" : "sealed_liquidpipe_stone", EarthFluids::pipe, "liquid_processor"::equals);
        check(oversized.sources().isEmpty() && oversized.tier() == 0);
        System.out.println("PASS fluid flow, extraction, fields, power, refinery, partial containers and sealed pipes");
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }
}
