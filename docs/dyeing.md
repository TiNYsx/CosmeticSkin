# Dyeing (0.8.0)

A model whose faces have a Blockbench **tint** (Face -> Tint) is *dyeable*. Only its plain texture variant can be dyed: the `default` skin, or when there is no
`default`, the first plain texture skin. Every effect variant (matrix, galaxy, ...) stays as it was and cannot be dyed.

## Why only the plain variant

The shader receives the texture number and the effect number of an item through the item's tint colour (`docs/stable-selectors.md`). A dye also arrives through the
tint colour, and a face has only one. So the dyeable variant is a separate, shader-free model:

- `<model>_dye.json` is generated next to the normal model. Its `#skin` faces point straight at the texture's own cell of the skin atlas (no selector needed),
  and only the faces that carried a tint get `tintindex 0`, so the dye colour multiplies exactly those faces.
- The item definition of the plain variant (`minecraft:items/<material>.json` entries, `cosmeticskin:addon/<key>` for MythicCosmetics, `cosmeticskin:generated/<id>_dye`
  for `/cosmeticskin give`) uses a `minecraft:dye` tint with default white, so an undyed item looks exactly like the texture.
- Effect variants keep the shader model and the shader-number tint.

## What you get

- Undyed: the texture as drawn. Dyed: the texture multiplied by the colour (a white texture takes the colour fully, which is why dyeable parts should be drawn light).
- The dyeable variant shows the **first animation frame** of its texture. Animation needs the shader.
- Dyeable variants work on Minecraft 26.1+ (item shaders/definitions). Below that the tint flag is ignored.

## How to dye

- `/cosmeticskin dye <#RRGGBB|reset> [player]` sets or clears the dyed colour of the item in the main hand (permission `cosmeticskin.dye`, default op).
- The colour is the item's standard `minecraft:dyed_color` component, so anything that sets it works: HMCCosmetics / CosmeticsCore / MythicCosmetics dye features
  that apply `dyed_color`, other plugins, commands such as `/data` or `/give` with the component.
- Vanilla crafting-table dyeing only accepts dyeable items (leather and the like); a cosmetic carried by an echo shard is not one. Use the command or a cosmetic plugin.

## Limits to know

- A dye colour whose blue value is exactly 254 (and red/green not 0 / 255) looks like a shader item to the shader. White dye (`F9FFFE`) is excluded on purpose;
  other colours can collide with about 1 in 256 odds, see `docs/limits.md` section 4.
- Faces of the shader texture with a tint were ignored before 0.8.0; models made for the old behaviour keep working, their tinted faces now simply become dyeable.
