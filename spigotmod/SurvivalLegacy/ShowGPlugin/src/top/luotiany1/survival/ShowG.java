package top.luotiany1.survival;

import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.plugin.java.JavaPlugin;
import top.luotiany1.mcqq.crossplay.*;

public final class ShowG extends JavaPlugin {
    @Override public void onEnable() { saveDefaultConfig(); }
    @Override public boolean onCommand(CommandSender sender, Command cmd,String label,String[] args) {
        boolean admin=sender.hasPermission("ShowG.admin");
        if (args.length==1 && "reload".equalsIgnoreCase(args[0]) && admin) {
            reloadConfig();
            sender.sendMessage("书籍已重载。");
            return true;
        }
        if (args.length<2 || args.length>3) return false;
        boolean other=args[0].equalsIgnoreCase("a");
        if (other && !admin) { sender.sendMessage("没有向其他玩家展示书籍的权限。"); return true; }
        if (!other && (!args[0].equalsIgnoreCase("b") || args.length!=2)) return false;
        Player p=other && args.length==3 ? Bukkit.getPlayerExact(args[2]) : sender instanceof Player self ? self : null;
        if (p==null) { sender.sendMessage("需要在线玩家。"); return true; }
        String id=args[1];
        String text=getConfig().getString("bookTexts."+id);
        if (getConfig().contains(id,true) && getConfig().isString(id)) text=getConfig().getString(id);
        if (text==null) { sender.sendMessage("未找到书籍。"); return true; }
        String[] pages=text.replace("\\n","\n").split("\n",-1);
        if (Bukkit.getPluginManager().isPluginEnabled("SpigotMasterGAL")) {
            Reader.open(p,pages,0);
        } else book(p,pages);
        return true;
    }

    static void book(Player p,String[] pages) {
        ItemStack item=new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta=(BookMeta)item.getItemMeta();
        meta.setTitle("ShowG Book");
        meta.setAuthor("ShowG Plugin");
        meta.addPage(pages);
        item.setItemMeta(meta);
        p.openBook(item);
    }
    private static final class Reader {
        static void open(Player p,String[] pages,int n) {
            if (pages[n].length()>480) { book(p,pages); return; }
            var master=(SpigotMasterGAL)Bukkit.getPluginManager().getPlugin("SpigotMasterGAL");
            var buttons=new ArrayList<GalMenu.Button>();
            if (n>0) buttons.add(new GalMenu.Button("上一页"));
            if (n+1<pages.length) buttons.add(new GalMenu.Button("下一页"));
            buttons.add(new GalMenu.Button("打开原书"));
            buttons.add(new GalMenu.Button("关闭"));
            master.showMenu(p,new GalMenu("阅读 · "+(n+1)+" / "+pages.length,pages[n],buttons),i->{
                if (!p.isOnline() || i<0 || i>=buttons.size()) return;
                switch (buttons.get(i).label) {
                    case "上一页" -> open(p,pages,n-1);
                    case "下一页" -> open(p,pages,n+1);
                    case "打开原书" -> book(p,pages);
                }
            },()->book(p,pages));
        }
    }
}
