package dev.tinysx.cosmeticskin;

import dev.tinysx.cosmeticskin.model.ProceduralEffect;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record ProceduralEffectFile(String source, List<ProceduralEffect> effects) {
   private static final int MAX_SOURCE_BYTES = 524288;
   private static final Pattern EFFECT_FUNCTION = Pattern.compile("\\bvec3\\s+([a-z][a-z0-9_]*)\\s*\\(\\s*vec2\\s+uv\\s*,\\s*float\\s+time\\s*\\)\\s*\\{");
   private static final Pattern FILTER_FUNCTION = Pattern.compile("\\bvec4\\s+([a-z][a-z0-9_]*)\\s*\\(\\s*vec4\\s+base\\s*,\\s*vec2\\s+uv\\s*,\\s*float\\s+time\\s*\\)\\s*\\{");
   private static final Pattern FORBIDDEN = Pattern.compile(
      "(?m)^\\s*#(?:version|moj_import)|\\buniform\\b|\\blayout\\s*\\(|\\bvoid\\s+main\\s*\\(|\\bsampler(?:1D|2D|3D|Cube)\\b"
   );

   public ProceduralEffectFile(String source, List<ProceduralEffect> effects) {
      effects = List.copyOf(effects);
      this.source = source;
      this.effects = effects;
   }

   public static ProceduralEffectFile empty() {
      return new ProceduralEffectFile("", List.of());
   }

   public static ProceduralEffectFile load(Path file) throws IOException {
      if (!Files.isRegularFile(file)) {
         return empty();
      } else {
         long bytes = Files.size(file);
         if (bytes > 524288L) {
            throw new IOException("effects.glsl exceeds the 512 KiB safety limit: " + file);
         } else {
            return parse(Files.readString(file, StandardCharsets.UTF_8), file.toString());
         }
      }
   }

   /** Loads the hand-written effects.glsl plus the file generated from .bbmodel shader settings, as one source. */
   public static ProceduralEffectFile loadAll(Path handWritten, Path generated) throws IOException {
      ProceduralEffectFile main = load(handWritten);
      if (!Files.isRegularFile(generated) || Files.size(generated) == 0L) {
         return main;
      }
      if (Files.size(generated) > 524288L) {
         throw new IOException("effects.generated.glsl exceeds the 512 KiB safety limit: " + generated);
      }
      String extra = Files.readString(generated, StandardCharsets.UTF_8);
      if (extra.isBlank()) {
         return main;
      }
      return parse(main.source() + "\n" + extra, handWritten + " + " + generated);
   }

   public static ProceduralEffectFile parse(String source, String description) throws IOException {
      String searchable = stripComments(source);
      Matcher forbidden = FORBIDDEN.matcher(searchable);
      if (forbidden.find()) {
         throw new IOException(description + " contains forbidden shader declaration '" + forbidden.group() + "'.");
      } else {
         validateBraces(searchable, description);
         List<String> effectIds = new ArrayList<>();
         List<String> filterIds = new ArrayList<>();
         Set<String> ids = new HashSet<>();
         Matcher functions = EFFECT_FUNCTION.matcher(searchable);

         while (functions.find()) {
            String id = functions.group(1);
            if (!ids.add(id)) {
               throw new IOException(description + " declares duplicate effect function '" + id + "'.");
            }

            effectIds.add(id);
         }

         Matcher filters = FILTER_FUNCTION.matcher(searchable);
         while (filters.find()) {
            String id = filters.group(1);
            if (!ids.add(id)) {
               throw new IOException(description + " declares duplicate effect function '" + id + "'.");
            }

            filterIds.add(id);
         }

         String normalizedSource = source.strip() + (source.isBlank() ? "" : "\n");
         List<ProceduralEffect> effects = new ArrayList<>();
         effectIds.forEach(id -> effects.add(new ProceduralEffect(id, id, normalizedSource, false)));
         filterIds.forEach(id -> effects.add(new ProceduralEffect(id, id, normalizedSource, true)));
         return new ProceduralEffectFile(normalizedSource, effects);
      }
   }

   private static String stripComments(String source) {
      return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
   }

   private static void validateBraces(String source, String description) throws IOException {
      int depth = 0;

      for (int index = 0; index < source.length(); index++) {
         char character = source.charAt(index);
         if (character == '{') {
            depth++;
         } else if (character == '}') {
            if (--depth < 0) {
               throw new IOException(description + " has an unmatched closing brace.");
            }
         }
      }

      if (depth != 0) {
         throw new IOException(description + " has " + depth + " unmatched opening brace(s).");
      }
   }
}
