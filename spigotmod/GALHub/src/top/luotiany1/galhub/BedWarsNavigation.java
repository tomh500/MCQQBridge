package top.luotiany1.galhub;

import com.andrei1058.bedwars.api.BedWars;
import com.andrei1058.bedwars.api.arena.IArena;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import static org.bukkit.Material.*;
import static top.luotiany1.galhub.Menus.Page;

/** Optional adapter: room joins remain owned and validated by BedWars1058. */
final class BedWarsNavigation {
    private final Hub hub;
    BedWarsNavigation(Hub hub){this.hub=hub;}
    void rooms(Player p,String group) {
        Page page=new Page("起床战争 · 房间","选择房间加入 · 满员、对局状态及权限由起床战争检查");
        try {
            org.bukkit.plugin.Plugin plugin=Bukkit.getPluginManager().getPlugin("BedWars1058");
            BedWars api=(BedWars)plugin.getClass().getMethod("getAPI").invoke(plugin);
            for(IArena arena:api.getArenaUtil().getArenas()) {
                if(!arena.getGroup().equalsIgnoreCase(group) || page.options.size()>=12) continue;
                String id=arena.getArenaName();
                if(!id.matches("[a-zA-Z0-9_-]+")) continue;
                page.add(arena.getDisplayName()+" · "+arena.getPlayers().size()+"/"+arena.getMaxPlayers()
                        +" · "+state(arena.getStatus().toString()),IRON_SWORD,()->hub.run(p,"BedWars1058","bw join "+id));
            }
        } catch(ReflectiveOperationException | LinkageError unavailable) {
            hub.getLogger().warning("BedWars room API unavailable: "+unavailable.getClass().getSimpleName());
        }
        if(page.options.isEmpty()) page.add("该模式暂未开放",BARRIER,()->hub.navigate(p,"bedwars"));
        hub.show(p,page.back(()->hub.navigate(p,"bedwars")));
    }
    private static String state(String value) {
        switch(value.toLowerCase(java.util.Locale.ROOT)) {
            case "waiting": return "等待加入";
            case "starting": return "即将开始";
            case "playing": return "对局进行中";
            case "restarting": return "正在恢复地图";
            default: return "请稍候";
        }
    }
    void shop(Player p) {
        hub.show(p,new Page("起床战争 · 店主","收藏品与个人显示设置")
                .add("收藏品",CHEST,()->collectibles(p))
                .add("状态栏设置",PAPER,()->hub.run(p,"DeluxeMenus","dm open abovename"))
                .add("显示设置",COMPASS,()->hub.back(p))
                .back(()->hub.back(p)));
    }
    void collectibles(Player p) {
        Page page=new Page("起床战争 · 收藏品","使用现有收藏品；解锁和使用条件由原插件检查");
        String[] names={"击杀特效","胜利庆祝","弓箭轨迹","死亡音效","光环","店主皮肤","击杀消息","破床特效"};
        String[] ids={"KE","VD","BT","DC","Auras","Skins","KM","BBE"};
        if(hub.enabled("MinigamesAddons")) for(int i=0;i<ids.length;i++) {
            String id=ids[i];page.add(names[i],NETHER_STAR,()->hub.run(p,"MinigamesAddons","ma gui "+id));
        }
        page.add("查看成长奖励",BOOK,()->hub.navigate(p,"rewards"));
        hub.show(p,page.back(()->shop(p)));
    }
}
