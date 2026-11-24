package dev.tinysx.cosmeticskin.addon.provider;

import dev.tinysx.cosmeticskin.addon.AddonEntry;
import dev.tinysx.cosmeticskin.addon.AddonSlot;
import dev.tinysx.cosmeticskin.addon.BbModelImporter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** HMCCosmetics: plugins/HMCCosmetics/cosmetics/*.yml, every file in that folder is loaded. */
public final class HmcCosmeticsAdapter implements ProviderAdapter {
   static final String FILE = "cosmeticskin.yml";

   @Override
   public String pluginName() {
      return "HMCCosmetics";
   }

   @Override
   public String defaultReloadCommand() {
      return "cosmetic reload";
   }

   @Override
   public List<String> write(Path pluginsDirectory, List<AddonEntry> entries) throws IOException {
      Path file = pluginsDirectory.resolve("HMCCosmetics").resolve("cosmetics").resolve(FILE);
      StringBuilder yaml = new StringBuilder(GENERATED_MARKER).append(" - edit the .bbmodel files, not this file.\n");
      for (AddonEntry entry : entries) {
         String permission = entry.permission().isEmpty() ? "hmccosmetics." + entry.key() : entry.permission();
         yaml.append(entry.key()).append(":\n");
         yaml.append("  slot: ").append(entry.slot().hmcSlot()).append('\n');
         yaml.append("  permission: ").append(BbModelImporter.quote(permission)).append('\n');
         appendItem(yaml, "item", entry);
         if (entry.slot() == AddonSlot.BACKPACK) {
            appendItem(yaml, "firstperson-item", entry);
         }
      }
      ProviderAdapter.writeGenerated(file, yaml.toString());
      return List.of();
   }

   private static void appendItem(StringBuilder yaml, String key, AddonEntry entry) {
      yaml.append("  ").append(key).append(":\n");
      yaml.append("    material: ").append(entry.material()).append('\n');
      yaml.append("    model-data: ").append(entry.cmd()).append('\n');
      yaml.append("    name: ").append(BbModelImporter.quote(entry.displayName())).append('\n');
      yaml.append("    amount: 1\n");
   }
}
