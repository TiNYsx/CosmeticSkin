package dev.tinysx.cosmeticskin.model;

public record AttachmentTransform(
   double x, double y, double z, float scaleX, float scaleY, float scaleZ, float pitch, float yaw, float roll, int updateIntervalTicks
) {
   public static AttachmentTransform defaults(CosmeticType type) {
      return switch (type) {
         case BALLOON -> new AttachmentTransform(0.8, 2.4, -0.5, 1.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.0F, 3);
         case BACKPACK, WINGS -> new AttachmentTransform(0.0, 1.35, -0.25, 1.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.0F, 2);
         default -> new AttachmentTransform(0.0, 0.0, 0.0, 1.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.0F, 2);
      };
   }
}
