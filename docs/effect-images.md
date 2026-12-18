# Pictures for effects

An effect can use a picture, for example a logo, a pattern or a detailed texture. Put the `.png` next to the `.glsl` file in
`plugins/CosmeticSkin/effects/` (sub folders up to 3 levels are read), run `/cosmeticskin reload`, and call it from the effect:

```glsl
// effects/gold_logo.glsl  +  effects/gold_logo_img1.png
vec3 gold_logo(vec2 uv, float time) {
  vec4 logo = image_gold_logo_img1(uv);              // uv 0..1, top left is (0,0)
  return mix(vec3(0.1, 0.05, 0.0), logo.rgb, logo.a);
}
```

The Effect Maker's **Download** gives a zip with the `.glsl` and every picture it needs; unzip it into the `effects` folder.

## What you get

| In GLSL | Meaning |
|---|---|
| `vec4 image_<name>(vec2 uv)` | colour and alpha of `<name>.png` at `uv` (0..1 across the picture). Outside 0..1 the edge pixel repeats. |
| `vec2 image_<name>_size()` | the picture's size in pixels |

`<name>` is the file name without `.png`: lowercase letters, digits and `_`, starting with a letter. It must be unique across the folder.
Move, scale, rotate or repeat the picture by changing the `uv` you pass in.

## Rules

- Any size up to 4096 x 4096 px (no power of two needed). At most 64 pictures, each at most 64 MiB.
- A picture nobody calls is left out of the pack (the console says so), so keeping spare PNGs in the folder costs nothing.
- Calling `image_x()` without `x.png` stops the reload with a message naming the picture; defining your own `image_x` function while `x.png` exists does too.
- The pictures live in the cosmetic skin atlas below the skin cells. Together with the skins the atlas may not exceed 16384 x 16384 px.
  Memory use is about 4 bytes per pixel, plus mipmaps: two 2048 x 2048 pictures make a 2048 x 4096 atlas, roughly 45 MB of video memory for every player.
  Prefer one picture of the size you really need.
- Pictures are sampled smoothly and averaged over the screen pixel, so a 2K picture on a small item does not shimmer. It costs more than a plain texture:
  use big pictures only on effects that need them.
- Changing a picture changes the pack hash, so players download the new pack on the next reload, like any other change.

## How it works

`PackGenerator.layoutImages` packs the pictures in rows below the skin cells (widest first by height); `imageHelpers` writes `image_<name>` into the
item shader. The sprite can sit anywhere in the items atlas, so the helper finds the sprite origin from the coordinate cell, the same way `cskinLocalUv` does
(`docs/sprite-origin.md`), then reads texels with `texelFetch` at mip 0 (no bleeding from neighbours). Not verified in a real client yet: the GLSL was
compiled and rendered with an offscreen GL context against the generated atlas, including a shifted sprite origin.
