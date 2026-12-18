package dev.tinysx.cosmeticskin.addon.provider;

import dev.tinysx.cosmeticskin.addon.AddonEntry;
import dev.tinysx.cosmeticskin.addon.AddonSlot;
import dev.tinysx.cosmeticskin.addon.BbModelImporter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** CosmeticsCore: plugins/CosmeticsCore/cosmetics/<pack>/<type>.yml, items referenced as MATERIAL:customModelData. */
public final class CosmeticsCoreAdapter implements ProviderAdapter {
   static final String PACK_FOLDER = "cosmeticskin";
   private static final Map<AddonSlot, String> FILES = Map.of(
      AddonSlot.HAT, "hats.yml", AddonSlot.BACKPACK, "body.yml", AddonSlot.BALLOON, "balloon.yml"
   );

   @Override
   public String pluginName() {
      return "CosmeticsCore";
   }

   @Override
   public boolean supports(AddonSlot slot) {
      return slot.cosmeticsCoreType() != null;
   }

   @Override
   public String defaultReloadCommand() {
      return "cosmeticsconfig cosmetics reload";
   }

   @Override
   public List<String> write(Path pluginsDirectory, List<AddonEntry> entries) throws IOException {
      Path directory = pluginsDirectory.resolve("CosmeticsCore").resolve("cosmetics").resolve(PACK_FOLDER);
      List<String> warnings = new ArrayList<>();
      Map<AddonSlot, StringBuilder> perFile = new LinkedHashMap<>();
      for (AddonEntry entry : entries) {
         if (entry.slot().cosmeticsCoreType() == null) {
            warnings.add("CosmeticsCore has no " + entry.slot() + " cosmetic type; '" + entry.key() + "' was skipped.");
            continue;
         }
         StringBuilder yaml = perFile.computeIfAbsent(
            entry.slot(), slot -> new StringBuilder(GENERATED_MARKER).append(" - edit the .bbmodel files, not this file.\ncosmetics:\n")
         );
         String item = entry.material() + ":" + entry.cmd();
         yaml.append("  ").append(entry.key()).append(":\n");
         yaml.append("    display_name: ").append(BbModelImporter.quote(entry.displayName())).append('\n');
         yaml.append("    enabled: true\n");
         yaml.append("    type: ").append(entry.slot().cosmeticsCoreType()).append('\n');
         yaml.append("    model:\n");
         yaml.append("      gui: ").append(item).append('\n');
         yaml.append("      wear: ").append(item).append('\n');
         if (entry.slot() == AddonSlot.BACKPACK) {
            yaml.append("      normal_2: ").append(item).append('\n');
            if (entry.hasSelf()) {
               // wearer-only model that stays out of the wearer's own view (self = clients <= 1.20.1, self_2 = newer)
               String selfItem = entry.material() + ":" + entry.selfCmd();
               yaml.append("      self: ").append(selfItem).append('\n');
               yaml.append("      self_2: ").append(selfItem).append('\n');
            }
         }
         yaml.append("    dye:\n      enabled: false\n");
         if (entry.slot() == AddonSlot.BALLOON) {
            yaml.append("    balloon:\n      leash: true\n");
         }
      }
      for (Map.Entry<AddonSlot, String> file : FILES.entrySet()) {
         StringBuilder content = perFile.get(file.getKey());
         if (content == null) {
            ProviderAdapter.deleteGenerated(directory.resolve(file.getValue()));
         } else {
            ProviderAdapter.writeGenerated(directory.resolve(file.getValue()), content.toString());
         }
      }
      return warnings;
   }
}
