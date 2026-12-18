# Stable shader numbers (0.6.3, reworked in 0.7.0)

Every item that uses the shader carries two numbers in its tint colour `(texture+1, effect+1, 254)`:
a **texture number** (which cell of the skin atlas to draw) and an **effect number** (0 = none, otherwise which shader effect runs on it).
`/cosmeticskin give` writes them into the item itself, so they must never change while players own the item.

## What went wrong before

Up to 0.6.2 a single number was the skin's position in an alphabetical list. Adding one cosmetic shifted the number of every later skin,
so items players already owned pointed at the wrong atlas cell (garbled texture) while freshly given items looked fine.

## How it works now

`plugins/CosmeticSkin/selector-slots.properties` stores `tex:<cosmetic>/<skin>` (texture numbers) and `fx:`/`fl:`/`fk:<effect>` (effect numbers)
and a key keeps its number forever. New keys get the lowest unused number of their own kind. A removed texture or effect keeps its number
reserved and its atlas cell stays empty, so nothing else moves.

- The two numbers are independent. A model with 31 effects uses **1 texture number**, and each effect uses **1 effect number shared by every model**. Adding a model or an effect never costs a number per combination.
- A first run numbers everything sequentially.
- When a kind runs out of numbers, numbers of keys that no longer exist are recycled (lowest first). If nothing can be recycled the reload fails with a message that points to `docs/limits.md`.
- Deleting a line (or the file) renumbers that key; items carrying the old number then show something else.
- Provider items (HMCCosmetics, CosmeticsCore, MythicCosmetics) were never affected: their numbers live in the pack, keyed by the stable custom-model-data in `addon-cmd.properties`.
- Items given with 0.6.x (one-number format) cannot be repaired. Give them again once after updating to 0.7.0.

Code: `SelectorSlots`, `CosmeticRegistry.tint`, `PackGenerator.layoutSlots`, shader tables `EFFECT_KIND` / `EFFECT_INDEX` / `FRAME_COUNTS` / `MASK_CELL`.
