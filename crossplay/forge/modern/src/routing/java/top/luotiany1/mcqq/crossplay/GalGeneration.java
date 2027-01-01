package top.luotiany1.mcqq.crossplay;

/** Older adapters are explicit. Unrecognised modern releases try the latest ABI. */
final class GalGeneration {
    static boolean hasContent(String game) {
        return !series(game, "26.1");
    }

    static boolean latest(String game) {
        return !series(game, "26.2") && !series(game, "26.3");
    }

    private static boolean series(String game, String version) {
        return game.equals(version) || game.startsWith(version + ".") || game.startsWith(version + "-");
    }
}
