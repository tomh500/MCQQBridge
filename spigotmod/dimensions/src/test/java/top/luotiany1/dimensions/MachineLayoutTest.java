package top.luotiany1.dimensions;

import java.util.HashSet;
import top.luotiany1.dimensions.EarthMachines.Machine;

public final class MachineLayoutTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        for (var machine : Machine.values()) {
            var seen = new HashSet<Integer>();
            var pages = MachineLayout.pages(machine);
            for (var page : pages) {
                check(page.slots().size() + pages.size() + (machine.ticks == 0 ? 2 : 3) <= 16);
                for (var slot : page.slots()) {
                    check(seen.add(slot.index()) && !slot.label().isBlank());
                    check(machine.editable(slot.index()));
                }
            }
            for (int i = 0; i < 54; i++) check(seen.contains(i) == machine.editable(i));
        }
        for (var m : new Machine[]{Machine.NASA, Machine.NASA_T2}) {
            for (int i = 0; i < m.inputs.length; i++) {
                check(MachineLayout.accepts(m, m.inputs[i], EarthMachines.rocketPart(m == Machine.NASA_T2, i)));
                check(!MachineLayout.accepts(m, m.inputs[i], "STONE"));
            }
        }
        check(MachineLayout.accepts(Machine.NASA, 39, "legacy_heavy_plating_tier1"));
        check(!MachineLayout.accepts(Machine.NASA, 39, "COAL"));
        check(MachineLayout.accepts(Machine.NASA_T2, 33, "legacy_rocket_booster_tier1"));
        check(MachineLayout.accepts(Machine.CIRCUIT, 19, "DIAMOND"));
        check(!MachineLayout.accepts(Machine.CIRCUIT, 20, "DIAMOND"));
        check(MachineLayout.accepts(Machine.CIRCUIT, 23, "REPEATER"));
        check(MachineLayout.accepts(Machine.PRESS, 11, "IRON_INGOT"));
        check(!MachineLayout.accepts(Machine.ELECTRIC, 11, "DIRT"));
        check(MachineLayout.transfer(64, 0, 64, false) == 1);
        check(MachineLayout.transfer(64, 63, 64, true) == 1);
        check(MachineLayout.transfer(16, 0, 64, true) == 16);
        check(MachineLayout.transfer(1, 1, 1, false) == 0);
        check(MachineLayout.transfer(0, 0, 64, true) == 0);
        for (var m : new Machine[]{Machine.PRESS, Machine.ELECTRIC, Machine.CIRCUIT}) {
            boolean circuit = m == Machine.CIRCUIT;
            for (var plan : circuit ? EarthRecipeBook.CIRCUITS : EarthRecipeBook.COMPRESSOR) {
                var guide = MachineLayout.guide(m, plan);
                check(plan.equals(EarthRecipeBook.machine(circuit, guide)));
                var allocated = MachineLayout.allocate(m, guide, new String[guide.length],
                        plan.inputs().toArray(String[]::new), plan.inputs().stream().mapToInt(s -> 2).toArray());
                check(allocated.sources() != null);
            }
        }
        var copper = MachineLayout.guide(Machine.PRESS, EarthRecipeBook.COMPRESSOR.getFirst());
        var present = new String[9];
        var bag = new String[]{"legacy_ingot_copper"};
        int[] amounts = {1};
        var failed = MachineLayout.allocate(Machine.PRESS, copper, present, bag, amounts);
        check(failed.missing() == 1 && failed.sources() == null && amounts[0] == 1);
        present[0] = "COPPER_INGOT";
        var fill = MachineLayout.allocate(Machine.PRESS, copper, present, bag, amounts);
        check(fill.sources()[0] == -1 && fill.sources()[1] == 0);
        present[2] = "COAL";
        check(MachineLayout.allocate(Machine.PRESS, copper, present, bag, amounts).conflict() == 2);
        for (var plan : EarthRecipeBook.FURNACE)
            check(MachineLayout.guide(Machine.ARC, plan)[0].equals(plan.inputs().getFirst()));
        for (var m : new Machine[]{Machine.NASA, Machine.NASA_T2}) {
            var rocket = MachineLayout.guide(m, null);
            check(EarthMachines.rocket(rocket, true) != null);
            var installed = rocket.clone();
            installed[installed.length - 1] = "minecraft:chest";
            check(MachineLayout.allocate(m, rocket, installed, new String[0], new int[0]).sources() != null);
        }
        System.out.println("PASS machine pages, slot limits, target recipes and material allocation");
    }
}
