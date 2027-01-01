package top.luotiany1.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.entity.EntityType;
import org.bukkit.plugin.java.JavaPlugin;

/** Bukkit values are captured on the server thread before disk work is queued. */
public final class StatisticsExport implements AutoCloseable {
    private final JavaPlugin plugin;
    private final Path directory;
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final Map<UUID, Session> sessions = new HashMap<>();

    private static final class Session {
        final long started = System.nanoTime();
        final CompletableFuture<Long> previous;
        Session(CompletableFuture<Long> previous) { this.previous = previous; }
    }

    public StatisticsExport(JavaPlugin plugin) {
        this.plugin = plugin;
        directory = plugin.getDataFolder().toPath().resolve("statistics");
    }

    private Session session(UUID id) {
        return sessions.computeIfAbsent(id, ignored -> new Session(CompletableFuture.supplyAsync(() -> {
            Path path = directory.resolve(id + ".json");
            try {
                String saved = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
                java.util.regex.Matcher value = java.util.regex.Pattern.compile("\"tracked_online_ms\"\\s*:\\s*(\\d+)").matcher(saved);
                return value.find() ? Long.parseLong(value.group(1)) : 0L;
            } catch (NoSuchFileException missing) { return 0L; }
            catch (IOException | NumberFormatException failure) {
                throw new CompletionException(failure);
            }
        }, writer)));
    }

    public void connected(Player player) { session(player.getUniqueId()); }

    public void capture(Player player, boolean online) {
        UUID id = player.getUniqueId();
        Session session = session(id);
        long elapsed = Math.max(0, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - session.started));
        if (!online) sessions.remove(id);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("schema_version", 2);
        data.put("updated_at", System.currentTimeMillis());
        data.put("uuid", player.getUniqueId().toString());
        data.put("name", player.getName());
        data.put("server", plugin.getConfig().getString("server-id", plugin.getConfig().getBoolean("lobby") ? "lobby" : "survival"));
        data.put("online", online);
        data.put("world", player.getWorld().getName());
        data.put("level", player.getLevel());
        data.put("health", player.getHealth());
        data.put("food", player.getFoodLevel());
        Map<String, Object> statistics = new TreeMap<>();
        for (Statistic statistic : Statistic.values()) {
            if (statistic.getType() == Statistic.Type.UNTYPED) {
                statistics.put(statistic.name().toLowerCase(Locale.ROOT), player.getStatistic(statistic));
            } else {
                Map<String, Object> values = new TreeMap<>();
                if (statistic.getType() == Statistic.Type.ENTITY) {
                    for (EntityType type : EntityType.values()) {
                        // Legacy CraftStatistic constructs a key directly from this nullable name.
                        if (type.getName() == null) continue;
                        try {
                            int count = player.getStatistic(statistic, type);
                            if (count != 0) values.put(type.name().toLowerCase(Locale.ROOT), count);
                        } catch (IllegalArgumentException unsupported) { }
                    }
                } else {
                    for (Material material : Material.values()) {
                        try {
                            int count = player.getStatistic(statistic, material);
                            if (count != 0) values.put(material.name().toLowerCase(Locale.ROOT), count);
                        } catch (IllegalArgumentException unsupported) { }
                    }
                }
                statistics.put(statistic.name().toLowerCase(Locale.ROOT), values);
            }
        }
        data.put("statistics", statistics);
        data.put("native", NativeStatistics.capture(player));
        Path target = directory.resolve(player.getUniqueId() + ".json");
        writer.execute(() -> {
            Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
            try {
                Files.createDirectories(directory);
                data.put("tracked_online_ms", Math.addExact(session.previous.join(), elapsed));
                byte[] encoded = json(data).getBytes(StandardCharsets.UTF_8);
                Path outbox = directory.getParent().resolve("statistics-outbox");
                Files.createDirectories(outbox);
                Path queued = outbox.resolve(id + "-" + data.get("updated_at") + "-" + UUID.randomUUID() + ".json");
                Path pending = queued.resolveSibling(queued.getFileName() + ".tmp");
                Files.write(pending, encoded);
                move(pending, queued);
                Files.write(temporary, encoded);
                try {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException | CompletionException | ArithmeticException failure) {
                plugin.getLogger().warning("Statistics export failed: " + failure.getClass().getSimpleName());
            }
        });
    }

    private static void move(Path source, Path target) throws IOException {
        try { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException unsupported) { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING); }
    }

    static String json(Object value) {
        if (value instanceof Map) {
            StringJoiner result = new StringJoiner(",", "{", "}");
            ((Map<?, ?>) value).forEach((key, item) -> result.add(json(key.toString()) + ":" + json(item)));
            return result.toString();
        }
        if (value instanceof Number || value instanceof Boolean) return value.toString();
        StringBuilder result = new StringBuilder("\"");
        for (char character : value.toString().toCharArray()) {
            if (character == '"' || character == '\\') result.append('\\').append(character);
            else if (character < 32) result.append(String.format("\\u%04x", (int) character));
            else result.append(character);
        }
        return result.append('"').toString();
    }

    public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS)) plugin.getLogger().warning("Statistics writer still draining on shutdown");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
