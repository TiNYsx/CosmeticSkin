package dev.tinysx.cosmeticskin.addon;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Hands our generated pack to Nexo, Oraxen or ItemsAdder so players receive ONE merged pack
 * instead of a second pack that fights the first over shader and item files.
 */
public final class PackIntegration {
   public enum Target {
      NEXO("Nexo", "nexo reload pack"),
      ORAXEN("Oraxen", "oraxen reload pack"),
      ITEMSADDER("ItemsAdder", "iazip");

      private final String pluginName;
      private final String defaultReloadCommand;

      Target(String pluginName, String defaultReloadCommand) {
         this.pluginName = pluginName;
         this.defaultReloadCommand = defaultReloadCommand;
      }

      public String pluginName() {
         return this.pluginName;
      }

      public String defaultReloadCommand() {
         return this.defaultReloadCommand;
      }
   }

   /** @param scanRoots the plugin's generated pack(s) / asset folders, used for conflict detection */
   public record Plan(Target target, Path exportDirectory, boolean copyWholeZip, List<Path> scanRoots) {
   }

   private PackIntegration() {
   }

   /**
    * @param configured AUTO, NONE, NEXO, ORAXEN or ITEMSADDER
    * @param enabled    names of plugins that are installed and enabled (case-insensitive)
    */
   public static Optional<Plan> choose(Path pluginsDirectory, Set<String> enabled, String configured) {
      String wanted = configured == null ? "AUTO" : configured.trim().toUpperCase(Locale.ROOT);
      if (wanted.equals("NONE") || wanted.equals("STANDALONE")) {
         return Optional.empty();
      }
      Set<String> lowered = new HashSet<>();
      enabled.forEach(name -> lowered.add(name.toLowerCase(Locale.ROOT)));
      for (Target target : Target.values()) {
         boolean selected = wanted.equals("AUTO") || wanted.equals(target.name());
         if (selected && lowered.contains(target.pluginName().toLowerCase(Locale.ROOT))) {
            return Optional.of(planFor(target, pluginsDirectory));
         }
      }
      return Optional.empty();
   }

   public static Plan planFor(Target target, Path plugins) {
      return switch (target) {
         case NEXO -> new Plan(
            target, plugins.resolve("Nexo/pack/external_packs"), true,
            List.of(plugins.resolve("Nexo/pack/pack.zip"), plugins.resolve("Nexo/pack/assets"))
         );
         case ORAXEN -> new Plan(
            target, plugins.resolve("Oraxen/pack"), false,
            List.of(plugins.resolve("Oraxen/pack/pack.zip"), plugins.resolve("Oraxen/pack/assets"))
         );
         case ITEMSADDER -> new Plan(
            target, plugins.resolve("ItemsAdder/contents/cosmeticskin/resourcepack"), false,
            List.of(plugins.resolve("ItemsAdder/output/generated.zip"))
         );
      };
   }

   /** Relative paths we exported last time, so scanning does not report our own files as conflicts. */
   public static Set<String> previouslyExported(Path dataDirectory, Target target) {
      Path manifest = manifest(dataDirectory, target);
      Set<String> result = new HashSet<>();
      try {
         if (Files.isRegularFile(manifest)) {
            result.addAll(Files.readAllLines(manifest, StandardCharsets.UTF_8));
         }
      } catch (IOException ignored) {
         // no manifest means nothing to ignore
      }
      return result;
   }

   /** Writes the pack into the plugin's import location and returns the path it wrote (for logging). */
   public static String export(Plan plan, Path builtZip, Path dataDirectory) throws IOException {
      Path manifest = manifest(dataDirectory, plan.target());
      List<String> written = new ArrayList<>();
      if (plan.copyWholeZip()) {
         Files.createDirectories(plan.exportDirectory());
         Path destination = plan.exportDirectory().resolve("CosmeticSkin.zip");
         Path temporary = plan.exportDirectory().resolve("CosmeticSkin.zip.tmp");
         Files.copy(builtZip, temporary, StandardCopyOption.REPLACE_EXISTING);
         Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
         written.add("CosmeticSkin.zip");
         Files.deleteIfExists(manifest);
         return destination.toString();
      }

      // Directory-based targets: remove what we wrote last time, then unpack only assets/.
      for (String old : previouslyExported(dataDirectory, plan.target())) {
         Files.deleteIfExists(plan.exportDirectory().resolve(old));
      }
      Path base = plan.exportDirectory().toAbsolutePath().normalize();
      try (ZipFile zip = new ZipFile(builtZip.toFile())) {
         List<ZipEntry> toWrite = new ArrayList<>();
         for (ZipEntry entry : Collections.list(zip.entries())) {
            if (entry.isDirectory() || !entry.getName().startsWith("assets/")) {
               continue;
            }
            if (!base.resolve(entry.getName()).normalize().startsWith(base)) {
               throw new IOException("Refusing unsafe zip entry: " + entry.getName()); // validate everything before writing anything
            }
            toWrite.add(entry);
         }
         for (ZipEntry entry : toWrite) {
            Path target = base.resolve(entry.getName()).normalize();
            Files.createDirectories(target.getParent());
            try (InputStream input = zip.getInputStream(entry)) {
               Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
            written.add(entry.getName());
         }
      }
      Files.createDirectories(manifest.getParent());
      Files.write(manifest, written, StandardCharsets.UTF_8);
      return base.toString();
   }

   private static Path manifest(Path dataDirectory, Target target) {
      return dataDirectory.resolve("generated").resolve("export-" + target.name().toLowerCase(Locale.ROOT) + ".txt");
   }
}
