package top.luotiany1.dimensions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class EarthPowerTest {
    public static void main(String[] args) {
        check(EarthPower.exchangeAmount(10000, 499999, 500000, true) == 1);
        check(EarthPower.exchangeAmount(10000, 500000, 500000, true) == 0);
        check(EarthPower.exchangeAmount(14999, 30000, 30000, false) == 1);
        check(EarthPower.exchangeAmount(0, 700, 30000, false) == 700);
        check(EarthPower.exchangeAmount(-1, 700, 30000, false) == 0);
        check(EarthPower.capacity("basic_solar_panel") == 16000);
        check(EarthPower.capacity("advanced_solar_panel") == 30000);
        check(EarthSolar.generation(77.5, 77.5, 9) == 45);
        check(EarthSolar.generation(77.5, 77.5, 0) == 0);
        check(EarthSolar.generation(77.5, 77.5, 4) == 20);
        check(EarthSolar.generation(EarthSolar.angle(6000), 77.5, 9) == 44);
        check(EarthSolar.generation(EarthSolar.angle(10000), 77.5, 9) < 45);
        Map<Integer, List<Integer>> graph = Map.of(
                0, List.of(1, 2),
                1, List.of(0, 2, 3),
                2, List.of(0, 1, 3, 4),
                4, List.of(5));
        var ids = new HashMap<>(Map.of(0, "electric_compressor", 1, "heavy_aluminum_wire",
                2, "sealed_aluminum_wire", 3, "coal_generator", 4, "energy_storage_cluster", 5, "coal_generator"));
        var grid = EarthPower.trace(0, graph::get, ids::get);
        check(grid.tier() == 1 && grid.wires() == 2 && grid.sources().equals(List.of(3, 4)));
        ids.put(2, "sealed_heavy_aluminum_wire");
        check(EarthPower.trace(0, graph::get, ids::get).tier() == 2);
        ids.remove(1);
        ids.put(2, "minecraft:smooth_stone");
        check(EarthPower.trace(0, graph::get, ids::get).sources().isEmpty());
        check(EarthPower.trace(0, i -> List.of(i + 1), i -> "aluminum_wire").tier() == 0);
        check(EarthPower.capacity("energy_storage_module") == 500000);
        check(EarthPower.capacity("energy_storage_cluster") == 2500000);
        check(EarthPower.capacity("minecraft:smooth_stone") == 0);
        int[] remaining = {9000, 7000};
        var sources = List.of(new EarthPower.Source(remaining[0], value -> remaining[0] = value),
                new EarthPower.Source(remaining[1], value -> remaining[1] = value));
        check(EarthPower.withdraw(sources, 17000, 17000) == 0);
        check(remaining[0] == 9000 && remaining[1] == 7000);
        check(EarthPower.withdraw(sources, 15000, 15000) == 15000);
        check(remaining[0] == 0 && remaining[1] == 1000);
        check(EarthPower.withdraw(List.of(new EarthPower.Source(1000, value -> remaining[1] = value)),
                1, 15000) == 1000 && remaining[1] == 0);
        check(EarthMachines.Machine.CIRCUIT.editable(EarthMachines.FUEL));
        check(EarthMachines.Machine.ELECTRIC.editable(EarthMachines.FUEL));
        System.out.println("PASS cyclic conductors, broken routes, storage and aggregate energy");
    }

    private static void check(boolean result) {
        if (!result) throw new AssertionError();
    }
}
