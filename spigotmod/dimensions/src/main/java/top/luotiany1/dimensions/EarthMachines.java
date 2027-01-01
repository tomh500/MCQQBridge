package top.luotiany1.dimensions;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import top.luotiany1.mcqq.crossplay.GalMenu;
import top.luotiany1.dimensions.EarthRecipeBook.Plan;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

final class EarthMachines implements Listener {
    static final String SCHEMATIC_T2 = "legacy_schematic_rocket_tier2";
    static final int START = 25, FUEL = 39, HELP = 8;
    enum Machine {
        PRESS("ingot_compressor", "压缩机", 200, 0, 11,12,13,20,21,22,29,30,31),
        ELECTRIC("electric_compressor", "电动压缩机", 200, 15000, 11,12,13,20,21,22,29,30,31),
        FURNACE("electric_furnace", "电炉", 130, 5850, 21),
        ARC("electric_arc_furnace", "电弧炉", 100, 6000, 21),
        CIRCUIT("circuit_fabricator", "电路板制造机", 300, 6000, 19,20,21,22,23),
        NASA("flight_assembly_bench", "NASA 工作台", 0, 0, 4,12,14,21,23,30,32,39,41,29,38,49,33,42,18,27,36),
        NASA_T2("flight_assembly_bench", "NASA 工作台 · 二级火箭", 0, 0,
                4,12,14,21,23,30,32,39,41,48,50,29,38,47,49,33,42,51,18,27,36);

        final String id, title;
        final int ticks, energy;
        final int[] inputs;

        Machine(String id, String title, int ticks, int energy, int... inputs) {
            this.id = id;
            this.title = title;
            this.ticks = ticks;
            this.energy = energy;
            this.inputs = inputs;
        }

        boolean editable(int slot) {
            if ((this == PRESS || energy > 0) && slot == FUEL) return true;
            for (int input : inputs) if (input == slot) return true;
            return false;
        }
    }

    private final DimensionPlugin plugin;
    private final NamespacedKey tierTwo;
    private final Map<Material, ItemStack> vanillaSmelting = new java.util.EnumMap<>(Material.class);
    private final List<Plan> smelting = new ArrayList<>();
    private final Map<Block, Session> sessions = new HashMap<>();

    EarthMachines(DimensionPlugin plugin) {
        this.plugin = plugin;
        tierTwo = new NamespacedKey(plugin, "nasa_schematic_tier2");
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.recipeIterator().forEachRemaining(recipe -> {
            if (recipe instanceof org.bukkit.inventory.FurnaceRecipe furnace
                    && "minecraft".equals(furnace.getKey().getNamespace())
                    && furnace.getInputChoice() instanceof org.bukkit.inventory.RecipeChoice.MaterialChoice choice) {
                for (Material input : choice.getChoices()) vanillaSmelting.put(input, furnace.getResult());
            }
        });
        for (var ore : EarthOres.Ore.values()) if (ore != EarthOres.Ore.SILICON)
            smelting.add(new Plan("legacy_ingot_" + ore.metal, 1, "", List.of(ore.id)));
        smelting.addAll(EarthRecipeBook.FURNACE);
        vanillaSmelting.forEach((material, output) -> smelting.add(
                new Plan(output.getType().name(), output.getAmount(), "", List.of(material.name()))));
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!sessions.isEmpty()) for (Session session : List.copyOf(sessions.values())) session.tick();
        }, 1, 1);
    }

    static String rocket(String[] parts) {
        return rocket(parts, false);
    }

    static String rocket(String[] parts, boolean unlocked) {
        boolean second = parts.length == Machine.NASA_T2.inputs.length;
        if (second ? !unlocked : parts.length != Machine.NASA.inputs.length) return null;
        for (int i = 0; i < parts.length - 3; i++) if (!rocketPart(second, i).equals(parts[i])) return null;
        int chests = 0;
        for (int i = parts.length - 3; i < parts.length; i++) {
            if (parts[i] == null) continue;
            if (!"minecraft:chest".equals(parts[i])) return null;
            chests++;
        }
        return (second ? "legacy_rocket_tier2" : "legacy_rocket_tier1")
                + (chests == 0 ? "" : "_" + (18 * chests) + "cargo");
    }

    static String rocketPart(boolean second, int index) {
        if (index == 0) return "legacy_rocket_nose_cone";
        if (index < (second ? 11 : 9)) return second ? "legacy_reinforced_plate_t2" : "legacy_heavy_plating_tier1";
        if (index >= (second ? 18 : 14)) return "minecraft:chest";
        if (index == (second ? 14 : 11)) return "legacy_rocket_engine_tier1";
        return second && (index == 11 || index == 15) ? "legacy_rocket_booster_tier1" : "legacy_rocket_fins";
    }

    static boolean doubles(String source, String result) {
        return result.contains("ingot") && (source.endsWith("_ore") || source.startsWith("raw_")
                || source.endsWith("_raw") || source.startsWith("moon_") || source.startsWith("mars_")
                || source.contains("shard"));
    }

    private ItemStack smelt(ItemStack input, boolean arc) {
        if (input == null || input.getType().isAir()) return null;
        String source = plugin.earthId(input);
        ItemStack output;
        String result;
        if (source != null) {
            if (!input.isSimilar(plugin.earthItem(source, 1))) return null;
            var ore = EarthOres.Ore.find(source);
            if (ore != null && ore != EarthOres.Ore.SILICON) {
                result = "legacy_ingot_" + ore.metal;
                output = plugin.earthItem(result, 1);
            } else {
                var plan = EarthRecipeBook.FURNACE.stream().filter(p -> p.inputs().getFirst().equals(source))
                        .findFirst().orElse(null);
                if (plan == null) return null;
                result = plan.output();
                output = plugin.earthItem(result, plan.amount());
            }
        } else {
            if (input.hasItemMeta()) return null;
            var vanilla = vanillaSmelting.get(input.getType());
            if (vanilla == null) return null;
            output = vanilla.clone();
            result = output.getType().getKey().getKey();
        }
        if (arc && doubles(source == null ? input.getType().getKey().getKey() : source, result)) {
            output.setAmount(output.getAmount() * 2);
        }
        return output;
    }

    private ItemStack assemble(ItemStack[] grid, boolean unlocked) {
        String[] parts = new String[grid.length];
        for (int i = 0; i < grid.length; i++) {
            ItemStack item = grid[i];
            if (item == null || item.getType().isAir()) continue;
            if (item.getType() == Material.CHEST && !item.hasItemMeta()) parts[i] = "minecraft:chest";
            else {
                parts[i] = plugin.earthId(item);
                if (parts[i] == null || !item.isSimilar(plugin.earthItem(parts[i], 1))) return null;
            }
        }
        String id = rocket(parts, unlocked);
        return id == null ? null : plugin.earthItem(id, 1);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void open(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        Player player = event.getPlayer();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null
                || event.useInteractedBlock() == Event.Result.DENY) return;
        String id = plugin.earthBlocks().idAt(block);
        for (Machine machine : Machine.values()) {
            if (machine == Machine.NASA_T2 || !machine.id.equals(id)) continue;
            ItemStack held = player.getInventory().getItemInMainHand();
            boolean schematic = machine == Machine.NASA && SCHEMATIC_T2.equals(plugin.earthId(held))
                    && held.isSimilar(plugin.earthItem(SCHEMATIC_T2, 1));
            if (player.isSneaking() && event.hasItem() && !schematic) return;
            event.setCancelled(true);
            if (event.getHand() != EquipmentSlot.HAND || player.getGameMode() == GameMode.SPECTATOR
                    || !DimensionPlugin.canPlay(player)) return;
            boolean unlocked = player.getPersistentDataContainer().has(tierTwo, PersistentDataType.BYTE);
            if (machine == Machine.NASA && (schematic || player.isSneaking())) {
                if (!unlocked && !schematic) {
                    player.sendMessage("请手持二级火箭图纸右键 NASA 工作台解锁。");
                    return;
                }
                machine = Machine.NASA_T2;
            }
            if (sessions.values().stream().anyMatch(active -> active.owner == player)) return;
            var session = new Session(player, block, machine);
            if (sessions.putIfAbsent(block, session) != null) {
                player.sendMessage("机器正在使用中。");
                return;
            }
            if (schematic && !unlocked) {
                if (player.getGameMode() != GameMode.CREATIVE) EarthFluids.exchange(player, null);
                player.getPersistentDataContainer().set(tierTwo, PersistentDataType.BYTE, (byte) 1);
                player.sendMessage("已解锁二级火箭，空手潜行右键 NASA 工作台可再次打开。");
            }
            session.panel();
            return;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Session session)) return;
        int slot = event.getRawSlot();
        if (event.getWhoClicked() == session.owner && session.valid() && session.remaining == 0
                && (event.getClick() == org.bukkit.event.inventory.ClickType.LEFT
                || event.getClick() == org.bukkit.event.inventory.ClickType.RIGHT)) {
            if (slot >= session.inventory.getSize() || session.machine.editable(slot)) return;
            if (slot == START) session.start();
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void drag(InventoryDragEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Session session)) return;
        if (event.getWhoClicked() != session.owner || !session.valid() || session.remaining != 0
                || event.getRawSlots().stream().anyMatch(slot -> slot < session.inventory.getSize()
                && !session.machine.editable(slot))) event.setCancelled(true);
    }

    @EventHandler
    public void close(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof Session session && session.owner == event.getPlayer()) {
            session.release();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void broken(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (Machine.PRESS.id.equals(plugin.earthBlocks().idAt(block))) {
            block.getChunk().getPersistentDataContainer().remove(fuelKey(block));
        }
        var session = sessions.get(block);
        if (session != null) session.close();
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        for (var session : List.copyOf(sessions.values()))
            if (session.owner == event.getPlayer()) session.release();
    }

    @EventHandler
    public void disable(PluginDisableEvent event) {
        if (event.getPlugin() == plugin) List.copyOf(sessions.values()).forEach(Session::close);
    }

    private NamespacedKey fuelKey(Block block) {
        return new NamespacedKey(plugin, "press_fuel/" + block.getY() + "/" + (block.getX() & 15)
                + "/" + (block.getZ() & 15));
    }

    private static ItemStack label(Material type, String title, String... lore) {
        var item = new ItemStack(type);
        var meta = item.getItemMeta();
        meta.setDisplayName(title);
        meta.setLore(List.of(lore));
        item.setItemMeta(meta);
        return item;
    }

    private final class Session implements InventoryHolder {
        private final Player owner;
        private final Block block;
        private final Machine machine;
        private final Inventory inventory;
        private int remaining;
        private boolean boosted;
        private boolean custom = true;
        private int page;
        private int revision;
        private String message = "";
        private final List<MachineLayout.Page> pages;
        private final List<Plan> recipes;
        private Plan target;

        Session(Player owner, Block block, Machine machine) {
            this.owner = owner;
            this.block = block;
            this.machine = machine;
            pages = MachineLayout.pages(machine);
            recipes = switch (machine) {
                case PRESS, ELECTRIC -> EarthRecipeBook.COMPRESSOR;
                case CIRCUIT -> EarthRecipeBook.CIRCUITS;
                case FURNACE, ARC -> smelting;
                case NASA, NASA_T2 -> List.of();
            };
            if (!recipes.isEmpty()) target = recipes.getFirst();
            inventory = Bukkit.createInventory(this, 54, machine.title);
            var filler = label(Material.GRAY_STAINED_GLASS_PANE, " ");
            for (int i = 0; i < 54; i++) if (!machine.editable(i)) inventory.setItem(i, filler);
            inventory.setItem(HELP, switch (machine) {
                case NASA -> label(Material.BOOK, "一阶火箭", "顶端放鼻锥，中间两列放 8 块重型板",
                        "下方外侧放 4 片尾翼，底部中央放引擎", "最左列可放 0 至 3 个普通箱子",
                        "手持二级火箭图纸解锁，空手潜行右键进入二级装配");
                case NASA_T2 -> label(Material.BOOK, "二级火箭", "顶端放鼻锥，中间两列放 10 块二级强化板",
                        "左右外列各放 1 个助推器，下接 2 片尾翼", "底部中央放一级引擎，最左列可放 0 至 3 个普通箱子");
                case CIRCUIT -> label(Material.BOOK, "从左至右", "钻石、生硅、生硅、红石、催化剂", "电网或下方电池供电，每次消耗 6000 gJ");
                case PRESS -> label(Material.COAL, "下方燃料格", "每块煤或木炭可压缩 8 次");
                case ELECTRIC -> label(Material.REDSTONE, "电网或下方电池供电", "每次消耗 15000 gJ");
                case FURNACE -> label(Material.FURNACE, "电炉", "左侧放原料，下方可放电池", "每次消耗 5850 gJ");
                case ARC -> label(Material.BLAST_FURNACE, "电弧炉", "矿石冶炼成锭时产量翻倍", "二级电网可加速冶炼");
            });
            button();
        }

        public Inventory getInventory() { return inventory; }

        boolean valid() {
            return sessions.get(block) == this && owner.isOnline() && !owner.isDead()
                    && owner.getGameMode() != GameMode.SPECTATOR && DimensionPlugin.canPlay(owner)
                    && (custom ? switch (owner.getOpenInventory().getType()) {
                        case CRAFTING, CREATIVE -> true;
                        default -> false;
                    } : owner.getOpenInventory().getTopInventory().getHolder() == this)
                    && owner.getWorld() == block.getWorld() && owner.getLocation().distanceSquared(block.getLocation()) <= 64
                    && block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                    && machine.id.equals(plugin.earthBlocks().idAt(block));
        }

        private final class Form {
            private final List<GalMenu.Button> buttons = new ArrayList<>();
            private final List<Runnable> actions = new ArrayList<>();

            void add(String label, Runnable action) {
                if (label.codePointCount(0, label.length()) > 12)
                    label = label.substring(0, label.offsetByCodePoints(0, 11)) + "…";
                buttons.add(new GalMenu.Button(label));
                actions.add(action);
            }

            void show(String title, String description) {
                int token = ++revision;
                try {
                    plugin.machineMenu(owner, new GalMenu(title, description, buttons), choice -> {
                        if (revision != token || !custom || sessions.get(block) != Session.this) return;
                        revision++;
                        if (!valid() || choice < 0 || choice >= actions.size()) {
                            release();
                            return;
                        }
                        actions.get(choice).run();
                    }, Session.this::vanilla);
                } catch (RuntimeException failure) {
                    plugin.getLogger().warning("Machine menu fallback: " + failure);
                    vanilla();
                }
            }
        }

        void vanilla() {
            if (!custom || !valid()) {
                if (custom) release();
                return;
            }
            custom = false;
            if (owner.openInventory(inventory) == null) release();
        }

        String describe(ItemStack item) {
            if (item == null || item.getType().isAir()) return "空";
            String name = item.getType().name();
            if (item.hasItemMeta() && item.getItemMeta().hasDisplayName())
                name = org.bukkit.ChatColor.stripColor(item.getItemMeta().getDisplayName());
            name = name.replaceAll("[\\p{Cntrl}]", "");
            if (name.length() > 24) name = name.substring(0, name.offsetByCodePoints(0,
                    Math.min(20, name.codePointCount(0, name.length()))));
            return item.getAmount() + "×" + name;
        }

        String name(String id) {
            return switch (id) {
                case "COPPER_INGOT" -> "铜锭";
                case "IRON_INGOT" -> "铁锭";
                case "GOLD_INGOT" -> "金锭";
                case "COAL" -> "煤炭";
                case "DIAMOND" -> "钻石";
                case "REDSTONE" -> "红石";
                case "REDSTONE_TORCH" -> "红石火把";
                case "REPEATER" -> "中继器";
                case "LAPIS_LAZULI" -> "青金石";
                default -> Character.isUpperCase(id.charAt(0)) ? id.replace('_', ' ')
                        : describe(plugin.earthItem(id, 1)).substring(2);
            };
        }

        void targets(int offset) {
            var form = new Form();
            for (int i = offset; i < Math.min(recipes.size(), offset + 9); i++) {
                Plan plan = recipes.get(i);
                String label = name(plan.output());
                if (machine == Machine.ARC || machine == Machine.FURNACE)
                    label = name(plan.inputs().getFirst()) + "→" + label;
                form.add(label, () -> {
                    target = plan;
                    message = "";
                    panel();
                });
            }
            if (offset > 0) form.add("上一页", () -> targets(offset - 9));
            if (offset + 9 < recipes.size()) form.add("下一页", () -> targets(offset + 9));
            form.add("返回机器", this::panel);
            form.show(machine.title + " · 目标配方", "第 " + (offset / 9 + 1) + " / " + Math.ceilDiv(recipes.size(), 9)
                    + " 页 · 选择目标后可自动补料");
        }

        String ingredient(ItemStack item) {
            if (item == null || item.getType().isAir()) return null;
            String id = plugin.earthId(item);
            if (id != null) return item.isSimilar(plugin.earthItem(id, 1)) ? id : "";
            if (item.hasItemMeta()) return "";
            return item.getType() == Material.CHEST ? "minecraft:chest" : item.getType().name();
        }

        void fill() {
            if (remaining != 0) return;
            var guide = MachineLayout.guide(machine, target);
            var present = Arrays.stream(machine.inputs).mapToObj(i -> ingredient(inventory.getItem(i))).toArray(String[]::new);
            var storage = owner.getInventory().getStorageContents();
            var ids = Arrays.stream(storage).map(this::ingredient).toArray(String[]::new);
            var amounts = Arrays.stream(storage).mapToInt(item -> item == null ? 0 : item.getAmount()).toArray();
            var batch = MachineLayout.allocate(machine, guide, present, ids, amounts);
            if (batch.conflict() >= 0) {
                int slot = machine.inputs[batch.conflict()];
                String label = pages.stream().flatMap(p -> p.slots().stream()).filter(s -> s.index() == slot)
                        .findFirst().orElseThrow().label();
                message = "请先取回 " + label + " 的材料";
            } else if (batch.missing() >= 0) {
                message = "缺少 " + name(guide[batch.missing()]);
            } else {
                for (int i = 0; i < guide.length; i++) {
                    int source = batch.sources()[i];
                    if (source < 0) continue;
                    ItemStack stack = storage[source].clone();
                    stack.setAmount(1);
                    inventory.setItem(machine.inputs[i], stack);
                    amounts[source]--;
                }
                for (int i = 0; i < storage.length; i++) {
                    if (storage[i] == null || storage[i].getAmount() == amounts[i]) continue;
                    ItemStack left = storage[i].clone();
                    left.setAmount(amounts[i]);
                    owner.getInventory().setItem(i, amounts[i] == 0 ? null : left);
                }
                message = "原料已备齐";
            }
            panel();
        }

        void panel() {
            if (!valid()) { release(); return; }
            var form = new Form();
            var section = pages.get(page);
            String title = pages.size() == 1 ? machine.title : machine.title + " · " + section.title();
            if (remaining > 0) {
                form.add("刷新进度", this::panel);
                form.add("原版容器", this::vanilla);
                form.add("取消并退料", this::release);
                form.show(title, "加工中 · 剩余 " + ((remaining + 19) / 20) + " 秒\n预计产出 " + describe(result()));
                return;
            }
            String[] guide = MachineLayout.guide(machine, target);
            for (var slot : section.slots()) {
                ItemStack item = inventory.getItem(slot.index());
                String label = slot.label() + " " + describe(item);
                if (item == null && target != null && slot.index() != FUEL) {
                    int i = 0;
                    while (machine.inputs[i] != slot.index()) i++;
                    String hint = guide[i] == null ? "留空" : name(guide[i]);
                    label = machine == Machine.PRESS || machine == Machine.ELECTRIC ? slot.label() + " " + hint : "需 " + hint;
                }
                form.add(label, () -> choose(slot, 0));
            }
            for (int i = 0; i < pages.size(); i++) {
                int next = i;
                if (i != page) form.add(pages.get(i).title(), () -> { page = next; panel(); });
            }
            if (target != null) form.add("选择配方", () -> targets(recipes.indexOf(target) / 9 * 9));
            form.add("自动补料", this::fill);
            form.add(machine.ticks == 0 ? "装配火箭" : "开始加工", () -> { start(); panel(); });
            form.add("原版容器", this::vanilla);
            String energy = machine == Machine.PRESS ? "燃料余量 " + fuel() + " 次" : machine.energy > 0
                    ? "每次 " + machine.energy + " gJ · 电池 " + Math.max(0, EarthPower.charge(plugin, inventory.getItem(FUEL))) + " gJ"
                    : "已装配 " + Arrays.stream(machine.inputs).filter(i -> inventory.getItem(i) != null).count()
                    + " / " + machine.inputs.length + " 槽";
            ItemStack output = result();
            if (target != null) {
                title += " · 目标 " + name(target.output());
                if (machine == Machine.FURNACE || machine == Machine.ARC)
                    energy = name(target.inputs().getFirst()) + " · " + energy;
            }
            form.show(title, (message.isEmpty() ? "" : message + "\n") + energy + "\n"
                    + (output == null ? "配方未完成" : "预计产出 " + describe(output)));
        }

        boolean accepts(int slot, ItemStack item) {
            if (item == null || item.getType().isAir() || !machine.editable(slot)) return false;
            if (slot == FUEL && machine.ticks > 0) return machine == Machine.PRESS
                    ? !item.hasItemMeta() && (item.getType() == Material.COAL || item.getType() == Material.CHARCOAL)
                    : EarthPower.charge(plugin, item) > 0;
            if (machine == Machine.FURNACE || machine == Machine.ARC) return smelt(item, false) != null;
            return MachineLayout.accepts(machine, slot, ingredient(item));
        }

        void choose(MachineLayout.Slot slot, int offset) {
            int target = slot.index();
            var form = new Form();
            ItemStack current = inventory.getItem(target);
            List<Integer> sources = new ArrayList<>();
            for (int i = 0; i < 36; i++) {
                var candidate = owner.getInventory().getItem(i);
                if (current != null && (!current.isSimilar(candidate) || current.getAmount() >= current.getMaxStackSize())) continue;
                if (accepts(target, candidate)) sources.add(i);
            }
            for (int index = offset; index < Math.min(offset + 9, sources.size()); index++) {
                int source = sources.get(index);
                var saved = owner.getInventory().getItem(source).clone();
                form.add("#" + (source + 1) + " " + describe(saved), () -> {
                    if (saved.getAmount() == 1) deposit(target, source, saved, false);
                    else {
                        var amount = new Form();
                        amount.add("放入一个", () -> deposit(target, source, saved, false));
                        amount.add("尽量放入", () -> deposit(target, source, saved, true));
                        amount.add("返回", () -> choose(slot, offset));
                        amount.show(machine.title + " · " + slot.label(), "背包 " + describe(saved));
                    }
                });
            }
            if (offset > 0) form.add("上一页", () -> choose(slot, offset - 9));
            if (offset + 9 < sources.size()) form.add("下一页", () -> choose(slot, offset + 9));
            if (current != null) {
                if (current.getAmount() > 1) form.add("取回一个", () -> withdraw(target, false));
                form.add("全部取回", () -> withdraw(target, true));
            }
            form.add("返回机器", this::panel);
            form.show(machine.title + " · " + slot.label(), "槽内 " + describe(current) + "\n"
                    + (sources.isEmpty() ? "背包中没有可放入的物品" : "背包中可放入的物品"));
        }

        void deposit(int target, int source, ItemStack expected, boolean all) {
            var actual = owner.getInventory().getItem(source);
            var old = inventory.getItem(target);
            if (remaining != 0 || !expected.equals(actual) || !accepts(target, actual)
                    || old != null && !old.isSimilar(actual)) {
                message = "库存已变化，请重新选择。";
                panel();
                return;
            }
            int prior = old == null ? 0 : old.getAmount();
            int moved = MachineLayout.transfer(actual.getAmount(), prior,
                    Math.min(inventory.getMaxStackSize(), actual.getMaxStackSize()), all);
            if (moved > 0) {
                var placed = actual.clone();
                placed.setAmount(prior + moved);
                var rest = actual.clone();
                rest.setAmount(actual.getAmount() - moved);
                owner.getInventory().setItem(source, rest.getAmount() == 0 ? null : rest);
                inventory.setItem(target, placed);
            }
            message = "";
            panel();
        }

        void withdraw(int slot, boolean all) {
            var current = inventory.getItem(slot);
            if (remaining == 0 && machine.editable(slot) && current != null) {
                var stack = current.clone();
                if (!all) stack.setAmount(1);
                int count = stack.getAmount();
                var leftovers = owner.getInventory().addItem(stack);
                int moved = count - leftovers.values().stream().mapToInt(ItemStack::getAmount).sum();
                if (moved == current.getAmount()) inventory.setItem(slot, null);
                else current.setAmount(current.getAmount() - moved);
                message = moved == count ? "" : "背包空间不足。";
            }
            panel();
        }

        void button() {
            if (remaining > 0) {
                inventory.setItem(START, label(Material.CLOCK, "加工中 · 剩余 " + ((remaining + 19) / 20) + " 秒"));
            } else if (machine == Machine.PRESS) {
                inventory.setItem(START, label(Material.ANVIL, "开始压缩", "剩余燃料可用 " + fuel() + " 次"));
            } else inventory.setItem(START, label(Material.LIME_DYE,
                    machine == Machine.NASA || machine == Machine.NASA_T2 ? "装配火箭" : "开始加工"));
        }

        int fuel() {
            return block.getChunk().getPersistentDataContainer().getOrDefault(fuelKey(block), PersistentDataType.INTEGER, 0);
        }

        ItemStack result() {
            var items = Arrays.stream(machine.inputs).mapToObj(inventory::getItem).toArray(ItemStack[]::new);
            return switch (machine) {
                case PRESS, ELECTRIC -> EarthRecipes.compress(plugin, items);
                case FURNACE, ARC -> smelt(items[0], machine == Machine.ARC);
                case CIRCUIT -> EarthRecipes.fabricate(plugin, items);
                case NASA, NASA_T2 -> assemble(items, owner.getPersistentDataContainer().has(tierTwo, PersistentDataType.BYTE));
            };
        }

        void report(String text) {
            message = text;
            owner.sendMessage(text);
        }

        void start() {
            message = "";
            if (result() == null) {
                report("材料或摆放位置不符合配方。");
                return;
            }
            if (machine == Machine.PRESS && fuel() == 0 && !hasCoal()) {
                report("请在燃料格放入煤或木炭。");
                return;
            }
            boosted = machine == Machine.ARC && EarthPower.highPower(plugin, block, 3960);
            remaining = boosted ? 66 : Math.max(1, machine.ticks);
            button();
        }

        boolean hasCoal() {
            var item = inventory.getItem(FUEL);
            return item != null && !item.hasItemMeta()
                    && (item.getType() == Material.COAL || item.getType() == Material.CHARCOAL);
        }

        void consume(int slot) {
            var item = inventory.getItem(slot);
            if (item == null || item.getType().isAir()) return;
            if (item.getAmount() == 1) inventory.setItem(slot, null);
            else item.setAmount(item.getAmount() - 1);
        }

        void tick() {
            if (!valid()) {
                close();
                return;
            }
            if (remaining == 0) return;
            remaining--;
            if (remaining == 0) complete();
            if (remaining % 20 == 0) button();
        }

        void complete() {
            ItemStack output = result();
            if (output == null) return;
            if (owner.getInventory().firstEmpty() < 0) {
                report("请在背包中留出一个空位。");
                return;
            }
            if (machine == Machine.PRESS) {
                int reserve = fuel();
                if (reserve == 0) {
                    if (!hasCoal()) return;
                    consume(FUEL);
                    reserve = 8;
                }
                block.getChunk().getPersistentDataContainer().set(fuelKey(block), PersistentDataType.INTEGER, reserve - 1);
            } else if (machine.energy > 0 && !power()) {
                report(boosted ? "二级电源供电不足。" : "电网和电池电量不足，需要 " + machine.energy + " gJ。");
                return;
            }
            for (int slot : machine.inputs) consume(slot);
            if (custom) report("已产出 " + describe(output));
            give(output);
        }

        boolean power() {
            if (boosted) return EarthPower.drawHighPower(plugin, block, 3960);
            var battery = inventory.getItem(FUEL);
            int charge = Math.max(0, EarthPower.charge(plugin, battery));
            int used = Math.min(charge, machine.energy);
            int required = machine.energy - used;
            if (required > 0 && !EarthFluids.takeEnergy(plugin, block, required)) return false;
            if (used > 0) {
                var remainder = EarthPower.battery(plugin, charge - used);
                if (battery.getAmount() == 1) inventory.setItem(FUEL, remainder);
                else {
                    consume(FUEL);
                    give(remainder);
                }
            }
            return true;
        }

        void give(ItemStack stack) {
            for (var left : owner.getInventory().addItem(stack).values()) {
                owner.getWorld().dropItemNaturally(owner.getLocation(), left);
            }
        }

        void close() {
            if (owner.getOpenInventory().getTopInventory().getHolder() == this) owner.closeInventory();
            release();
        }

        void release() {
            if (!sessions.remove(block, this)) return;
            for (int i = 0; i < inventory.getSize(); i++) {
                if (!machine.editable(i)) continue;
                ItemStack item = inventory.getItem(i);
                inventory.setItem(i, null);
                if (item != null && !item.getType().isAir()) give(item);
            }
        }
    }
}
