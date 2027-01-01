package top.luotiany1.mcqq.crossplay;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class GalRegistryTest {
    static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    static void reject(byte[] bytes) {
        try {
            GalRegistry.parse(bytes);
            throw new AssertionError("Accepted invalid registry");
        } catch (IOException expected) { }
    }

    public static void main(String[] args) throws IOException {
        String sample = "BLOCK\tdemo:rock\tminecraft:brown_mushroom_block\n"
                + "ITEM\tdemo:part\tminecraft:paper\nENTITY\tdemo:robot\tminecraft:armor_stand\n";
        GalRegistry registry = GalRegistry.parse(sample.getBytes(StandardCharsets.UTF_8));
        check(registry.digest().equals("0697c4a1196cffa841afcfe1432ac85bc2fd1d53bfee2db218ec50265ea307e4"));
        reject((sample + sample).getBytes(StandardCharsets.UTF_8));
        reject(sample.replace("demo:", "minecraft:").getBytes(StandardCharsets.UTF_8));
        reject(new byte[]{(byte) 255});
        reject(new byte[GalRegistry.MAX_BYTES + 1]);
        StringBuilder data = new StringBuilder();
        for (int i = 0; i < 4096; i++) data.append("ITEM\tdemo:p").append(i).append("\tminecraft:paper\n");
        GalRegistry large = GalRegistry.parse(data.toString().getBytes(StandardCharsets.UTF_8));
        byte[] header = large.page(new byte[0]);
        int size = ByteBuffer.wrap(header).getInt(64);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; out.size() < size; i++) {
            ByteBuffer.wrap(header).putInt(64, i);
            byte[] part = large.page(header);
            check(part.length > 0 && part.length <= 8192 && registry.page(header) == null);
            out.write(part);
        }
        check(Arrays.equals(large.encode(), out.toByteArray()));
        for (int index : new int[]{-1, Integer.MAX_VALUE, 64}) {
            ByteBuffer.wrap(header).putInt(64, index);
            check(large.page(header) == null);
        }
        reject(data.append(sample).toString().getBytes(StandardCharsets.UTF_8));
    }
}
