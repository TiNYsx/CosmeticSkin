# Automatic mark from tint (0.9.0)

A mark (`<skin>_mark.png`, magenta pixels) tells the shader where effects may appear on a texture. Artists no longer have to draw one when the model already
has Blockbench **tints**: every `#skin` face with a Tint is treated as "effects go here".

## Models without any mark or skin property

A `.bbmodel` that has no `_mark` texture and no `cosmeticskin_skin` texture property but does have tinted faces is imported on its own: the texture used by most
tinted faces becomes the `default` skin, and every effect becomes a variant. (Before 0.10.3 such a file was refused with "nothing to shade".)

If a `.bbmodel` cannot be imported, its previous output stays in the pack, so an edit that breaks the import looks like "the change did nothing". `/cosmeticskin reload`
now lists those import errors in red; they are also in the console.

## Rules

- Applies to the `default` texture skin (else the first one) when it has **no** hand drawn `_mark.png`. A hand drawn mark always wins.
- The pixels covered by the tinted `#skin` faces become magenta. All effects of `effects.glsl` are then applied to those pixels only, the rest of the texture stays as drawn.
- The generated PNG is written to `plugins/CosmeticSkin/generated/auto-marks/` (never next to your sources) and removed again when the model no longer has tinted faces.
- Animated textures (vertical strips of square frames): the mask is repeated for every frame.
- A model without tints and without a mark behaves as before: effects paint the whole face.
- One tint therefore gives both: the `default` variant is dyeable (`docs/dyeing.md`) and the effect variants use the tinted area.

## Numbers

The generated mark does not add texture slots or effect numbers. Effect numbers belong to the effect (`docs/limits.md`), so the same effect used by many models uses one number.

## Warning you may see

`N texture pixel(s) are used by both tinted and untinted faces`: the same part of the PNG is used by a tinted and an untinted face, so the effect also shows on the untinted face.
Give the tinted faces their own area of the texture. `/cosmeticskin validate` prints this warning, and so does the server log on reload.
