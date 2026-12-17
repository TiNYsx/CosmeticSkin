package dev.tinysx.cosmeticskin.render;

import dev.tinysx.cosmeticskin.model.AttachmentTransform;
import org.bukkit.Location;

public record AttachmentPose(double x, double y, double z, float yaw, float pitch) {
   public static AttachmentPose relativeTo(Location owner, AttachmentTransform transform) {
      double radians = Math.toRadians(owner.getYaw());
      double rightX = Math.cos(radians);
      double rightZ = Math.sin(radians);
      double forwardX = -Math.sin(radians);
      double forwardZ = Math.cos(radians);
      return new AttachmentPose(
         owner.getX() + rightX * transform.x() + forwardX * transform.z(),
         owner.getY() + transform.y(),
         owner.getZ() + rightZ * transform.x() + forwardZ * transform.z(),
         owner.getYaw(),
         0.0F
      );
   }

   public double distanceSquared(AttachmentPose other) {
      double dx = this.x - other.x;
      double dy = this.y - other.y;
      double dz = this.z - other.z;
      return dx * dx + dy * dy + dz * dz;
   }

   public float yawDifference(AttachmentPose other) {
      float difference = Math.abs(this.yaw - other.yaw) % 360.0F;
      return difference > 180.0F ? 360.0F - difference : difference;
   }
}
