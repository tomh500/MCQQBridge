package top.luotiany1.dimensions;

import java.util.Arrays;
import java.util.Random;
import top.luotiany1.dimensions.RecipeBookPlacement.Pile;
import top.luotiany1.dimensions.RecipeBookPlacement.State;

public final class RecipeBookPlacementTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static Pile pile(int type, int count) {
        return new Pile(type, count, 64);
    }

    public static void main(String[] args) {
        // Identity zero is an ordinary carrier. The other two are distinct tagged materials.
        boolean[] first = {false, true, false};
        boolean[] second = {false, false, true};
        boolean[][] recipe = {first, first, null, second};
        var source = new State(new Pile[4], new Pile[]{pile(0, 64), pile(1, 3), pile(1, 7), pile(2, 9)});
        var one = source.fill(recipe, 1);
        check(one.matchingCount(recipe) == 1 && one.storage()[0].count() == 64);
        var two = one.fill(recipe, one.matchingCount(recipe) + 1);
        check(two.matchingCount(recipe) == 2);
        var shift = two.fill(recipe, 99);
        check(shift.matchingCount(recipe) == 5 && shift.totals().equals(source.totals()));
        check(new State(new Pile[4], new Pile[]{pile(0, 64), pile(1, 20)}).fill(recipe, 1) == null);
        var full = new State(new Pile[]{pile(0, 1), null, null, null}, new Pile[]{pile(1, 3), pile(2, 2)});
        check(full.fill(recipe, 1) == null && full.grid()[0].count() == 1);
        boolean[] either = {false, true, true};
        boolean[][] alternatives = {either, null, null, either};
        var mixed = new State(new Pile[4], new Pile[]{pile(1, 4), pile(2, 6)});
        check(mixed.fill(alternatives, 99).matchingCount(alternatives) == 4);
        var random = new Random(26);
        for (int round = 0; round < 1000; round++) {
            var bag = new Pile[36];
            var grid = new Pile[9];
            for (var items : java.util.List.of(grid, bag)) {
                Arrays.setAll(items, i -> random.nextBoolean() ? null : pile(random.nextInt(3), random.nextInt(64) + 1));
            }
            var original = new State(grid, bag);
            var totals = original.totals();
            boolean[][] layout = {first, first, first, null, second, null, first, first, first};
            var filled = original.fill(layout, 99);
            check(original.totals().equals(totals));
            if (filled == null) continue;
            check(filled.totals().equals(totals));
            check(filled.matchingCount(layout) == Math.min(64, Math.min(totals.get(1) / 6, totals.get(2))));
            for (var slot : filled.storage()) check(slot == null || slot.count() > 0 && slot.count() <= slot.limit());
        }
        System.out.println("PASS exact placement, repeated clicks, shift, missing materials, full bags and 1000 conservation cases");
    }
}
