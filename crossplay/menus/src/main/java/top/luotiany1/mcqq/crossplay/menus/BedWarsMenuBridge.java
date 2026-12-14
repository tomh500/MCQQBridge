package top.luotiany1.mcqq.crossplay.menus;

import com.andrei1058.bedwars.api.arena.GameState;
import com.andrei1058.bedwars.api.arena.IArena;
import com.andrei1058.bedwars.api.arena.team.ITeam;
import com.andrei1058.bedwars.api.arena.shop.IContentTier;
import com.andrei1058.bedwars.api.events.shop.ShopBuyEvent;
import com.andrei1058.bedwars.api.events.shop.ShopOpenEvent;
import com.andrei1058.bedwars.api.language.Language;
import com.andrei1058.bedwars.shop.ShopCache;
import com.andrei1058.bedwars.shop.ShopManager;
import com.andrei1058.bedwars.shop.main.CategoryContent;
import com.andrei1058.bedwars.shop.main.ShopCategory;
import com.andrei1058.bedwars.shop.quickbuy.PlayerQuickBuyCache;
import com.andrei1058.bedwars.shop.quickbuy.QuickBuyElement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.RegisteredListener;
import top.luotiany1.mcqq.crossplay.GalMenu;
import top.luotiany1.mcqq.crossplay.SpigotMasterGAL;

/** Optional cross-edition front end for BedWars1058's existing, server-owned shop. */
public final class BedWarsMenuBridge implements Listener {
    private static final int PRODUCTS_PER_PAGE = 13;
    private final Plugin plugin;
    private final Set<UUID> openingNativeShop = new HashSet<>();
    private final SpigotMasterGAL masterGal;
    private final com.andrei1058.bedwars.api.BedWars bedWars;
    private final int formSlot;
    private Purchase activePurchase;

    public BedWarsMenuBridge(Plugin plugin, SpigotMasterGAL masterGal, Plugin bedWarsPlugin)
            throws ReflectiveOperationException {
        this.plugin = plugin;
        this.masterGal = masterGal;
        formSlot = ShopCache.CachedItem.class.getField("GAL_FORM_SLOT").getInt(null);
        if (formSlot != -1) {
            throw new NoSuchFieldException("Unexpected BedWars GAL_FORM_SLOT");
        }
        bedWars = (com.andrei1058.bedwars.api.BedWars) bedWarsPlugin.getClass()
                .getMethod("getAPI").invoke(bedWarsPlugin);
    }

    public void register() {
        // BedWars1058 21.11.2 only provides an instance handler accessor for ShopOpenEvent.
        // Register both handlers individually so a missing accessor cannot leave one registered twice.
        try {
            plugin.getServer().getPluginManager().registerEvent(ShopOpenEvent.class, this, EventPriority.HIGHEST,
                    (listener, event) -> onShopOpen((ShopOpenEvent) event), plugin, true);
        } catch (IllegalPluginAccessException missingStaticHandlerList) {
            new ShopOpenEvent(null).getHandlers().register(new RegisteredListener(
                    this, (listener, event) -> onShopOpen((ShopOpenEvent) event),
                    EventPriority.HIGHEST, plugin, true));
        }
        plugin.getServer().getPluginManager().registerEvent(ShopBuyEvent.class, this, EventPriority.MONITOR,
                (listener, event) -> capturePurchase((ShopBuyEvent) event), plugin);
    }

    public void onShopOpen(ShopOpenEvent event) {
        if (event.isCancelled() || bedWars == null || openingNativeShop.contains(event.getPlayer().getUniqueId())) {
            return;
        }
        Player player = event.getPlayer();
        if (!masterGal.supportsBedrockForms(player) || !eligible(player)) {
            return;
        }
        if (openRoot(player)) {
            event.setCancelled(true);
        }
    }

    private boolean eligible(Player player) {
        IArena arena = bedWars.getArenaUtil().getArenaByPlayer(player);
        return player.isOnline() && !player.isDead() && arena != null && arena.isPlayer(player)
                && arena.getStatus() == GameState.playing && arena.getWorld() == player.getWorld()
                && !arena.isSpectator(player) && !arena.isRespawning(player)
                && ShopCache.getShopCache(player.getUniqueId()) != null
                && PlayerQuickBuyCache.getQuickBuyCache(player.getUniqueId()) != null;
    }

    private boolean openRoot(Player player) {
        return openRoot(player, 0);
    }

    private boolean openRoot(Player player, int page) {
        List<GalMenu.Button> buttons = new ArrayList<>();
        List<RunnableAction> actions = new ArrayList<>();
        List<ShopCategory> categories = new ArrayList<>(ShopManager.getShop().getCategoryList());
        int pageCount = pageCount(categories.size(), 12);
        int currentPage = Math.max(0, Math.min(page, pageCount - 1));
        buttons.add(new GalMenu.Button("快捷购买"));
        actions.add(() -> openProducts(player, null, currentPage, 0, ""));
        int start = currentPage * 12;
        int end = Math.min(categories.size(), start + 12);
        for (int i = start; i < end; i++) {
            ShopCategory category = categories.get(i);
            buttons.add(new GalMenu.Button(categoryName(player, category, "category-item-name")));
            actions.add(() -> openProducts(player, category, currentPage, 0, ""));
        }
        if (currentPage > 0) {
            buttons.add(new GalMenu.Button("上一页"));
            actions.add(() -> openRoot(player, currentPage - 1));
        }
        if (currentPage + 1 < pageCount) {
            buttons.add(new GalMenu.Button("下一页"));
            actions.add(() -> openRoot(player, currentPage + 1));
        }
        buttons.add(new GalMenu.Button("打开原版商店"));
        actions.add(() -> openNativeShop(player));
        return present(player, "起床战争商店", "", buttons, actions);
    }

    private void openProducts(Player player, ShopCategory category, int rootPage, int page, String result) {
        ShopCache cache = ShopCache.getShopCache(player.getUniqueId());
        if (!eligible(player)) {
            return;
        }
        if (category != null && !isCurrentCategory(category)) {
            openRoot(player, rootPage);
            return;
        }
        List<GalMenu.Button> buttons = new ArrayList<>();
        List<RunnableAction> actions = new ArrayList<>();
        buttons.add(new GalMenu.Button("返回分类"));
        actions.add(() -> openRoot(player, rootPage));
        List<Product> products = new ArrayList<>();
        if (category == null) {
            PlayerQuickBuyCache quickBuy = PlayerQuickBuyCache.getQuickBuyCache(player.getUniqueId());
            for (QuickBuyElement element : quickBuy.getElements()) {
                if (element.isLoaded() && element.getCategoryContent() != null) {
                    CategoryContent item = element.getCategoryContent();
                    ShopCategory currentCategory = findCategory(item);
                    if (currentCategory != null) {
                        addProduct(products, player, cache, currentCategory, item);
                    }
                }
            }
        } else {
            for (CategoryContent item : category.getCategoryContentList()) {
                addProduct(products, player, cache, category, item);
            }
        }
        int pageCount = pageCount(products.size(), PRODUCTS_PER_PAGE);
        int currentPage = Math.max(0, Math.min(page, pageCount - 1));
        int start = currentPage * PRODUCTS_PER_PAGE;
        int end = Math.min(products.size(), start + PRODUCTS_PER_PAGE);
        for (int i = start; i < end; i++) {
            Product product = products.get(i);
            buttons.add(new GalMenu.Button(product.label));
            actions.add(() -> buy(player, product, message -> openProducts(player, category, rootPage,
                    currentPage, message)));
        }
        if (currentPage > 0) {
            buttons.add(new GalMenu.Button("上一页"));
            actions.add(() -> openProducts(player, category, rootPage, currentPage - 1, ""));
        }
        if (currentPage + 1 < pageCount) {
            buttons.add(new GalMenu.Button("下一页"));
            actions.add(() -> openProducts(player, category, rootPage, currentPage + 1, ""));
        }
        String title = category == null ? "快捷购买" : categoryName(player, category, "inventory-name");
        if (!present(player, title, result, buttons, actions)) {
            openNativeShop(player);
        }
    }

    private int pageCount(int size, int pageSize) {
        return Math.max(1, (size + pageSize - 1) / pageSize);
    }

    private boolean present(Player player, String title, String content, List<GalMenu.Button> buttons,
                            List<RunnableAction> actions) {
        GalMenu menu = new GalMenu(title, content, buttons);
        IArena arena = bedWars.getArenaUtil().getArenaByPlayer(player);
        ITeam team = arena.getTeam(player);
        ShopCache cache = ShopCache.getShopCache(player.getUniqueId());
        Location origin = player.getLocation();
        return masterGal.showBedrockMenu(player, menu, result -> {
            if (!eligible(player) || bedWars.getArenaUtil().getArenaByPlayer(player) != arena
                    || arena.getTeam(player) != team || ShopCache.getShopCache(player.getUniqueId()) != cache
                    || player.getWorld() != origin.getWorld() || player.getLocation().distanceSquared(origin) > 36) {
                return;
            }
            if (result == GalMenu.UNAVAILABLE) {
                openNativeShop(player);
            } else if (result >= 0 && result < actions.size()) {
                actions.get(result).run();
            }
        });
    }

    private void buy(Player player, Product product, Consumer<String> reopen) {
        if (!eligible(player)) {
            return;
        }
        CategoryContent selected = product.item;
        ShopCategory category = findCategory(selected);
        if (category == null) {
            reopen.accept("该商品已更新，请重新选择。");
            return;
        }
        ShopCache cache = ShopCache.getShopCache(player.getUniqueId());
        String unavailable = unavailableReason(player, category, selected, cache);
        Purchase purchase = new Purchase(player, selected);
        Purchase previous = activePurchase;
        activePurchase = purchase;
        try {
            // This is the normal native click path, including third-party ShopBuyEvent vetoes.
            selected.execute(player, cache, formSlot);
        } finally {
            activePurchase = previous;
        }
        if (eligible(player) && ShopCache.getShopCache(player.getUniqueId()) == cache) {
            if (purchase.event != null && !purchase.event.isCancelled()) {
                reopen.accept("购买成功。");
            } else {
                reopen.accept(unavailable.isEmpty() ? "购买未完成。" : unavailable + "。");
            }
        }
    }

    private void capturePurchase(ShopBuyEvent event) {
        if (activePurchase != null && activePurchase.player == event.getBuyer()
                && activePurchase.item == event.getCategoryContent()) {
            activePurchase.event = event;
        }
    }

    private void openNativeShop(Player player) {
        if (eligible(player)) {
            UUID uuid = player.getUniqueId();
            openingNativeShop.add(uuid);
            try {
                ShopManager.getShop().open(player,
                        PlayerQuickBuyCache.getQuickBuyCache(uuid), true);
            } finally {
                openingNativeShop.remove(uuid);
            }
        }
    }

    private boolean isCurrentCategory(ShopCategory candidate) {
        return ShopManager.getShop().getCategoryList().contains(candidate);
    }

    private ShopCategory findCategory(CategoryContent candidate) {
        for (ShopCategory category : ShopManager.getShop().getCategoryList()) {
            if (category.getCategoryContentList().contains(candidate)) {
                return category;
            }
        }
        return null;
    }

    private void addProduct(List<Product> products, Player player, ShopCache cache, ShopCategory category,
                            CategoryContent item) {
        ItemStack display = item.getItemStack(player, cache);
        if (display == null || display.getType().name().equals("AIR")) {
            return;
        }
        ItemMeta meta = display.getItemMeta();
        String name = clean(meta != null && meta.hasDisplayName() ? meta.getDisplayName() : display.getType().name());
        IContentTier tier = purchaseTier(item, cache);
        String currency = clean(Language.getMsg(player, CategoryContent.getCurrencyMsgPath(tier)));
        String price = tier.getPrice() + " " + limit(currency, 64);
        String status = unavailableReason(player, category, item, cache);
        String details = "\n" + price + (status.isEmpty() ? "" : " · " + status);
        products.add(new Product(item, limit(name, 128 - details.length()) + details));
    }

    private String unavailableReason(Player player, ShopCategory category, CategoryContent item, ShopCache cache) {
        int level = cache.getContentTier(item.getIdentifier());
        boolean owned = item.isPermanent() && cache.hasCachedItem(item);
        if (owned && level >= item.getContentTiers().size()) {
            return item.getContentTiers().size() > 1 ? "已满级" : "已购买";
        }
        int weight = com.andrei1058.bedwars.BedWars.shop.getYml()
                .getInt(item.getIdentifier() + ".content-settings.weight");
        if (cache.getCategoryWeight(category) > (byte) weight) {
            return "已有更高等级";
        }
        IContentTier tier = purchaseTier(item, cache);
        return CategoryContent.calculateMoney(player, tier.getCurrency()) < tier.getPrice() ? "资源不足" : "";
    }

    private IContentTier purchaseTier(CategoryContent item, ShopCache cache) {
        List<IContentTier> tiers = item.getContentTiers();
        int next = cache.hasCachedItem(item) ? cache.getContentTier(item.getIdentifier()) : 0;
        return tiers.get(Math.min(next, tiers.size() - 1));
    }

    private String categoryName(Player player, ShopCategory category, String field) {
        String key = category.getName();
        String path = "shop-items-messages." + key + ".";
        String configured = clean(Language.getMsg(player, path + field));
        String fallback = clean(Language.getMsg(player, path
                + (field.equals("inventory-name") ? "category-item-name" : "inventory-name")));
        return limit(categoryLabel(key, configured, fallback), 128);
    }

    static String categoryLabel(String key, String configured, String fallback) {
        if (isCustomCategoryLabel(key, configured)) {
            return configured;
        }
        if (isCustomCategoryLabel(key, fallback)) {
            return fallback;
        }
        switch (key.toLowerCase(Locale.ROOT)) {
            case "armor-category": return "防具";
            case "blocks-category": return "方块";
            case "melee-category": return "近战武器";
            case "tools-category": return "工具";
            case "ranged-category": return "远程武器";
            case "potions-category": return "药水";
            case "utility-category": return "实用";
            default: return key;
        }
    }

    private static boolean isCustomCategoryLabel(String key, String label) {
        return !label.isEmpty() && !label.equalsIgnoreCase(key)
                && !label.toLowerCase(Locale.ROOT).startsWith("shop-items-messages.");
    }

    private String clean(String text) {
        return ChatColor.stripColor(text == null ? "" : ChatColor.translateAlternateColorCodes('&', text))
                .replace('\n', ' ').replace('\r', ' ').trim();
    }

    private String limit(String text, int length) {
        if (text.length() <= length) {
            return text;
        }
        int end = length - 1;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "…";
    }

    private static final class Product {
        private final CategoryContent item;
        private final String label;

        private Product(CategoryContent item, String label) {
            this.item = item;
            this.label = label;
        }
    }

    private static final class Purchase {
        private final Player player;
        private final CategoryContent item;
        private ShopBuyEvent event;

        private Purchase(Player player, CategoryContent item) {
            this.player = player;
            this.item = item;
        }
    }

    private interface RunnableAction {
        void run();
    }
}
