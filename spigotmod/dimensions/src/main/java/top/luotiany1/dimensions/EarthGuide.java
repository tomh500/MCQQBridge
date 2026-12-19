package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import top.luotiany1.dimensions.EarthRecipeBook.Plan;

final class EarthGuide implements Listener {
    private static final int PAGE = 45;
    private final DimensionPlugin plugin;
    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Integer> first = new HashMap<>();
    record Entry(String machine, Plan plan) {}

    EarthGuide(DimensionPlugin plugin) {
        this.plugin = plugin;
        for (int chests = 0; chests <= 3; chests++) {
            String[] parts = new String[17];
            parts[0] = "legacy_rocket_nose_cone";
            java.util.Arrays.fill(parts, 1, 9, "legacy_heavy_plating_tier1");
            java.util.Arrays.fill(parts, 9, 14, "legacy_rocket_fins");
            parts[11] = "legacy_rocket_engine_tier1";
            java.util.Arrays.fill(parts, 14, 14 + chests, "minecraft:chest");
            String id = java.util.Objects.requireNonNull(EarthMachines.rocket(parts));
            java.util.Arrays.fill(parts, 14, 14 + chests, "CHEST");
            add("NASA 工作台", new Plan(id, 1, "", List.copyOf(java.util.Arrays.asList(parts).subList(0, 14 + chests))));
        }
        EarthRecipeBook.CIRCUITS.forEach(p -> add("电路板制造机", p));
        EarthRecipeBook.COMPRESSOR.forEach(p -> add("压缩机", p));
        for (var ore : EarthOres.Ore.values()) {
            if (ore != EarthOres.Ore.SILICON)
                add("熔炉", new Plan("legacy_ingot_" + ore.metal, 1, "", List.of(ore.id)));
        }
        EarthRecipeBook.FURNACE.forEach(p -> add("熔炉", p));
        EarthRecipeBook.TABLE.forEach(p -> add(p.shape().isEmpty() ? "工作台 · 无序" : "工作台", p));
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private void add(String machine, Plan plan) {
        first.putIfAbsent(plan.output(), entries.size());
        entries.add(new Entry(machine, plan));
    }

    private static final class View implements InventoryHolder {
        final Inventory inventory;
        final Map<Integer, Runnable> actions = new HashMap<>();
        View(String title) { inventory = Bukkit.createInventory(this, 54, title); }
        public Inventory getInventory() { return inventory; }
        void put(int slot, ItemStack stack, Runnable action) {
            inventory.setItem(slot, stack);
            if (action != null) actions.put(slot, action);
        }
        void link(int slot, Material icon, String name, Runnable action) {
            var stack = new ItemStack(icon);
            var meta = stack.getItemMeta();
            meta.setDisplayName(name);
            stack.setItemMeta(meta);
            put(slot, stack, action);
        }
    }

    private ItemStack item(String id, int amount) {
        if ("WOOL".equals(id)) return new ItemStack(Material.WHITE_WOOL);
        return Character.isUpperCase(id.charAt(0)) ? new ItemStack(Material.valueOf(id), amount)
                : plugin.earthItem(id, amount);
    }

    void open(Player player, int page) {
        var view = new View("航天配方 · " + (page + 1) + "/" + Math.ceilDiv(entries.size(), PAGE));
        for (int i = page * PAGE; i < Math.min(entries.size(), (page + 1) * PAGE); i++) {
            int index = i;
            var plan = entries.get(i).plan();
            view.put(i % PAGE, item(plan.output(), plan.amount()), () -> detail(player, index, List.of()));
        }
        if (page > 0) view.link(45, Material.ARROW, "上一页", () -> open(player, page - 1));
        if ((page + 1) * PAGE < entries.size()) view.link(53, Material.ARROW, "下一页", () -> open(player, page + 1));
        player.openInventory(view.inventory);
    }

    static Map<Integer,String> grid(Plan plan) {
        var slots = new HashMap<Integer,String>();
        if (plan.shape().isEmpty()) {
            int[] layout = plan.inputs().size() >= 14 ? EarthMachines.Machine.NASA.inputs
                    : plan.inputs().size() == 5 ? EarthMachines.Machine.CIRCUIT.inputs : EarthMachines.Machine.PRESS.inputs;
            for (int i = 0; i < plan.inputs().size(); i++) slots.put(layout[i], plan.inputs().get(i));
        } else {
            int row = 11;
            for (String line : plan.shape().split("/")) {
                for (int i = 0; i < line.length(); i++) {
                    char c = line.charAt(i);
                    if (c != '.') slots.put(row + i, plan.inputs().get(c - 'A'));
                }
                row += 9;
            }
        }
        return slots;
    }

    private void detail(Player player, int index, List<Integer> history) {
        Entry entry = entries.get(index);
        var view = new View("航天配方 · " + entry.machine());
        Plan plan = entry.plan();
        var path = new ArrayList<>(history);
        path.add(index);
        grid(plan).forEach((slot, id) -> {
            Integer next = first.get(id);
            view.put(slot, item(id, 1), next == null || path.contains(next) ? null : () -> detail(player, next, path));
        });
        view.put(25, item(plan.output(), plan.amount()), null);
        if (!history.isEmpty()) view.link(45, Material.ARROW, "返回上级配方",
                () -> detail(player, history.getLast(), history.subList(0, history.size() - 1)));
        view.link(53, Material.BOOK, "配方目录", () -> open(player, path.getFirst() / PAGE));
        player.openInventory(view.inventory);
    }

    @EventHandler
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof View view)) return;
        event.setCancelled(true);
        Runnable action = view.actions.get(event.getRawSlot());
        if (action == null || !(event.getWhoClicked() instanceof Player player)) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && DimensionPlugin.canPlay(player)
                    && player.getOpenInventory().getTopInventory().getHolder() == view) action.run();
        });
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof View) event.setCancelled(true);
    }
}
