package top.luotiany1.dimensions;

import java.util.List;

public final class EarthGuideTest {
    public static void main(String[] args) {
        for (var group : List.of(EarthRecipeBook.TABLE, EarthRecipeBook.COMPRESSOR, EarthRecipeBook.CIRCUITS)) {
            for (var plan : group) {
                var displayed = EarthGuide.grid(plan);
                boolean circuit = group == EarthRecipeBook.CIRCUITS;
                int[] positions = (circuit ? EarthMachines.Machine.CIRCUIT : EarthMachines.Machine.PRESS).inputs;
                var input = java.util.Arrays.stream(positions).mapToObj(displayed::get).toArray(String[]::new);
                assert !displayed.containsKey(25);
                if (group == EarthRecipeBook.TABLE) assert plan.matches(input) : plan;
                else assert EarthRecipeBook.machine(circuit, input) == plan : plan;
            }
        }
        System.out.println("PASS guide layouts match workbench, press and circuit slots");
    }
}
