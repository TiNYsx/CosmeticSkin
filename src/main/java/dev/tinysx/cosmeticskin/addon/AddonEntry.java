package dev.tinysx.cosmeticskin.addon;

/**
 * One equippable variant (cosmetic + skin) that a provider plugin can hand out.
 *
 * @param key         unique config key used in the provider's yml (bare cosmetic id for the first variant)
 * @param cosmeticId  CosmeticSkin cosmetic id
 * @param skinId      CosmeticSkin skin id (texture skin or procedural effect)
 * @param material    vanilla material the provider gives the player
 * @param cmd         custom model data the provider sets; our item definition dispatches on it
 * @param dyeable     this is the skin that takes a dye colour (the item reads {@code dyed_color}); effect skins never are
 * @param selfCmd     custom model data of the wearer-only "self" model (CosmeticsCore backpacks), or {@link #NO_SELF}
 */
public record AddonEntry(
   String key, String cosmeticId, String skinId, String displayName, AddonSlot slot, String material, int cmd, String permission, int selfCmd, boolean dyeable
) {
   public static final int NO_SELF = -1;

   /** Item model id for providers that set {@code item_model}; the pack ships a definition with this id (see PackGenerator). */
   public String itemModel() {
      return "cosmeticskin:addon/" + this.key.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_./-]", "_");
   }

   public boolean hasSelf() {
      return this.selfCmd >= 0;
   }
}
