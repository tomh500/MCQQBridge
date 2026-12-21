package top.luotiany1.status;
import java.lang.reflect.Proxy;
import java.util.*;
import org.bukkit.Material;
import org.bukkit.block.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEvent;

public final class FarmProtectionTest {
 static <T>T typed(Class<T> api,Material type){return api.cast(Proxy.newProxyInstance(api.getClassLoader(),new Class<?>[]{api},(p,m,a)->{if(m.getName().equals("getType"))return type;if(m.getName().equals("toString"))return type.name();return null;}));}
 public static void main(String[] args){
  FarmProtection guard=new FarmProtection(()->true);Block soil=typed(Block.class,Material.SOIL),crop=typed(Block.class,Material.CROPS),chest=typed(Block.class,Material.CHEST);
  PlayerInteractEvent plant=new PlayerInteractEvent(null,Action.RIGHT_CLICK_BLOCK,null,soil,BlockFace.UP);guard.step(plant);assert !plant.isCancelled():"planting must pass";
  PlayerInteractEvent jump=new PlayerInteractEvent(null,Action.PHYSICAL,null,soil,BlockFace.UP);guard.step(jump);assert jump.isCancelled():"player trampling must be blocked";
  PlayerInteractEvent open=new PlayerInteractEvent(null,Action.RIGHT_CLICK_BLOCK,null,chest,BlockFace.UP);guard.step(open);assert !open.isCancelled():"chests must pass";
  BlockBreakEvent harvest=new BlockBreakEvent(crop,null);guard.dig(harvest);assert !harvest.isCancelled():"crop harvest must pass";
  BlockBreakEvent dig=new BlockBreakEvent(soil,null);guard.dig(dig);assert dig.isCancelled():"digging farmland must fail";
  BlockFadeEvent dry=new BlockFadeEvent(soil,typed(BlockState.class,Material.DIRT));guard.dry(dry);assert dry.isCancelled():"dry farmland must stay farmland";
  EntityChangeBlockEvent mob=new EntityChangeBlockEvent(null,soil,Material.DIRT,(byte)0);guard.entityChange(mob);assert mob.isCancelled():"mob trampling must fail";
  List<Block> targets=new ArrayList<>(Arrays.asList(soil,chest));EntityExplodeEvent boom=new EntityExplodeEvent(null,null,targets,0);guard.entityExplosion(boom);assert targets.size()==1&&targets.get(0)==chest:"explosion must preserve farmland";
  BlockExplodeEvent blockBoom=new BlockExplodeEvent(chest,new ArrayList<>(Arrays.asList(soil,chest)),0);guard.blockExplosion(blockBoom);assert blockBoom.blockList().size()==1;
  FarmProtection disabled=new FarmProtection(()->false);BlockBreakEvent survival=new BlockBreakEvent(soil,null);disabled.dig(survival);assert !survival.isCancelled():"survival must remain unchanged";
  System.out.println("Farmland planting/harvesting, chest, trampling, digging, drying, mobs, explosions and disabled scope passed");
 }
}
