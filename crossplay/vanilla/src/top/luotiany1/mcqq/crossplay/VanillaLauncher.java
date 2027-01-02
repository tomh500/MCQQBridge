package top.luotiany1.mcqq.crossplay;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Reusable launch planner; the caller supplies its own game classpath and account arguments. */
public final class VanillaLauncher {
    private VanillaLauncher() {}
    public static List<String> command(Path java, Path agent, String classpath, List<String> gameArguments) {
        return command(java, agent, List.of(), classpath, gameArguments);
    }
    public static List<String> command(Path java, Path agent, List<String> jvmArguments,
            String classpath, List<String> gameArguments) {
        if (!Files.isRegularFile(java) || !Files.isRegularFile(agent) || classpath.isBlank())
            throw new IllegalArgumentException("Java executable, agent JAR and game classpath are required");
        var command = new ArrayList<String>();
        command.add(java.toAbsolutePath().toString());
        command.addAll(jvmArguments);
        command.add("-javaagent:" + agent.toAbsolutePath() + "=java");
        command.add("-cp"); command.add(classpath);
        command.add("net.minecraft.client.main.Main");
        command.addAll(gameArguments);
        return List.copyOf(command);
    }
    /** Chooses the embedded Java 8 adapter only for the verified official 1.12.2 classpath. */
    public static List<String> routedCommand(Path java, Path modernAgent, List<String> jvmArguments,
            String classpath, List<String> gameArguments) throws Exception {
        String version = VanillaAttach.version(classpath);
        if (!version.equals("1.12.2") && !modernVersion(version)) throw new UnsupportedOperationException("Unsupported Minecraft version");
        return command(java, version.equals("1.12.2") ? VanillaPayloads.legacyAgent() : modernAgent, jvmArguments, classpath, gameArguments);
    }
    public static void main(String[] args) throws Exception {
        if (args.length == 0) { VanillaLauncherWindow.show(); return; }
        if (args[0].equals("--help")) {
            System.out.println("VanillaMaster: java -jar VanillaMaster.jar launch <java executable> <game classpath> [JVM arguments] -- [game arguments]");
            System.out.println("Uses an explicit -javaagent launch. Official Minecraft 1.12.2: Java 8; modern 26.2+: Java 25.");
            return;
        }
        if (args.length < 3 || !args[0].equals("launch")) throw new IllegalArgumentException("Use --help");
        Path agent = agentPath();
        List<String> arguments = List.of(args);
        int separator = arguments.subList(3, arguments.size()).indexOf("--");
        if (separator < 0) throw new IllegalArgumentException("Separate JVM and game arguments with --");
        separator += 3;
        var command = routedCommand(Path.of(args[1]), agent, arguments.subList(3, separator), args[2],
                arguments.subList(separator + 1, arguments.size()));
        // Never log launch arguments: they can contain the player's access token.
        System.exit(new ProcessBuilder(command).inheritIO().start().waitFor());
    }
    static Path agentPath() throws Exception {
        return Path.of(VanillaLauncher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }
    static boolean modernVersion(String version) {
        // Future releases try the nearest modern adapter; hook/API checks remain authoritative.
        var match = java.util.regex.Pattern.compile("([0-9]+)\\.([0-9]+)(?:[.-].*)?").matcher(version);
        if (!match.matches()) return false;
        try { int year = Integer.parseInt(match.group(1)), release = Integer.parseInt(match.group(2));
            return year > 26 || year == 26 && release >= 2;
        } catch (NumberFormatException invalid) { return false; }
    }
}
