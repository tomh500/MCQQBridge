package top.luotiany1.status;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.scheduler.BukkitRunnable;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

final class VillageSurvey extends BukkitRunnable {
 private static boolean running;
 private final Status plugin;private final CommandSender sender;private final World world;
 private final List<int[]> candidates=new ArrayList<>();private final Set<String> seen=new HashSet<>();
 private final int[][] origins={{0,0},{1536,0},{-1536,0},{0,1536},{0,-1536},{1536,1536},{-1536,1536},{1536,-1536},{-1536,-1536},{3072,0},{0,3072},{-3072,0},{0,-3072}};
 private final List<String> rows=new ArrayList<>();private int origin,candidate,sample,water,plains;private final List<Integer> heights=new ArrayList<>();
 static void start(Status p,CommandSender s,int x,int z){if(running){s.sendMessage("Survey already running");return;}running=true;new VillageSurvey(p,s,x,z).runTaskTimer(p,1,1);}
 private VillageSurvey(Status p,CommandSender s,int x,int z){for(int[] o:origins){o[0]+=x;o[1]+=z;}plugin=p;sender=s;world=Bukkit.getWorlds().get(0);rows.add("x,z,min,max,p10,p90,water,plains,samples");}
 public void run(){try{
  if(origin<origins.length){
   int[] o=origins[origin++];Object handle=world.getClass().getMethod("getHandle").invoke(world);Class<?> pos=Class.forName(handle.getClass().getPackage().getName()+".BlockPosition");Object input=pos.getConstructor(int.class,int.class,int.class).newInstance(o[0],64,o[1]);Object found=handle.getClass().getMethod("a",String.class,pos,boolean.class).invoke(handle,"Village",input,false);
   if(found!=null){int x=(Integer)pos.getMethod("getX").invoke(found),z=(Integer)pos.getMethod("getZ").invoke(found);if(seen.add(x+","+z))candidates.add(new int[]{x,z});}return;
  }
  if(candidate>=candidates.size()){plugin.getDataFolder().mkdirs();Files.write(plugin.getDataFolder().toPath().resolve("village-survey.csv"),rows,StandardCharsets.UTF_8);sender.sendMessage("Village survey complete: "+candidates.size());running=false;cancel();return;}
  long until=System.nanoTime()+3000000L;int batch=0;int[] c=candidates.get(candidate);
  do{
   int x=c[0]-48+(sample%25)*4,z=c[1]-48+(sample/25)*4;int y=world.getHighestBlockYAt(x,z)+2;
   while(y>1){String m=world.getBlockAt(x,y-1,z).getType().name();if(m.equals("WATER")||m.equals("STATIONARY_WATER")){water++;break;}if(m.equals("GRASS")||m.equals("GRASS_BLOCK")||m.equals("GRASS_PATH")||m.equals("DIRT_PATH")||m.equals("DIRT")||m.equals("SAND")||m.equals("STONE")||m.equals("GRAVEL"))break;y--;}
   heights.add(y);if(world.getBiome(x,z).name().equals("PLAINS"))plains++;sample++;batch++;
  }while(sample<625&&batch<32&&System.nanoTime()<until);
  if(sample>=625){Collections.sort(heights);String row=c[0]+","+c[1]+","+heights.get(0)+","+heights.get(624)+","+heights.get(62)+","+heights.get(562)+","+water+","+plains+",625";rows.add(row);sender.sendMessage("Village terrain "+row);candidate++;sample=water=plains=0;heights.clear();}
 }catch(Exception ex){plugin.getLogger().log(java.util.logging.Level.WARNING,"Village survey failed",ex);running=false;cancel();}}
}
