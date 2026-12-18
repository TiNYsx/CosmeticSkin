package dev.tinysx.cosmeticskin;

import dev.tinysx.cosmeticskin.model.EffectImage;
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

public record ProceduralEffectFile(String source, List<ProceduralEffect> effects, List<EffectImage> images) {
   private static final int MAX_SOURCE_BYTES = 524288;
   private static final Pattern EFFECT_FUNCTION = Pattern.compile("\\bvec3\\s+([a-z][a-z0-9_]*)\\s*\\(\\s*vec2\\s+uv\\s*,\\s*float\\s+time\\s*\\)\\s*\\{");
   private static final Pattern FILTER_FUNCTION = Pattern.compile("\\bvec4\\s+([a-z][a-z0-9_]*)\\s*\\(\\s*vec4\\s+base\\s*,\\s*vec2\\s+uv\\s*,\\s*float\\s+time\\s*\\)\\s*\\{");
   private static final Pattern FORBIDDEN = Pattern.compile(
      "(?m)^\\s*#(?:version|moj_import)|\\buniform\\b|\\blayout\\s*\\(|\\bvoid\\s+main\\s*\\(|\\bsampler(?:1D|2D|3D|Cube)\\b"
   );

   private static final Pattern IMAGE_NAME = Pattern.compile("[a-z][a-z0-9_]*");
   private static final Pattern IMAGE_CALL = Pattern.compile("\\bimage_([a-z0-9_]+)\\s*\\(");
   private static final int MAX_IMAGES = 64;
   private static final int MAX_IMAGE_SIDE = 4096;
   private static final long MAX_IMAGE_BYTES = 64L * 1024L * 1024L;

   public ProceduralEffectFile(String source, List<ProceduralEffect> effects, List<EffectImage> images) {
      this.source = source;
      this.effects = List.copyOf(effects);
      this.images = List.copyOf(images);
   }

   public ProceduralEffectFile(String source, List<ProceduralEffect> effects) {
      this(source, effects, List.of());
   }

   public static ProceduralEffectFile empty() {
      return new ProceduralEffectFile("", List.of(), List.of());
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

   /**
    * Loads effects.glsl, every {@code *.glsl} file under the effects folder (sub folders included) and effects.generated.glsl as one source.
    * Files starting with "_" come first (shared helpers), then the others by name; a function name may exist only once across all files.
    * docs/effects-folder.md
    */
   public static ProceduralEffectFile loadAll(Path handWritten, Path generated, Path effectsDirectory) throws IOException {
      List<Path> folderFiles = new ArrayList<>();
      if (effectsDirectory != null && Files.isDirectory(effectsDirectory)) {
         try (java.util.stream.Stream<Path> walk = Files.walk(effectsDirectory, 4)) {
            walk.filter(Files::isRegularFile)
               .filter(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".glsl"))
               .filter(path -> !path.getFileName().toString().startsWith("."))
               .forEach(folderFiles::add);
         }
      }
      folderFiles.sort(java.util.Comparator.comparing((Path path) -> path.getFileName().toString().startsWith("_") ? 0 : 1)
         .thenComparing(path -> effectsDirectory.relativize(path).toString().toLowerCase(java.util.Locale.ROOT)));
      if (folderFiles.size() > 300) {
         throw new IOException("The effects folder has " + folderFiles.size() + " .glsl files; at most 300 are read: " + effectsDirectory);
      }
      List<Path> all = new ArrayList<>();
      all.add(handWritten);
      all.addAll(folderFiles);
      all.add(generated);
      StringBuilder combined = new StringBuilder();
      java.util.Map<String, Path> owner = new java.util.HashMap<>();
      for (Path file : all) {
         if (!Files.isRegularFile(file) || Files.size(file) == 0L) {
            continue;
         }
         if (Files.size(file) > MAX_SOURCE_BYTES) {
            throw new IOException(file.getFileName() + " exceeds the 512 KiB safety limit: " + file);
         }
         String text = Files.readString(file, StandardCharsets.UTF_8);
         if (text.isBlank()) {
            continue;
         }
         String name = effectsDirectory != null && file.startsWith(effectsDirectory) ? effectsDirectory.getFileName() + "/" + effectsDirectory.relativize(file).toString().replace('\\', '/') : file.getFileName().toString();
         for (ProceduralEffect effect : parse(text, name).effects()) {
            Path previous = owner.putIfAbsent(effect.id(), file);
            if (previous != null) {
               throw new IOException("Effect '" + effect.id() + "' is declared in both " + previous.getFileName() + " and " + file.getFileName() + ". Rename or remove one.");
            }
         }
         combined.append(text.strip()).append("\n\n");
      }
      List<EffectImage> images = findImages(effectsDirectory);
      if (combined.length() == 0) {
         return new ProceduralEffectFile("", List.of(), images);
      }
      ProceduralEffectFile parsed = parse(combined.toString(), "effects (" + effectsDirectory + ")");
      checkImageCalls(parsed.source(), images);
      return new ProceduralEffectFile(parsed.source(), parsed.effects(), images);
   }

   /** Every {@code *.png} under the effects folder; the file name (without .png) is the picture's name. */
   private static List<EffectImage> findImages(Path effectsDirectory) throws IOException {
      List<Path> files = new ArrayList<>();
      if (effectsDirectory != null && Files.isDirectory(effectsDirectory)) {
         try (java.util.stream.Stream<Path> walk = Files.walk(effectsDirectory, 4)) {
            walk.filter(Files::isRegularFile)
               .filter(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".png"))
               .filter(path -> !path.getFileName().toString().startsWith("."))
               .forEach(files::add);
         }
      }
      files.sort(java.util.Comparator.comparing(path -> effectsDirectory.relativize(path).toString().toLowerCase(java.util.Locale.ROOT)));
      if (files.size() > MAX_IMAGES) {
         throw new IOException("The effects folder has " + files.size() + " .png pictures; at most " + MAX_IMAGES + " are read: " + effectsDirectory);
      }
      List<EffectImage> images = new ArrayList<>();
      java.util.Map<String, Path> owner = new java.util.HashMap<>();
      for (Path file : files) {
         String shown = effectsDirectory.getFileName() + "/" + effectsDirectory.relativize(file).toString().replace('\\', '/');
         String fileName = file.getFileName().toString();
         String name = fileName.substring(0, fileName.length() - 4);
         if (!IMAGE_NAME.matcher(name).matches()) {
            throw new IOException("Picture " + shown + " has a name GLSL cannot use. Use lowercase letters, digits and _ only, starting with a letter (for example my_logo.png).");
         }
         Path previous = owner.putIfAbsent(name, file);
         if (previous != null) {
            throw new IOException("Two pictures are both named '" + name + "': " + previous.getFileName() + " and " + shown + ". Rename one.");
         }
         if (Files.size(file) > MAX_IMAGE_BYTES) {
            throw new IOException("Picture " + shown + " is larger than 64 MiB.");
         }
         int[] size = readSize(file, shown);
         if (size[0] > MAX_IMAGE_SIDE || size[1] > MAX_IMAGE_SIDE) {
            throw new IOException("Picture " + shown + " is " + size[0] + "x" + size[1] + "; the largest side allowed is " + MAX_IMAGE_SIDE + " px.");
         }
         images.add(new EffectImage(name, file, size[0], size[1]));
      }
      return images;
   }

   private static int[] readSize(Path file, String shown) throws IOException {
      try (javax.imageio.stream.ImageInputStream input = javax.imageio.ImageIO.createImageInputStream(file.toFile())) {
         java.util.Iterator<javax.imageio.ImageReader> readers = input == null ? java.util.Collections.emptyIterator() : javax.imageio.ImageIO.getImageReaders(input);
         if (!readers.hasNext()) {
            throw new IOException("Picture " + shown + " is not a readable PNG.");
         }
         javax.imageio.ImageReader reader = readers.next();
         try {
            reader.setInput(input);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width < 1 || height < 1) {
               throw new IOException("Picture " + shown + " is empty.");
            }
            return new int[]{width, height};
         } finally {
            reader.dispose();
         }
      }
   }

   /** Fails loud when an effect calls image_x(...) and no x.png exists (the shader would not compile in game), or defines a function the plugin generates. */
   private static void checkImageCalls(String source, List<EffectImage> images) throws IOException {
      String searchable = stripComments(source);
      Set<String> known = new HashSet<>();
      for (EffectImage image : images) {
         known.add(image.name());
         known.add(image.name() + "_size");
      }
      Matcher definitions = Pattern.compile("\\b(?:vec[234]|float|int|bool|mat[234])\\s+image_([a-z0-9_]+)\\s*\\(").matcher(searchable);
      Set<String> defined = new HashSet<>();
      while (definitions.find()) {
         defined.add(definitions.group(1));
         if (known.contains(definitions.group(1))) {
            throw new IOException("The effects define a function image_" + definitions.group(1) + "(), but that name belongs to the picture " + definitions.group(1).replaceAll("_size$", "") + ".png. Rename one of them.");
         }
      }
      Matcher calls = IMAGE_CALL.matcher(searchable);
      while (calls.find()) {
         String name = calls.group(1);
         if (!known.contains(name) && !defined.contains(name)) {
            String stem = name.endsWith("_size") ? name.substring(0, name.length() - 5) : name;
            throw new IOException("An effect calls image_" + name + "() but there is no picture " + stem + ".png in the effects folder. Put " + stem + ".png next to the .glsl file.");
         }
      }
   }

   /** The pictures that some effect actually calls; the others are left out of the pack. */
   public List<EffectImage> usedImages() {
      return usedImages(this.source, this.images);
   }

   public static List<EffectImage> usedImages(String source, List<EffectImage> images) {
      if (images.isEmpty() || source == null || source.isBlank()) {
         return List.of();
      }
      String searchable = stripComments(source);
      List<EffectImage> used = new ArrayList<>();
      for (EffectImage image : images) {
         if (Pattern.compile("\\bimage_" + Pattern.quote(image.name()) + "(?:_size)?\\s*\\(").matcher(searchable).find()) {
            used.add(image);
         }
      }
      return used;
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
