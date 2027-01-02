package top.luotiany1.galhub;

import java.util.*;

public final class HubTest {
    public static class LegacyPhantoms {
        boolean active=true;
        public boolean phantomsEnabled(org.bukkit.entity.Player player) {return active;}
        public void setPhantoms(org.bukkit.entity.Player player,boolean value) {active=value;}
    }
    public static final class CoolingPhantoms extends LegacyPhantoms {
        long seconds;
        public long phantomCooldownSeconds(org.bukkit.entity.Player player) {return seconds;}
        @Override public void setPhantoms(org.bukkit.entity.Player player,boolean value) {
            if(seconds>0) return;
            super.setPhantoms(player,value);seconds=1800;
        }
    }
    public static void main(String[] ignored) throws Exception {
        LegacyPhantoms legacy=new LegacyPhantoms();
        assert PhantomSettings.read(legacy,null).cooldown==-1;
        assert PhantomSettings.read(legacy,null).remaining().contains("旧版本");
        assert !PhantomSettings.toggle(legacy,null).active;
        CoolingPhantoms cooling=new CoolingPhantoms();
        assert PhantomSettings.read(cooling,null).active;
        PhantomSettings.State off=PhantomSettings.toggle(cooling,null);
        assert !off.active && off.cooldown==1800;
        PhantomSettings.State rejected=PhantomSettings.toggle(cooling,null);
        assert !rejected.active && rejected.cooldown==1800 : "a rejected toggle must retain the real state";
        cooling.active=true;cooling.seconds=120;
        assert PhantomSettings.toggle(cooling,null).active : "cooldown must also preserve the enabled state";
        cooling.seconds=0;cooling.active=true;
        assert PhantomSettings.read(cooling,null).active;
        cooling.active=false;
        assert PhantomSettings.toggle(cooling,null).active : "toggle must re-read changes made since the page opened";
        cooling.seconds=61;
        assert PhantomSettings.read(cooling,null).remaining().equals("剩余 1 分 1 秒");
        cooling.seconds=0;
        assert PhantomSettings.read(cooling,null).remaining().equals("当前可切换");
        assert off.hint().contains("仅关闭幻翼后可合成替代配方") && off.hint().contains("30 分钟");
        AfkPackets.Idle idle=new AfkPackets.Idle(new org.bukkit.Location(null,10,64,10));
        assert idle.drop(10,64,10);
        assert !idle.drop(10.3,64,10);
        idle.beginWake();
        assert !idle.drop(10,64,10) : "return packet must survive while the first move is queued";
        assert !idle.drop(10.1,64,10);
        assert !idle.drop(Double.NaN,64,10);
        AfkPackets.Idle next=new AfkPackets.Idle(new org.bukkit.Location(null,10,64,10));
        assert next.drop(10,64,10) : "a later AFK session filters idle packets again";
        assert !AfkPackets.moved(1,2,3,1,2,3);
        assert !AfkPackets.moved(1,2,3,1+1.0E-8,2,3);
        assert AfkPackets.moved(1,2,3,1.001,2,3);
        assert AfkPackets.moved(1,2,3,1,2.001,3);
        assert AfkPackets.moved(1,2,3,1,2,3.001);
        assert !AfkPackets.moved(1,2,3,Double.NaN,2,3);
        assert !AfkPackets.moved(1,2,3,Double.POSITIVE_INFINITY,2,3);
        assert Rules.normalizeMenu("/MeNu").equals("/cd");
        assert Rules.normalizeMenu("/LOBBYMENU   servers  ").equals("/cd servers");
        assert Rules.normalizeMenu("/CD    ").equals("/cd");
        assert Rules.normalizeMenu("/cd bedwars Solo").equals("/cd bedwars Solo");
        for (String other : Arrays.asList("/menus","/cdrom","/other:menu","/menu-extra","/lobbymenu2"))
            assert Rules.normalizeMenu(other).equals(other);
        Map<?,?> descriptor;
        try(java.io.InputStream source=new java.io.FileInputStream("plugin.yml")){
            descriptor=(Map<?,?>)new org.yaml.snakeyaml.Yaml().load(source);
        }
        Map<?,?> permissions=(Map<?,?>)descriptor.get("permissions");
        Map<?,?> ordinary=(Map<?,?>)permissions.get("galhub.common");
        assert ordinary!=null && "op".equals(ordinary.get("default"));
        Map<?,?> children=(Map<?,?>)ordinary.get("children");
        for(String node:Arrays.asList("essentials.spawn","essentials.home","essentials.sethome","essentials.mail.send","essentials.tpa"))
            assert Boolean.TRUE.equals(children.get(node));
        for(Object key:children.keySet()){
            String node=key.toString();
            assert !node.contains("*") && !node.contains("admin") && !node.contains("bypass")
                && !node.contains("build") && !node.contains("give") && !node.contains("gamemode");
        }
        for (String cmd:Arrays.asList("/CD","/Cd","/cD","/cd"))
            assert Rules.normalizeMenu(cmd).equals("/cd");
        assert Rules.normalizeMenu("/CD Test").equals("/cd Test");
        assert Rules.normalizeMenu("/CDX").equals("/CDX");
        Menus.Page page=new Menus.Page("test","hint").add("item",org.bukkit.Material.PAPER,()->{});
        page.back(()->{});
        assert page.options.get(0).label.equals("返回");
        assert page.slot(0)==0 && page.slot(1)==13;
        for(int size=2;size<=16;size++) {
            Set<Integer> slots=new HashSet<>();
            for(int i=0;i<size;i++) assert slots.add(page.slot(i)) && page.slot(i)<54;
            page.add("item",org.bukkit.Material.PAPER,()->{});
        }
        for(int body=1;body<=15;body++) {
            Menus.Page close=new Menus.Page("close","hint");
            for(int i=0;i<body;i++) close.add("item",org.bukkit.Material.PAPER,()->{});
            close.close();
            assert close.options.get(body).label.equals("关闭");
            assert close.slot(body)==close.rows()*9-1;
            Set<Integer> slots=new HashSet<>();
            for(int i=0;i<=body;i++) assert slots.add(close.slot(i)) && close.slot(i)<close.rows()*9;
        }
        assert Rules.mcGroupText("一起去月球 /cd");
        for(String blocked:Arrays.asList("", "  ", "/said hello", "/said1 hi", " /msg a b", "a\nb"))
            assert !Rules.mcGroupText(blocked);
        assert Rules.CHAT_MODES.length==4 && Rules.CHAT_MODES[2].equals("当前子服");
        assert Rules.bwRoute("bwplay-solo").equals("bedwars Solo");
        assert Rules.bwRoute("bwsign").equals("sign");
        assert Rules.bwRoute("bwplay-solo extra")==null;
        assert Rules.bwRoute("op @a")==null;
        assert Rules.bareRequest("/tpa") && Rules.bareRequest("/TPB   ");
        assert !Rules.bareRequest("/tpa Player") && !Rules.bareRequest("/tpab agree")
            && !Rules.bareRequest("/other:tpb") && !Rules.bareRequest("/tpaccept");
        assert Rules.texture("战斗模式 · 基岩触屏","DIAMOND_SWORD").endsWith("/combat.png");
        assert Rules.texture("第零公理 · 筹备中","NETHER_STAR").endsWith("/orbit.png");
        assert Rules.texture("小游戏管理","REDSTONE_COMPARATOR").endsWith("/settings.png");
        assert Rules.lastPage(0)==0 && Rules.lastPage(10)==0 && Rules.lastPage(11)==1;
        assert Rules.lastPage(21)==2 && Rules.lastPage(30)==2;
        for (String name:Arrays.asList("A","Alex_333",".Bedrock_Player","Steve-123"))
            assert Rules.playerName(name);
        for (String name:Arrays.asList("","..","@p","name other","/me","x\ny","x§0","a;b"))
            assert !Rules.playerName(name);
        assert Rules.number("23") && !Rules.number("0") && !Rules.number("-1") && !Rules.number("1 person");
        assert Rules.visible(".Player",false,true,"PL");
        assert !Rules.visible(".Player",true,true,"");
        assert !Rules.visible(".Player",false,false,"");
        assert !Rules.message(" ") && !Rules.message("Hi\n/give") && !Rules.message("hello§k");
        assert !Rules.message(String.join("", Collections.nCopies(181,"A")));
        String body=String.join("",Collections.nCopies(22,"中"))+"🙂 hello!";
        assert Rules.message(body);
        List<String> parts=Rules.pages(body);
        assert parts.size()==2 && parts.get(0).endsWith("🙂") && String.join("",parts).equals(body);
        String[][] icons={
            {"切换服务器","COMPASS","server"},{"我的邮箱","BOOK","mail"},{"传送与家","ENDER_PEARL","travel"},
            {"双人","IRON_SWORD","game"},{"狐狸伙伴","BONE","pet"},{"饮水状态","GLASS_BOTTLE","water"},
            {"显示设置","PAPER","settings"},{"取消","BARRIER","close"},{"返回","ARROW","back"},
            {"下一段","ARROW","next"},{".Player","PAPER","player"},{"回家","CHEST","home"},
            {"输入收件人","PAPER","write"},{"清空邮箱","BARRIER","delete"},{"确认发送","EMERALD","check"},
            {"搜索玩家","COMPASS","search"},{"我的设备","COMPASS","device"},{"触屏战斗","DIAMOND_SWORD","combat"},
            {"击杀广播","PAPER","chat"},{"刷新","NETHER_STAR","star"}
        };
        for (String[] item:icons) {
            String path=Rules.texture(item[0],item[1]);
            assert path.equals("textures/ui/galhub/"+item[2]+".png");
            new top.luotiany1.mcqq.crossplay.GalMenu.Button(item[0],path);
        }
        assert Rules.texture("../../user","PAPER").equals("textures/ui/galhub/player.png");
        System.out.println("GALHub validation, visibility, pagination and Unicode preview tests passed");
    }
}
