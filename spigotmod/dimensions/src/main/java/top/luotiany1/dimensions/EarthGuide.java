package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
import top.luotiany1.mcqq.crossplay.GalMenu;

final class EarthGuide implements Listener {
    private static final int PAGE = 45;
    static final int MENU_PAGE = 10;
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
        if (!allowed(player) || page < 0 || page >= Math.ceilDiv(entries.size(), MENU_PAGE)) return;
        var buttons = new ArrayList<GalMenu.Button>();
        var actions = new ArrayList<Runnable>();
        int start = page * MENU_PAGE;
        int end = Math.min(entries.size(), start + MENU_PAGE);
        for (int i = start; i < end; i++) {
            int index = i;
            buttons.add(new GalMenu.Button(output(entries.get(index).plan())));
            actions.add(() -> recipe(player, index, List.of()));
        }
        if (page > 0) {
            buttons.add(new GalMenu.Button("上一页"));
            actions.add(() -> open(player, page - 1));
        }
        if (end < entries.size()) {
            buttons.add(new GalMenu.Button("下一页"));
            actions.add(() -> open(player, page + 1));
        }
        var menu = new GalMenu("航天配方 · " + (page + 1) + "/" + Math.ceilDiv(entries.size(), MENU_PAGE),
                "第 " + (start + 1) + " 至 " + end + " 项 · 共 " + entries.size() + " 项", buttons);
        show(player, menu, actions, () -> chest(player, start / PAGE));
    }

    private boolean allowed(Player player) {
        return plugin.isEnabled() && player.isOnline() && DimensionPlugin.canPlay(player);
    }

    private void show(Player player, GalMenu menu, List<Runnable> actions, Runnable fallback) {
        plugin.machineMenu(player, menu, index -> {
            if (allowed(player) && index >= 0 && index < actions.size()) actions.get(index).run();
        }, () -> {
            if (allowed(player)) fallback.run();
        });
    }

    private String name(String id) {
        if ("WOOL".equals(id)) return "任意羊毛";
        var stack = item(id, 1);
        if (stack != null && stack.hasItemMeta() && stack.getItemMeta().hasDisplayName()) {
            return org.bukkit.ChatColor.stripColor(stack.getItemMeta().getDisplayName());
        }
        return id.toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }

    private String output(Plan plan) {
        return name(plan.output()) + (plan.amount() == 1 ? "" : " ×" + plan.amount());
    }

    private void chest(Player player, int page) {
        var view = new View("航天配方 · " + (page + 1) + "/" + Math.ceilDiv(entries.size(), PAGE));
        for (int i = page * PAGE; i < Math.min(entries.size(), (page + 1) * PAGE); i++) {
            int index = i;
            var plan = entries.get(i).plan();
            view.put(i % PAGE, item(plan.output(), plan.amount()), () -> detail(player, index, List.of()));
        }
        if (page > 0) view.link(45, Material.ARROW, "上一页", () -> chest(player, page - 1));
        if ((page + 1) * PAGE < entries.size()) view.link(53, Material.ARROW, "下一页", () -> chest(player, page + 1));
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

    record Diagram(String rows, List<String> materials, Map<String, Integer> counts) {}

    // The compact menu has three text lines. Fit the six NASA rows in two, preserving empty slots.
    static Diagram diagram(Plan plan) {
        var slots = grid(plan);
        var counts = new LinkedHashMap<String, Integer>();
        var materials = new ArrayList<String>();
        var rows = new StringBuilder();
        boolean nasa = plan.inputs().size() >= 14;
        boolean circuit = plan.shape().isEmpty() && plan.inputs().size() == 5;
        int width = nasa ? 9 : circuit ? 5 : 3;
        int height = nasa ? 6 : circuit ? 1 : 3;
        int origin = nasa ? 0 : circuit ? 19 : 11;
        for (int row = 0; row < height; row++) {
            if (row > 0) rows.append(row == 3 ? "\n" : " / ");
            for (int col = 0; col < width; col++) {
                String id = slots.get(origin + row * 9 + col);
                if (id == null) rows.append('.');
                else {
                    if (counts.merge(id, 1, Integer::sum) == 1) materials.add(id);
                    rows.append((char) ('A' + materials.indexOf(id)));
                }
            }
        }
        return new Diagram(rows.toString(), List.copyOf(materials), Map.copyOf(counts));
    }

    private void recipe(Player player, int index, List<Integer> history) {
        var entry = entries.get(index);
        var shape = diagram(entry.plan());
        var path = new ArrayList<>(history);
        path.add(index);
        var buttons = new ArrayList<GalMenu.Button>();
        var actions = new ArrayList<Runnable>();
        Runnable slots = () -> detail(player, index, history);
        for (var id : shape.materials()) {
            char symbol = (char) ('A' + buttons.size());
            Integer next = first.get(id);
            boolean linked = next != null && !path.contains(next);
            buttons.add(new GalMenu.Button(symbol + " " + name(id) + " ×" + shape.counts().get(id)
                    + (linked ? " ›" : "")));
            actions.add(linked ? () -> recipe(player, next, path) : slots);
        }
        buttons.add(new GalMenu.Button("查看物品槽位"));
        actions.add(slots);
        if (!history.isEmpty()) {
            buttons.add(new GalMenu.Button("返回上级配方"));
            actions.add(() -> recipe(player, history.getLast(), history.subList(0, history.size() - 1)));
        }
        buttons.add(new GalMenu.Button("配方目录"));
        actions.add(() -> open(player, path.getFirst() / MENU_PAGE));
        var menu = new GalMenu(entry.machine(), "产物 · " + output(entry.plan()) + "\n" + shape.rows(), buttons);
        show(player, menu, actions, slots);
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
        view.link(53, Material.BOOK, "配方目录", () -> chest(player, path.getFirst() / PAGE));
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
