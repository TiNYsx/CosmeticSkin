package dev.tinysx.cosmeticskin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Stable shader numbers, in two independent spaces: textures (0-254, key {@code tex:...}) and effects (1-253, any other key; 0 means
 * "no effect"). An item carries one of each in its tint colour. A key keeps its number forever once assigned, so items players already
 * own never change look when cosmetics are added or removed. docs/stable-selectors.md and docs/limits.md have the reasoning.
 */
public final class SelectorSlots {
   public static final int MAX_TEXTURES = 255;
   public static final int MAX_EFFECTS = 253;
   public static final String TEXTURE_PREFIX = "tex:";
   private final Path file;
   private final Map<String, Integer> assigned = new TreeMap<>();

   public SelectorSlots(Path file) throws IOException {
      this.file = file;
      if (file != null && Files.isRegularFile(file)) {
         for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String trimmed = line.strip();
            int eq = trimmed.lastIndexOf('=');
            if (trimmed.isEmpty() || trimmed.startsWith("#") || eq <= 0) {
               continue;
            }
            try {
               String key = trimmed.substring(0, eq).strip();
               int slot = Integer.parseInt(trimmed.substring(eq + 1).strip());
               if (slot >= first(key) && slot <= last(key)) {
                  this.assigned.put(key, slot);
               }
            } catch (NumberFormatException ignored) {
               // damaged line: that key is simply assigned again
            }
         }
      }
   }

   private static boolean isTexture(String key) {
      return key.startsWith(TEXTURE_PREFIX);
   }

   private static int first(String key) {
      return isTexture(key) ? 0 : 1;
   }

   private static int last(String key) {
      return isTexture(key) ? MAX_TEXTURES - 1 : MAX_EFFECTS;
   }

   /**
    * @param wanted keys in the order they should be numbered when they are new (a first run is therefore sequential)
    * @return number of every wanted key; keys that are no longer wanted keep their reserved number until the space runs out
    */
   public Map<String, Integer> assign(List<String> wanted) throws IOException {
      Set<String> wantedSet = Set.copyOf(wanted);
      Map<String, Integer> result = new LinkedHashMap<>();
      for (String key : wanted) {
         Integer slot = this.assigned.get(key);
         if (slot != null) {
            result.put(key, slot);
         }
      }
      for (String key : wanted) {
         if (result.containsKey(key)) {
            continue;
         }
         Integer free = this.firstFree(key);
         if (free == null) {
            // Out of numbers: recycle the lowest number whose key no longer exists.
            String victim = null;
            for (Map.Entry<String, Integer> entry : this.assigned.entrySet()) {
               if (isTexture(entry.getKey()) == isTexture(key) && !wantedSet.contains(entry.getKey())
                  && (victim == null || entry.getValue() < this.assigned.get(victim))) {
                  victim = entry.getKey();
               }
            }
            if (victim == null) {
               throw new IOException(
                  isTexture(key)
                     ? "The shader supports at most " + MAX_TEXTURES + " different textures; all are in use. See docs/limits.md."
                     : "The shader supports at most " + MAX_EFFECTS + " different effects; all are in use. See docs/limits.md."
               );
            }
            free = this.assigned.remove(victim);
         }
         this.assigned.put(key, free);
         result.put(key, free);
      }
      this.save();
      return result;
   }

   private Integer firstFree(String key) {
      Set<Integer> used = new java.util.HashSet<>();
      this.assigned.forEach((k, v) -> {
         if (isTexture(k) == isTexture(key)) {
            used.add(v);
         }
      });
      for (int slot = first(key); slot <= last(key); slot++) {
         if (!used.contains(slot)) {
            return slot;
         }
      }
      return null;
   }

   private void save() throws IOException {
      if (this.file == null) {
         return;
      }
      List<String> lines = new ArrayList<>();
      lines.add("# Shader numbers. A texture or effect keeps its number so items players already own never change look.");
      lines.add("# tex:* = texture numbers (0-254), everything else = effect numbers (1-253). Delete a line only if you accept that items using it change.");
      this.assigned.entrySet().stream()
         .sorted(Map.Entry.<String, Integer>comparingByKey((a, b) -> Boolean.compare(isTexture(b), isTexture(a))).thenComparing(Map.Entry.comparingByValue()))
         .forEach(entry -> lines.add(entry.getKey() + "=" + entry.getValue()));
      Files.createDirectories(this.file.toAbsolutePath().getParent());
      Files.write(this.file, lines, StandardCharsets.UTF_8);
   }

   /** Sequential numbering, used when no persistent store exists (validation builds). */
   public static Map<String, Integer> sequential(Collection<String> keys) {
      Map<String, Integer> result = new HashMap<>();
      int textures = 0;
      int effects = 1;
      for (String key : keys) {
         result.put(key, isTexture(key) ? textures++ : effects++);
      }
      return result;
   }
}
