package top.luotiany1.mcqq.moderation;

import java.io.*;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class MuteWire {
    public static final String CHANNEL = "mcqq:mute_sync";
    public static final int QUERY = 0, CHANGE = 1, STATE = 2, COMMAND = 3;

    public static final class Message {
        public final int operation;
        public final UUID target;
        public final long until, revision;
        public final String id, reason;

        public Message(int operation, UUID target, long until, long revision, String id, String reason) {
            this.operation = operation;
            this.target = target;
            this.until = until;
            this.revision = revision;
            this.id = id;
            this.reason = reason == null ? "" : reason;
        }
    }

    public static byte[] key(String encoded) {
        byte[] key = Base64.getDecoder().decode(encoded.trim());
        if (key.length != 32) throw new IllegalArgumentException("Mute sync key must contain 32 bytes");
        return key;
    }

    public static byte[] encode(Message message, byte[] key) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        out.writeByte(1);
        out.writeByte(message.operation);
        out.writeLong(System.currentTimeMillis());
        out.writeLong(message.target.getMostSignificantBits());
        out.writeLong(message.target.getLeastSignificantBits());
        out.writeLong(message.until);
        out.writeLong(message.revision);
        out.writeUTF(message.id);
        out.writeUTF(message.reason);
        byte[] body = buffer.toByteArray();
        out.write(sign(body, key));
        return buffer.toByteArray();
    }

    public static Message decode(byte[] packet, byte[] key) throws IOException {
        if (packet.length < 64 || packet.length > 2048) throw new IOException("Invalid mute packet size");
        byte[] body = Arrays.copyOf(packet, packet.length - 32);
        byte[] signature = Arrays.copyOfRange(packet, body.length, packet.length);
        if (!MessageDigest.isEqual(signature, sign(body, key))) throw new IOException("Invalid mute packet authentication");
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        if (in.readUnsignedByte() != 1) throw new IOException("Invalid mute protocol version");
        int operation = in.readUnsignedByte();
        long created = in.readLong(), now = System.currentTimeMillis();
        if (operation > COMMAND || created < now - 30000 || created > now + 30000) throw new IOException("Invalid mute packet header");
        UUID target = new UUID(in.readLong(), in.readLong());
        long until = in.readLong(), revision = in.readLong();
        String id = in.readUTF(), reason = in.readUTF();
        if (until < -1 || revision < 0 || id.length() > 64 || reason.length() > 256 || in.available() != 0)
            throw new IOException("Invalid mute packet values");
        return new Message(operation, target, until, revision, id, reason);
    }

    private static byte[] sign(byte[] body, byte[] key) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(body);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", failure);
        }
    }
}
