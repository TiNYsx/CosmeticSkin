# MythicCosmetics provider (`addon.provider: MYTHIC`)

Read from `MythicCosmeticsPremium-5.14.0` (plugin.yml `MythicCosmetics`, depends on MythicMobs). Everything below comes from
reading the jar's bytecode (`javap`), not from the wiki and not from running it.

## How the plugin works (relevant parts)
- Cosmetics are MythicMobs **pack** files: `plugins/MythicMobs/packs/<pack>/cosmetics/*.yml` plus `packinfo.yml`
  (the bundled `ExamplePack_Cosmetics` has the same layout). We write the pack `CosmeticSkin`.
- Per cosmetic: `Type` (HAT, BACK, OFFHAND, ACCESSORY, PET, ...), `Material`, `Model`, `Display`, `Permission`.
  Default permission when omitted: `mythiccosmetics.cosmetic.<type>.<id>`.
- **No custom_model_data anywhere in the plugin.** `Model: 'ns:path'` is set as the `item_model` data component
  (`AbstractCosmetic.applyConfiguredModel`); without a `:` the namespace is `minecraft`. Crucible is only needed
  for `Generation:`, which we do not use. `Item:` only accepts `nexo:<id>` or a MythicMobs item id.
- Hats go on the head from the cosmetic item; backs use a display entity (`Renderer: DISPLAY`); offhands use the offhand slot.
  There is no balloon type.

## What CosmeticSkin does
- `MythicCosmeticsAdapter` writes `MythicMobs/packs/CosmeticSkin/` (`packinfo.yml`, `cosmetics/cosmeticskin.yml`), both carrying the
  GENERATED marker so hand-written files are never overwritten.
- `Model:` = `AddonEntry.itemModel()` = `cosmeticskin:addon/<key>`. The pack ships `assets/cosmeticskin/items/addon/<key>.json`
  (one definition per entry, with the shader selector tint) only when the provider is MYTHIC (`AddonPackRequest.perEntryModels`),
  so other providers' packs are byte-identical to before. The custom_model_data dispatch is still written (harmless, unused).
- Balloon cosmetics are skipped with a warning. CMC-style self backpack models are not used.
- Pre-1.21.4 pack formats have no item definitions; per-entry models are not written there (item_model needs 1.21.2+ anyway).
- Reload command: `mythiccosmetics reload` (override with `addon.provider-reload-command`).

## Not verified
Nothing here has run against a real MythicCosmetics. Unconfirmed: that `mythiccosmetics reload` rescans the MythicMobs pack
folder (otherwise use `/mm reload`), that `Renderer: DISPLAY` plus default offsets place backpacks well, and the shader result in game.
