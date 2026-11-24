package dev.tinysx.cosmeticskin.addon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Hands out stable custom-model-data numbers. A cosmetic keeps its number forever once assigned,
 * so items players already own never change appearance when files are added or removed.
 */
public final class CmdAllocator {
   private final Path file;
   private final int start;
   private final Map<String, Integer> assigned = new TreeMap<>();

   public CmdAllocator(Path file, int start) throws IOException {
      this.file = file;
      this.start = start;
      if (Files.isRegularFile(file)) {
         for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
               continue;
            }
            int eq = trimmed.lastIndexOf('=');
            if (eq > 0) {
               try {
                  this.assigned.put(trimmed.substring(0, eq).strip(), Integer.parseInt(trimmed.substring(eq + 1).strip()));
               } catch (NumberFormatException ignored) {
                  // skip a damaged line; that key is simply re-allocated
               }
            }
         }
      }
   }

   /** Returns the stored number for the key, allocating the next free one (avoiding {@code taken}) when new. */
   public int allocate(String key, Set<Integer> taken) {
      Integer existing = this.assigned.get(key);
      if (existing != null && !taken.contains(existing)) {
         return existing;
      }
      int candidate = Math.max(this.start, this.assigned.values().stream().mapToInt(Integer::intValue).max().orElse(this.start - 1) + 1);
      while (taken.contains(candidate) || this.assigned.containsValue(candidate)) {
         candidate++;
      }
      this.assigned.put(key, candidate);
      return candidate;
   }

   public void save() throws IOException {
      StringBuilder out = new StringBuilder("# CosmeticSkin custom-model-data assignments. Do not renumber: players' items depend on them.\n");
      this.assigned.forEach((key, value) -> out.append(key).append('=').append(value).append('\n'));
      Files.createDirectories(this.file.toAbsolutePath().getParent());
      Files.writeString(this.file, out.toString(), StandardCharsets.UTF_8);
   }
}
