package top.luotiany1.killfeed;

public class FilterTest {
    public static void main(String[] args) {
        for (boolean important : new boolean[]{false,true}) {
            if (KillFeed.accepts(0,important) != important ||
                !KillFeed.accepts(1,important) || KillFeed.accepts(2,important))
                throw new AssertionError("filter: " + important);
        }
    }
}
