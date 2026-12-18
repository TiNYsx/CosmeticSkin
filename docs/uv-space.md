# UV space of imported .bbmodel files

For a **Java Block/Item** project Blockbench keeps every face UV in the *project resolution* (`resolution` in the file, 16x16 by default).
A texture can still carry its own `uv_width` / `uv_height` (for example 128 on a 128 px PNG after it was converted from another format), but Blockbench
ignores it for this format. The importer did not, so a face that covers `6.25..7.6` of a 16 unit space was read as pixels 6..7 of 128: a tiny
patch of the PNG stretched over the whole face (the hat showed one flat lilac colour instead of its red band and mask).

Since 0.7.1 `BbModelImporter` divides by the project resolution for `java_block` models. Other formats keep using the per-texture size.
If a hat looks right in Blockbench but flat in game, compare the texture's `uv_width` with the project `resolution`.

Vertical strips of frames used as plain (non-shader) textures get a `.png.mcmeta` with the texture's frame time, so they animate instead of
being squashed over the face.

Dyeing: faces of a shader texture cannot also be dyed because the item's tint colour carries the shader numbers (see `docs/limits.md` section 4).
