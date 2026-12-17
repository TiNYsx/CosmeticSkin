package dev.tinysx.cosmeticskin.render;

import dev.tinysx.cosmeticskin.CosmeticSkinPlugin;
import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.CosmeticSlot;
import dev.tinysx.cosmeticskin.model.CosmeticType;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class AttachmentRenderer {
   private static final double MOVE_THRESHOLD_SQUARED = 0.0025;
   private static final float ROTATION_THRESHOLD = 1.0F;
   private final CosmeticSkinPlugin plugin;
   private final AttachmentPacketBridge packets;
   private final ConcurrentHashMap<UUID, AttachmentRenderer.WearerState> wearers = new ConcurrentHashMap<>();

   public AttachmentRenderer(CosmeticSkinPlugin plugin, AttachmentPacketBridge packets) {
      this.plugin = plugin;
      this.packets = packets;
   }

   public void equip(Player owner, CosmeticDefinition definition, ItemStack item) {
      if (definition.type().attachment()) {
         AttachmentRenderer.WearerState state = this.wearers.computeIfAbsent(owner.getUniqueId(), ignored -> new AttachmentRenderer.WearerState(owner));
         AttachmentRenderer.AttachmentInstance replacement = new AttachmentRenderer.AttachmentInstance(definition, item, this.packets.createHandle());
         AttachmentRenderer.AttachmentInstance previous = state.put(definition.cosmeticSlot(), replacement);
         if (previous != null) {
            previous.destroyAll(this.packets);
         }

         state.ensureTask();
      }
   }

   public void update(Player owner, CosmeticDefinition definition, ItemStack item) {
      AttachmentRenderer.WearerState state = this.wearers.get(owner.getUniqueId());
      AttachmentRenderer.AttachmentInstance instance = state == null ? null : state.get(definition.cosmeticSlot());
      if (instance == null) {
         this.equip(owner, definition, item);
      } else {
         boolean transformChanged = !instance.definition.attachment().equals(definition.attachment());
         instance.definition = definition;
         instance.item = item.clone();
         if (!transformChanged) {
            instance.viewers.values().forEach(viewer -> this.packets.updateItem(owner, viewer, instance.handle, item));
         } else {
            Map<UUID, Player> viewers = new HashMap<>(instance.viewers);
            instance.destroyAll(this.packets);
            AttachmentPose pose = AttachmentPose.relativeTo(owner.getLocation(), definition.attachment());
            instance.lastPose = pose;
            viewers.values().forEach(viewer -> {
               if (viewer.isOnline() && viewer.canSee(owner)) {
                  instance.viewers.put(viewer.getUniqueId(), viewer);
                  this.packets.spawn(owner, viewer, instance.handle, item, definition.attachment(), pose);
               }
            });
         }
      }
   }

   public void unequip(Player owner, CosmeticSlot slot) {
      AttachmentRenderer.WearerState state = this.wearers.get(owner.getUniqueId());
      if (state != null) {
         AttachmentRenderer.AttachmentInstance removed = state.remove(slot);
         if (removed != null) {
            removed.destroyAll(this.packets);
         }

         if (state.isEmpty()) {
            state.cancel();
            this.wearers.remove(owner.getUniqueId(), state);
         }
      }
   }

   public void show(Player owner, Player viewer, CosmeticSlot slot) {
      AttachmentRenderer.WearerState state = this.wearers.get(owner.getUniqueId());
      AttachmentRenderer.AttachmentInstance instance = state == null ? null : state.get(slot);
      if (instance != null && instance.viewers.putIfAbsent(viewer.getUniqueId(), viewer) == null) {
         AttachmentPose pose = AttachmentPose.relativeTo(owner.getLocation(), instance.definition.attachment());
         instance.lastPose = pose;
         this.packets.spawn(owner, viewer, instance.handle, instance.item, instance.definition.attachment(), pose);
      }
   }

   public void hide(Player owner, Player viewer) {
      AttachmentRenderer.WearerState state = this.wearers.get(owner.getUniqueId());
      if (state != null) {
         state.snapshot().values().forEach(instance -> {
            if (instance.viewers.remove(viewer.getUniqueId()) != null) {
               this.packets.destroy(viewer, instance.handle);
            }
         });
      }
   }

   public void hideAll(Player owner) {
      AttachmentRenderer.WearerState state = this.wearers.get(owner.getUniqueId());
      if (state != null) {
         state.snapshot().values().forEach(instance -> instance.destroyAll(this.packets));
      }
   }

   public void removeViewer(Player viewer) {
      this.wearers.values().forEach(state -> state.snapshot().values().forEach(instance -> instance.viewers.remove(viewer.getUniqueId())));
   }

   public void removeOwner(Player owner) {
      AttachmentRenderer.WearerState removed = this.wearers.remove(owner.getUniqueId());
      if (removed != null) {
         removed.snapshot().values().forEach(instance -> instance.destroyAll(this.packets));
         removed.cancel();
      }
   }

   public void shutdown() {
      this.wearers.values().forEach(state -> {
         state.snapshot().values().forEach(instance -> instance.destroyAll(this.packets));
         state.cancel();
      });
      this.wearers.clear();
   }

   public AttachmentMetrics metrics() {
      int instances = 0;
      int viewerLinks = 0;

      for (AttachmentRenderer.WearerState state : this.wearers.values()) {
         for (AttachmentRenderer.AttachmentInstance instance : state.snapshot().values()) {
            instances++;
            viewerLinks += instance.viewers.size();
         }
      }

      AttachmentPacketBridge.PacketMetrics packetMetrics = this.packets.metrics();
      return new AttachmentMetrics(
         this.wearers.size(),
         instances,
         viewerLinks,
         packetMetrics.spawnBatches(),
         packetMetrics.movementPackets(),
         packetMetrics.metadataPackets(),
         packetMetrics.destroyPackets()
      );
   }

   private static final class AttachmentInstance {
      private volatile CosmeticDefinition definition;
      private volatile ItemStack item;
      private final AttachmentHandle handle;
      private final Map<UUID, Player> viewers = new ConcurrentHashMap<>();
      private volatile AttachmentPose lastPose;
      private volatile long lastUpdateTick;

      private AttachmentInstance(CosmeticDefinition definition, ItemStack item, AttachmentHandle handle) {
         this.definition = definition;
         this.item = item.clone();
         this.handle = handle;
      }

      private void destroyAll(AttachmentPacketBridge packets) {
         Map<UUID, Player> copy = new HashMap<>(this.viewers);
         this.viewers.clear();
         copy.values().forEach(viewer -> {
            if (viewer.isOnline()) {
               packets.destroy(viewer, this.handle);
            }
         });
      }
   }

   private final class WearerState {
      private final Player owner;
      private final EnumMap<CosmeticSlot, AttachmentRenderer.AttachmentInstance> attachments;
      private ScheduledTask task;
      private long elapsedTicks;

      private WearerState(Player owner) {
         Objects.requireNonNull(AttachmentRenderer.this);
         super();
         this.attachments = new EnumMap<>(CosmeticSlot.class);
         this.owner = owner;
      }

      private synchronized AttachmentRenderer.AttachmentInstance put(CosmeticSlot slot, AttachmentRenderer.AttachmentInstance instance) {
         return this.attachments.put(slot, instance);
      }

      private synchronized AttachmentRenderer.AttachmentInstance get(CosmeticSlot slot) {
         return this.attachments.get(slot);
      }

      private synchronized AttachmentRenderer.AttachmentInstance remove(CosmeticSlot slot) {
         return this.attachments.remove(slot);
      }

      private synchronized boolean isEmpty() {
         return this.attachments.isEmpty();
      }

      private synchronized Map<CosmeticSlot, AttachmentRenderer.AttachmentInstance> snapshot() {
         return new EnumMap<>(this.attachments);
      }

      private synchronized void ensureTask() {
         if (this.task == null || this.task.isCancelled()) {
            this.task = this.owner.getScheduler().runAtFixedRate(AttachmentRenderer.this.plugin, ignored -> this.tick(), () -> {
               AttachmentRenderer.this.wearers.remove(this.owner.getUniqueId(), this);
               this.snapshot().values().forEach(instance -> instance.viewers.clear());
            }, 1L, 2L);
         }
      }

      private void tick() {
         this.elapsedTicks += 2L;

         for (AttachmentRenderer.AttachmentInstance instance : this.snapshot().values()) {
            if (this.elapsedTicks - instance.lastUpdateTick >= instance.definition.attachment().updateIntervalTicks()) {
               instance.lastUpdateTick = this.elapsedTicks;
               AttachmentPose target = AttachmentPose.relativeTo(this.owner.getLocation(), instance.definition.attachment());
               AttachmentPose next = instance.definition.type() == CosmeticType.BALLOON ? this.smooth(instance.lastPose, target) : target;
               AttachmentPose previous = instance.lastPose;
               if (previous == null || !(previous.distanceSquared(next) < 0.0025) || !(previous.yawDifference(next) < 1.0F)) {
                  instance.lastPose = next;
                  instance.viewers.values().removeIf(viewer -> {
                     if (!viewer.isOnline()) {
                        return true;
                     } else {
                        AttachmentRenderer.this.packets.move(viewer, instance.handle, next);
                        return false;
                     }
                  });
               }
            }
         }
      }

      private AttachmentPose smooth(AttachmentPose current, AttachmentPose target) {
         if (current != null && !(current.distanceSquared(target) > 64.0)) {
            double factor = 0.28;
            return new AttachmentPose(
               current.x() + (target.x() - current.x()) * factor,
               current.y() + (target.y() - current.y()) * factor,
               current.z() + (target.z() - current.z()) * factor,
               target.yaw(),
               target.pitch()
            );
         } else {
            return target;
         }
      }

      private synchronized void cancel() {
         if (this.task != null) {
            this.task.cancel();
            this.task = null;
         }
      }
   }
}
