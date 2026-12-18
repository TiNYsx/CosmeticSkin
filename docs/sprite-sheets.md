# Sprite-sheet textures in .bbmodel files

A texture that is a vertical strip of square frames (height = width x frames, power of two, e.g. 64x512 = 8 frames) is an animation.
Blockbench's UV space (`uv_width` x `uv_height`) covers ONE frame, so face UVs must be measured against the first frame, not the strip.

* `_mark` method (`<name>.png` + `<name>_mark.png`): `BbModelImporter` used to treat the whole strip as one picture, so every face stretched over
  all frames ("long texture"). A strip now stays a strip (it becomes the `default` skin, `frametime` from the texture's `frame_time`) and the face
  UVs map to frame 0; the shader steps through the frames. Limit: a sprite sheet must be the only marked texture in its model.
* The mark texture must have the same size and frame layout; the shader reads the mark of the CURRENT frame (`PackGenerator.applyFilterHook`).
* Plain animated skin textures (`cosmeticskin_skin`) already worked; unchanged.

Checked offline with the real `wing_eye.bbmodel` (64x512, frame_time 3): face UVs cover one 64 px frame, FRAME_COUNTS = 8, FRAME_TIMES = 3 for 26.2 and 26.3.
Not verified in game.
