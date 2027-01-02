package top.luotiany1.mcqq.crossplay;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

final class LegacyKeyOptions {
    private LegacyKeyOptions() {}
    static int savedCode(Path options, String description, int defaultCode) {
        int code = defaultCode;
        String prefix = "key_" + description + ":";
        try (BufferedReader reader = Files.newBufferedReader(options, StandardCharsets.UTF_8)) {
            for (String line; (line = reader.readLine()) != null;) {
                if (!line.startsWith(prefix)) continue;
                try {
                    int saved = Integer.parseInt(line.substring(prefix.length()).trim());
                    // 1.12.2 uses button-100 for mice and char+256 for character-only keys.
                    if (saved >= -100 && saved <= Character.MAX_VALUE + 256) code = saved;
                } catch (NumberFormatException invalid) { }
            }
        } catch (IOException | SecurityException unavailable) { }
        return code;
    }
}
