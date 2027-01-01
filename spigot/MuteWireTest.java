import java.io.IOException;
import java.util.UUID;
import top.luotiany1.mcqq.moderation.MuteWire;
import top.luotiany1.mcqq.moderation.MuteWire.Message;

public final class MuteWireTest {
    public static void main(String[] args) throws Exception {
        byte[] key = new byte[32];
        new java.security.SecureRandom().nextBytes(key);
        UUID player = UUID.randomUUID();
        for (long until : new long[]{0, -1, System.currentTimeMillis() + 60000}) {
            Message source = new Message(MuteWire.STATE, player, until, 42, UUID.randomUUID().toString(), "测试原因");
            byte[] encoded = MuteWire.encode(source, key);
            Message decoded = MuteWire.decode(encoded, key);
            assert decoded.target.equals(player) && decoded.until == until && decoded.revision == 42;
            assert decoded.id.equals(source.id) && decoded.reason.equals(source.reason);
            encoded[12] ^= 1;
            try {
                MuteWire.decode(encoded, key);
                throw new AssertionError("Unauthenticated payload was accepted");
            } catch (IOException expected) { }
        }
        System.out.println("Timed, permanent, cleared mute states and packet authentication passed");
    }
}
