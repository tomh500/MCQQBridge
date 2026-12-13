package top.luotiany1.dimensions;

public final class OxygenTest {
    public static top.luotiany1.mcqq.crossplay.GalProgram program() { return LunarLifeSupport.TELEMETRY; }

    public static void main(String[] args) {
        int oxygen = LunarLifeSupport.next(0, true, 0);
        for (int i = 180; i > 0; i--) {
            if (oxygen != i) throw new AssertionError("Unexpected reserve");
            oxygen = LunarLifeSupport.next(oxygen, false, 0);
        }
        if (oxygen != 0 || LunarLifeSupport.next(0, false, 0) != 0) throw new AssertionError();
        for (int tank : new int[]{60, 120, 180}) {
            if (LunarLifeSupport.next(1, false, tank) != tank) throw new AssertionError();
        }
        System.out.println("PASS oxygen drain, emergency threshold, pad and three tanks");
    }
}
