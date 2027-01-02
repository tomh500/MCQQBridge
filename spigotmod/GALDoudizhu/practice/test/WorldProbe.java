package top.luotiany1.ddz.testing;
import java.lang.reflect.*;
import java.util.*;
import java.util.logging.Level;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.server.v1_12_R1.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

public class WorldProbe extends JavaPlugin {
  Plugin helper,ddz; Object table,user; int phase,wait,revision,hand; boolean paused;
  static Object get(Object o,String n)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
  static void set(Object o,String n,Object v)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);f.set(o,v);}
  static Object call(Object o,String n)throws Exception{Method m=o.getClass().getDeclaredMethod(n);m.setAccessible(true);return m.invoke(o);}
  void check(boolean b,String message){if(!b)throw new IllegalStateException(message);}
  public void onEnable(){helper=getServer().getPluginManager().getPlugin("DdzPractice");ddz=getServer().getPluginManager().getPlugin("GALDoudizhu");getServer().getScheduler().runTaskTimer(this,()->{try{tick();}catch(Exception e){getLogger().log(Level.SEVERE,"WORLD_PROBE_FAIL",e);getServer().getPluginManager().disablePlugin(this);}},1,1);}
  public void onDisable(){if(paused)try{set(helper,"delay",1);}catch(Exception ignored){}}
  void hit(Object slot)throws Exception{
    Object rack=get(user,"rack");Vector forward=((Vector)get(rack,"forward")).clone(),right=((Vector)get(rack,"right")).clone();
    Vector ray=forward.multiply(1.4).add(right.multiply((double)call(slot,"x"))).add(new Vector(0,(double)call(slot,"y"),0));
    Location direction=new Location(null,0,0,0);direction.setDirection(ray);
    EmbeddedChannel c=(EmbeddedChannel)get(get(user,"seat"),"channel");
    PacketDataSerializer lookData=new PacketDataSerializer(Unpooled.buffer());lookData.writeFloat(direction.getYaw());lookData.writeFloat(direction.getPitch());lookData.writeBoolean(true);
    PacketPlayInFlying.PacketPlayInLook look=new PacketPlayInFlying.PacketPlayInLook();look.a(lookData);lookData.release();c.writeInbound(look);
    PacketDataSerializer data=new PacketDataSerializer(Unpooled.buffer());data.d(123456789);data.d(1);
    PacketPlayInUseEntity attack=new PacketPlayInUseEntity();attack.a(data);data.release();c.writeInbound(attack);
  }
  Object slot(int card,int action)throws Exception{for(Object s:(List<?>)get(get(user,"rack"),"slots")){if(card>=0&&(int)call(s,"card")==card)return s;if(action>=0&&(int)call(s,"action")==action)return s;}throw new IllegalStateException("missing slot");}
  void tick()throws Exception{
    if(wait-->0)return;
    if(phase==0){
      table=get(helper,"table");if(table==null)return;Object game=get(table,"game");if(game==null||(int)get(game,"boss")<0)return;
      set(helper,"lastRound",game);set(helper,"lastRevision",get(table,"revision"));set(helper,"delay",100000);paused=true;
      List<?> list=(List<?>)get(table,"list");user=list.get((int)get(game,"turn"));
      int models=0;
      for(Object u:list)for(Object e:(List<?>)get(get(u,"rack"),"markers")){
        EntityArmorStand stand=(EntityArmorStand)e;ItemStack item=stand.getEquipment(EnumItemSlot.HEAD);
        check(!stand.getCustomNameVisible()&&stand.isInvisible(),"nameplate/body was visible");
        check(item.hasTag()&&item.getTag().hasKey("CustomModelData"),"missing equipment model");int id=item.getTag().getInt("CustomModelData");
        check((id>=600000&&id<600045)||(id>=600100&&id<600107),"wrong model id");models++;
      }
      check(models>=50,"too few model nodes");getLogger().info("WORLD_MODEL_PACKET_STATE_PASS nodes="+models);
      phase=1;wait=4;
    }else if(phase==1){hit(slot(0,-1));phase=2;wait=4;
    }else if(phase==2){check(((BitSet)get(user,"selected")).get(0),"ATTACK did not select");hit(slot(0,-1));phase=3;wait=4;
    }else if(phase==3){check(((BitSet)get(user,"selected")).isEmpty(),"ATTACK did not deselect");hit(slot(-1,2));phase=4;wait=4;
    }else if(phase==4){check(!((BitSet)get(user,"selected")).isEmpty(),"ATTACK hint button did not pick cards");revision=(int)get(table,"revision");hand=((List<?>)call(user,"hand")).size();hit(slot(-1,0));phase=5;wait=4;
    }else if(phase==5){check((int)get(table,"revision")>revision,"ATTACK play did not advance turn");check(((List<?>)call(user,"hand")).size()<hand,"play did not remove cards");getLogger().info("WORLD_ATTACK_INPUT_PASS select/deselect/hint/play; no menu");phase=6;set(helper,"delay",1);paused=false;getServer().getPluginManager().disablePlugin(this);}
  }
}
