package top.luotiany1.mcqq.crossplay;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;

final class LegacyNativeModules {
    private LegacyNativeModules() {}
    static void load(String filename) throws Exception {
        if (!System.getProperty("os.name", "").startsWith("Windows") || !System.getProperty("os.arch", "").equals("amd64"))
            throw new UnsupportedOperationException("Native module requires Windows x64");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream input = LegacyNativeModules.class.getResourceAsStream("/META-INF/vanillamaster/windows-x64/" + filename)) {
            if (input == null) throw new IOException("Missing embedded module");
            byte[] buffer = new byte[16384];
            for (int count; (count=input.read(buffer))!=-1;) bytes.write(buffer,0,count);
        }
        byte[] payload=bytes.toByteArray();
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        StringBuilder digest=new StringBuilder();
        for(byte value:sha.digest(payload)) digest.append(String.format("%02x",value&255));
        Path root=Paths.get(System.getProperty("vanillamaster.cache.root", System.getProperty("user.home") + "/AppData/Local/VanillaMaster"),
                LegacyAgent.VERSION,digest.toString());
        Files.createDirectories(root);
        Path target=root.resolve(filename);
        if(!Files.exists(target)) {
            Path staged=Files.createTempFile(root,"module-",".tmp");
            try {
                Files.write(staged,payload);
                try { Files.move(staged,target); } catch(FileAlreadyExistsException raced) { }
            } finally { Files.deleteIfExists(staged); }
        }
        if(!MessageDigest.isEqual(sha.digest(Files.readAllBytes(target)),sha.digest(payload))) throw new SecurityException("Module checksum mismatch");
        System.load(target.toAbsolutePath().toString());
    }
}
