package top.luotiany1.ddz;

import java.util.*;
import net.minecraft.server.v1_12_R1.*;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v1_12_R1.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

// Private card faces and action buttons share the same projection and hit boxes.
final class Rack {

  private static final double DEPTH = 2.05;
  private final EntityPlayer viewer;
  private final List<EntityArmorStand> markers = new ArrayList<>();
  private final List<Slot> slots = new ArrayList<>();
  private final Vector eye, forward, right;

  Rack(Player player, Location table) {
    viewer = ((CraftPlayer) player).getHandle();
    eye = player.getEyeLocation().toVector();
    Vector delta = table
      .toVector()
      .add(new Vector(.5, 0, .5))
      .subtract(eye)
      .setY(0);
    if (delta.lengthSquared() < .01) {
      Location view = player.getLocation();
      view.setPitch(0);
      delta = view.getDirection();
    }
    forward = delta.normalize();
    right = new Vector(-forward.getZ(), 0, forward.getX());
  }

  void clear() {
    if (!markers.isEmpty()) viewer.playerConnection.sendPacket(
      new PacketPlayOutEntityDestroy(
        markers.stream().mapToInt(Entity::getId).toArray()
      )
    );
    markers.clear();
    slots.clear();
  }

  void draw(List<Integer> ids, BitSet selected, int cursor, boolean art, int[] actions) {
    List<Slot> layout = Slot.layout(ids.size(), actions);
    if (!slots.equals(layout)) {
      clear();
      slots.addAll(layout);
    }
    for (int i = 0; i < slots.size(); i++) {
      Slot slot = slots.get(i);
      String text;
      if (slot.action() >= 0) {
        int a = slot.action();
        text = art
          ? "§f" + (char) (0xe150 + a)
          : "§e[ " + Ddz.LABELS[a] + " ]";
      } else {
        int rank = Round.rank(ids.get(i));
        text = art
          ? "§f" + (char) (0xe110 + rank + (i == cursor ? 30 : selected.get(i) ? 15 : 0))
          : (i == cursor ? "§b" : selected.get(i) ? "§e" : "§f") + "【" + Rules.NAMES[rank] + "】";
        if (i == cursor && selected.get(i)) text = "§e✓§f" + text;
      }
      if (i >= markers.size()) {
        Vector center = eye
          .clone()
          .add(forward.clone().multiply(DEPTH))
          .add(right.clone().multiply(slot.x()));
        EntityArmorStand marker = new EntityArmorStand(
          viewer.world,
          center.getX(),
          center.getY() + slot.y() - .5,
          center.getZ()
        );
        marker.setMarker(true);
        marker.setNoGravity(true);
        marker.setInvisible(true);
        marker.setCustomNameVisible(true);
        marker.setCustomName(text);
        markers.add(marker);
        viewer.playerConnection.sendPacket(
          new PacketPlayOutSpawnEntityLiving(marker)
        );
      } else {
        EntityArmorStand marker = markers.get(i);
        if (!text.equals(marker.getCustomName())) {
          marker.setCustomName(text);
          viewer.playerConnection.sendPacket(
            new PacketPlayOutEntityMetadata(
              marker.getId(),
              marker.getDataWatcher(),
              true
            )
          );
        }
      }
    }
  }

  Slot aim(Location eyes) {
    Vector dir = eyes.getDirection();
    double depth = dir.dot(forward);
    if (depth < .45) return null;
    Vector hit = eyes
      .toVector()
      .add(dir.multiply(DEPTH / depth))
      .subtract(eye);
    for (Slot slot : slots)
      if (slot.contains(hit.dot(right), hit.getY())) return slot;
    return null;
  }
}
