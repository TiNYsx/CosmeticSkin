package dev.tinysx.cosmeticskin.model;

import java.util.Locale;
import org.bukkit.inventory.EquipmentSlot;

public enum CosmeticType {
   ITEM,
   HAT,
   CHEST,
   LEGS,
   BOOTS,
   MAIN_HAND,
   OFF_HAND,
   BACKPACK,
   WINGS,
   BALLOON;

   private CosmeticType() {
   }

   public boolean attachment() {
      return this == BACKPACK || this == WINGS || this == BALLOON;
   }

   public EquipmentSlot defaultSlot() {
      return switch (this) {
         case ITEM -> null;
         case HAT -> EquipmentSlot.HEAD;
         case CHEST -> EquipmentSlot.CHEST;
         case LEGS -> EquipmentSlot.LEGS;
         case BOOTS -> EquipmentSlot.FEET;
         case MAIN_HAND -> EquipmentSlot.HAND;
         case OFF_HAND -> EquipmentSlot.OFF_HAND;
         case BACKPACK, WINGS, BALLOON -> null;
      };
   }

   public static CosmeticType infer(EquipmentSlot slot) {
      if (slot == null) {
         return ITEM;
      } else {
         return switch (slot) {
            case HEAD -> HAT;
            case CHEST -> CHEST;
            case LEGS -> LEGS;
            case FEET -> BOOTS;
            case HAND -> MAIN_HAND;
            case OFF_HAND -> OFF_HAND;
            default -> throw new IllegalArgumentException("Unsupported cosmetic equipment slot " + slot);
         };
      }
   }

   public static CosmeticType parse(String value) {
      return valueOf(value.toUpperCase(Locale.ROOT).replace('-', '_'));
   }
}
