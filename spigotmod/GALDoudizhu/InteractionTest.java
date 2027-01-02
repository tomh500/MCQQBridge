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
    field(Ddz.class, plugin, "pendingPacks", new HashMap<>());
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
    Ddz.User user = mock(Ddz.User.class, CALLS_REAL_METHODS);
    Rack rack = mock(Rack.class);
    Seat seat = mock(Seat.class);
    field(Ddz.User.class, user, "this$0", plugin);
    field(Ddz.User.class, user, "table", table);
    field(Ddz.User.class, user, "p", guest);
    field(Ddz.User.class, user, "selected", new BitSet());
    user.rack = rack;
    user.seat = seat;
    doNothing().when(user).bar();
    Location eyes = new Location(null, 0, 0, 0);
    when(seat.eyes(guest)).thenReturn(eyes);
    when(rack.aim(eyes)).thenReturn(new Slot(0, -.47, 3, -1));
    plugin.attack(user);
    assert user.selected.get(3);
    plugin.attack(user);
    assert user.selected.get(3) : "duplicate swing must not toggle twice";
    user.lastSwing = System.nanoTime() - 200_000_000L;
    plugin.attack(user);
    assert user.selected.isEmpty();
    when(rack.aim(eyes)).thenReturn(new Slot(0, -1.43, -1, 0));
    user.lastSwing = System.nanoTime() - 200_000_000L;
    plugin.attack(user);
    verify(table).action(user, 0);
    assert user.selected.isEmpty();
    plugin.users.put(guest, user);
    when(rack.aim(eyes)).thenReturn(new Slot(0, -1.43, -1, 2));
    plugin.interact(click);
    verify(table, never()).action(user, 2);
    when(rack.aim(eyes)).thenReturn(null);
    doNothing().when(user).menu();
    plugin.interact(click);
    verify(user, never()).menu();
    plugin.loaded.add(guest);
    assert plugin.art(guest) : "loaded models must not depend on negotiated legacy protocol";
    plugin.pendingPacks.put(guest, new Ddz.PendingPack(table, 0));
    plugin.resource(new PlayerResourcePackStatusEvent(guest, PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD));
    assert !plugin.loaded.contains(guest) && !plugin.pendingPacks.containsKey(guest);
    verify(guest).sendMessage(contains("扑克牌模型资源未能加载"));
    plugin.onCommand(guest, null, "ddz", new String[] {"pack"});
    verify(guest).performCommand("galpack");
    Player waiting = mock(Player.class);
    when(waiting.isOnline()).thenReturn(true);
    when(waiting.performCommand("galpack")).thenReturn(true);
    plugin.queuePack(waiting, table, 0);
    plugin.queuePack(waiting, table, 1);
    plugin.pollPacks(Ddz.PACK_RETRY - 1);
    verify(waiting).performCommand("galpack");
    plugin.pollPacks(Ddz.PACK_RETRY);
    verify(waiting, times(2)).performCommand("galpack");
    plugin.pollPacks(2 * Ddz.PACK_RETRY);
    verify(waiting, times(3)).performCommand("galpack");
    plugin.pollPacks(3 * Ddz.PACK_RETRY);
    assert !plugin.pendingPacks.containsKey(waiting);
    verify(waiting).sendMessage(contains("等待超时"));
    clearInvocations(waiting);
    plugin.queuePack(waiting, table, 0);
    plugin.resource(new PlayerResourcePackStatusEvent(waiting, PlayerResourcePackStatusEvent.Status.ACCEPTED));
    plugin.pollPacks(2 * Ddz.PACK_RETRY);
    verify(waiting).performCommand("galpack");
    assert plugin.pendingPacks.containsKey(waiting);
    plugin.onCommand(waiting, null, "ddz", new String[] {"leave"});
    assert !plugin.pendingPacks.containsKey(waiting);
    plugin.resource(new PlayerResourcePackStatusEvent(waiting, PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED));
    verify(table, never()).join(waiting);
    plugin.loaded.remove(waiting);
    plugin.queuePack(waiting, table, 0);
    plugin.tables.put(loc, mock(Ddz.Table.class));
    plugin.resource(new PlayerResourcePackStatusEvent(waiting, PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED));
    verify(table, never()).join(waiting);
    plugin.tables.put(loc, table);
    field(Ddz.Table.class, table, "label", mock(org.bukkit.entity.ArmorStand.class));
    field(Ddz.Table.class, table, "info", mock(org.bukkit.entity.ArmorStand.class));
    doNothing().when(plugin).saveTables();
    doCallRealMethod().when(plugin).removeTable(table);
    plugin.queuePack(waiting, table, 0);
    plugin.removeTable(table);
    assert !plugin.pendingPacks.containsKey(waiting) && !plugin.tables.containsKey(loc);
    // Each displayed card and button must project back to its own clickable slot.
    Rack projection = mock(Rack.class, CALLS_REAL_METHODS);
    field(Rack.class, projection, "eye", new org.bukkit.util.Vector(12, 65, -8));
    field(Rack.class, projection, "forward", new org.bukkit.util.Vector(0, 0, 1));
    field(Rack.class, projection, "right", new org.bukkit.util.Vector(-1, 0, 0));
    List<Slot> slots = Slot.layout(20, new int[] {0, 1, 2, 5, 6});
    field(Rack.class, projection, "slots", slots);
    for (Slot slot : slots) {
      Location aim = new Location(null, 12, 65, -8);
      aim.setDirection(new org.bukkit.util.Vector(-slot.x(), slot.y(), Rack.DEPTH));
      assert slot.equals(projection.aim(aim)) : slot;
    }
    System.out.println(
      "Queue protection, attack card/action clicks, no right-click menus, pack state and model hit boxes OK"
    );
  }
}
