package top.luotiany1.galhub;

import java.util.*;
import java.util.function.IntConsumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.Material;
import top.luotiany1.mcqq.crossplay.GalMenu;
import top.luotiany1.mcqq.crossplay.SpigotMasterGAL;

/** One immutable server-side action table per page. A client sends only an index. */
final class Menus implements Listener {
    private final Hub hub;
    Menus(Hub hub) { this.hub = hub; }

    static final class Option {
        final String label;
        final Material icon;
        final Runnable run;
        Option(String label, Material icon, Runnable run) {
            this.label=label; this.icon=icon; this.run=run;
        }
    }

    static final class Page {
        final String title, hint;
        final List<Option> options = new ArrayList<>();
        Page(String title, String hint) { this.title=title; this.hint=hint; }
        Page add(String label, Material icon, Runnable run) {
            options.add(new Option(label,icon,run)); return this;
        }
        Page back(Runnable run) {
            options.add(0, new Option("返回", Material.ARROW, run));
            return this;
        }
        Page close() {
            options.add(0,new Option("关闭",Material.BARRIER,()->{}));
            return this;
        }
        int slot(int i) {
            if (i==0) return 0;
            int pos=i-1;
            int count=Math.min(4,options.size()-1-pos/4*4);
            return 9*(pos/4+1)+(5-count)+2*(pos%4);
        }
    }

    void show(Player p, Page page) {
        if (!hub.connected(p)) return;
        if (page.options.isEmpty() || page.options.size() > 16) throw new IllegalArgumentException(page.title);
        Object token=hub.begin(p);
        IntConsumer choose=index -> {
            if (!hub.consume(p,token) || index<0 || index>=page.options.size()) return;
            page.options.get(index).run.run();
        };
        Runnable fallback=() -> nativeMenu(p,page,choose);
        if (hub.enabled("SpigotMaster") || hub.enabled("SpigotMasterGAL")) Master.show(p,page,choose,fallback);
        else fallback.run();
    }

    // Keep linkage to the optional API out of the native menu path.
    private static final class Master {
        static void show(Player p, Page page, IntConsumer choose, Runnable fallback) {
            List<GalMenu.Button> buttons = new ArrayList<>();
            for (Option item : page.options) buttons.add(new GalMenu.Button(item.label,Rules.texture(item.label,item.icon.name())));
            org.bukkit.plugin.Plugin installed=Bukkit.getPluginManager().getPlugin("SpigotMaster");
            if (installed==null) installed=Bukkit.getPluginManager().getPlugin("SpigotMasterGAL");
            SpigotMasterGAL master=(SpigotMasterGAL)installed;
            master.showMenu(p,new GalMenu(page.title,page.hint,buttons),choose,fallback);
        }
    }

    private static final class Holder implements InventoryHolder {
        Inventory inv;
        final UUID owner;
        final IntConsumer choose;
        final Map<Integer,Integer> slots=new HashMap<>();
        boolean clicked;
        Holder(UUID owner, IntConsumer choose) { this.owner=owner; this.choose=choose; }
        public Inventory getInventory() { return inv; }
    }

    private void nativeMenu(Player p, Page page, IntConsumer choose) {
        Holder h=new Holder(p.getUniqueId(),choose);
        int rows=(page.options.size()+2)/4;
        h.inv=Bukkit.createInventory(h,(rows+2)*9,"§3"+page.title);
        for (int i=0;i<page.options.size();i++) {
            int slot=page.slot(i);
            Option o=page.options.get(i);
            ItemStack stack=new ItemStack(o.icon);
            ItemMeta meta=stack.getItemMeta();
            meta.setDisplayName("§b"+o.label);
            meta.setLore(Collections.singletonList("§7"+page.hint));
            stack.setItemMeta(meta);
            h.inv.setItem(slot,stack);
            h.slots.put(slot,i);
        }
        p.openInventory(h.inv);
    }

    @EventHandler public void click(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder)) return;
        e.setCancelled(true);
        Holder h=(Holder)e.getInventory().getHolder();
        Integer index=h.slots.get(e.getRawSlot());
        if (h.clicked || index==null || !(e.getWhoClicked() instanceof Player)
                || !h.owner.equals(e.getWhoClicked().getUniqueId())) return;
        h.clicked=true;
        Player p=(Player)e.getWhoClicked();
        Bukkit.getScheduler().runTask(hub,()-> {
            if (!hub.connected(p) || !h.inv.getViewers().contains(p)) return;
            p.closeInventory();
            h.choose.accept(index);
        });
    }

    @EventHandler public void drag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }
}
