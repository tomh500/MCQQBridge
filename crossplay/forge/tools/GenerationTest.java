package top.luotiany1.mcqq.crossplay;

public final class GenerationTest {
    public static void main(String[] args) {
        for (String game : new String[]{"26.1", "26.1.1", "26.1.2"}) {
            if (GalGeneration.hasContent(game)) throw new AssertionError(game);
        }
        for (String game : new String[]{"26.2", "26.2.1", "26.3", "26.3-pre1"}) {
            if (!GalGeneration.hasContent(game) || GalGeneration.latest(game)) throw new AssertionError(game);
        }
        for (String game : new String[]{"26.4", "26.4.1", "26.10", "27.1"}) {
            if (!GalGeneration.hasContent(game) || !GalGeneration.latest(game)) throw new AssertionError(game);
        }
        System.out.println("PASS Forge/NeoForge adapter routing through 27.1");
    }
}
