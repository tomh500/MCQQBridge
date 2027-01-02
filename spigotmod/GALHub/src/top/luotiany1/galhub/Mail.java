package top.luotiany1.galhub;

import java.util.*;
import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.User;
import net.essentialsx.api.v2.services.mail.MailMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import static org.bukkit.Material.*;
import static top.luotiany1.galhub.Menus.Page;

/** All operations go through Essentials as the player, including reads, charges, ignore and mute checks. */
final class Mail {
    private final Hub hub;
    private final Player p;
    private final Essentials ess;
    Mail(Hub hub, Player p) {
        this.hub=hub;
        this.p=p;
        this.ess=(Essentials)Bukkit.getPluginManager().getPlugin("Essentials");
    }

    private boolean allowed(boolean send) {
        return hub.connected(p) && ess.isEnabled() && p.hasPermission("essentials.mail")
            && (!send || p.hasPermission("essentials.mail.send"));
    }

    private void command(String args) {
        if (allowed(args.startsWith("send "))) hub.run(p,"Essentials","essentials:mail "+args);
    }

    void open() {
        if (!allowed(false)) return;
        List<MailMessage> inbox=ess.getUser(p).getMailMessages();
        long unread=inbox.stream().filter(m -> !m.isRead() && !m.isExpired()).count();
        Page page=new Page("我的邮箱","本服邮件 · "+unread+" 封未读");
        page.add("阅读邮件",BOOK,()->{ command("read"); hub.resume(p,this::open); });
        if (hub.enabled("GALInput")) {
            if (allowed(true)) {
                page.add("选择收件人（含离线）",FEATHER,()->recipients("",0))
                    .add("输入收件人",PAPER,this::recipient);
            }
            page.add("按页阅读",BOOK,()->number("输入页码",false));
            if (!inbox.isEmpty()) page.add("按编号删除",BARRIER,()->number("输入邮件编号",true));
        }
        if (!inbox.isEmpty()) page.add("清空邮箱",BARRIER,()->remove(inbox,null));
        hub.show(p,page.back(()->hub.back(p)));
    }

    private void number(String title,boolean clear) {
        if (!allowed(false)) return;
        hub.prompt(p,title,"填写正整数，取消可回到邮箱",raw->{
            if (!Rules.number(raw)) {
                p.sendMessage("§e请输入 1 至 999999 之间的整数。");
                open();
            } else if (clear && allowed(false)) remove(ess.getUser(p).getMailMessages(),Integer.valueOf(raw));
            else if (!clear) { command("read "+raw); hub.resume(p,this::open); }
        },this::open);
    }

    private void remove(List<MailMessage> snapshot,Integer number) {
        if (!allowed(false)) return;
        if (number!=null && number>snapshot.size()) {
            p.sendMessage("§e未找到对应邮件。");
            open();
            return;
        }
        String target=number==null ? "全部 "+snapshot.size()+" 封邮件" : "第 "+number+" 封邮件";
        hub.confirm(p,"删除邮件","永久删除"+target+"？",()->{
            if (!allowed(false)) return;
            if (!snapshot.equals(ess.getUser(p).getMailMessages())) {
                p.sendMessage("§e邮箱已变化，请重新核对后再删除。");
                open();
                return;
            }
            command(number==null?"clear":"clear "+number);
        },this::open);
    }

    private void recipients(String filter,int requested) {
        if (!allowed(true)) return;
        Map<String,UUID> names=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        ess.getUsers().getNameCache().forEach((name,id)->{
            if (Bukkit.getPlayer(id)==null && Rules.visible(name,id.equals(p.getUniqueId()),true,filter))
                names.put(name,id);
        });
        for (Player t:Bukkit.getOnlinePlayers()) {
            if (Rules.visible(t.getName(),t.equals(p),p.canSee(t),filter)) names.put(t.getName(),t.getUniqueId());
        }
        List<String> list=new ArrayList<>(names.keySet());
        int last=Rules.lastPage(list.size()),page=Math.min(requested,last);
        Page menu=new Page("选择收件人 · "+(page+1)+"/"+(last+1),"本服在线和离线玩家 · "+list.size()+" 人");
        for (int i=page*Rules.PAGE_SIZE;i<Math.min(list.size(),(page+1)*Rules.PAGE_SIZE);i++) {
            String name=list.get(i);
            UUID id=names.get(name);
            menu.add(name+(Bukkit.getPlayer(id)==null?"（离线）":"（在线）"),PAPER,()->{
                if (!allowed(true)) return;
                Player now=Bukkit.getPlayer(id);
                User target=ess.getUser(id);
                if (target!=null && (now==null || p.canSee(now)) && Rules.playerName(target.getName())
                        && (name.equalsIgnoreCase(target.getName()) || name.equalsIgnoreCase(ess.getUsers().getSanitizedName(target.getName())))) {
                    write(target.getName(),id);
                } else {
                    p.sendMessage("§e收件人信息已变化，请重新选择。");
                    recipients(filter,page);
                }
            });
        }
        if (page>0) menu.add("上一页",ARROW,()->recipients(filter,page-1));
        if (page<last) menu.add("下一页",ARROW,()->recipients(filter,page+1));
        menu.add("搜索玩家",COMPASS,()->hub.prompt(p,"搜索玩家","输入名字的一部分",
            name->recipients(name,0),()->recipients(filter,page)));
        menu.add(filter.isEmpty()?"刷新":"清除搜索",NETHER_STAR,()->recipients("",0));
        hub.show(p,menu.back(this::open));
    }

    private void recipient() {
        if (!allowed(true)) return;
        hub.prompt(p,"收件人","可填离线玩家完整名字，基岩玩家保留前缀点号",name->{
            if (!allowed(true)) return;
            User user=Rules.playerName(name)?ess.getUser(name):null;
            if (user==null || !name.equalsIgnoreCase(user.getName())) {
                p.sendMessage("§e无法匹配本服完整玩家名，请核对后重试。");
                open();
            } else write(user.getName(),user.getUUID());
        },this::open);
    }

    private void write(String name,UUID id) {
        if (!allowed(true)) return;
        hub.prompt(p,"写给 "+name,"输入 1 至 180 字的单行正文，下一步预览",body->{
            if (!Rules.message(body)) {
                p.sendMessage("§e正文须为 1 至 180 字的单行文本。");
                open();
                return;
            }
            preview(name,id,body,Rules.pages(body),0);
        },this::open);
    }

    private void preview(String name,UUID id,String body,List<String> parts,int index) {
        if (!allowed(true)) return;
        Page page=new Page("致 "+name+" · "+(index+1)+"/"+parts.size(),parts.get(index));
        if (index>0) page.add("上一段",ARROW,()->preview(name,id,body,parts,index-1));
        if (index+1<parts.size()) page.add("下一段",ARROW,()->preview(name,id,body,parts,index+1));
        else page.add("确认发送",EMERALD,()->{
            if (!allowed(true)) return;
            User user=ess.getUser(name);
            if (user==null || !id.equals(user.getUUID()) || !name.equalsIgnoreCase(user.getName())) {
                p.sendMessage("§e收件人信息有变化，邮件未发送。");
                return;
            }
            command("send "+name+" "+body);
            hub.resume(p,this::open);
        });
        page.add("重写正文",FEATHER,()->write(name,id));
        page.add("取消发送",BARRIER,this::open);
        hub.show(p,page.back(this::open));
    }
}
