package top.luotiany1.ddz;

import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import top.luotiany1.mcqq.crossplay.SpigotMasterGAL;

// Exercise the actual event handlers without a world, network or a server process.
public class InteractionTest {

  static void field(
    Class<?> owner,
    Object object,
    String name,
    Object value
  ) throws Exception {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    field.set(object, value);
  }

  public static void main(String[] args) throws Exception {
    Ddz plugin = mock(Ddz.class, CALLS_REAL_METHODS);
    field(Ddz.class, plugin, "tables", new HashMap<>());
    field(Ddz.class, plugin, "users", new HashMap<>());
    field(Ddz.class, plugin, "loaded", new HashSet<>());
    plugin.master = mock(SpigotMasterGAL.class);
    Block block = mock(Block.class);
    Location loc = mock(Location.class);
    when(loc.getBlock()).thenReturn(block);
    when(block.getLocation()).thenReturn(loc);
    when(block.getType()).thenReturn(Material.WOOD);
    Ddz.Table table = mock(Ddz.Table.class);
    field(Ddz.Table.class, table, "this$0", plugin);
    field(Ddz.Table.class, table, "list", new ArrayList<>());
    field(Ddz.Table.class, table, "loc", loc);
    when(table.near(any())).thenReturn(true);
    doCallRealMethod().when(table).join(any());
    plugin.tables.put(loc, table);
    Player guest = mock(Player.class);
    when(guest.isOnGround()).thenReturn(true);
    when(guest.getGameMode()).thenReturn(GameMode.ADVENTURE);
    PlayerInteractEvent click = new PlayerInteractEvent(
      guest,
      Action.RIGHT_CLICK_BLOCK,
      null,
      block,
      BlockFace.UP,
      EquipmentSlot.HAND
    );
    click.setCancelled(true);
    plugin.interact(click);
    assert click.isCancelled() &&
      plugin.users.containsKey(guest) &&
      table.list.size() == 1;
    verify(guest, never()).hasPermission(anyString());
    verify(plugin.master).requestResourcePack(guest);
    plugin.broken(new BlockBreakEvent(block, guest));
    verify(block, never()).setType(any(Material.class));
    Player op = mock(Player.class);
    when(op.isOp()).thenReturn(true);
    when(op.getGameMode()).thenReturn(GameMode.CREATIVE);
    doNothing().when(plugin).removeTable(table);
    table.game = new Round();
    plugin.broken(new BlockBreakEvent(block, op));
    verify(block, never()).setType(any(Material.class));
    table.game = null;
    PlayerInteractEvent left = new PlayerInteractEvent(
      op,
      Action.LEFT_CLICK_BLOCK,
      null,
      block,
      BlockFace.UP,
      EquipmentSlot.HAND
    );
    left.setCancelled(true);
    plugin.interact(left);
    verify(block).setType(Material.AIR);
    verify(plugin).removeTable(table);
    System.out.println(
      "Cancelled queue click, default protection, active table protection and OP removal OK"
    );
  }
}
