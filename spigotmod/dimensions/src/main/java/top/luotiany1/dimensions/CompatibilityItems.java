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
 * Creates server identities for the inventoried 1.7 item
 * objects and their explicit named aliases. The packaged CSV is the shared
 * source for runtime items and resource-pack generation.
 *
 * <p>If {@code packEnabled} is true, the active pack must define the same
 * namespaced item-model key as each CSV row's {@code id}. Otherwise each item
 * keeps its vanilla carrier appearance.</p>
 */
final class CompatibilityItems {
    record Entry(String type, String id, String component, String sourceSymbol,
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
        List<Entry> entries = loadCatalog(plugin.getResource("compatibility-items.csv"));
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
        if (baseIds.size() != 83 || entries.size() != 235) {
            throw new IllegalStateException("Expected 83 item objects plus 152 aliases; found "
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
        if (plugin.getConfig().getBoolean("testing.export-catalog", false)) verifyAttributes();
    }

    // Match only the generated labels from the old catalog. Keep anvil names.
    static boolean hasOldLabel(Entry entry, String name) {
        if (name.equals("兼容物品 · " + entry.displayName())) return true;
        if (!entry.objectId().equals("core_basic_item") || !entry.type().equals("ALIAS")
                || !entry.metadata().matches("[1-9]|1[0-4]|19")) return false;
        String placeholder = "基础组件 · 变体 " + entry.metadata();
        return name.equals(placeholder) || name.equals("兼容物品 · " + placeholder);
    }

    void refreshNames(org.bukkit.inventory.Inventory inventory) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (stack == null || !stack.hasItemMeta()) continue;
            var meta = stack.getItemMeta();
            if (!meta.hasDisplayName()) continue;
            String id = meta.getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
            if (id == null) continue;
            var entry = entriesById.get(id);
            if (entry != null && hasOldLabel(entry, meta.getDisplayName())) {
                meta.setDisplayName(entry.displayName());
                stack.setItemMeta(meta);
                inventory.setItem(slot, stack);
            }
        }
    }

    private void verifyAttributes() {
        int foods = 0;
        int tools = 0;
        for (var entry : entriesById.values()) {
            var tank = EarthOxygen.Tank.find(entry.id());
            if (tank != null) {
                var bar = (org.bukkit.inventory.meta.Damageable) item(entry.id(), 1).getItemMeta();
                int expected = tank.empty.equals(entry.id()) ? tank.damage(0) : 0;
                if (bar.getDamage() != expected || bar.getMaxDamage() != tank.damage(0)
                        || bar.getMaxStackSize() != 1 || item(entry.id(), 2) != null
                        || entry.type().equals("ALIAS") && !entry.metadata().equals(Integer.toString(expected))) {
                    throw new IllegalStateException("Invalid oxygen tank state: " + entry.id());
                }
            }
            var meal = GalacticAttributes.food(entry.id());
            if (meal != null) {
                var meta = item(entry.id(), 1).getItemMeta();
                if (!meta.hasConsumable() || meta.getConsumable().getConsumeSeconds() != 1.6f
                        || meta.getFood().getNutrition() != meal.nutrition()
                        || Math.abs(meta.getFood().getSaturation() - meal.saturation()) > 0.001f
                        || meta.hasUseRemainder() != meal.canned()
                        || meal.canned() && !item("legacy_tin_canister", 1).isSimilar(meta.getUseRemainder())) {
                    throw new IllegalStateException("Invalid food components: " + entry.id());
                }
                foods++;
            } else if (entry.carrier() != Material.PAPER) {
                var tier = GalacticAttributes.tier(entry.objectId());
                var stack = item(entry.id(), 1);
                var meta = (org.bukkit.inventory.meta.Damageable) stack.getItemMeta();
                if (stack.getMaxStackSize() != 1 || meta.getMaxDamage() != tier.durability()
                        || meta.getEnchantable() != tier.enchantability() || !meta.hasAttributeModifiers()
                        || entry.carrier() != Material.DIAMOND_SWORD && meta.getTool().getRules().stream()
                        .noneMatch(rule -> Float.valueOf(tier.speed()).equals(rule.getSpeed()))) {
                    throw new IllegalStateException("Invalid tool components: " + entry.id());
                }
                tools++;
            }
        }
        plugin.getLogger().info("Verified " + foods + " foods and " + tools + " tool IDs");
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
        if (amount > requested.carrier().getMaxStackSize()) return null;
        var tank = EarthOxygen.Tank.find(requested.id());
        boolean rocket = RocketPlatform.tierOne(requested.id());
        if ((tank != null || rocket) && amount != 1) return null;
        ItemStack stack = new ItemStack(requested.carrier(), amount);
        ItemMeta meta = stack.getItemMeta();
        GalacticAttributes.apply(requested.id(), requested.objectId(), requested.carrier(), meta,
                () -> item("legacy_tin_canister", 1));
        if (!EarthWear.apply(requested.id(), amount, meta)) return null;
        if (!EarthGrapple.apply(requested.id(), amount, meta)) return null;
        if (tank != null) tank.display(meta, tank.empty.equals(requested.id()) ? 0 : tank.capacity);
        if (rocket) meta.setMaxStackSize(1);
        meta.setDisplayName(rocket ? RocketPlatform.tierOneName(requested.id()) : requested.displayName());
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

    void removeDuplicateBases(String namespace, Map<String, ?> searchable, Set<String> creative) {
        removeDuplicateBases(namespace, searchable, creative, entriesById.values());
    }

    // Preserve registry IDs and old stacks. Only hide a redundant search result
    // when a unique, metadata-zero creative variant represents the same source item.
    static void removeDuplicateBases(String namespace, Map<String, ?> searchable, Set<String> creative,
                                     java.util.Collection<Entry> entries) {
        var groups = entries.stream().collect(java.util.stream.Collectors.groupingBy(Entry::objectId));
        for (var group : groups.values()) {
            if (group.size() != 2) continue;
            var base = group.get(0).type().equals("BASE") ? group.get(0) : group.get(1);
            var alias = base == group.get(0) ? group.get(1) : group.get(0);
            if (!base.type().equals("BASE") || !alias.type().equals("ALIAS")
                    || !alias.metadata().equals("0") || base.carrier() != alias.carrier()
                    || !base.sourceSymbol().equals(alias.sourceSymbol())
                    || !base.displayName().equals(alias.displayName())) continue;
            String original = namespace + ":" + base.id();
            String variant = namespace + ":" + alias.id();
            if (!creative.contains(original) && creative.contains(variant) && searchable.containsKey(variant)) {
                searchable.remove(original);
            }
        }
    }

    static List<Entry> loadCatalog(InputStream stream) {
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
                if (!GalacticAttributes.accepts(fields[4], carrier)) {
                    throw new IllegalStateException("Unexpected item carrier (line "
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
