package top.luotiany1.mcqq;

import java.util.UUID;

public final class McGroupSessionsTest {
    public static void main(String[] args) {
        McGroupSessions<Object> sessions = new McGroupSessions<>();
        UUID player = UUID.randomUUID(), other = UUID.randomUUID();
        Object first = new Object(), second = new Object();
        assert !sessions.active(player, first);
        sessions.toggle(player, first);
        assert sessions.active(player, first);
        assert !sessions.active(other, first);
        assert !sessions.active(player, second);
        assert !sessions.active(player, null);
        sessions.toggle(player, first);
        assert !sessions.active(player, first);
        sessions.toggle(player, second);
        sessions.remove(player);
        assert !sessions.active(player, second);
    }
}
