package dev.tinysx.cosmeticskin.render;

import dev.tinysx.cosmeticskin.model.AttachmentTransform;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public interface AttachmentPacketBridge {
   AttachmentHandle createHandle();

   void spawn(Player var1, Player var2, AttachmentHandle var3, ItemStack var4, AttachmentTransform var5, AttachmentPose var6);

   void move(Player var1, AttachmentHandle var2, AttachmentPose var3);

   void updateItem(Player var1, Player var2, AttachmentHandle var3, ItemStack var4);

   void destroy(Player var1, AttachmentHandle var2);

   AttachmentPacketBridge.PacketMetrics metrics();

   public record PacketMetrics(long spawnBatches, long movementPackets, long metadataPackets, long destroyPackets) {
   }
}
