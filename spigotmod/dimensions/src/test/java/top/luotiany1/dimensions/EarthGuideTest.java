package top.luotiany1.dimensions;

import java.util.List;

public final class EarthGuideTest {
    public static void main(String[] args) {
        assert EarthGuide.MENU_PAGE + 2 <= 16;
        var nasa = new EarthRecipeBook.Plan("rocket", 1, "", java.util.Collections.nCopies(17, "part"));
        var diagram = EarthGuide.diagram(nasa);
        assert diagram.rows().equals("....A.... / ...A.A... / A..A.A...\nA.AA.AA.. / A.AA.AA.. / ....A....") : diagram;
        assert diagram.counts().get("part") == 17;
        for (var group : List.of(EarthRecipeBook.TABLE, EarthRecipeBook.COMPRESSOR, EarthRecipeBook.CIRCUITS)) {
            for (var plan : group) {
                var displayed = EarthGuide.grid(plan);
                var shape = EarthGuide.diagram(plan);
                assert shape.materials().size() + 3 <= 16;
                assert shape.counts().values().stream().mapToInt(Integer::intValue).sum() == displayed.size();
                String cells = shape.rows().replace(" / ", "");
                for (int i = 0; i < cells.length(); i++) {
                    int slot = cells.length() == 5 ? 19 + i : 11 + 9 * (i / 3) + i % 3;
                    char symbol = cells.charAt(i);
                    String expected = symbol == '.' ? null : shape.materials().get(symbol - 'A');
                    assert java.util.Objects.equals(expected, displayed.get(slot)) : plan;
                }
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
