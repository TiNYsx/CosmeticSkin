package dev.tinysx.cosmeticskin;

import dev.tinysx.cosmeticskin.model.ProceduralEffect;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One-shot move of the functions of effects.glsl into one file per effect under effects/ (docs/effects-folder.md). Everything that is not an effect
 * (helper functions, constants) goes to effects/_helpers.glsl, which is read first. Effects that call each other stay together in one file.
 * Nothing is touched unless the result loads with exactly the same effects; effects.glsl is kept as effects.glsl.bak.
 */
public final class EffectSplitter {
   private static final Pattern EFFECT = Pattern.compile("\\bvec3\\s+([a-z][a-z0-9_]*)\\s*\\(\\s*vec2\\s+uv\\s*,\\s*float\\s+time\\s*\\)\\s*\\{");
   private static final Pattern FILTER = Pattern.compile("\\bvec4\\s+([a-z][a-z0-9_]*)\\s*\\(\\s*vec4\\s+base\\s*,\\s*vec2\\s+uv\\s*,\\s*float\\s+time\\s*\\)\\s*\\{");

   private EffectSplitter() {
   }

   private record Chunk(String id, String text, boolean effect) {
   }

   /** @return a one line result for the player; throws IOException with the reason when nothing was changed. */
   public static String split(Path data) throws IOException {
      Path source = data.resolve("effects.glsl");
      Path folder = data.resolve("effects");
      if (!Files.isRegularFile(source)) {
         throw new IOException("There is no effects.glsl to split.");
      }
      String original = Files.readString(source, StandardCharsets.UTF_8);
      Set<String> expected = new TreeSet<>();
      ProceduralEffectFile.load(source).effects().forEach(effect -> expected.add(effect.id()));
      if (expected.isEmpty()) {
         throw new IOException("effects.glsl contains no effect functions.");
      }

      Map<String, String> files = plan(original);
      for (String name : files.keySet()) {
         if (Files.exists(folder.resolve(name))) {
            throw new IOException("effects/" + name + " already exists; nothing was changed.");
         }
      }

      // Prove the result first, in a scratch folder.
      Path scratch = Files.createTempDirectory(data, "effects-split-");
      try {
         for (Map.Entry<String, String> file : files.entrySet()) {
            Files.writeString(scratch.resolve(file.getKey()), file.getValue(), StandardCharsets.UTF_8);
         }
         ProceduralEffectFile check = ProceduralEffectFile.loadAll(scratch.resolve("none.glsl"), scratch.resolve("none2.glsl"), scratch);
         Set<String> actual = new TreeSet<>();
         check.effects().forEach(effect -> actual.add(effect.id()));
         if (!actual.equals(expected)) {
            throw new IOException("The split would change the effect list; nothing was changed.");
         }
         if (strip(check.source()).replaceAll("\\s+", "").length() != strip(original).replaceAll("\\s+", "").length()) {
            throw new IOException("The split would lose code; nothing was changed.");
         }
         Files.createDirectories(folder);
         for (String name : files.keySet()) {
            Files.move(scratch.resolve(name), folder.resolve(name), StandardCopyOption.ATOMIC_MOVE);
         }
      } finally {
         try (java.util.stream.Stream<Path> left = Files.list(scratch)) {
            for (Path path : left.toList()) {
               Files.deleteIfExists(path);
            }
         }
         Files.deleteIfExists(scratch);
      }
      Path backup = data.resolve("effects.glsl.bak");
      for (int index = 1; Files.exists(backup); index++) {
         backup = data.resolve("effects.glsl.bak" + index);
      }
      Files.move(source, backup);
      return "Split " + expected.size() + " effect(s) into " + files.size() + " file(s) in effects/. The old file is kept as " + backup.getFileName() + ".";
   }

   /** Cuts effects source into the files it should become: effects/<id>.glsl per effect (or group of effects that call each other) and _helpers.glsl. */
   public static Map<String, String> plan(String original) throws IOException {
      List<Chunk> chunks = new ArrayList<>();
      StringBuilder helpers = new StringBuilder();
      for (String piece : topLevel(original)) {
         String code = strip(piece);
         String id = firstId(EFFECT, code) != null ? firstId(EFFECT, code) : firstId(FILTER, code);
         if (code.isBlank()) {
            continue;
         }
         // Comments above a function stay with it; a comment block separated by a blank line (the file header) is dropped.
         String body = withoutDetachedHeader(piece);
         if (id != null && (EFFECT.matcher(code).find() || FILTER.matcher(code).find())) {
            chunks.add(new Chunk(id, body, true));
         } else {
            helpers.append(body.strip()).append("\n\n");
         }
      }

      // An effect that calls another effect must live in the same file, after it.
      Map<String, List<Chunk>> groups = new LinkedHashMap<>();
      Map<String, String> groupOf = new LinkedHashMap<>();
      for (Chunk chunk : chunks) {
         String target = chunk.id();
         String code = strip(chunk.text());
         for (Chunk other : chunks) {
            if (!other.id().equals(chunk.id()) && Pattern.compile("\\b" + other.id() + "\\s*\\(").matcher(code).find()) {
               target = groupOf.getOrDefault(other.id(), other.id());
            }
         }
         groupOf.put(chunk.id(), target);
         groups.computeIfAbsent(target, key -> new ArrayList<>()).add(chunk);
      }
      for (Chunk chunk : chunks) {
         if (Pattern.compile("\\b" + chunk.id() + "\\s*\\(").matcher(strip(helpers.toString())).find()) {
            throw new IOException("A helper in effects.glsl calls effect '" + chunk.id() + "'; split it by hand.");
         }
      }

      Map<String, String> files = new LinkedHashMap<>();
      for (Map.Entry<String, List<Chunk>> group : groups.entrySet()) {
         StringBuilder text = new StringBuilder();
         group.getValue().forEach(chunk -> text.append(chunk.text().strip()).append("\n\n"));
         files.put(group.getKey() + ".glsl", text.toString().stripTrailing() + "\n");
      }
      if (!strip(helpers.toString()).isBlank()) {
         files.put("_helpers.glsl", helpers.toString().stripTrailing() + "\n");
      }
      return files;
   }

   /** Writes the bundled default effects as a clean effects folder (fresh installs). Existing files are never overwritten. */
   public static int installDefaults(Path folder, String defaultSource) throws IOException {
      Files.createDirectories(folder);
      Map<String, String> files = plan(defaultSource);
      int written = 0;
      for (Map.Entry<String, String> file : files.entrySet()) {
         Path target = folder.resolve(file.getKey());
         if (!Files.exists(target)) {
            Files.writeString(target, file.getValue(), StandardCharsets.UTF_8);
            written++;
         }
      }
      return written;
   }

   private static String firstId(Pattern pattern, String code) {
      Matcher matcher = pattern.matcher(code);
      return matcher.find() ? matcher.group(1) : null;
   }

   private static String strip(String source) {
      return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
   }

   /** Drops a leading comment block that is separated from the code by a blank line. */
   private static String withoutDetachedHeader(String piece) {
      int index = 0;
      int lastBlank = -1;
      while (index < piece.length()) {
         int lineEnd = piece.indexOf('\n', index);
         lineEnd = lineEnd < 0 ? piece.length() : lineEnd;
         String line = piece.substring(index, lineEnd).strip();
         if (line.isEmpty()) {
            lastBlank = lineEnd;
         } else if (!line.startsWith("//")) {
            break;
         }
         index = lineEnd + 1;
      }
      return lastBlank > 0 ? piece.substring(lastBlank) : piece;
   }

   /** Cuts the source into top-level statements: a function or struct up to its closing brace, or anything up to a semicolon. */
   private static List<String> topLevel(String source) {
      List<String> pieces = new ArrayList<>();
      int depth = 0;
      int start = 0;
      int index = 0;
      while (index < source.length()) {
         char c = source.charAt(index);
         if (c == '/' && index + 1 < source.length() && source.charAt(index + 1) == '/') {
            int end = source.indexOf('\n', index);
            index = end < 0 ? source.length() : end;
            continue;
         }
         if (c == '/' && index + 1 < source.length() && source.charAt(index + 1) == '*') {
            int end = source.indexOf("*/", index + 2);
            index = end < 0 ? source.length() : end + 2;
            continue;
         }
         if (c == '{') {
            depth++;
         } else if (c == '}') {
            depth--;
            if (depth == 0) {
               int next = index + 1;
               int probe = next;
               while (probe < source.length() && Character.isWhitespace(source.charAt(probe))) {
                  probe++;
               }
               if (probe < source.length() && source.charAt(probe) == ';') {
                  next = probe + 1;
               }
               pieces.add(source.substring(start, next));
               start = next;
               index = next;
               continue;
            }
         } else if (c == ';' && depth == 0) {
            pieces.add(source.substring(start, index + 1));
            start = index + 1;
         }
         index++;
      }
      if (start < source.length()) {
         pieces.add(source.substring(start));
      }
      return pieces;
   }
}
