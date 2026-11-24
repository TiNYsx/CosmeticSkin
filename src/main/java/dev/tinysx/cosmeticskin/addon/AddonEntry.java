package dev.tinysx.cosmeticskin.addon;

/**
 * One equippable variant (cosmetic + skin) that a provider plugin can hand out.
 *
 * @param key         unique config key used in the provider's yml (bare cosmetic id for the first variant)
 * @param cosmeticId  CosmeticSkin cosmetic id
 * @param skinId      CosmeticSkin skin id (texture skin or procedural effect)
 * @param material    vanilla material the provider gives the player
 * @param cmd         custom model data the provider sets; our item definition dispatches on it
 */
public record AddonEntry(
   String key, String cosmeticId, String skinId, String displayName, AddonSlot slot, String material, int cmd, String permission
) {
}
