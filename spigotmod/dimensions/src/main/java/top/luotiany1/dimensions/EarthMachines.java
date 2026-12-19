package top.luotiany1.dimensions;

import java.util.Arrays;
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
        if (!"legacy_rocket_nose_cone".equals(parts[0])) return null;
        String plate = second ? "legacy_reinforced_plate_t2" : "legacy_heavy_plating_tier1";
        int engines = second ? 11 : 9;
        for (int i = 1; i < engines; i++) if (!plate.equals(parts[i])) return null;
        for (int i = engines; i < parts.length - 3; i++) {
            String expected = i == (second ? 14 : 11) ? "legacy_rocket_engine_tier1"
                    : second && (i == 11 || i == 15) ? "legacy_rocket_booster_tier1" : "legacy_rocket_fins";
            if (!expected.equals(parts[i])) return null;
        }
        int chests = 0;
        for (int i = parts.length - 3; i < parts.length; i++) {
            if (parts[i] == null) continue;
            if (!"minecraft:chest".equals(parts[i])) return null;
            chests++;
        }
        return (second ? "legacy_rocket_tier2" : "legacy_rocket_tier1")
                + (chests == 0 ? "" : "_" + (18 * chests) + "cargo");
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
            if (player.openInventory(session.inventory) == null) session.release();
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

        Session(Player owner, Block block, Machine machine) {
            this.owner = owner;
            this.block = block;
            this.machine = machine;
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
                    && owner.getOpenInventory().getTopInventory().getHolder() == this
                    && owner.getWorld() == block.getWorld() && owner.getLocation().distanceSquared(block.getLocation()) <= 64
                    && block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                    && machine.id.equals(plugin.earthBlocks().idAt(block));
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

        void start() {
            if (result() == null) {
                owner.sendMessage("材料或摆放位置不符合配方。");
                return;
            }
            if (machine == Machine.PRESS && fuel() == 0 && !hasCoal()) {
                owner.sendMessage("请在下方放入煤或木炭。");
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
                owner.sendMessage("请在背包中留出一个空位。");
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
                owner.sendMessage(boosted ? "二级电源供电不足。" : "电网和电池电量不足，需要 " + machine.energy + " gJ。");
                return;
            }
            for (int slot : machine.inputs) consume(slot);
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
