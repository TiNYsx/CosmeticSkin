# Limits of CosmeticSkin

Read this before you plan a large cosmetic catalogue. These limits come from how Minecraft's item shader receives information; they are not
bugs and a plugin update cannot remove them completely. Numbers below apply to versions 0.7.0 and newer.

## 1. Texture and effect numbers (the main limit)

The shader learns *what to draw* from the tint colour of the item, which has three bytes: `red = texture number + 1`, `green = effect number + 1`
and `blue = 254` (a marker that tells our items from normal tinted items such as dyed armor). One byte can hold 255 values, so:

| What | Limit | What uses one |
|---|---|---|
| **Textures** | **255** | one per distinct skin PNG (an animated PNG is still one; every `.bbmodel` with a `_mark` pair uses one) |
| **Effects** | **253** | one per shader effect in `effects.glsl` and the `effects/` folder (shared by all models) |

- Effects are **combined** with textures freely: 100 models x 31 effects need 100 + 31 numbers, not 3100, and the player can wear any of the 3100 combinations.
- Numbers are permanent (see `docs/stable-selectors.md`). Removing a model does not free its number until the space runs out; then the oldest unused numbers are reused.
- Versions up to 0.6.x had **255 numbers in total** for textures and effects together; every model with effects used up to 32 of them. Server owners hit the limit after about 8 models.
- If you need more than 255 different textures, the tint would have to carry a bigger number. That is possible (the blue byte could extend the texture number) but not done today.

## 2. Size of the texture atlas

All textures live in one image. Every cell has the size of the **largest** skin (width) and the **tallest** one (height, animated skins are tall strips).
Minecraft/GPUs allow at most 16384 x 16384 pixels, the atlas is 16 cells wide:

- the widest skin may be at most **1024 px** (16 x 1024 = 16384),
- `rows x tallest skin <= 16384`, so with 255 textures (16 rows) the tallest skin may be 1024 px; with 64 textures (4 rows) up to 4096 px.

Mixing one 1024 px texture into a catalogue of 16 px skins enlarges every cell. Keep skins at a similar size. When the limit is hit the pack build fails with
a message that names the size.

## 3. Items given with `/cosmeticskin give`

- The numbers are written into the item. They stay valid as long as `selector-slots.properties` is kept. Never delete it, and back it up together with `addon-cmd.properties`.
- Items given with versions before 0.7.0 use an older format and have to be given again once.
- `/cosmeticskin give` needs Minecraft 26.1 or newer. Older versions hand items out through HMCCosmetics / CosmeticsCore / MythicCosmetics.

## 4. Colour marker side effect

Because our items are recognised by `blue = 254` (plus non-zero red and green below 255), a **normal item with exactly that blue value in its tint** is treated as a
CosmeticSkin item and shows a wrong picture. For a random colour this is about 1 in 256 (0.4 %). Vanilla dyes are far less random: of the 16 dye colours only white
(`F9FFFE`, blue = 254) has the blue value, and it is excluded on purpose (green 255 is never used, which is why there are 253 effects, not 254). Mixed dyes and custom
potion or armor colours can still land on it by chance; if a non-cosmetic item ever shows a cosmetic texture, change its colour by one step.

## 5. Shader and GPU

- The effects are real GLSL code that runs for every pixel of every such item. Many heavy effects on many players in view cost frame rate on weak GPUs.
- Effects need the item shader (Minecraft 26.1+). On older versions procedural and filter effects are skipped and only plain texture skins work.
- The shader tables are constant arrays; 255 textures and 253 effects stay far below what drivers accept.

## 6. Things that are *not* limited by CosmeticSkin

- Custom-model-data numbers for provider items (own range starting at `addon.cmd-start`, 7,700,000 by default; roughly 2 per skin, never reused).
- Number of players or items: the numbers belong to the pack, not to a player.
