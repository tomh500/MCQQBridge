package top.luotiany1.ddz;

import io.netty.channel.*;
import net.minecraft.server.v1_12_R1.PacketPlayInFlying;
import net.minecraft.server.v1_12_R1.PacketPlayInUseEntity;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v1_12_R1.entity.CraftPlayer;
import org.bukkit.entity.Player;

final class Seat extends ChannelInboundHandlerAdapter {

  private final Channel channel;
  private final Location anchor;
  private volatile boolean active = true;
  private volatile boolean moved;
  private volatile float yaw, pitch;
  private final Plugin plugin;
  private final Runnable attack;

  Seat(Player p, Plugin plugin, Runnable attack) {
    this.plugin = plugin;
    this.attack = attack;
    anchor = p.getLocation();
    yaw = anchor.getYaw();
    pitch = anchor.getPitch();
    channel = ((CraftPlayer) p)
      .getHandle()
      .playerConnection.networkManager.channel;
    channel.pipeline().addBefore("packet_handler", "gal_ddz", this);
  }

  @Override
  public void channelRead(
    ChannelHandlerContext ctx,
    Object packet
  ) throws Exception {
    if (active && packet instanceof PacketPlayInUseEntity use && use.a() == PacketPlayInUseEntity.EnumEntityUseAction.ATTACK) {
      Bukkit.getScheduler().runTask(plugin, attack);
      return;
    }
    if (active && packet instanceof PacketPlayInFlying) {
      PacketPlayInFlying f = (PacketPlayInFlying) packet;
      float y = f.a(yaw),
        x = f.b(pitch);
      if (Float.isFinite(y) && Float.isFinite(x)) {
        yaw = y;
        pitch = Math.max(-90, Math.min(90, x));
      }
      if (
        Math.abs(f.a(anchor.getX()) - anchor.getX()) > 0.08 ||
        Math.abs(f.b(anchor.getY()) - anchor.getY()) > 0.08 ||
        Math.abs(f.c(anchor.getZ()) - anchor.getZ()) > 0.08
      ) moved = true;
      return;
    }
    super.channelRead(ctx, packet);
  }

  Location eyes(Player p) {
    Location l = p.getEyeLocation();
    l.setYaw(yaw);
    l.setPitch(pitch);
    return l;
  }

  void sync(Player player) {
    if (!moved) return;
    moved = false;
    Location target = anchor.clone();
    target.setYaw(yaw);
    target.setPitch(pitch);
    ((CraftPlayer) player).getHandle().playerConnection.teleport(target);
  }

  void release() {
    active = false;
    if (channel.pipeline().context(this) != null) channel
      .pipeline()
      .remove(this);
  }
}
