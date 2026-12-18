package dev.tinysx.cosmeticskin.addon;

import java.util.Locale;

/**
 * Where a shader cosmetic is worn, independent of the provider plugin that equips it. Each provider names the slots differently
 * (and some have no equivalent), so a slot carries one name per provider; a null name means "that provider cannot wear this".
 * Which names each provider accepts is listed in docs/cosmetic-type-folders.md.
 */
public enum AddonSlot {
   //        own items.yml type, HMC slot,    CosmeticsCore type, MythicCosmetics Type
   HAT("HAT", "HELMET", "HAT", "HAT"),
   BACKPACK("BACKPACK", "BACKPACK", "BODY_ITEM", "BACK"),
   BALLOON("BALLOON", "BALLOON", "BALLOON", null),
   OFFHAND("OFF_HAND", "OFFHAND", null, "OFFHAND"),
   MAINHAND("MAIN_HAND", "MAINHAND", null, null),
   CHESTPLATE("CHEST", "CHESTPLATE", null, "CHESTPLATE"),
   LEGGINGS("LEGS", "LEGGINGS", null, "LEGGINGS"),
   BOOTS("BOOTS", "BOOTS", null, "BOOTS"),
   ACCESSORY("ITEM", null, null, "ACCESSORY");

   private final String cosmeticSkinType;
   private final String hmcSlot;
   private final String cosmeticsCoreType;
   private final String mythicType;

   AddonSlot(String cosmeticSkinType, String hmcSlot, String cosmeticsCoreType, String mythicType) {
      this.cosmeticSkinType = cosmeticSkinType;
      this.hmcSlot = hmcSlot;
      this.cosmeticsCoreType = cosmeticsCoreType;
      this.mythicType = mythicType;
   }

   /** Name of the folder this plugin creates under bbmodels/ for the slot. */
   public String folderName() {
      return switch (this) {
         case HAT -> "hats";
         case BACKPACK -> "backpacks";
         case BALLOON -> "balloons";
         case OFFHAND -> "offhands";
         case MAINHAND -> "mainhands";
         case CHESTPLATE -> "chestplates";
         case LEGGINGS -> "leggings";
         case BOOTS -> "boots";
         case ACCESSORY -> "accessories";
      };
   }

   /** Value for the {@code type:} key of this plugin's own items.yml. */
   public String cosmeticSkinType() {
      return this.cosmeticSkinType;
   }

   /** HMCCosmetics slot, or null when HMCCosmetics has no equivalent. */
   public String hmcSlot() {
      return this.hmcSlot;
   }

   /** CosmeticsCore type, or null when CosmeticsCore has no equivalent. */
   public String cosmeticsCoreType() {
      return this.cosmeticsCoreType;
   }

   /** MythicCosmetics {@code Type:}, or null when MythicCosmetics has no equivalent. */
   public String mythicType() {
      return this.mythicType;
   }

   /** Reads a {@code "slot"} setting from a .bbmodel; an unknown value is an error. Blank means HAT. */
   public static AddonSlot parse(String raw) {
      if (raw == null || raw.isBlank()) {
         return HAT;
      }
      AddonSlot slot = tryParse(raw);
      if (slot == null) {
         throw new IllegalArgumentException("Unknown cosmetic slot '" + raw + "'. Use HAT, BACKPACK, BALLOON, OFFHAND, MAINHAND, CHESTPLATE, LEGGINGS, BOOTS or ACCESSORY.");
      }
      return slot;
   }

   /** Reads a cosmetic-type name (a folder name or a setting). Singular or plural, any case; null when the name is not a cosmetic type. */
   public static AddonSlot tryParse(String raw) {
      if (raw == null || raw.isBlank()) {
         return null;
      }
      String value = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
      return switch (value) {
         case "HAT", "HATS", "HEAD", "HELMET", "HELMETS" -> HAT;
         case "BACKPACK", "BACKPACKS", "BACK", "BACKS", "BODY", "BODY_ITEM", "BODY_ITEMS" -> BACKPACK;
         case "BALLOON", "BALLOONS" -> BALLOON;
         case "OFFHAND", "OFFHANDS", "OFF_HAND", "OFF_HANDS", "HAND" -> OFFHAND;
         case "MAINHAND", "MAINHANDS", "MAIN_HAND", "MAIN_HANDS" -> MAINHAND;
         case "CHESTPLATE", "CHESTPLATES", "CHEST" -> CHESTPLATE;
         case "LEGGINGS", "LEGS" -> LEGGINGS;
         case "BOOTS", "BOOT" -> BOOTS;
         case "ACCESSORY", "ACCESSORIES" -> ACCESSORY;
         default -> null;
      };
   }
}
