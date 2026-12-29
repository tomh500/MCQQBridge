package top.luotiany1.dimensions;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.bukkit.Material;
import top.luotiany1.dimensions.EarthMachines.Machine;
import top.luotiany1.dimensions.EarthRecipeBook.Plan;

/** Vanilla items are inputs. Tin and aluminum are smelted 1:1, excluding furnace fuel. */
public final class EarthMoonSuppliesTest {
    private final Map<String, Integer> inventory = new HashMap<>();
    private final Map<String, Integer> inputs = new TreeMap<>();
    private final Map<String, Integer> batches = new TreeMap<>();
    private final Map<String, String> oreDrops = new HashMap<>();
    private final Set<String> crafting = new HashSet<>();
    private final EarthFluids.Machine generator = new EarthFluids.Machine(0);
    private int presses, circuits;

    public static void main(String[] args) {
        var trip = new EarthMoonSuppliesTest();
        trip.prepare();
        trip.assemble();
        trip.oxygen();
        trip.fly();
        assert trip.inputs.get("earth_tin_ore") == 154;
        assert trip.inputs.get("earth_aluminum_ore") == 89;
        assert trip.inputs.get("legacy_raw_silicon") == 4;
        assert trip.inputs.get("COAL") == 204;
        assert trip.batches.get("legacy_heavy_plating_tier1") == 16;
        assert trip.inventory.get("legacy_heavy_plating_tier1") == 1;
        assert trip.presses == 348 && trip.circuits == 2;
        System.out.println("Compression batches " + trip.batches);
        System.out.println("PASS tier-one supply chain, press cycles=" + trip.presses
                + ", circuit batches=" + trip.circuits + ", ingredients=" + trip.inputs);
    }

    private void prepare() {
        for (var ore : EarthOres.Ore.values()) {
            var drop = ore.harvest(false, 0, new java.util.Random(1));
            assert drop.count() == 1 && ore.harvestable(Material.IRON_PICKAXE);
            oreDrops.put(ore == EarthOres.Ore.SILICON ? drop.id() : "legacy_ingot_" + ore.metal, drop.id());
        }
        need("coal_generator", 1);
        take("COAL_BLOCK");
        generator.burn = 3200;
        generator.generate(3700);
        assert generator.burn == 0 && generator.heat == 0;
        for (String id : List.of("circuit_fabricator", "ingot_compressor",
                "flight_assembly_bench", "liquid_processor", "propellant_transfer",
                "legacy_liquid_canister_empty", "oxygen_compressor", "air_harvester",
                "legacy_oxygen_mask", "legacy_oxygen_gear", "legacy_oxygen_tank_light_empty",
                "legacy_parachute_white")) {
            need(id, 1);
        }
        need("flight_platform_parts", 9);
    }

    private void assemble() {
        String[] parts = new String[Machine.NASA.inputs.length];
        for (int i = 0; i < parts.length - 3; i++) {
            parts[i] = EarthMachines.rocketPart(false, i);
            take(parts[i]);
        }
        assert "legacy_rocket_tier1".equals(EarthMachines.rocket(parts));
        assert inventory.get("flight_platform_parts") == 9;
        assert inventory.get("flight_assembly_bench") == 1;
        assert inventory.getOrDefault("legacy_rocket_fins", 0) == 0;
        assert inventory.getOrDefault("legacy_rocket_engine_tier1", 0) == 0;
    }

    private void oxygen() {
        var tank = EarthOxygen.Tank.LIGHT;
        take(tank.empty);
        int ticks = 0, buffer = 0;
        while (ticks < tank.capacity) {
            int amount = EarthOxygen.intake(ticks, tank.capacity);
            if (amount <= 0) throw new AssertionError("Tank stopped filling at " + ticks);
            if (buffer < amount) {
                buffer += 93;
                generator.energy -= 100;
            }
            generator.energy -= 15 * Math.ceilDiv(amount, 2);
            buffer -= amount;
            ticks += amount * EarthOxygen.BREATH_TICKS;
        }
        assert ticks == tank.capacity && buffer >= 0;
        int reserve = LunarLifeSupport.next(0, true, 0);
        int seconds = 0;
        while (ticks > 0) {
            ticks = Math.max(0, ticks - 20);
            reserve = LunarLifeSupport.next(reserve, false, 1);
            seconds++;
        }
        assert seconds == 405 && reserve == 180;
        for (int second = 0; second < 179; second++) reserve = LunarLifeSupport.next(reserve, false, 0);
        assert reserve == 1 && LunarLifeSupport.next(reserve, false, 0) == 0;
    }

    private void fly() {
        int volume = EarthFluids.UNIT;
        var refinery = new EarthFluids.Machine(0);
        int accepted = refinery.fillOil(volume, false);
        assert accepted == volume;
        refinery.energy = volume * EarthFluids.COST;
        generator.energy -= refinery.energy;
        assert generator.energy >= 0;
        refinery.refine(volume);
        assert refinery.oil == volume / 2 && refinery.fuel == volume / 2;
        refinery = EarthFluids.Machine.read(refinery.encode(), 2L * volume);
        refinery.refine(2L * volume);
        int fuel = refinery.drainFuel(volume, false);
        assert fuel == volume && refinery.tanksEmpty() && refinery.energy == 0;
        for (int pad = -64; pad < 320; pad++) {
            double y = pad + RocketPlatform.ROCKET_BASE;
            int left = fuel;
            int seconds = RocketPlatform.ascentSeconds(1, y);
            int tick = 0;
            while (y < 1200 && left > 0) {
                tick++;
                y += RocketPlatform.ascentSpeed(tick);
                if (RocketPlatform.burnTick(tick)) left--;
            }
            assert left > 0 && left < volume && seconds == Math.ceilDiv(tick, 20) : "pad " + pad;
        }
    }

    private void take(String id) {
        if (id.equals("WOOL")) id = "WHITE_WOOL";
        if (Character.isUpperCase(id.charAt(0)) || oreDrops.containsKey(id)) {
            if (!oreDrops.containsKey(id)) Material.valueOf(id);
            inputs.merge(oreDrops.getOrDefault(id, id), 1, Integer::sum);
            return;
        }
        need(id, 1);
        int remaining = inventory.merge(id, -1, Integer::sum);
        assert remaining >= 0;
    }

    private void need(String id, int count) {
        if (inventory.getOrDefault(id, 0) >= count) return;
        if (!crafting.add(id)) throw new AssertionError("Recipe cycle at " + id);
        Plan plan = java.util.stream.Stream.of(EarthRecipeBook.TABLE, EarthRecipeBook.COMPRESSOR,
                        EarthRecipeBook.CIRCUITS).flatMap(List::stream)
                .filter(p -> p.output().equals(id) && !p.inputs().contains(id))
                .findFirst().orElseThrow(() -> new AssertionError("No Earth recipe for " + id));
        boolean circuit = EarthRecipeBook.CIRCUITS.contains(plan);
        boolean press = EarthRecipeBook.COMPRESSOR.contains(plan);
        var grid = EarthGuide.grid(plan);
        String[] slots = Arrays.stream(circuit ? Machine.CIRCUIT.inputs : Machine.PRESS.inputs)
                .mapToObj(grid::get).toArray(String[]::new);
        Plan matched = circuit || press ? EarthRecipeBook.machine(circuit, slots) : EarthRecipeBook.lookup(slots);
        assert plan.equals(matched) && plan.amount() > 0 : id;
        while (inventory.getOrDefault(id, 0) < count) {
            if (press) {
                assert inventory.getOrDefault("ingot_compressor", 0) > 0;
                batches.merge(id, 1, Integer::sum);
                if (presses++ % 8 == 0) take("COAL");
            } else if (circuit) {
                assert inventory.getOrDefault("circuit_fabricator", 0) > 0;
                assert inventory.getOrDefault("coal_generator", 0) > 0;
                generator.energy -= Machine.CIRCUIT.energy;
                assert generator.energy >= 0;
                circuits++;
            }
            for (String ingredient : slots) if (ingredient != null) take(ingredient);
            inventory.merge(id, plan.amount(), Integer::sum);
        }
        crafting.remove(id);
    }
}
