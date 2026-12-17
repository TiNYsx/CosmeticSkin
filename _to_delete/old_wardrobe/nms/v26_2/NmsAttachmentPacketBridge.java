package dev.tinysx.cosmeticskin.nms.v26_2;

import com.mojang.math.Transformation;
import dev.tinysx.cosmeticskin.model.AttachmentTransform;
import dev.tinysx.cosmeticskin.render.AttachmentHandle;
import dev.tinysx.cosmeticskin.render.AttachmentPacketBridge;
import dev.tinysx.cosmeticskin.render.AttachmentPose;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Display.ItemDisplay;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class NmsAttachmentPacketBridge implements AttachmentPacketBridge {
   private static final AtomicInteger NEXT_FAKE_ENTITY_ID = new AtomicInteger(2000000000);
   private final LongAdder spawnBatches = new LongAdder();
   private final LongAdder movementPackets = new LongAdder();
   private final LongAdder metadataPackets = new LongAdder();
   private final LongAdder destroyPackets = new LongAdder();

   public NmsAttachmentPacketBridge() {
   }

   @Override
   public AttachmentHandle createHandle() {
      return new AttachmentHandle(NEXT_FAKE_ENTITY_ID.getAndDecrement(), UUID.randomUUID());
   }

   @Override
   public void spawn(Player owner, Player viewer, AttachmentHandle handle, ItemStack item, AttachmentTransform transform, AttachmentPose pose) {
      ItemDisplay display = this.display(owner, handle, item);
      display.setPos(pose.x(), pose.y(), pose.z());
      display.setRot(pose.yaw(), pose.pitch());
      display.setViewRange(1.0F);
      display.getEntityData().set(Display.DATA_POS_ROT_INTERPOLATION_DURATION_ID, transform.updateIntervalTicks());
      display.setTransformationInterpolationDuration(transform.updateIntervalTicks());
      display.setTransformation(
         new Transformation(
            new Vector3f(),
            new Quaternionf().rotationXYZ(this.radians(transform.pitch()), this.radians(transform.yaw()), this.radians(transform.roll())),
            new Vector3f(transform.scaleX(), transform.scaleY(), transform.scaleZ()),
            new Quaternionf()
         )
      );
      ClientboundAddEntityPacket spawn = new ClientboundAddEntityPacket(
         handle.entityId(), handle.entityUuid(), pose.x(), pose.y(), pose.z(), pose.pitch(), pose.yaw(), EntityTypes.ITEM_DISPLAY, 0, Vec3.ZERO, pose.yaw()
      );
      ClientboundSetEntityDataPacket metadata = new ClientboundSetEntityDataPacket(handle.entityId(), display.getEntityData().packAll());
      this.send(viewer, List.of(spawn, metadata));
      this.spawnBatches.increment();
   }

   @Override
   public void move(Player viewer, AttachmentHandle handle, AttachmentPose pose) {
      PositionMoveRotation position = new PositionMoveRotation(new Vec3(pose.x(), pose.y(), pose.z()), Vec3.ZERO, pose.yaw(), pose.pitch());
      this.send(viewer, new ClientboundEntityPositionSyncPacket(handle.entityId(), position, false));
      this.movementPackets.increment();
   }

   @Override
   public void updateItem(Player owner, Player viewer, AttachmentHandle handle, ItemStack item) {
      ItemDisplay display = this.display(owner, handle, item);
      this.send(viewer, new ClientboundSetEntityDataPacket(handle.entityId(), display.getEntityData().packAll()));
      this.metadataPackets.increment();
   }

   @Override
   public void destroy(Player viewer, AttachmentHandle handle) {
      this.send(viewer, new ClientboundRemoveEntitiesPacket(new int[]{handle.entityId()}));
      this.destroyPackets.increment();
   }

   @Override
   public AttachmentPacketBridge.PacketMetrics metrics() {
      return new AttachmentPacketBridge.PacketMetrics(
         this.spawnBatches.sum(), this.movementPackets.sum(), this.metadataPackets.sum(), this.destroyPackets.sum()
      );
   }

   private ItemDisplay display(Player owner, AttachmentHandle handle, ItemStack item) {
      ItemDisplay display = new ItemDisplay(EntityTypes.ITEM_DISPLAY, ((CraftPlayer)owner).getHandle().level());
      display.setId(handle.entityId());
      display.setUUID(handle.entityUuid());
      display.setItemStack(CraftItemStack.asNMSCopy(item));
      display.setItemTransform(ItemDisplayContext.FIXED);
      return display;
   }

   private float radians(float degrees) {
      return (float)Math.toRadians(degrees);
   }

   private void send(Player viewer, Packet<? super ClientGamePacketListener> packet) {
      ((CraftPlayer)viewer).getHandle().connection.send(packet);
   }

   private void send(Player viewer, List<Packet<? super ClientGamePacketListener>> packets) {
      this.send(viewer, new ClientboundBundlePacket(packets));
   }
}
