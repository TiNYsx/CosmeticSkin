package dev.tinysx.cosmeticskin;

import dev.tinysx.cosmeticskin.model.PackFormat;
import java.util.List;
import java.util.Optional;

/**
 * What the pack generator has to produce for one Minecraft version.
 *
 * <p>Minecraft only has a {@code core/item} shader from 26.1 on, and its source changed between 26.1, 26.2 and 26.3,
 * so each of those gets its own shader dialect. Before 26.1 there is no item shader to override: those versions get a
 * plain pack (one model per texture skin, no procedural effects).
 */
public record VersionProfile(String version, PackFormat format, Shader shader, boolean itemDefinitions) {
   public enum Shader {
      /** 1.21 - 1.21.11: no core/item shader exists. */
      NONE,
      /** 26.1.x: item shader without the overlay sampler. */
      ITEM_26_1,
      /** 26.2.x: item shader with separate lightmap and overlay. */
      ITEM_26_2,
      /** 26.3 and newer: layout(location) varyings, #include, OIT and glint defines. */
      ITEM_26_3
   }

   private record Entry(int[] from, int major, int minor) {
   }

   /** First version of each pack format (resource_pack_version from Mojang's version.json). */
   private static final List<Entry> FORMATS = List.of(
      new Entry(new int[]{1, 21}, 34, 0),
      new Entry(new int[]{1, 21, 2}, 42, 0),
      new Entry(new int[]{1, 21, 4}, 46, 0),
      new Entry(new int[]{1, 21, 5}, 55, 0),
      new Entry(new int[]{1, 21, 6}, 63, 0),
      new Entry(new int[]{1, 21, 7}, 64, 0),
      new Entry(new int[]{1, 21, 9}, 69, 0),
      new Entry(new int[]{1, 21, 11}, 75, 0),
      new Entry(new int[]{26, 1}, 84, 0),
      new Entry(new int[]{26, 2}, 88, 0),
      new Entry(new int[]{26, 3}, 97, 1)
   );

   public boolean hasShader() {
      return this.shader != Shader.NONE;
   }

   /** Pack formats up to 64 use the single {@code pack_format} number; 65 and up use min_format / max_format. */
   public boolean legacyMetadata() {
      return this.format.major() <= 64;
   }

   /**
    * @param override a pack format to force (the config's pack-format-override), or 0 to detect it
    * @return empty when the version is older than 1.21 or cannot be parsed, or newer than the table and no override is given
    */
   public static Optional<VersionProfile> detect(String minecraftVersion, int override) {
      int[] parsed = parse(minecraftVersion);
      if (parsed == null || compare(parsed, new int[]{1, 21}) < 0) {
         return Optional.empty();
      }
      Entry match = null;
      for (Entry entry : FORMATS) {
         if (compare(parsed, entry.from()) >= 0) {
            match = entry;
         }
      }
      boolean newerThanKnown = compare(parsed, new int[]{26, 4}) >= 0;
      if (match == null || (newerThanKnown && override <= 0)) {
         return Optional.empty();
      }
      PackFormat format = override > 0 ? new PackFormat(override, 0) : new PackFormat(match.major(), match.minor());
      Shader shader;
      if (compare(parsed, new int[]{26, 3}) >= 0) {
         shader = Shader.ITEM_26_3;
      } else if (compare(parsed, new int[]{26, 2}) >= 0) {
         shader = Shader.ITEM_26_2;
      } else if (compare(parsed, new int[]{26, 1}) >= 0) {
         shader = Shader.ITEM_26_1;
      } else {
         shader = Shader.NONE;
      }
      boolean itemDefinitions = compare(parsed, new int[]{1, 21, 4}) >= 0;
      return Optional.of(new VersionProfile(minecraftVersion, format, shader, itemDefinitions));
   }

   /** "1.21.4" -> [1,21,4]; "26.2-rc-1" -> [26,2]; null when it does not start with numbers. */
   static int[] parse(String version) {
      if (version == null) {
         return null;
      }
      String core = version.split("[-+ ]", 2)[0];
      String[] parts = core.split("\\.");
      int[] numbers = new int[Math.max(parts.length, 3)];
      try {
         for (int i = 0; i < parts.length; i++) {
            numbers[i] = Integer.parseInt(parts[i]);
         }
      } catch (NumberFormatException exception) {
         return null;
      }
      return parts.length < 2 ? null : numbers;
   }

   private static int compare(int[] a, int[] b) {
      for (int i = 0; i < Math.max(a.length, b.length); i++) {
         int x = i < a.length ? a[i] : 0;
         int y = i < b.length ? b[i] : 0;
         if (x != y) {
            return Integer.compare(x, y);
         }
      }
      return 0;
   }
}
