package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import top.luotiany1.mcqq.crossplay.GalMenu;

record StorageMenu(DimensionPlugin plugin, Player player, String title, String description,
                   boolean deposit, BooleanSupplier valid, Supplier<ItemStack[]> read,
                   Transfer move, Runnable fallback) {
    interface Transfer {
        void apply(boolean take, int slot, ItemStack expected, int limit);
    }

    void open() { page(true, 0, false); }

    private void page(boolean take, int page, boolean single) {
        if (!valid.getAsBoolean()) return;
        var items = read.get();
        if (items == null) {
            player.sendMessage("库存读取失败，原物品已保留。");
            return;
        }
        var source = take ? items : player.getInventory().getStorageContents();
        List<GalMenu.Button> buttons = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        int pages = Math.ceilDiv(source.length, 6);
        for (int i = page * 6; i < Math.min(source.length, page * 6 + 6); i++) {
            if (source[i] == null || source[i].getType().isAir()) continue;
            int slot = i;
            var expected = source[i].clone();
            var meta = expected.getItemMeta();
            String name = meta != null && meta.hasDisplayName() ? meta.getDisplayName() : expected.getType().name();
            name = name.replaceAll("[\\p{Cntrl}]", " ");
            if (name.codePointCount(0, name.length()) > 24) name = name.substring(0, name.offsetByCodePoints(0, 24));
            buttons.add(new GalMenu.Button((take ? "取出 " : "存入 ") + (slot + 1) + " · " + name + " ×" + expected.getAmount()));
            actions.add(() -> {
                move.apply(take, slot, expected, single ? 1 : Integer.MAX_VALUE);
                page(take, page, single);
            });
        }
        String status = (take ? "库存" : "背包") + " " + (page + 1) + "/" + pages
                + (buttons.isEmpty() ? " · 本页为空" : "") + (single ? " · 每次一件" : " · 每次整组");
        if (deposit) {
            buttons.add(new GalMenu.Button(take ? "切换到背包存入" : "切换到库存取出"));
            actions.add(() -> page(!take, 0, single));
        }
        buttons.add(new GalMenu.Button(single ? "改为整组转移" : "改为单件转移"));
        actions.add(() -> page(take, page, !single));
        if (page > 0) {
            buttons.add(new GalMenu.Button("上一页"));
            actions.add(() -> page(take, page - 1, single));
        }
        if (page + 1 < pages) {
            buttons.add(new GalMenu.Button("下一页"));
            actions.add(() -> page(take, page + 1, single));
        }
        buttons.add(new GalMenu.Button("刷新库存"));
        actions.add(() -> page(take, page, single));
        plugin.machineMenu(player, new GalMenu(title, description + "\n" + status, buttons), index -> {
            if (index >= 0 && index < actions.size() && valid.getAsBoolean()) actions.get(index).run();
        }, () -> {
            if (valid.getAsBoolean()) fallback.run();
        });
    }
}
