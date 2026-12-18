# Sprite origin in the items atlas

The procedural skins draw in the model face's own UV space (0..1 across one 16 px cell). The item shader only receives `texCoord0`, which is a
position in the whole items atlas, so it has to know where the skin sprite starts.

Older builds assumed the sprite starts at the atlas origin (0, 0) and padded `skin_atlas.png` to 1024 rows so the stitcher would put it there.
That fails when another plugin registers its own copy of the texture: ItemsAdder 4.0.18 on Minecraft 26.2 lists `cosmeticskin:skin_atlas` and also
`ia:31` (same 256x1024 size, stitched at x=258) and points our model at the copy. Every UV was then 16.1 cells too far right. Symptom: skins that
only depend on texture offsets work, effects centred on the face (arcane runes, portal, ...) show a flat dark colour.

## How it works now

* `skin_atlas.png` gets one extra cell, the coordinate map (`COORD_CELL` in the shader, last cell after the skins and mark textures; cell 1 of the
  white placeholder atlas when no skin has a texture). Pixel (x, y) of the cell holds x and y: red = x low byte, green = y low byte, blue = high
  nibbles (x in bits 0-3, y in bits 4-7), alpha 255.
* `cskinLocalUv()` reads the map pixel at the same offset inside the map cell as the fragment has inside the model's cell. The pixel returns the
  fragment's own cell-local texel position, so `origin = floor(texCoord0 * size) - local` and `uv = (texCoord0 * size - origin) / CELL_W`.
  The result does not depend on where the sprite sits, and float rounding cancels because both parts use the same texel.
* If the map pixel is missing (alpha < 1) or outside the cell, the shader falls back to the old formula.

Requirement: the model's UVs must stay inside the first cell (the generated hat uses x 2..14 px, y 1..14 px).

Verified offline: map decoding and relocation maths (sprite at (0,0), (258,0), (257,333), (1000,1500)). Not verified in game before 0.5.3.
