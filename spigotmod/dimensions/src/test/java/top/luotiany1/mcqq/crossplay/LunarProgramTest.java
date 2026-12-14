package top.luotiany1.mcqq.crossplay;

import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import top.luotiany1.dimensions.OxygenTest;

/** Exercise the actual plugin program and GAL frames without opening a server or a port. */
public final class LunarProgramTest {
    private static final GalProgram PROGRAM = OxygenTest.program();
    private static final String SERVER = "lunar.example:25565";
    private static final UUID ID = UUID.randomUUID();
    private static <T> T mock(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) ->
            switch (method.getName()) {
                case "getUniqueId" -> ID;
                case "getName" -> "ShengGalaDimensions";
                case "isEnabled", "isOnline" -> true;
                case "hashCode" -> System.identityHashCode(self);
                case "equals" -> args[0] == self;
                default -> throw new AssertionError(method);
            }));
    }
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    private static final class Link {
        final Player player = mock(Player.class);
        final GalEndpoint<Player> server, client;
        final GalTrust<Player> trust;
        final GalPrograms programs;
        int downloads;
        boolean permitted = true;
        Link(Path file, String serverName, boolean enabled, boolean corrupt) {
            this(file, serverName, enabled, corrupt, PROGRAM);
        }
        Link(Path file, String serverName, boolean enabled, boolean corrupt, GalProgram code) {
            AtomicReference<GalEndpoint<Player>> target = new AtomicReference<>();
            server = new GalEndpoint<>(false, (p, bytes) -> {
                GalPacket packet = GalPacket.decode(bytes);
                if (packet.kind == GalPacket.Kind.RESPONSE && GalProgram.FETCH.equals(packet.action)) {
                    downloads++;
                    if (corrupt) bytes[bytes.length - 1] ^= 1;
                }
                target.get().receive(p, bytes);
            }, e -> { throw e; });
            client = new GalEndpoint<>(true, server::receive, e -> { throw e; });
            target.set(client);
            programs = new GalPrograms(server);
            if (enabled) programs.enable();
            programs.register(mock(Plugin.class), code, p -> permitted);
            trust = new GalTrust<>(client);
            client.onReady(p -> trust.begin(p, serverName, file));
            client.begin(player);
        }
        String draw(int value) {
            check(programs.update(player, PROGRAM, value));
            List<String> labels = new ArrayList<>();
            trust.draw((label, rgb, v, max) -> {
                check(v == value && max == 180);
                labels.add(label);
            });
            return String.join("/", labels);
        }
    }

    public static void main(String[] args) throws Exception {
        Path file = Files.createTempFile(Paths.get(args[0]), "trust-test", ".properties");
        try {
            Link off = new Link(file, SERVER, false, false);
            check(!off.trust.hasOffers() && off.downloads == 0);
            Link first = new Link(file, SERVER, true, false);
            check(PROGRAM.manifest().equals(first.trust.pending()) && first.downloads == 0);
            check(!first.programs.update(first.player, PROGRAM, 20));
            check(first.trust.decide(PROGRAM.manifest(), true, true) && first.downloads == 1);
            check(first.draw(180).equals("随身氧气") && first.draw(61).equals("随身氧气"));
            check(first.draw(60).equals("氧气偏低") && first.draw(16).equals("氧气偏低"));
            check(first.draw(15).startsWith("氧气告急") && first.draw(0).contains("紧急返航"));
            check(first.draw(-1).isEmpty());
            Link reconnect = new Link(file, SERVER, true, false);
            check(reconnect.downloads == 1 && reconnect.trust.pending() == null);
            Link upgrade = new Link(file, SERVER, true, false,
                    new GalProgram(PROGRAM.id, "MAX 1\nLE 1 FFFFFF changed"));
            check(upgrade.downloads == 0 && upgrade.trust.pending() != null);
            check(!upgrade.trust.decide(PROGRAM.manifest(), true, true));
            check(!reconnect.client.request(reconnect.player, GalProgram.FETCH,
                    PROGRAM.manifest().getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                    .handle((value, error) -> error == null).join());
            Link changed = new Link(file, "other.example", true, false);
            check(changed.downloads == 0 && changed.trust.decide(PROGRAM.manifest(), false, true));
            Link denied = new Link(file, "other.example", true, false);
            check(denied.downloads == 0 && denied.trust.pending() == null);
            check(denied.trust.revoke() && new Link(file, "other.example", true, false).trust.pending() != null);
            check(new Link(file, SERVER, true, true).draw(25).isEmpty());
            check(reconnect.trust.revoke() && !reconnect.programs.update(reconnect.player, PROGRAM, 3));
            Link revoked = new Link(file, SERVER, true, false);
            check(revoked.downloads == 0 && revoked.trust.pending() != null);
            revoked.permitted = false;
            revoked.trust.decide(PROGRAM.manifest(), true, false);
            check(revoked.downloads == 0);
            Link once = new Link(file, SERVER, true, false);
            check(once.trust.decide(PROGRAM.manifest(), true, false) && once.downloads == 1);
            check(new Link(file, SERVER, true, false).downloads == 0);
            once.trust.clear();
            check(once.draw(10).isEmpty());
            for (String source : List.of("MAX 2\nEXEC java", "MAX 3\nLE 2 FFFFFF test",
                    "MAX 23\nLE 23 FFFFFF hello\nLE 1 FFFFFF test", "MAX 0\nLE 0 FFFFFF test")) {
                try { new GalProgram("bad:code", source); throw new AssertionError(); }
                catch (IllegalArgumentException expected) { }
            }
            System.out.println("PASS defaults, consent, session, reconnect, scope, digest, revoke, permission and lunar HUD");
        } finally { Files.deleteIfExists(file); }
    }
}
