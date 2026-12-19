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
                check(page.slots().size() + pages.size() + 1 <= 16);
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
        System.out.println("PASS machine page capacity, slot mappings, ingredient filtering and stack limits");
    }
}
