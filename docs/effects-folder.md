# Effects folder (0.10.0)

Put effects in `plugins/CosmeticSkin/effects/` instead of editing one big file. One `.glsl` file can hold one or several effect functions. Drop the file in,
run `/cosmeticskin reload`, and the effect becomes a variant of **every** cosmetic (same as the effects in `effects.glsl`).

```glsl
// effects/my_sparkle.glsl
vec3 my_sparkle(vec2 uv, float time) { ... }          // paints the whole face, or only the marked/tinted pixels
vec4 my_tint_pulse(vec4 base, vec2 uv, float time) { ... }  // filter: recolours the texture pixel
```

New installs (0.10.2+) get the bundled effects as one clean file per effect in this folder, plus `_helpers.glsl`; there is no `effects.glsl` any more. Existing installs keep theirs until `/cosmeticskin effects split` is run.

## Rules

- Effects can use pictures (`.png` next to the `.glsl`): see `docs/effect-images.md`.

- The function name is the effect id. It must be unique across all files, `effects.glsl` and the effects generated from `.bbmodel` files. A duplicate stops the
  reload and the message names both files.
- Files whose name starts with `_` are read first. Put helper functions that several effect files use there (for example `_helpers.glsl`).
- A file not ending in `.glsl` is ignored: rename `my_sparkle.glsl` to `my_sparkle.glsl.off` to switch it off, back to bring it on.
- Sub folders up to 3 levels deep are read, so effects can be grouped (`effects/space/galaxy.glsl`). At most 300 files; each file at most 512 KiB.
- The same restrictions as before: no `#version`, `#moj_import`, `uniform`, `layout`, `main` or sampler declarations.
- `effects.glsl` in the plugin folder is still read (before the folder), so existing servers keep working without changes. You can move its functions into the
  folder one by one; just remove them from `effects.glsl` so they are not declared twice.

## Moving an existing effects.glsl: `/cosmeticskin effects split`

Moves every effect function of `effects.glsl` into its own file `effects/<id>.glsl` (permission `cosmeticskin.reload`), then asks for a `/cosmeticskin reload`.

- Helper functions and constants that are not effects (for example `rotate2`, `spectrum`) go to `effects/_helpers.glsl`, which is read first.
- Effects that call each other stay together in one file.
- The header comment of `effects.glsl` is not copied; comments directly above a function are.
- Nothing is changed unless the result loads with exactly the same effect list and the same amount of code, and no file in `effects/` would be overwritten.
- The old file is kept as `effects.glsl.bak` (`.bak1`, `.bak2`... when one exists). Delete it once you are happy.
- Effect numbers do not change, so items already given out keep working.

## Numbers

An effect keeps its number as long as its function name stays, wherever the function is stored (`docs/stable-selectors.md`). Moving a function from
`effects.glsl` into a file, or renaming a file, changes nothing for items already given out. The effect limit is the same 253 for all files together (`docs/limits.md`).
