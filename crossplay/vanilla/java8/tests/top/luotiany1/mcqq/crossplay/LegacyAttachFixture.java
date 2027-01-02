package top.luotiany1.mcqq.crossplay;

/** Only this test child is an allowed Attach target. It never constructs Minecraft. */
public final class LegacyAttachFixture {
    public static void main(String[] args) throws Exception {
        for (String name : new String[] {"bib", "brz", "biq"}) Class.forName(name, false, ClassLoader.getSystemClassLoader()).getDeclaredMethods();
        String pid = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@", 2)[0];
        System.out.println("FIXTURE_READY\t" + pid); System.out.flush();
        if (System.in.read() != 'G') throw new AssertionError("Missing continuation");
        LegacyProbe.main(args);
    }
}
