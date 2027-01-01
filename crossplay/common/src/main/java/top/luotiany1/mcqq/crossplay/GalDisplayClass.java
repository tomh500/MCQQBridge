package top.luotiany1.mcqq.crossplay;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Reads a constant display declaration as data. No class definition, linking or invocation. */
public final class GalDisplayClass {
    public static final int MAX_BYTES = 8192;
    public final String name, source, listing;

    public GalDisplayClass(byte[] bytes) {
        check(bytes != null && bytes.length <= MAX_BYTES);
        try {
            Reader reader = new Reader(bytes);
            reader.parse();
            name = reader.owner.replace('/', '.');
            source = reader.source;
            listing = reader.listing.toString();
        } catch (IOException malformed) {
            throw new IllegalArgumentException("Malformed display class", malformed);
        }
    }

    private static void check(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Unsupported display class");
    }

    private static final class Reader {
        private static final int UTF8 = 1, CLASS = 7, STRING = 8, METHOD = 10, NAME_TYPE = 12;
        private final DataInputStream in;
        private final StringBuilder listing = new StringBuilder();
        private final int[] tags, first, second;
        private final String[] strings;
        private final boolean[] used;
        private String owner, source;

        Reader(byte[] bytes) throws IOException {
            in = new DataInputStream(new ByteArrayInputStream(bytes));
            check(in.readInt() == 0xcafebabe && u2() == 0);
            int version = u2();
            check(version >= 52 && version <= 69);
            int count = u2();
            check(count > 1 && count <= 32);
            tags = new int[count];
            first = new int[count];
            second = new int[count];
            strings = new String[count];
            used = new boolean[count];
            for (int i = 1; i < count; i++) {
                tags[i] = in.readUnsignedByte();
                switch (tags[i]) {
                    case UTF8:
                        int before = in.available();
                        strings[i] = in.readUTF();
                        // The permitted names and DSL use only nonzero BMP characters.
                        check(before - in.available() == 2 + strings[i].getBytes(StandardCharsets.UTF_8).length);
                        break;
                    case CLASS: case STRING:
                        first[i] = u2();
                        break;
                    case METHOD: case NAME_TYPE:
                        first[i] = u2();
                        second[i] = u2();
                        break;
                    default: throw new IllegalArgumentException("Unsupported constant pool entry");
                }
            }
        }

        private int u2() throws IOException { return in.readUnsignedShort(); }

        private void expect(int index, int tag) {
            check(index > 0 && index < tags.length && tags[index] == tag);
            used[index] = true;
        }

        private String text(int index) {
            expect(index, UTF8);
            return strings[index];
        }

        void parse() throws IOException {
            int flags = u2();
            check((flags & ~0x11) == 0x20); // ACC_SUPER, optionally public and final
            int self = u2(), parent = u2();
            expect(self, CLASS);
            expect(parent, CLASS);
            owner = text(first[self]);
            check(owner.length() <= 255 && !owner.startsWith("java/"));
            for (String part : owner.split("/", -1)) check(part.matches("[A-Za-z_$][A-Za-z0-9_$]*"));
            check("java/lang/Object".equals(text(first[parent])));
            check(u2() == 0 && u2() == 0 && u2() == 2); // no interfaces or fields
            listing.append("class ").append(owner.replace('/', '.')).append('\n');
            boolean constructor = false;
            for (int i = 0; i < 2; i++) {
                int access = u2();
                String method = text(u2()), descriptor = text(u2());
                boolean init = "<init>".equals(method);
                if (init) {
                    check(!constructor && "()V".equals(descriptor)
                            && (access == 0 || access == 1 || access == 2 || access == 4));
                    constructor = true;
                } else {
                    check(source == null && "display".equals(method) && access == 9
                            && "()Ljava/lang/String;".equals(descriptor));
                }
                check(u2() == 1 && "Code".equals(text(u2())));
                int length = in.readInt(), start = in.available();
                check(u2() == 1 && u2() == (init ? 1 : 0));
                if (init) constructor(parent, access);
                else display();
                check(u2() == 0); // no exception handlers
                debug(init);
                check(start - in.available() == length);
            }
            int attributes = u2();
            check(attributes <= 1);
            if (attributes == 1) {
                check("SourceFile".equals(text(u2())) && in.readInt() == 2);
                check(text(u2()).matches("[A-Za-z_$][A-Za-z0-9_$]*\\.java"));
            }
            check(in.available() == 0);
            for (int i = 1; i < used.length; i++) check(used[i]);
        }

        private void constructor(int parent, int access) throws IOException {
            check(in.readInt() == 5 && u2() == 0x2ab7); // aload_0, invokespecial
            int ref = u2();
            expect(ref, METHOD);
            check(first[ref] == parent);
            int type = second[ref];
            expect(type, NAME_TYPE);
            check("<init>".equals(text(first[type])) && "()V".equals(text(second[type])));
            check(in.readUnsignedByte() == 0xb1);
            listing.append(access == 1 ? "public " : access == 2 ? "private " : access == 4 ? "protected " : "")
                    .append("<init>()V\n  0: aload_0\n  1: invokespecial #").append(ref)
                    .append(" java/lang/Object.<init>()V\n  4: return\n");
        }

        private void display() throws IOException {
            check(in.readInt() == 3 && in.readUnsignedByte() == 0x12);
            int constant = in.readUnsignedByte();
            expect(constant, STRING);
            check(in.readUnsignedByte() == 0xb0);
            source = text(first[constant]);
            new GalProgram("display:validation", source);
            listing.append("public static display()Ljava/lang/String;\n  0: ldc #").append(constant)
                    .append(" \"").append(source.replace("\n", "\\n")).append("\"\n  2: areturn\n");
        }

        private void debug(boolean init) throws IOException {
            boolean lines = false, locals = false;
            int count = u2();
            check(count <= 2);
            for (int i = 0; i < count; i++) {
                String attribute = text(u2());
                int length = in.readInt();
                if ("LineNumberTable".equals(attribute)) {
                    check(!lines);
                    lines = true;
                    int entries = u2();
                    check(entries >= 1 && entries <= (init ? 3 : 2) && length == 2 + 4 * entries);
                    int previous = -1;
                    for (int j = 0; j < entries; j++) {
                        int offset = u2();
                        check(offset > previous && (offset == 0 || (init ? offset == 1 || offset == 4 : offset == 2)));
                        previous = offset;
                        u2(); // source line
                    }
                } else {
                    check("LocalVariableTable".equals(attribute) && !locals && init);
                    locals = true;
                    check(length == 12 && u2() == 1 && u2() == 0 && u2() == 5);
                    check("this".equals(text(u2())) && ("L" + owner + ";").equals(text(u2())) && u2() == 0);
                }
            }
        }
    }
}
