package top.luotiany1.mcqq.crossplay;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

public final class GalDisplayClassTest {
    private static byte[] fixture(String name) throws IOException {
        try (InputStream in = GalDisplayClassTest.class.getResourceAsStream(name + ".class")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[512];
            for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    private static void reject(byte[] bytes) {
        try {
            new GalDisplayClass(bytes);
            throw new AssertionError("Unexpected acceptance");
        } catch (IllegalArgumentException expected) { }
    }

    public static void main(String[] args) throws IOException {
        byte[] bytes = fixture("ValidDisplay");
        GalDisplayClass display = new GalDisplayClass(bytes);
        if (!"top.luotiany1.mcqq.crossplay.ValidDisplay".equals(display.name)
                || !"MAX 10\nLE 10 00FFFF 氧气".equals(display.source)) throw new AssertionError(display.listing);
        for (String part : new String[]{"<init>()V", "aload_0", "invokespecial", "java/lang/Object.<init>()V",
                "4: return", "display()Ljava/lang/String;", "ldc", "2: areturn", "MAX 10\\nLE 10 00FFFF 氧气"})
            if (!display.listing.contains(part)) throw new AssertionError(display.listing);
        for (String name : new String[]{"ExtraMethod", "StaticInitializer", "InstanceMethod", "ExtraField",
                "InvalidRules", "ComputedValue", "DisplayWithArguments"}) reject(fixture(name));
        reject(null);
        reject(new byte[8193]);
        reject(Arrays.copyOf(bytes, bytes.length + 1));
        for (int i = 0; i < bytes.length; i++) reject(Arrays.copyOf(bytes, i));
        int changed = 0;
        for (int i = 0; i < bytes.length - 4; i++) {
            if ((bytes[i] & 255) == 0x2a && (bytes[i + 1] & 255) == 0xb7
                    || (bytes[i] & 255) == 0x12 && (bytes[i + 2] & 255) == 0xb0) {
                byte[] invalid = bytes.clone();
                invalid[i] = 0;
                reject(invalid);
                invalid[i] = bytes[i];
                invalid[i + 1] = -1;
                reject(invalid);
                changed++;
            }
        }
        if (changed != 2) throw new AssertionError("Bytecode fixtures changed");
        System.out.println("PASS display class, disassembly, invalid methods, malformed and truncated bytes");
    }
}

final class ValidDisplay {
    public static String display() { return "MAX 10\nLE 10 00FFFF 氧气"; }
}

final class ExtraMethod {
    public static String display() { return "MAX 1\nLE 1 000000 x"; }
    public static void other() {}
}

final class StaticInitializer {
    static { if (true) throw new AssertionError("Class was initialized"); }
    public static String display() { return "MAX 1\nLE 1 000000 x"; }
}

final class InstanceMethod {
    public String display() { return "MAX 1\nLE 1 000000 x"; }
}

final class ExtraField {
    static String value;
    public static String display() { return "MAX 1\nLE 1 000000 x"; }
}

final class InvalidRules {
    public static String display() { return "MAX 2\nLE 1 000000 x"; }
}

final class ComputedValue {
    public static String display() { return "MAX 1\nLE 1 000000 x".trim(); }
}

final class DisplayWithArguments {
    public static String display(String ignored) { return "MAX 1\nLE 1 000000 x"; }
}
