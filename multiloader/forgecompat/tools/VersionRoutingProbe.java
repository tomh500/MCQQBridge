package top.luotiany1.mcqq.images;

import java.io.DataInputStream;
import java.lang.reflect.Field;

public final class VersionRoutingProbe {
    public static void main(String[] args) throws Exception {
        try (DataInputStream input = new DataInputStream(VersionMixinPlugin.class.getResourceAsStream("VersionMixinPlugin.class"))) {
            if (input.readInt() != 0xcafebabe) throw new AssertionError(); input.readUnsignedShort();
            if (input.readUnsignedShort() != 52) throw new AssertionError("Plugin must be genuinely compiled for Java 8");
        }
        String[] versions = {"1.16.5", "1.20.1", "1.21.4", "1.21.11", "26.2", "26.4", "1.19.4"};
        String[] expected = {"forge116", "forge1201", "forge1214", "forge12111", "modern", "modern", "unsupported"};
        VersionMixinPlugin plugin = new VersionMixinPlugin();
        Field selected = VersionMixinPlugin.class.getDeclaredField("selected"); selected.setAccessible(true);
        for (int i = 0; i < versions.length; i++) {
            if (!VersionMixinPlugin.select(versions[i]).equals(expected[i])) throw new AssertionError("Wrong version route " + versions[i]);
            selected.set(plugin, expected[i]);
            for (String adapter : new String[] {"forge116", "forge1201", "forge1214", "forge12111"})
                if (plugin.shouldApplyMixin("unused", "top.luotiany1.mcqq.images." + adapter + ".mixin.ChatComponentMixin") != adapter.equals(expected[i])) throw new AssertionError("Mixed adapter routes");
            if (plugin.shouldApplyMixin("unused", "top.luotiany1.mcqq.images.mixin.ChatComponentMixin") != expected[i].equals("modern")) throw new AssertionError("Modern route mismatch");
        }
        System.out.println("PASS Java8 VersionMixinPlugin major52, seven Minecraft routes, exactly one applicable hook family");
    }
}
