# CosmeticSkin – To-do

## Open

- [ ] **Work beside GameUI without hiding GameUI's item icons** (found 2026-12-17)
  - **What happens:** with default config, CosmeticSkin sends its own resource pack on top of the server pack. That pack has `assets/minecraft/shaders/core/item.vsh` / `item.fsh`, which replace GameUI's item shader. Every GameUI `ITEM` element then draws nothing: cosmetics menu icons, quest icons, the demo screen's icons, and so on.
  - **Seen on:** `Desktop/work/26.3_clean` with a fresh CosmeticSkin 0.12.0 config, plus GameUI 0.0.35.1 and Nexo. On the old `Desktop/work/26.3` server it was fine: CosmeticSkin's pack went into `Nexo/pack/external_packs`, so GameUI could combine the shaders (its `cache/hosts/Nexo/26_3_plus/item.*`).
  - **Fix:** follow `GAMEUI_SHADER_PLAN.md` and register as a GameUI shader extension when GameUI is installed. At the very least, when GameUI is present, never send a separate pack with item shaders. Hand the pack to Nexo / ItemsAdder / Oraxen / GameUI's merge instead.
  - **Done when:** a fresh install (empty config) of CosmeticSkin, GameUI, Nexo and the Simple Game UI packs shows both the GameUI icons and the CosmeticSkin effects, with no manual config.
