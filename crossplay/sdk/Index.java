import java.io.*;
import java.lang.classfile.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Offline signature index. Never loads Minecraft classes or invokes mod code. */
public class Index {
    private static void scan(InputStream stream, String loader, Set<String> lines) throws IOException {
        try (var zip = new ZipInputStream(stream)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (name.equals("classes.jar") || (loader.equals("fabric") && name.startsWith("META-INF/jars/fabric-") && name.endsWith(".jar"))) {
                    scan(new ByteArrayInputStream(zip.readAllBytes()), loader, lines);
                }
                if (!name.endsWith(".class") || !(name.startsWith("net/fabricmc/fabric/api/") ||
                        name.startsWith("net/minecraftforge/") || name.startsWith("net/neoforged/"))) continue;
                ClassModel c = ClassFile.of().parse(zip.readAllBytes());
                if ((c.flags().flagsMask() & 1) == 0) continue;
                String prefix = c.thisClass().asInternalName().replace('/', '.') + "\t";
                lines.add(prefix + "type\t-\t-");
                for (var f : c.fields()) if ((f.flags().flagsMask() & 5) != 0)
                    lines.add(prefix + "field\t" + f.fieldName().stringValue() + "\t" + f.fieldType().stringValue());
                for (var m : c.methods()) if ((m.flags().flagsMask() & 5) != 0 && (m.flags().flagsMask() & 0x1000) == 0)
                    lines.add(prefix + "method\t" + m.methodName().stringValue() + "\t" + m.methodType().stringValue());
            }
        }
    }
    public static void main(String[] args) throws Exception {
        var out = Files.createDirectories(Path.of(args[1]));
        List<String> versions = new ArrayList<>();
        for (String record : Files.readAllLines(Path.of(args[0]))) {
            String[] spec = record.split("\t");
            var lines = new TreeSet<String>();
            scan(Files.newInputStream(Path.of(spec[3])), spec[0], lines);
            if (lines.isEmpty()) throw new IOException("Empty API index for " + spec[2]);
            String file = spec[0] + "-" + spec[1] + ".tsv";
            Files.write(out.resolve(file), lines, StandardCharsets.UTF_8);
            versions.add(String.join("\t", spec[0],spec[1],spec[2],file,Integer.toString(lines.size()),spec[4]));
        }
        Files.write(out.resolve("versions.tsv"), versions);
        System.out.println("Indexed " + versions.size() + " loader/MC pairs");
    }
}
