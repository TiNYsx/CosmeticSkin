package dev.tinysx.cosmeticskin.addon;

import java.util.Locale;

/** Where a shader cosmetic is worn, independent of the provider plugin that equips it. */
public enum AddonSlot {
   HAT("HAT", "HELMET", "HAT"),
   BACKPACK("BACKPACK", "BACKPACK", "BODY_ITEM"),
   BALLOON("BALLOON", "BALLOON", "BALLOON"),
   OFFHAND("OFF_HAND", "OFFHAND", null);

   private final String cosmeticSkinType;
   private final String hmcSlot;
   private final String cosmeticsCoreType;

   AddonSlot(String cosmeticSkinType, String hmcSlot, String cosmeticsCoreType) {
      this.cosmeticSkinType = cosmeticSkinType;
      this.hmcSlot = hmcSlot;
      this.cosmeticsCoreType = cosmeticsCoreType;
   }

   /** Value for the {@code type:} key of this plugin's own items.yml. */
   public String cosmeticSkinType() {
      return this.cosmeticSkinType;
   }

   public String hmcSlot() {
      return this.hmcSlot;
   }

   /** CosmeticsCore type, or null when CosmeticsCore has no equivalent. */
   public String cosmeticsCoreType() {
      return this.cosmeticsCoreType;
   }

   public static AddonSlot parse(String raw) {
      if (raw == null || raw.isBlank()) {
         return HAT;
      }
      String value = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
      return switch (value) {
         case "HAT", "HEAD", "HELMET" -> HAT;
         case "BACKPACK", "BODY", "BODY_ITEM", "BACK" -> BACKPACK;
         case "BALLOON" -> BALLOON;
         case "OFFHAND", "OFF_HAND", "HAND" -> OFFHAND;
         default -> throw new IllegalArgumentException("Unknown cosmetic slot '" + raw + "'. Use HAT, BACKPACK, BALLOON or OFFHAND.");
      };
   }
}
