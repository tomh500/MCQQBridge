package top.luotiany1.survival;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.plugin.java.JavaPlugin;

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
        // Books retain every line and provide native pagination on both Java and Geyser.
        book(p,pages);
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
}
