package top.luotiany1.mcqq;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class McGroupSessions<T> {
    private final ConcurrentHashMap<UUID,T> enabled = new ConcurrentHashMap<>();

    boolean active(UUID player, T connection) {
        return connection != null && enabled.get(player) == connection;
    }

    void toggle(UUID player, T connection) {
        enabled.compute(player, (id, previous) -> previous == connection ? null : connection);
    }

    void remove(UUID player) {
        enabled.remove(player);
    }
}
