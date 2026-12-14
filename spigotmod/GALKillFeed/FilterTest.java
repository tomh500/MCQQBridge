package top.luotiany1.killfeed;

public class FilterTest {
    public static void main(String[] args) {
        if (!KillFeed.validOwner(java.util.UUID.randomUUID().toString()) ||
            KillFeed.validOwner(null) || KillFeed.validOwner("x") || KillFeed.validOwner("0-0-0-0-1"))
            throw new AssertionError("owner UUID");
        for (boolean important : new boolean[]{false,true}) {
            if (KillFeed.accepts(0,important) != important ||
                !KillFeed.accepts(1,important) || KillFeed.accepts(2,important))
                throw new AssertionError("filter: " + important);
        }
    }
}
