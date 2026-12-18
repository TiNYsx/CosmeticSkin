# pack.yml: settings for a pack without the Blockbench add-on

Put `.bbmodel` files in `plugins/CosmeticSkin/bbmodels/<pack>/`. Each pack folder can have its own `pack.yml`.
The first time a model is imported, CosmeticSkin adds an entry for it to `pack.yml` (the file is created when missing).
Edit the values; the plugin rebuilds when the file changes. Existing text in the file is never rewritten.

```yaml
defaults:                # optional, applies to every model in this folder
  permission: mypack.use

witch_hat:               # the .bbmodel file name without .bbmodel
  display-name: "Witch Hat"
  slot: HAT              # HAT, BACKPACK, BALLOON or OFFHAND
  permission: "mypack.witch_hat"   # empty = everyone
  variants: [gold, aurora]         # leave out for every skin and effect
  skins:                 # texture name -> shader skin id
    sparkle_tex: gold
```

| Key | Meaning | If missing |
|---|---|---|
| `id` | cosmetic id (lowercase letters, digits, `. _ -`) | file name |
| `display-name` | name players see | model name |
| `slot` | where it is worn | `HAT` |
| `permission` | permission needed | none |
| `variants` | skins and effects players can pick | all |
| `skins` | textures that become shader skins | none |

A type folder (`hats/`, `backpacks/`, see cosmetic-type-folders.md) decides the slot and wins over `slot:` here.

Order of priority for every value: the model's entry, then `defaults`, then the `"cosmeticskin"` block inside the `.bbmodel`
(written by the optional Blockbench add-on), then the built-in default.

## Shader skins without any setting

- A texture named `shader_<id>` (for example `shader_gold.png`) is the shader skin `<id>`.
- A texture named `<name>_mark.png` next to `<name>.png` marks where effects appear (magenta pixels).
- Or list the texture under `skins:` in `pack.yml`.

A broken `pack.yml` is reported as a warning and ignored; the file is not touched.
