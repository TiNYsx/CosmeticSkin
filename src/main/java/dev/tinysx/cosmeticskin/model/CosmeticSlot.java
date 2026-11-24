package dev.tinysx.cosmeticskin.model;

import java.util.Locale;
import org.bukkit.inventory.EquipmentSlot;

public enum CosmeticSlot {
   HEAD,
   CHEST,
   LEGS,
   FEET,
   MAIN_HAND,
   OFF_HAND,
   BACKPACK,
   WINGS,
   BALLOON;

   private CosmeticSlot() {
   }

   public static CosmeticSlot forType(CosmeticType type) {
      return switch (type) {
         case ITEM -> null;
         case HAT -> HEAD;
         case CHEST -> CHEST;
         case LEGS -> LEGS;
         case BOOTS -> FEET;
         case MAIN_HAND -> MAIN_HAND;
         case OFF_HAND -> OFF_HAND;
         case BACKPACK -> BACKPACK;
         case WINGS -> WINGS;
         case BALLOON -> BALLOON;
      };
   }

   public EquipmentSlot equipmentSlot() {
      return switch (this) {
         case HEAD -> EquipmentSlot.HEAD;
         case CHEST -> EquipmentSlot.CHEST;
         case LEGS -> EquipmentSlot.LEGS;
         case FEET -> EquipmentSlot.FEET;
         case MAIN_HAND -> EquipmentSlot.HAND;
         case OFF_HAND -> EquipmentSlot.OFF_HAND;
         case BACKPACK, WINGS, BALLOON -> null;
      };
   }

   public static CosmeticSlot fromEquipment(EquipmentSlot slot) {
      return switch (slot) {
         case HEAD -> HEAD;
         case CHEST, BODY -> CHEST;
         case LEGS -> LEGS;
         case FEET -> FEET;
         case HAND -> MAIN_HAND;
         case OFF_HAND -> OFF_HAND;
         default -> null;
      };
   }

   public static CosmeticSlot parse(String value) {
      return valueOf(value.toUpperCase(Locale.ROOT).replace('-', '_'));
   }
}
