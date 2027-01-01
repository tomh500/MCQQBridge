package top.luotiany1.dimensions;

import java.util.Arrays;
import top.luotiany1.dimensions.EarthGasMachines.Gas;
import top.luotiany1.dimensions.EarthGasMachines.Liquid;
import top.luotiany1.dimensions.EarthGasMachines.State;

public final class EarthGasMachinesTest {
    public static void main(String[] args) {
        var synth = new State(true);
        synth.carbon = 40;
        synth.input = 640;
        synth.energy = 3600;
        synth.advance(2);
        check(synth.progress == 2 && synth.amount[0] == 0);
        synth = State.read(true, synth.encode());
        synth.advance(118);
        check(synth.amount[0] == 80 && synth.liquid[0] == Liquid.METHANE);
        check(synth.input == 0 && synth.energy == 0 && synth.carbon == 0);
        var liquid = new State(false);
        liquid.input = synth.drain(0, 1000);
        liquid.energy = 5000;
        liquid.advance(60);
        check(liquid.amount[1] == 40 && liquid.liquid[1] == Liquid.FUEL && liquid.input == 0);
        check(synth.drain(0, 1000) == 0 && synth.liquid[0] == Liquid.NONE);

        var air = new State(false);
        air.gas = Gas.AIR;
        air.input = 60;
        air.energy = 1200;
        air.fast = true;
        air.advance(20);
        check(air.amount[0] == 10 && air.liquid[0] == Liquid.LOX);
        check(air.amount[1] == 20 && air.liquid[1] == Liquid.LN2);
        check(air.input == 0 && air.energy == 0 && air.working);
        check(Arrays.equals(air.encode(), State.read(false, air.encode()).encode()));
        air.gas = Gas.METHANE;
        air.input = 100;
        air.energy = 1000;
        air.advance(60);
        check(!air.space() && air.input == 100 && air.energy == 1000);
        air.gas = Gas.OXYGEN;
        air.paused = true;
        air.advance(60);
        check(air.amount[0] == 10 && air.input == 100);
        air.paused = false;
        air.amount[0] = 1999;
        air.advance(60);
        check(air.amount[0] == 2000 && air.input == 98 && air.energy == 880);
        air.gas = Gas.NITROGEN;
        air.energy = 0;
        air.advance(30);
        check(!air.working && air.amount[1] == 20 && air.input == 98);
        air.energy = 120;
        air.advance(2);
        check(air.amount[1] == 23 && air.input == 92);
        check(State.read(true, air.encode()).input == 0);
        synth.input = 15;
        synth.carbon = 1;
        synth.energy = 90;
        synth.advance(3);
        check(synth.energy == 90 && synth.carbon == 1 && synth.amount[0] == 0);
        System.out.println("PASS methane synthesis, fuel, air separation, power, dual tanks and save/load");
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
}
