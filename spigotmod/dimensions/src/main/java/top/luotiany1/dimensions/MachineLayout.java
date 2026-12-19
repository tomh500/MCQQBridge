package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.List;
import top.luotiany1.dimensions.EarthMachines.Machine;

final class MachineLayout {
    record Slot(int index, String label) {}
    record Page(String title, List<Slot> slots) {}

    static List<Page> pages(Machine machine) {
        var inputs = new ArrayList<Slot>();
        for (int i = 0; i < machine.inputs.length; i++) {
            String label = switch (machine) {
                case NASA, NASA_T2 -> rocketLabel(machine == Machine.NASA_T2, i);
                case PRESS, ELECTRIC -> "ABC".charAt(i / 3) + String.valueOf(i % 3 + 1);
                case FURNACE -> "冶炼原料";
                case ARC -> "电弧原料";
                case CIRCUIT -> List.of("钻石", "生硅 1", "生硅 2", "红石", "催化剂").get(i);
            };
            inputs.add(new Slot(machine.inputs[i], label));
        }
        if (machine == Machine.NASA || machine == Machine.NASA_T2) {
            int wings = inputs.size() - (machine == Machine.NASA ? 8 : 10);
            int cargo = inputs.size() - 3;
            return List.of(new Page("整流罩与机身", inputs.subList(0, wings)),
                    new Page("推进与尾翼", inputs.subList(wings, cargo)),
                    new Page("货舱 · 选装", inputs.subList(cargo, inputs.size())));
        }
        inputs.add(new Slot(EarthMachines.FUEL, machine == Machine.PRESS ? "煤炭" : "电池"));
        return List.of(new Page(machine.title, inputs));
    }

    private static String rocketLabel(boolean second, int i) {
        if (i == 0) return "鼻锥";
        int end = second ? 11 : 9;
        if (i < end) return (second ? "强化板 " : "重型板 ") + i;
        int offset = i - end;
        var labels = second ? List.of("左助推器", "左上翼", "左下翼", "引擎", "右助推器", "右上翼", "右下翼")
                : List.of("左上翼", "左下翼", "引擎", "右上翼", "右下翼");
        return offset < labels.size() ? labels.get(offset) : "箱子 " + (offset - labels.size() + 1);
    }

    static boolean accepts(Machine machine, int slot, String id) {
        if (id == null) return false;
        int i = 0;
        while (i < machine.inputs.length && machine.inputs[i] != slot) i++;
        if (i == machine.inputs.length) return false;
        if (machine == Machine.CIRCUIT) {
            int index = i;
            return EarthRecipeBook.CIRCUITS.stream().anyMatch(plan -> plan.inputs().get(index).equals(id));
        }
        if (machine == Machine.PRESS || machine == Machine.ELECTRIC)
            return EarthRecipeBook.COMPRESSOR.stream().anyMatch(plan -> plan.inputs().contains(id));
        if (machine != Machine.NASA && machine != Machine.NASA_T2) return false;
        return EarthMachines.rocketPart(machine == Machine.NASA_T2, i).equals(id);
    }

    static int transfer(int available, int taken, int maximum, boolean all) {
        if (available < 1 || taken < 0 || taken >= maximum) return 0;
        return all ? Math.min(available, maximum - taken) : 1;
    }

    private MachineLayout() {}
}
