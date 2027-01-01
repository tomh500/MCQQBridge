package top.luotiany1.mcqq.crossplay;

import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/** Server-owned prototypes. Does not alter the vanilla command or registry. */
public final class GalItems implements Listener, TabExecutor {
    private final Map<String, Predicate<Player>> access = new HashMap<>();
    private final Map<String, BiPredicate<Player, String>> creativeAccess = new HashMap<>();
    private boolean creativeSync;
    void setCreativeSync(boolean enabled) { this.creativeSync = enabled; }
    private final Map<String, ItemStack> items = new TreeMap<>();
    private final List<Batch> readers = new ArrayList<>();

    private static final class Batch {
        final Plugin owner;
        final Function<ItemStack, String> reader;
        final Set<String> keys;

        Batch(Plugin owner, Function<ItemStack, String> reader, Set<String> keys) {
            this.owner = owner;
            this.reader = reader;
            this.keys = new HashSet<>(keys);
        }
    }
    private final Map<String, Plugin> owners = new HashMap<>();

    public void register(Plugin owner, Map<String, ItemStack> prototypes) {
        register(owner, prototypes, stack -> null);
    }

    public ItemStack create(String id) {
        ItemStack prototype = items.get(id);
        if (prototype == null) throw new IllegalArgumentException("Unknown server item: " + id);
        return prototype.clone();
    }

    public void register(Plugin owner, Map<String, ItemStack> prototypes, Function<ItemStack, String> modelId) {
        register(owner, prototypes, modelId, player -> true);
    }

    public void register(Plugin owner, Map<String, ItemStack> prototypes,
                         Function<ItemStack, String> modelId, Predicate<Player> permitted) {
        register(owner, prototypes, modelId, permitted, (player, key) -> permitted.test(player));
    }

    public void register(Plugin owner, Map<String, ItemStack> prototypes,
                         Function<ItemStack, String> modelId, Predicate<Player> permitted,
                         BiPredicate<Player, String> creativePermitted) {
        Objects.requireNonNull(creativePermitted);
        Objects.requireNonNull(permitted);
        Objects.requireNonNull(modelId);
        String prefix = owner.getName().toLowerCase(Locale.ROOT) + ":";
        Map<String, ItemStack> copies = new LinkedHashMap<>();
        for (Map.Entry<String, ItemStack> entry : prototypes.entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith(prefix) || !GalPacket.validAction(key) || items.containsKey(key)
                    || entry.getValue().getAmount() != 1) {
                throw new IllegalArgumentException("Invalid or duplicate item " + key);
            }
            ItemStack copy = entry.getValue().clone();
            String model = modelId.apply(copy);
            if (model != null && !key.equals(model)) {
                throw new IllegalArgumentException("Mismatched item model " + key);
            }
            copies.put(key, copy);
        }
        if (copies.isEmpty()) return;
        readers.add(new Batch(owner, modelId, copies.keySet()));
        copies.forEach((key, stack) -> {
            items.put(key, stack);
            owners.put(key, owner);
            access.put(key, permitted);
            creativeAccess.put(key, creativePermitted);
        });
    }

    String modelKey(ItemStack cursor) {
        for (Batch batch : readers) {
            String key = batch.reader.apply(cursor);
            if (key != null && batch.keys.contains(key)) return key;
        }
        return null;
    }

    @EventHandler
    public void onDisable(PluginDisableEvent event) {
        Plugin owner = event.getPlugin();
        readers.removeIf(batch -> batch.owner == owner);
        creativeAccess.keySet().removeIf(id -> owners.get(id) == owner);
        access.keySet().removeIf(id -> owners.get(id) == owner);
        items.keySet().removeIf(id -> owners.get(id) == owner);
        owners.values().removeIf(plugin -> plugin == owner);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void creative(InventoryCreativeEvent event) {

        ItemStack cursor = event.getCursor();
        if (cursor == null || !cursor.hasItemMeta()) return;
        String key = modelKey(cursor);
        if (key == null) return;
        if (!(event.getWhoClicked() instanceof Player)
                || !creativeAccess.get(key).test((Player) event.getWhoClicked(), key)) {
            event.setCancelled(true);
            return;
        }
        if (!creativeSync) return;
        ItemStack original = items.get(key);
        int count = cursor.getAmount();
        if (cursor.getType() != original.getType() || count < 1 || count > original.getMaxStackSize()) {
            event.setCancelled(true);
            return;
        }
        ItemStack canonical = original.clone();
        canonical.setAmount(count);
        event.setCursor(canonical);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("mastergal.give") || args.length < 2 || args.length > 3) return false;
        Player target = "@s".equals(args[0]) && sender instanceof Player ? (Player) sender : Bukkit.getPlayerExact(args[0]);
        if (target == null) { sender.sendMessage("请指定在线玩家。"); return true; }
        ItemStack prototype = items.get(args[1]);
        if (prototype == null) { sender.sendMessage("未知服务器物品，请用 Tab 查看已注册 ID。"); return true; }
        Predicate<Player> permitted = access.get(args[1]);
        if (!permitted.test(target) || (sender instanceof Player && !permitted.test((Player)sender))) {
            sender.sendMessage("该物品对你或目标玩家尚未开放。");
            return true;
        }
        int count;
        try { count = args.length == 3 ? Integer.parseInt(args[2]) : 1; }
        catch (NumberFormatException invalid) { return false; }
        if (count < 1 || count > prototype.getMaxStackSize()) return false;
        ItemStack stack = prototype.clone();
        stack.setAmount(count);
        for (ItemStack extra : target.getInventory().addItem(stack).values())
            target.getWorld().dropItemNaturally(target.getLocation(), extra);
        sender.sendMessage("已给予 " + target.getName() + " " + args[1] + " × " + count);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("mastergal.give")) return Collections.emptyList();
        if (args.length == 1) return null;
        List<String> result = new ArrayList<>();
        if (args.length == 2) for (String id : items.keySet()) if (id.startsWith(args[1]) && (!(sender instanceof Player) || access.get(id).test((Player)sender))) result.add(id);
        return result;
    }
}
