package dev.tinysx.cosmeticskin.addon;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Looks inside another plugin's generated pack for files our pack also writes. */
public final class ConflictScanner {
   private static final Pattern SHADER = Pattern.compile("(?:^|/)assets/minecraft/shaders/core/item\\.(?:vsh|fsh|json)$");
   private static final Pattern ATLAS = Pattern.compile("(?:^|/)assets/minecraft/atlases/(?:blocks|items)\\.json$");

   private ConflictScanner() {
   }

   /** @param blocking true when two packs would both replace the same file and one of them silently loses */
   public record Finding(String plugin, String path, String detail, boolean blocking) {
   }

   public static List<Finding> scan(String plugin, List<Path> roots, String material, Set<String> ignoreRelative) {
      List<Finding> findings = new ArrayList<>();
      Pattern items = Pattern.compile("(?:^|/)assets/minecraft/items/" + Pattern.quote(material.toLowerCase(Locale.ROOT)) + "\\.json$");
      for (Path root : roots) {
         for (String entry : listEntries(root)) {
            if (ignoreRelative.contains(entry)) {
               continue;
            }
            if (SHADER.matcher(entry).find()) {
               findings.add(new Finding(plugin, root.getFileName() + "!" + entry,
                  "overrides the core 'item' shader that CosmeticSkin's shader replaces; only one of the two can win", true));
            } else if (items.matcher(entry).find()) {
               findings.add(new Finding(plugin, root.getFileName() + "!" + entry,
                  "also defines item " + material + "; entries are merged, pick a material nobody else uses to be safe", false));
            } else if (ATLAS.matcher(entry).find()) {
               findings.add(new Finding(plugin, root.getFileName() + "!" + entry, "defines an item/blocks atlas; the plugin merges atlas sources", false));
            }
         }
      }
      return findings;
   }

   /** First custom-model-data item definition for {@code material} found in the roots, base assets before overlays. */
   public static Optional<JsonObject> readItemDefinition(List<Path> roots, String material, Set<String> ignoreRelative) {
      Pattern items = Pattern.compile("(?:^|/)assets/minecraft/items/" + Pattern.quote(material.toLowerCase(Locale.ROOT)) + "\\.json$");
      JsonObject overlayHit = null;
      for (Path root : roots) {
         for (String entry : listEntries(root)) {
            if (ignoreRelative.contains(entry) || !items.matcher(entry).find()) {
               continue;
            }
            try {
               String text = readEntry(root, entry);
               JsonElement parsed = JsonParser.parseString(text);
               if (parsed.isJsonObject()) {
                  if (entry.startsWith("assets/")) {
                     return Optional.of(parsed.getAsJsonObject());
                  }
                  overlayHit = overlayHit == null ? parsed.getAsJsonObject() : overlayHit;
               }
            } catch (IOException | RuntimeException ignored) {
               // unreadable or mid-write file: treat as absent
            }
         }
      }
      return Optional.ofNullable(overlayHit);
   }

   static List<String> listEntries(Path root) {
      List<String> names = new ArrayList<>();
      try {
         if (Files.isDirectory(root)) {
            try (Stream<Path> walk = Files.walk(root)) {
               walk.filter(Files::isRegularFile).forEach(p -> names.add(root.relativize(p).toString().replace('\\', '/')));
            }
         } else if (Files.isRegularFile(root) && root.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
            try (ZipFile zip = new ZipFile(root.toFile())) {
               Enumeration<? extends ZipEntry> entries = zip.entries();
               for (ZipEntry entry : Collections.list(entries)) {
                  if (!entry.isDirectory()) {
                     names.add(entry.getName());
                  }
               }
            }
         }
      } catch (IOException ignored) {
         // a pack being rewritten by its plugin right now is simply skipped
      }
      return names;
   }

   static String readEntry(Path root, String entry) throws IOException {
      if (Files.isDirectory(root)) {
         return Files.readString(root.resolve(entry), StandardCharsets.UTF_8);
      }
      try (ZipFile zip = new ZipFile(root.toFile())) {
         ZipEntry zipEntry = zip.getEntry(entry);
         if (zipEntry == null) {
            throw new IOException("missing " + entry);
         }
         return new String(zip.getInputStream(zipEntry).readAllBytes(), StandardCharsets.UTF_8);
      }
   }
}
