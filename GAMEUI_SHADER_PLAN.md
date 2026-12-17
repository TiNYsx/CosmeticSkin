# Plan: make CosmeticSkin work beside GameUI (HexoGameUI)

Status: **plan only, not started.**

## Problem

CosmeticSkin draws its effects in `assets/minecraft/shaders/core/item.vsh` and `item.fsh`, written by `PackGenerator.java` at about line 358. GameUI ships the same two files, because its own item shader is what moves GameUI's ITEM elements onto the player's screen.

Only one copy of each file can win, and CosmeticSkin also sends its own pack on top of the server pack (`CosmeticSkinPlugin.sendPack`). So:

- **When CosmeticSkin wins** (what happens today): every GameUI ITEM element draws nothing, because the item stays at GameUI's far-away spawn point. That covers the cosmetics menu, the quest item icons and the shop's IN HAND slot.
- **When GameUI wins:** cosmetics lose their effects. GameUI logs "Nexo overrides item.vsh … GameUI could not combine it".

Seen on the test server `Desktop/work/26.3` with CosmeticSkin 0.12.0 and GameUI 0.0.35.1.

## Fix: register as a GameUI shader extension when GameUI is installed

GameUI lets another plugin add its own code inside GameUI's shaders. Docs: https://hexacoredev.hexacoredev.workers.dev/docs/hexogameui/api/shaders

| Hook | Use for CosmeticSkin |
|---|---|
| `itemVertexSource` → `bool ${ns}itemVertex()` | World and entity item vertices. Sees `Position`, `UV0`, `UV2`, `Color`, `Normal`. Return false unless it is a CosmeticSkin item. |
| `guiItemVertexSource` → `bool ${ns}guiItemVertex()` | Inventory and GUI item atlas. Writes `flat vec4 hexoItemFlat` for the fragment hook. |
| `itemFragmentSource` → `bool ${ns}itemFragment()` | Every item fragment, first. Check the effect code and return false fast, then run the effect and write `fragColor`. |
| `ShaderMark(Space.ITEM_COLOUR, lo, hi)` | Reserves the tint range that encodes effect ids (for example `0x0101FE` and up), so GameUI and other extensions don't clash with it. |

### Steps

1. **Soft dependency.** Add `softdepend: [GameUI]` to `plugin.yml` and a compile-only dependency on the GameUI API jar.
2. **New `addon/GameUiShaderBridge.java`**, created only when the GameUI plugin is enabled. In `onEnable`, before GameUI's first pack build on tick 1:
   - Build one `ShaderExtension` with `.id("cosmeticskin:effects")`, the hooks above and the `ITEM_COLOUR` mark.
   - Register it with `api.getShaderApi().register(this, ext)`.
   - If registration throws (code taken or bad snippet), log the reason and fall back to today's behaviour.
3. **Split the shader source.** Move the body of the current `VERTEX_26_3` and `FRAGMENT_*` into reusable GLSL parts: the effect library (`effects/*.glsl`, `_helpers.glsl`) and the decode step (tint → effect id).
   - Standalone mode wraps them in full `item.vsh`/`item.fsh`, exactly as now.
   - GameUI mode wraps them in the extension's entry functions. Every symbol must start with `${ns}`, and none of them may define `main`.
4. **Pack.** When the bridge registered:
   - Leave `shaders/core/item.vsh` and `item.fsh` out of CosmeticSkin's zip.
   - Keep the models, textures, `items/*.json` and atlas.
   - Keep the effect PNGs from `effects/` in the zip; the shader code goes to GameUI.
5. **Rebuild on change.** After `/cosmeticskin reload` or a new effect, register again: this replaces the old extension. GameUI only takes the change on its next pack build (`/hexo-ui reload` plus the host's pack reload). Tell the admin in chat.
6. **Version profiles.** GameUI ships overlays for 1.21.9, 26.1, 26.x and 26.3. The snippet must compile in every profile, so check what `VersionProfile` changes (`ITEM_26_3` etc.) and guard with `#ifdef` where the inputs differ.
7. **Config.** Add `compat.gameui-shader: auto|off`:
   - `auto`: use the bridge when GameUI is present.
   - `off`: always ship CosmeticSkin's own shaders.

## Checks before release

- In game: a hat from the CosmeticsCore menu, worn on the head and held in hand, shows its moving effect.
- The same hat as an ITEM element in a GameUI screen (`/uicosmetics`) shows the effect at the right place and size.
- Quest icons and the shop IN HAND slot still draw.
- The GameUI log no longer says "could not combine it" for `item.vsh`.
- Server without GameUI: nothing changes, and CosmeticSkin's own shaders ship.
- Test the same setups with Nexo, ItemsAdder and Oraxen, and with CosmeticsCore, HMCC and MythicCosmetics.

## After this lands (GameUI pack side)

In `darkmode-game-ui/tools/cosm_screens.py`, change the slot and DETAILS icons back from still pictures to `ITEM gameui_cosm:<id>`. The item definitions are already written to `GameUI/contents/pack_overlay`. Then each hat shows its real effect in the menu.
