package top.luotiany1.mcqq.crossplay;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

public final class VanillaVoiceSupport {
    private static final Map<String, Map<String, String>> LANGUAGES = new ConcurrentHashMap<>();

    public static KeyMapping register(KeyMapping mapping) {
        var client = Minecraft.getInstance();
        var existing = client.options.keyMappings;
        for (KeyMapping key : existing) {
            if (key.getName().equals(mapping.getName())) throw new IllegalStateException("GalVoice keys already installed");
        }
        var keys = new ArrayList<KeyMapping>(java.util.List.of(existing));
        keys.add(mapping);
        try {
            // The vanilla controls/save paths share this instance array. Java 25 permits replacing this instance-final field.
            var field = client.options.getClass().getField("keyMappings");
            field.setAccessible(true);
            field.set(client.options, keys.toArray(KeyMapping[]::new));
            var options = client.gameDirectory.toPath().resolve("options.txt");
            if (Files.isRegularFile(options)) {
                for (String line : Files.readAllLines(options, StandardCharsets.UTF_8)) {
                    String prefix = "key_" + mapping.getName() + ":";
                    if (line.startsWith(prefix)) mapping.setKey(InputConstants.getKey(line.substring(prefix.length())));
                }
            }
            KeyMapping.resetMapping();
            return mapping;
        } catch (ReflectiveOperationException | java.io.IOException failure) {
            throw new IllegalStateException("Unable to register vanilla voice controls", failure);
        }
    }

    static String translation(String key) {
        if (!(key.startsWith("galvoice.") || key.startsWith("key.galvoice.") || key.startsWith("key.category.galvoice.")
                || key.startsWith("key.categories.galvoice."))) return null;
        String locale = Minecraft.getInstance().options.languageCode;
        return LANGUAGES.computeIfAbsent(locale, VanillaVoiceSupport::load).get(key);
    }

    private static Map<String, String> load(String locale) {
        Map<String, String> values = new HashMap<>();
        read("en_us", values);
        if (!locale.equals("en_us") && locale.matches("[a-z]{2}_[a-z]{2}")) read(locale, values);
        return Map.copyOf(values);
    }

    private static void read(String locale, Map<String, String> values) {
        try (var input = VanillaVoiceSupport.class.getResourceAsStream("/assets/galvoice/lang/" + locale + ".json")) {
            if (input == null) return;
            Map<String, String> decoded = new Gson().fromJson(new InputStreamReader(input, StandardCharsets.UTF_8),
                    new TypeToken<Map<String, String>>() {}.getType());
            values.putAll(decoded);
        } catch (java.io.IOException failure) { throw new IllegalStateException("Unable to read bundled voice language", failure); }
    }
}
