package top.luotiany1.dimensions;

import static top.luotiany1.dimensions.AirlockController.*;

public final class AirlockControllerTest {
    public static void main(String[] args) {
        for (int plane = 0; plane < 3; plane++) {
            Frame ring = find(plane, (x, y) -> Math.abs(x) <= 2 && y >= 0 && y <= 5
                    && (Math.abs(x) == 2 || y == 0 || y == 5));
            check(new Frame(plane, -2, 0, 2, 5).equals(ring));
            check(find(plane, (x, y) -> Math.abs(x) <= 2 && y >= 0 && y <= 5
                    && (Math.abs(x) == 2 || y == 0 || y == 5) && !(x == -2 && y == 2)) == null);
            check(find(plane, (x, y) -> true) == null);
            check(find(plane, (x, y) -> x >= 0 && x <= 1 && y >= 0 && y <= 1) == null);
            check(find(plane, (x, y) -> x >= 0 && x <= 12 && y >= 0 && y <= 12
                    && (x == 0 || x == 12 || y == 0 || y == 12)) != null);
            check(find(plane, (x, y) -> x >= 0 && x <= 13 && y >= 0 && y <= 12
                    && (x == 0 || x == 13 || y == 0 || y == 12)) == null);
        }
        int[] ranges = {1, 2, 5, 10};
        for (int i = 0; i < 4; i++) check(distance((i << 5) | 31) == ranges[i]);
        for (boolean powered : new boolean[]{true, false}) for (boolean nearby : new boolean[]{true, false}) {
            check(closed(REDSTONE, powered, nearby) == !powered);
            check(closed(PROXIMITY, powered, nearby) == !nearby);
            check(closed(REDSTONE | PROXIMITY | INVERT, powered, nearby) == (powered || nearby));
            check(closed(MANUAL, powered, nearby));
            check(!closed(MANUAL | INVERT, powered, nearby));
        }
        System.out.println("PASS airlock planes, perimeter limits, gaps, distances and activation rules");
    }

    private static void check(boolean test) {
        if (!test) throw new AssertionError();
    }
}
