package top.luotiany1.ddz;

import java.util.*;
import net.minecraft.server.v1_12_R1.*;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v1_12_R1.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

// Packet-only markers are never added to the world or tracked by other clients.
final class Rack {

  private final EntityPlayer viewer;
  private final List<EntityArmorStand> markers = new ArrayList<>();
  private final List<Vector> centers = new ArrayList<>();
  private final Vector eye, forward, right;

  Rack(Player p, Location table) {
    viewer = ((CraftPlayer) p).getHandle();
    eye = p.getEyeLocation().toVector();
    Vector delta = table
      .toVector()
      .add(new Vector(.5, 0, .5))
      .subtract(eye)
      .setY(0);
    if (delta.lengthSquared() < .01) {
      Location l = p.getLocation();
      l.setPitch(0);
      delta = l.getDirection();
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
    centers.clear();
  }

  void draw(List<Integer> hand, BitSet selected, int cursor, boolean art) {
    boolean fresh = markers.size() != hand.size();
    if (fresh) clear();
    for (int i = 0; i < hand.size(); i++) {
      int col = i % 10,
        row = i / 10,
        count = Math.min(10, hand.size() - row * 10);
      int rank = hand.get(i);
      String label = art
        ? String.valueOf(
            (char) (0xe110 +
              rank +
              (i == cursor ? 30 : selected.get(i) ? 15 : 0))
          )
        : (i == cursor ? "§b" : selected.get(i) ? "§e" : "§f") +
          "【" +
          Rules.NAMES[rank] +
          "】";
      if (i == cursor && selected.get(i)) label = "§e✓§f" + label;
      if (fresh) {
        Vector v = eye
          .clone()
          .add(forward.clone().multiply(2.05))
          .add(right.clone().multiply((col - (count - 1) * .5) * .36))
          .add(new Vector(0, -.47 - row * .44, 0));
        centers.add(v);
        EntityArmorStand card = new EntityArmorStand(
          viewer.world,
          v.getX(),
          v.getY() - .5,
          v.getZ()
        );
        card.setMarker(true);
        card.setNoGravity(true);
        card.setInvisible(true);
        card.setCustomNameVisible(true);
        card.setCustomName(label);
        markers.add(card);
        viewer.playerConnection.sendPacket(
          new PacketPlayOutSpawnEntityLiving(card)
        );
      } else {
        EntityArmorStand card = markers.get(i);
        if (!label.equals(card.getCustomName())) {
          card.setCustomName(label);
          viewer.playerConnection.sendPacket(
            new PacketPlayOutEntityMetadata(
              card.getId(),
              card.getDataWatcher(),
              true
            )
          );
        }
      }
    }
  }

  int aim(Location eyes) {
    Vector dir = eyes.getDirection();
    double depth = dir.dot(forward);
    if (depth < .45) return -1;
    Vector hit = eyes.toVector().add(dir.multiply(2.05 / depth));
    for (int i = 0; i < centers.size(); i++) {
      Vector delta = centers.get(i).clone().subtract(hit);
      if (
        Math.abs(delta.dot(right)) < .18 && Math.abs(delta.getY()) < .22
      ) return i;
    }
    return -1;
  }
}
