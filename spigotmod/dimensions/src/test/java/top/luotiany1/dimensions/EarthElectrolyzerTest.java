package top.luotiany1.dimensions;

import java.util.Arrays;
import top.luotiany1.dimensions.EarthElectrolyzer.State;

public final class EarthElectrolyzerTest {
    public static void main(String[] args) {
        var machine = new State(0);
        for (int i = 0; i < 4; i++) check(machine.fill());
        check(!machine.fill() && machine.water == 4000);
        machine.process(200);
        check(machine.water == 4000 && machine.tick == 200);
        machine.energy = 15000;
        machine.process(202);
        check(machine.water == 4000);
        machine.process(203);
        check(machine.oxygen == 2 && machine.hydrogen == 4 && machine.energy == 14640);
        var status = EarthElectrolyzer.info(machine);
        check(status.contains("氧 2 / 4000") && status.contains("氢 4 / 4000") && status.contains("14640 / 15000"));
        var restored = State.decode(machine.encode(), 203);
        check(Arrays.equals(machine.encode(), restored.encode()));
        restored.process(2000);
        check(restored.water == 3959 && restored.oxygen == 82 && restored.hydrogen == 164 && restored.energy == 240);
        restored.fast = true;
        restored.process(2002);
        check(restored.water == 3958 && restored.oxygen == 84 && restored.hydrogen == 168 && restored.energy == 0);
        restored.energy = 10000;
        restored.paused = true;
        check(EarthElectrolyzer.info(restored).startsWith("已暂停"));
        restored.process(9999);
        check(restored.energy == 10000);
        restored.paused = false;
        restored.hydrogen = 4000;
        restored.oxygen = 3997;
        restored.process(20000);
        check(restored.water == 3956 && restored.oxygen == 4000 && restored.hydrogen == 4000);
        check(restored.drain(true, -5) == 0 && restored.drain(true, 999) == 500);
        check(restored.oxygen == 3500 && restored.hydrogen == 4000);
        check(restored.drain(false, 7) == 7 && restored.hydrogen == 3993);
        restored.process(20001);
        check(restored.oxygen == 3500);
        restored.process(20002);
        check(restored.oxygen == 3502 && restored.hydrogen == 3997);
        var invalid = State.decode(new long[]{999, -1, 5000, -500, 99999, 0, 0}, 5);
        check(invalid.tick == 5 && invalid.water == 0 && invalid.oxygen == 4000
                && invalid.hydrogen == 0 && invalid.energy == 15000);
        System.out.println("PASS electrolyzer tank bounds, power tiers, pause, persistence and output isolation");
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
}
