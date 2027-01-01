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
                page.add("写给在线玩家",FEATHER,this::online)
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

    private void online() {
        hub.players(p,"选择收件人","",0,t->write(t.getName(),t.getUniqueId()),this::open);
    }

    private void recipient() {
        if (!allowed(true)) return;
        hub.prompt(p,"收件人","填写本服完整玩家名，基岩玩家保留前缀点号",name->{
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
