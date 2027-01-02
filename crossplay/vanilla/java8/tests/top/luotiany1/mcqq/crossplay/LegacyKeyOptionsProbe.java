package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class LegacyKeyOptionsProbe {
    private static final String TALK = "key.galvoice.push_to_talk";
    private static final String SETTINGS = "key.galvoice.settings";
    private static final String MODULES = "VanillaMaster 模块列表";
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); }
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("vanilla-key-options-");
        Path options = directory.resolve("options.txt");
        try {
            check(LegacyKeyOptions.savedCode(options, TALK, -97) == -97, "missing file keeps default");
            Files.write(options, Arrays.asList("key_" + TALK + ":-99", "key_" + SETTINGS + ":48",
                    "key_" + MODULES + ":67", "key_key.unrelated:12"), StandardCharsets.UTF_8);
            byte[] before = Files.readAllBytes(options);
            check(LegacyKeyOptions.savedCode(options, TALK, -97) == -99, "saved mouse binding restored");
            check(LegacyKeyOptions.savedCode(options, SETTINGS, 47) == 48, "saved settings keyboard restored");
            check(LegacyKeyOptions.savedCode(options, MODULES, 66) == 67, "saved F8 mapping restored by existing description");
            check(Arrays.equals(before, Files.readAllBytes(options)), "reading bindings must not save options");
            Files.write(options, Arrays.asList("key_" + SETTINGS + ":0", "key_" + TALK + ":-100"), StandardCharsets.UTF_8);
            check(LegacyKeyOptions.savedCode(options, SETTINGS, 47) == 0, "explicit unbound zero preserved");
            check(LegacyKeyOptions.savedCode(options, TALK, -97) == -100, "left mouse code preserved");
            check(LegacyKeyOptions.savedCode(options, MODULES, 66) == 66, "absent entry keeps default");
            for (String invalid : Arrays.asList("", "not-a-key", "key.keyboard.v", "1.5", "2147483648", "-2147483649", "2147483647", "-101")) {
                Files.write(options, Arrays.asList("key_" + TALK + ":" + invalid), StandardCharsets.UTF_8);
                check(LegacyKeyOptions.savedCode(options, TALK, -97) == -97, "invalid value keeps default: " + invalid);
            }
            Files.write(options, Arrays.asList("key_" + TALK + ":-98", "key_" + TALK + ":bad",
                    "key_" + SETTINGS + ":300"), StandardCharsets.UTF_8);
            check(LegacyKeyOptions.savedCode(options, TALK, -97) == -98, "malformed duplicate does not erase saved value");
            check(LegacyKeyOptions.savedCode(options, SETTINGS, 47) == 300, "character-only key codes supported");
            check(LegacyKeyOptions.savedCode(directory, TALK, -97) == -97, "unreadable options path keeps default");
            System.out.println("PASS Java8 saved controls: talk/settings/modules remaps, negative mouse and zero, defaults, malformed values, read-only options");
        } finally {
            Files.deleteIfExists(options);
            Files.deleteIfExists(directory);
        }
    }
}
