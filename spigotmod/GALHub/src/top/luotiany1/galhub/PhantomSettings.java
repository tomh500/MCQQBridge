package top.luotiany1.galhub;

import org.bukkit.entity.Player;

final class PhantomSettings {
    static final class State {
        final boolean active;
        final long cooldown;
        State(boolean active,long cooldown) {this.active=active;this.cooldown=cooldown;}
        String remaining() {
            if(cooldown<0) return "旧版本未提供剩余时间，以服务器提示为准";
            if(cooldown==0) return "当前可切换";
            return "剩余 "+cooldown/60+" 分 "+cooldown%60+" 秒";
        }
        String hint() {
            return "幻翼默认开启；关闭后不再为你生成，其他幻翼会隐藏且不会攻击你。仅关闭幻翼后可合成替代配方。开启和关闭共用 30 分钟切换冷却。"+remaining()+"。";
        }
    }

    static State read(Object balance,Player player) throws ReflectiveOperationException {
        boolean active=(boolean)balance.getClass().getMethod("phantomsEnabled",Player.class).invoke(balance,player);
        long cooldown=-1;
        try {cooldown=Math.max(0,(long)balance.getClass().getMethod("phantomCooldownSeconds",Player.class).invoke(balance,player));}
        catch(NoSuchMethodException legacy) { }
        return new State(active,cooldown);
    }

    static State toggle(Object balance,Player player) throws ReflectiveOperationException {
        State before=read(balance,player);
        balance.getClass().getMethod("setPhantoms",Player.class,boolean.class).invoke(balance,player,!before.active);
        // The service may reject a toggle during cooldown without throwing.
        return read(balance,player);
    }
}
