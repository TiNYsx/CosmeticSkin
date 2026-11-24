# CosmeticSkin - recovery notes

Source recovered from `CosmeticSkin-0.3.3.jar` (kept locally in `reference/`, git-ignored)
by decompiling with Vineflower 1.11.1.

## What is exact vs. approximate
- Logic, fields, method names, string constants, config/plugin.yml/items.yml, example model: exact.
- Lost forever (not stored in bytecode): comments, Javadoc, local variable names, original formatting,
  some `switch`/lambda shapes. Expect to tidy these by hand.
- Build files are re-created (Gradle + paperweight + shadow). Dependency versions came from the jar's
  META-INF/maven files: sqlite-jdbc 3.53.1.0, HikariCP 7.0.2, mariadb-java-client 3.5.10.
- `PlaceholderAPI` version, paperweight version, and Paper dev-bundle version are guesses; adjust.

## Next steps
1. `./gradlew build` and fix whatever the decompiler left uncompilable.
2. Shader / auto-generation work (see ROADMAP.md).
