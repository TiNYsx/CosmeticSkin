package dev.tinysx.cosmeticskin.addon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Settings an artist writes in {@code bbmodels/<pack>/pack.yml}, so a plain {@code .bbmodel} needs no Blockbench add-on.
 * Each top-level key is a model file name without {@code .bbmodel}; the optional {@code defaults} key applies to every model
 * in the pack that does not set the value itself. Values here win over the {@code "cosmeticskin"} block inside a .bbmodel.
 * Format and examples: docs/pack-yml.md.
 */
final class PackConfig {
   static final String FILE_NAME = "pack.yml";
   static final String DEFAULTS = "defaults";

   /** One model's settings after merging {@code defaults}; every field is null/empty when the file does not set it. */
   record Entry(String id, String displayName, String slot, String permission, List<String> variants, Map<String, String> skins) {
      static final Entry EMPTY = new Entry(null, null, null, null, List.of(), Map.of());
   }

   private final YamlConfiguration yaml;
   private final boolean unreadable;

   private PackConfig(YamlConfiguration yaml, boolean unreadable) {
      this.yaml = yaml;
      this.unreadable = unreadable;
   }

   static PackConfig load(Path file, List<String> warnings) {
      if (!Files.isRegularFile(file)) {
         return new PackConfig(new YamlConfiguration(), false);
      }
      YamlConfiguration yaml = new YamlConfiguration();
      try {
         yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
      } catch (Exception exception) {
         warnings.add(file.getParent().getFileName() + "/" + FILE_NAME + " could not be read (" + exception.getMessage() + "); its settings were ignored.");
         return new PackConfig(new YamlConfiguration(), true);
      }
      return new PackConfig(yaml, false);
   }

   boolean hasEntry(String stem) {
      return this.yaml.isConfigurationSection(stem);
   }

   Entry entry(String stem) {
      ConfigurationSection own = this.yaml.getConfigurationSection(stem);
      ConfigurationSection defaults = this.yaml.getConfigurationSection(DEFAULTS);
      if (own == null && defaults == null) {
         return Entry.EMPTY;
      }
      Map<String, String> skins = new HashMap<>();
      collectSkins(defaults, skins);
      collectSkins(own, skins);
      List<String> variants = list(own, "variants");
      if (variants.isEmpty()) {
         variants = list(defaults, "variants");
      }
      return new Entry(
         text(own, null, "id"), text(own, defaults, "display-name"), text(own, defaults, "slot"), text(own, defaults, "permission"), variants, skins
      );
   }

   private static void collectSkins(ConfigurationSection section, Map<String, String> out) {
      ConfigurationSection skins = section == null ? null : section.getConfigurationSection("skins");
      if (skins != null) {
         for (String texture : skins.getKeys(false)) {
            String value = skins.getString(texture);
            if (value != null && !value.isBlank()) {
               out.put(texture.toLowerCase(Locale.ROOT), value);
            }
         }
      }
   }

   private static String text(ConfigurationSection own, ConfigurationSection defaults, String key) {
      if (own != null && own.contains(key)) {
         return own.getString(key);
      }
      if (defaults != null && defaults.contains(key)) {
         return defaults.getString(key);
      }
      return null;
   }

   private static List<String> list(ConfigurationSection section, String key) {
      return section == null ? List.of() : section.getStringList(key).stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
   }

   /**
    * Appends a starter entry (the values the importer actually used) for every imported model that pack.yml does not mention yet,
    * so the artist only has to edit values. Creates the file with a short guide when it does not exist. Existing text is never changed.
    */
   static void writeStarter(Path file, PackConfig current, List<BbModelImporter.ImportedCosmetic> models, List<String> warnings) {
      if (current.unreadable) {
         return; // never append to a file we could not parse
      }
      List<BbModelImporter.ImportedCosmetic> missing = new ArrayList<>();
      for (BbModelImporter.ImportedCosmetic model : models) {
         if (!current.hasEntry(stem(model))) {
            missing.add(model);
         }
      }
      if (missing.isEmpty()) {
         return;
      }
      StringBuilder out = new StringBuilder();
      if (!Files.isRegularFile(file)) {
         out.append("# Settings for the models in this folder. One entry per .bbmodel (file name without .bbmodel).\n");
         out.append("# slot: HAT, BACKPACK, BALLOON or OFFHAND. permission: empty = everyone.\n");
         out.append("# variants: skins and effects players can pick; leave out for all of them.\n");
         out.append("# skins: texture name -> skin id, for a texture that should be a shader skin.\n");
         out.append("# A texture named shader_<id> is a shader skin without any setting. A defaults: entry applies to every model here.\n\n");
      } else {
         out.append("\n");
      }
      for (BbModelImporter.ImportedCosmetic model : missing) {
         out.append(stem(model)).append(":\n");
         out.append("  display-name: \"").append(model.displayName().replace("\\", "\\\\").replace("\"", "\\\"")).append("\"\n");
         out.append("  slot: ").append(model.slot().name()).append('\n');
         out.append("  permission: \"").append(model.permission()).append("\"\n");
         out.append("  # variants: [").append(String.join(", ", model.variants())).append("]\n\n");
      }
      try {
         Files.writeString(file, out.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      } catch (IOException exception) {
         warnings.add(file.getParent().getFileName() + "/" + FILE_NAME + " could not be written: " + exception.getMessage());
      }
   }

   private static String stem(BbModelImporter.ImportedCosmetic model) {
      String name = model.sourceFile().getFileName().toString();
      return name.substring(0, name.length() - ".bbmodel".length());
   }
}
