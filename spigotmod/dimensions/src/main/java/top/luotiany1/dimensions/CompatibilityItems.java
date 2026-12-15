package top.luotiany1.dimensions;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Creates safe, paper-carried server identities for the inventoried 1.7 item
 * objects and their explicit named aliases. The packaged CSV is the shared
 * source for runtime items and resource-pack generation.
 *
 * <p>If {@code packEnabled} is true, the active pack must define the same
 * namespaced item-model key as each CSV row's {@code id}. Otherwise each item
 * keeps its harmless vanilla paper appearance.</p>
 */
final class CompatibilityItems {
    private record Entry(String type, String id, String component, String sourceSymbol,
                         String objectId, Material carrier, String displayName,
                         String legacyAlias, String metadata) {}

    private final JavaPlugin plugin;
    private final boolean packEnabled;
    private final Map<String, Entry> entriesById;
    private final Map<String, Entry> entriesByLegacyAlias;
    private final Set<String> ids;
    private final NamespacedKey idKey;
    private final NamespacedKey sourceKey;
    private final NamespacedKey componentKey;
    private final NamespacedKey aliasKey;
    private final NamespacedKey metadataKey;

    CompatibilityItems(JavaPlugin plugin, boolean packEnabled) {
        this.plugin = java.util.Objects.requireNonNull(plugin, "plugin");
        this.packEnabled = packEnabled;
        List<Entry> entries = loadCatalog(plugin);
        Map<String, Entry> byId = new LinkedHashMap<>();
        Map<String, Entry> byLegacyAlias = new LinkedHashMap<>();
        Set<String> baseIds = new LinkedHashSet<>();
        for (Entry entry : entries) {
            if (byId.putIfAbsent(entry.id(), entry) != null) {
                throw new IllegalStateException("Duplicate compatibility item ID: " + entry.id());
            }
            if (entry.type().equals("BASE")) {
                baseIds.add(entry.id());
            } else {
                byLegacyAlias.putIfAbsent(entry.legacyAlias(), entry);
            }
        }
        if (baseIds.size() != 80 || entries.size() != 192) {
            throw new IllegalStateException("Expected 80 item objects plus 112 aliases; found "
                    + baseIds.size() + " objects and " + (entries.size() - baseIds.size()) + " aliases");
        }
        for (Entry entry : entries) {
            if (!baseIds.contains(entry.objectId())) {
                throw new IllegalStateException("No base item for " + entry.id() + ": " + entry.objectId());
            }
        }
        entriesById = Collections.unmodifiableMap(byId);
        entriesByLegacyAlias = Collections.unmodifiableMap(byLegacyAlias);
        ids = Collections.unmodifiableSet(new TreeSet<>(byId.keySet()));
        idKey = new NamespacedKey(plugin, "compat_item_id_v1");
        sourceKey = new NamespacedKey(plugin, "compat_source_symbol_v1");
        componentKey = new NamespacedKey(plugin, "compat_component_v1");
        aliasKey = new NamespacedKey(plugin, "compat_legacy_alias_v1");
        metadataKey = new NamespacedKey(plugin, "compat_legacy_metadata_v1");
    }

    /** Returns a fresh item for a canonical ID or legacy alias, or {@code null} if unsupported. */
    ItemStack item(String id, int amount) {
        if (id == null || id.isBlank() || amount < 1 || amount > 64) {
            return null;
        }
        Entry requested = entriesById.get(id);
        if (requested == null) {
            requested = entriesByLegacyAlias.get(id);
        }
        if (requested == null) {
            return null;
        }
        ItemStack stack = new ItemStack(requested.carrier(), amount);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(requested.displayName());
        var pdc = meta.getPersistentDataContainer();
        pdc.set(idKey, PersistentDataType.STRING, requested.id());
        pdc.set(sourceKey, PersistentDataType.STRING, requested.sourceSymbol());
        pdc.set(componentKey, PersistentDataType.STRING, requested.component().toLowerCase(java.util.Locale.ROOT));
        if (requested.type().equals("ALIAS")) {
            pdc.set(aliasKey, PersistentDataType.STRING, requested.legacyAlias());
            pdc.set(metadataKey, PersistentDataType.STRING, requested.metadata());
        }
        if (packEnabled) {
            meta.setItemModel(new NamespacedKey(plugin, requested.id()));
        }
        stack.setItemMeta(meta);
        return stack;
    }

    /** Canonical base and alias IDs accepted by {@link #item(String, int)}. */
    Set<String> ids() {
        return ids;
    }

    private static List<Entry> loadCatalog(JavaPlugin plugin) {
        InputStream stream = plugin.getResource("compatibility-items.csv");
        if (stream == null) {
            throw new IllegalStateException("Missing packaged compatibility-items.csv");
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (!"record_type,id,component,source_symbol,object_id,carrier,display_name,legacy_alias,metadata".equals(header)) {
                throw new IllegalStateException("Unexpected compatibility-items.csv header");
            }
            List<Entry> entries = new ArrayList<>();
            String line;
            int lineNumber = 1;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                String[] fields = line.split(",", -1);
                if (fields.length != 9) {
                    throw new IllegalStateException("Malformed compatibility-items.csv line " + lineNumber);
                }
                if (!fields[0].equals("BASE") && !fields[0].equals("ALIAS")) {
                    throw new IllegalStateException("Unknown compatibility record type at line " + lineNumber);
                }
                Material carrier;
                try {
                    carrier = Material.valueOf(fields[5]);
                } catch (IllegalArgumentException invalidMaterial) {
                    throw new IllegalStateException("Unknown carrier at line " + lineNumber, invalidMaterial);
                }
                if (carrier != Material.PAPER) {
                    throw new IllegalStateException("Compatibility placeholders must use safe PAPER carriers (line "
                            + lineNumber + ")");
                }
                entries.add(new Entry(fields[0], fields[1], fields[2], fields[3], fields[4], carrier,
                        fields[6], fields[7], fields[8]));
            }
            return List.copyOf(entries);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read compatibility-items.csv", exception);
        }
    }
}
