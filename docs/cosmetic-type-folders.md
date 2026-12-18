# Cosmetic-type folders (`bbmodels/<type>/`)

Put a `.bbmodel` in a folder named after its cosmetic type and the folder decides the type. Before this, every model was a hat
unless its own `slot` setting said otherwise (the Blockbench plugin writes `HAT` into every model by default).

```
bbmodels/
  hats/crown.bbmodel                 -> HAT
  backpacks/wings.bbmodel            -> BACKPACK
  backpacks/spring/cape.bbmodel      -> BACKPACK, pack name "spring"
  boots/sneakers.bbmodel             -> BOOTS
  oldpack/something.bbmodel          -> not a type name: a pack, slot from the model's "slot" setting (default HAT)
```

- The folder beats the model's `slot` setting. A second level inside a type folder is the pack name; directly inside it the pack is `imported`.
- Names are case-insensitive, singular or plural: `hat/hats/helmet`, `backpack(s)/back(s)/body`, `balloon(s)`, `offhand(s)/off_hand`,
  `mainhand(s)`, `chestplate(s)/chest`, `leggings/legs`, `boots/boot`, `accessory/accessories`.
- Any other first-level folder is a pack as before (one level deep). A pack that already used a type name as its name becomes that type.

## What each provider can wear (`addon.provider`)

| Folder | HMCCosmetics | CosmeticsCore (CMC) | MythicCosmetics |
|---|---|---|---|
| hats | HELMET | HAT | HAT |
| backpacks | BACKPACK | BODY_ITEM | BACK |
| balloons | BALLOON | BALLOON | - |
| offhands | OFFHAND | - | OFFHAND |
| mainhands | MAINHAND | - | - |
| chestplates / leggings / boots | CHESTPLATE / LEGGINGS / BOOTS | - | CHESTPLATE / LEGGINGS / BOOTS |
| accessories | - | - | ACCESSORY |

`NONE` accepts every folder. A type folder the chosen provider cannot wear is **not counted**: its models are not imported and the console
says so once per rebuild, e.g. `[bbmodel] Folder 'balloons' is not counted: MythicCosmetics has no BALLOON cosmetic type. 1 model(s) in it were skipped.`

## Where the names come from
HMC slots: `CosmeticSlot` in HMCCosmeticsRemapped-2.9.2. CMC types: `CosmeticType` in CosmeticsCore 1.3.16 (the `*_ENTITY_*` types need
ItemsAdder/ModelEngine and are not offered). Mythic: `CosmeticType` in MythicCosmeticsPremium-5.14.0, which also has PET, MOUNT, SPRAY, EMOTE,
CHATCOLOR, SHOUTCOLOR, STICKER and EFFECT; those are not item-model cosmetics and have no folder.

## Not verified
Nothing here ran in a real provider. The importer logic was run on sample folders. Unconfirmed: that the item shader result looks right on
chestplate/leggings/boots/accessory cosmetics in MythicCosmetics or HMCCosmetics, and that HMC accepts `MAINHAND` for a custom-model item.

## Permissions (automatic)
Without a `permission` in the model, each exported item gets its own node, written to HMCCosmetics (`permission:`) and MythicCosmetics (`Permission:`):

- `<cosmetic>.<skin>` for every skin and effect, e.g. `crown.rainbow`
- `<cosmetic>.dye` for the dyeable skin, one node for every colour (the dye colour itself is not checked)

`<cosmetic>.*` in your permission plugin grants all of a cosmetic's skins. A `permission` set in the model (or in a hand-written `items.yml`)
is still used as is, shared by all its variants. CosmeticsCore: CosmeticSkin does not write permissions for it, so nothing changes there.

## HMCCosmetics dye menu
For `addon.provider: HMC`, the dyeable skin (the one that also gets `<cosmetic>.dye`) is written with `dyeable: true`, so HMCC's own dye menu works
on it: HMCC sets the `dyed_color` component on any item (no leather check; read from HibiscusCommons 0.9.3 `NMSUtils.setColor`), and the dye skin's
item definition reads that colour. Effect skins are never `dyeable`; their shader numbers are constant tints and ignore `dyed_color`.
Not verified in game: that HMCC applies the colour to the item worn in the HELMET slot, not only to the item in the menu.

## Default folders
On every start the plugin creates `bbmodels/` with one folder per type the configured provider can wear (all types for `NONE`) and a
`README.txt`, whether or not `addon.enabled` is on. Nothing is ever deleted or renamed, so folders of a provider you switched away from stay.
