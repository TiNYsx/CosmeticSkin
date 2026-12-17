# CosmeticSkin cosmic title pack

Purple cosmic colors, restrained glass reflections and a Minecraft-style top hat showing several skin variants. The title contains only the hat and plugin name.

The lettering uses the same corrected bitmap alphabet, 5x scale and one-pixel downward shadow as GameUIBridge and WelcomeAds. Main capitals are 35px tall. Every banner is 1000 x 170px, with the title lettering at y=101 and section headings at y=67. CosmeticSkin's uppercase S was drawn to match that alphabet.

## Upload files

| File | Dimensions | Purpose |
| --- | --- | --- |
| `banner.png` | 1000 x 170 | CosmeticSkin title and icon |
| `information.png` | 1000 x 170 | Information |
| `functions.png` | 1000 x 170 | Functions |
| `compatibility.png` | 1000 x 170 | Compatibility |
| `installation.png` | 1000 x 170 | Installation & Commands |
| `end.png` | 1000 x 170 | Thank you |
| `icon_96.png` | 96 x 96 | Spigot resource icon |
| `icon_512.png` | 512 x 512 | Larger resource icon |
| `icon_transparent_512.png` | 512 x 512 | Transparent symbol for other backgrounds |

`preview.png` is a contact sheet for reviewing the pack; upload the individual files above to the resource page.

## Publishing

Suggested title: **CosmeticSkin | Texture Skins & Shader Effects for Cosmetics**

Suggested short description: **Texture and shader variants for HMCCosmetics and CosmeticsCore models.**

[SPIGOT.bbcode](../SPIGOT.bbcode) is a matching description draft. It references raw GitHub image URLs under `TiNYsx/CosmeticSkin/main/docs/spigot/`. Those URLs become available after these files are committed and pushed to that branch. Alternatively, upload the six banners to Spigot and replace the six `[IMG]` URLs with the resulting attachment URLs. This task does not push the repository or update the Spigot page.

The copy follows the current repository rather than the removed standalone wardrobe. It describes CosmeticSkin as an add-on and distinguishes texture skins on older Minecraft versions from shader effects on 26.1+. The README documents server verification on Paper 1.21.11 and pending client/provider testing; the draft includes that limit instead of presenting the full version range as client-tested.

## Palette and editable source

- Cosmic background: `#180F29`, shaded toward deep violet.
- Text: pale lilac from `#F5ECFF` to `#D1BBF3`.
- Text shadow: `#69418E`.
- Hat: dominant cosmic purple, with teal/cyan, rose/magenta and amber/gold skin panels.
- Glass highlights: pale lilac and cyan across the hat's angular faces.

Background glow is quiet; the diagonal reflections, stars and text edges stay on a square pixel grid. The hat uses polished voxel geometry and softly rendered material highlights. Its continuous shape shows one wearable cosmetic model with several texture/shader variants applied to different panels, inspired by the multi-color idea in the user's Prism Launcher reference.

The built-in ImageGen tool created the transparent [hat master](source/hat-master.png), followed by a geometry edit to straighten the crown, band and brim and align the major diagonal edges near 30 degrees. The renderer places the same hat in the banner and every icon export, preserving its alpha and fitting it to each layout. The native bitmap lettering and glass backgrounds remain editable. The original generation prompt is in [source/imagegen-prompt.txt](source/imagegen-prompt.txt), and the geometry-edit prompt is in [source/geometry-edit-prompt.txt](source/geometry-edit-prompt.txt).

Rebuild with Python and Pillow:

```powershell
py -3.14 docs/spigot/source/render.py
```

Another Python interpreter with Pillow works too. [source/lettering.json](source/lettering.json) contains the bitmap glyphs, so the renderer needs no installed fonts. [source/render.py](source/render.py) controls the palette, symbol, background and exports. The original GameUIBridge and WelcomeAds files were not modified.
