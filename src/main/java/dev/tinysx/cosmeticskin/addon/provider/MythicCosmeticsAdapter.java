package dev.tinysx.cosmeticskin.addon.provider;

import dev.tinysx.cosmeticskin.addon.AddonEntry;
import dev.tinysx.cosmeticskin.addon.AddonSlot;
import dev.tinysx.cosmeticskin.addon.BbModelImporter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * MythicCosmetics: a MythicMobs pack, plugins/MythicMobs/packs/CosmeticSkin/{packinfo.yml,cosmetics/*.yml}.
 * The plugin has no custom_model_data support; {@code Model: <namespace:id>} becomes the item's item_model component, so the resource
 * pack carries one item definition per entry (AddonEntry#itemModel). Details and verification status: docs/mythiccosmetics.md.
 */
public final class MythicCosmeticsAdapter implements ProviderAdapter {
   static final String PACK_FOLDER = "CosmeticSkin";
   static final String FILE = "cosmeticskin.yml";

   @Override
   public String pluginName() {
      return "MythicCosmetics";
   }

   @Override
   public boolean supports(AddonSlot slot) {
      return slot.mythicType() != null;
   }

   @Override
   public String defaultReloadCommand() {
      return "mythiccosmetics reload";
   }

   @Override
   public List<String> write(Path pluginsDirectory, List<AddonEntry> entries) throws IOException {
      Path pack = pluginsDirectory.resolve("MythicMobs").resolve("packs").resolve(PACK_FOLDER);
      List<String> warnings = new ArrayList<>();
      StringBuilder yaml = new StringBuilder(GENERATED_MARKER).append(" - edit the .bbmodel files, not this file.\n");
      int written = 0;
      for (AddonEntry entry : entries) {
         String type = entry.slot().mythicType();
         if (type == null) {
            warnings.add("MythicCosmetics has no " + entry.slot() + " cosmetic type; '" + entry.key() + "' was skipped.");
            continue;
         }
         yaml.append(entry.key()).append(":\n");
         yaml.append("  Type: ").append(type).append('\n');
         yaml.append("  Material: ").append(entry.material()).append('\n');
         yaml.append("  Model: ").append(BbModelImporter.quote(entry.itemModel())).append('\n');
         yaml.append("  Display: ").append(BbModelImporter.quote(entry.displayName())).append('\n');
         if (!entry.permission().isEmpty()) {
            yaml.append("  Permission: ").append(BbModelImporter.quote(entry.permission())).append('\n');
         }
         if (entry.slot() == AddonSlot.BACKPACK) {
            yaml.append("  Renderer: DISPLAY\n");
         }
         written++;
      }
      Path cosmetics = pack.resolve("cosmetics").resolve(FILE);
      if (written == 0) {
         ProviderAdapter.deleteGenerated(cosmetics);
         ProviderAdapter.deleteGenerated(pack.resolve("packinfo.yml"));
      } else {
         ProviderAdapter.writeGenerated(pack.resolve("packinfo.yml"),
            GENERATED_MARKER + " - MythicMobs pack that holds the cosmetics CosmeticSkin exports.\nName: " + PACK_FOLDER
               + "\nDescription: []\nAuthor: CosmeticSkin\nVersion: 1.0.0\nIcon: CHEST\n");
         ProviderAdapter.writeGenerated(cosmetics, yaml.toString());
      }
      return warnings;
   }
}
