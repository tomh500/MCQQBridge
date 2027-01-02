package top.luotiany1.ddz;

import java.util.*;
import net.minecraft.server.v1_12_R1.*;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v1_12_R1.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

// Private equipment models are never registered as world entities or nameplates.
final class Rack {
  static final double DEPTH = 2.8 * Slot.SCALE;
  private static final double HEAD_OFFSET = 1.6885;
  private final EntityPlayer viewer;
  private final List<EntityArmorStand> markers = new ArrayList<>();
  private final List<Integer> models = new ArrayList<>();
  private final List<Slot> slots = new ArrayList<>();
  private final Vector eye, forward, right;
  private final float yaw;

  Rack(Player player, Location table) {
    viewer = ((CraftPlayer) player).getHandle();
    eye = player.getEyeLocation().toVector();
    Vector delta = table.toVector().add(new Vector(.5, 0, .5)).subtract(eye).setY(0);
    if (delta.lengthSquared() < .01) {
      Location view = player.getLocation(); view.setPitch(0); delta = view.getDirection();
    }
    forward = delta.normalize();
    right = new Vector(-forward.getZ(), 0, forward.getX());
    yaw = (float) Math.toDegrees(Math.atan2(-forward.getX(), forward.getZ()));
  }

  void clear() {
    if (!markers.isEmpty()) viewer.playerConnection.sendPacket(new PacketPlayOutEntityDestroy(markers.stream().mapToInt(Entity::getId).toArray()));
    markers.clear(); models.clear(); slots.clear();
  }

  void draw(List<Integer> ids, BitSet selected, int cursor, int[] actions) {
    List<Slot> layout = Slot.layout(ids.size(), actions, selected);
    if (layout.size() != slots.size() || !sameActions(layout)) clear();
    for (int i = 0; i < layout.size(); i++) {
      Slot slot = layout.get(i);
      int model = slot.action() >= 0 ? 600100 + slot.action()
        : 600000 + Round.rank(ids.get(slot.card())) + (selected.get(slot.card()) ? 15 : cursor == slot.card() ? 30 : 0);
      Vector center = eye.clone().add(forward.clone().multiply(DEPTH)).add(right.clone().multiply(slot.x())).add(new Vector(0, slot.y(), 0));
      if (i >= markers.size()) {
        EntityArmorStand marker = new EntityArmorStand(viewer.world, center.getX(), center.getY() - HEAD_OFFSET, center.getZ());
        // Keep a full render bound: a zero-size marker at the feet gets culled below the floor.
        marker.setMarker(false); marker.setSmall(false); marker.setNoGravity(true); marker.setInvisible(true); marker.setCustomNameVisible(false);
        marker.setPositionRotation(center.getX(), center.getY() - HEAD_OFFSET, center.getZ(), yaw, 0);
        marker.setHeadPose(new Vector3f(0, 0, 0));
        markers.add(marker); models.add(-1); slots.add(slot);
        viewer.playerConnection.sendPacket(new PacketPlayOutSpawnEntityLiving(marker));
      } else if (!slot.equals(slots.get(i))) {
        EntityArmorStand marker = markers.get(i);
        marker.setPositionRotation(center.getX(), center.getY() - HEAD_OFFSET, center.getZ(), yaw, 0);
        viewer.playerConnection.sendPacket(new PacketPlayOutEntityTeleport(marker));
        slots.set(i, slot);
      }
      if (models.get(i) != model) {
        ItemStack item = new ItemStack(Items.PAPER);
        NBTTagCompound tag = new NBTTagCompound(); tag.setInt("CustomModelData", model); item.setTag(tag);
        markers.get(i).setSlot(EnumItemSlot.HEAD, item);
        viewer.playerConnection.sendPacket(new PacketPlayOutEntityEquipment(markers.get(i).getId(), EnumItemSlot.HEAD, item));
        models.set(i, model);
      }
    }
  }

  private boolean sameActions(List<Slot> layout) {
    for (int i = 0; i < layout.size(); i++) if (layout.get(i).action() != slots.get(i).action()) return false;
    return true;
  }

  Slot aim(Location eyes) {
    Vector dir = eyes.getDirection(); double depth = dir.dot(forward);
    if (depth < .45) return null;
    Vector hit = eyes.toVector().add(dir.multiply(DEPTH / depth)).subtract(eye);
    for (Slot slot : slots) if (slot.contains(hit.dot(right), hit.getY())) return slot;
    return null;
  }
}
