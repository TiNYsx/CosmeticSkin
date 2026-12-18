package dev.tinysx.cosmeticskin.addon;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/**
 * Turns {@code .bbmodel} files (Blockbench, Java Block/Item format) into the
 * {@code assets/<pack>/{items.yml,models,sources,textures}} layout that {@code CosmeticRegistry} already loads.
 *
 * <p>Shader settings live in an optional top-level {@code "cosmeticskin"} object (written by the Blockbench plugin):
 * <pre>
 * "cosmeticskin": {
 *   "id": "witch_hat", "display_name": "Witch Hat", "slot": "HAT", "permission": "...",
 *   "variants": ["default", "aurora"],            // optional; defaults to every skin and effect
 *   "effects": { "aurora": "vec3 aurora(vec2 uv, float time) { ... }" },   // one function per entry, or
 *   "effects_source": "vec3 a(vec2 uv, float time) {...} vec3 b(...) {...}" // a shared GLSL block (helpers allowed)
 * }
 * </pre>
 * A texture is a shader skin only when it has the property {@code cosmeticskin_skin} (the skin id); texture
 * names are ignored. Faces using such a texture receive the shader.
 */
public final class BbModelImporter {
   /** Present in every pack directory this importer owns; directories without it are never touched. */
   public static final String MARKER = ".bbimport";

   private static final Pattern ID = Pattern.compile("[a-z0-9._-]+");
   private static final Pattern EFFECT_NAME = Pattern.compile("[a-z][a-z0-9_]*");
   private static final Pattern EFFECT_FUNCTION = Pattern.compile(
      "\\bvec3\\s+([a-z][a-z0-9_]*)\\s*\\(\\s*vec2\\s+uv\\s*,\\s*float\\s+time\\s*\\)\\s*\\{|\\bvec4\\s+([a-z][a-z0-9_]*)\\s*\\(\\s*vec4\\s+base\\s*,\\s*vec2\\s+uv\\s*,\\s*float\\s+time\\s*\\)\\s*\\{"
   );
   private static final String[] DIRECTIONS = {"north", "east", "south", "west", "up", "down"};
   private static final Set<String> DISPLAY_KEYS = Set.of(
      "thirdperson_righthand", "thirdperson_lefthand", "firstperson_righthand", "firstperson_lefthand", "gui", "head", "ground", "fixed", "on_shelf"
   );
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

   private BbModelImporter() {
   }

   public record ImportedCosmetic(String id, String pack, String displayName, AddonSlot slot, String permission, List<String> variants, Path sourceFile) {
   }

   public record Result(List<ImportedCosmetic> cosmetics, String effectsSource, List<String> warnings, List<String> errors) {
   }

   private static final class PackStage {
      final Map<String, byte[]> files = new LinkedHashMap<>();
      final StringBuilder itemsYaml = new StringBuilder();
      int cosmetics;
      boolean hadError;
   }

   private record Tex(int index, String name, String skinId, byte[] png, BufferedImage image, double uvW, double uvH, int frameTime) {
   }

   /**
    * Imports every {@code *.bbmodel} below {@code bbmodelDir} (one folder level = one pack namespace) into {@code assetsDir}.
    * Files that fail are reported in {@link Result#errors()} and skipped; good files are still imported.
    */
   public static Result importAll(Path bbmodelDir, Path assetsDir, String material) throws IOException {
      return importAll(bbmodelDir, assetsDir, material, slot -> true, "");
   }

   /**
    * Same, with cosmetic-type folders. A first-level folder named after a cosmetic type ({@code hats/}, {@code backpacks/}, ...)
    * sets the slot of every model inside it, overriding the model's own {@code slot} setting, and an optional second level
    * ({@code hats/<pack>/x.bbmodel}) is the pack name. Such a folder the provider cannot wear is skipped and named in the warnings.
    * Any other first-level folder is a pack, as before, and its models use their own {@code slot} setting.
    *
    * @param supported     whether the provider can wear a slot
    * @param providerLabel provider name used in the warnings
    */
   public static Result importAll(Path bbmodelDir, Path assetsDir, String material, Predicate<AddonSlot> supported, String providerLabel) throws IOException {
      List<String> warnings = new ArrayList<>();
      List<String> errors = new ArrayList<>();
      List<ImportedCosmetic> imported = new ArrayList<>();
      StringBuilder effects = new StringBuilder();
      Map<String, PackStage> stages = new LinkedHashMap<>();
      Set<String> usedIds = new HashSet<>();
      int placeholder = 0;

      Files.createDirectories(bbmodelDir);
      List<Path> files;
      try (Stream<Path> walk = Files.walk(bbmodelDir, 3)) {
         files = walk.filter(Files::isRegularFile)
            .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bbmodel"))
            .sorted(Comparator.comparing(Path::toString))
            .toList();
      }

      Map<Path, PackConfig> packConfigs = new LinkedHashMap<>();
      Map<String, Integer> skippedFolders = new LinkedHashMap<>();
      Map<String, AddonSlot> skippedSlots = new LinkedHashMap<>();
      for (Path file : files) {
         Path relative = bbmodelDir.relativize(file);
         AddonSlot folderSlot = relative.getNameCount() >= 2 ? AddonSlot.tryParse(relative.getName(0).toString()) : null;
         if (folderSlot == null && relative.getNameCount() > 2) {
            continue; // a pack folder is one level deep; only a type folder may hold pack sub-folders
         }
         if (folderSlot != null && !supported.test(folderSlot)) {
            String folder = relative.getName(0).toString();
            skippedFolders.merge(folder, 1, Integer::sum);
            skippedSlots.put(folder, folderSlot);
            continue;
         }
         String pack = packName(bbmodelDir, file, folderSlot != null, warnings);
         PackStage stage = stages.computeIfAbsent(pack, key -> new PackStage());
         PackConfig packConfig = packConfigs.computeIfAbsent(file.getParent(), dir -> PackConfig.load(dir.resolve(PackConfig.FILE_NAME), warnings));
         try {
            imported.add(convert(file, pack, packConfig, folderSlot, stage, effects, warnings, usedIds, material, 9_000_000 + placeholder++));
            stage.cosmetics++;
         } catch (IOException | RuntimeException exception) {
            stage.hadError = true;
            errors.add(file.getFileName() + ": " + exception.getMessage());
         }
      }

      for (Map.Entry<String, Integer> skipped : skippedFolders.entrySet()) {
         warnings.add("Folder '" + skipped.getKey() + "' is not counted: " + (providerLabel.isEmpty() ? "the provider" : providerLabel) + " has no "
            + skippedSlots.get(skipped.getKey()) + " cosmetic type. " + skipped.getValue() + " model(s) in it were skipped.");
      }

      for (Map.Entry<Path, PackConfig> entry : packConfigs.entrySet()) {
         List<ImportedCosmetic> models = imported.stream().filter(c -> entry.getKey().equals(c.sourceFile().getParent())).toList();
         PackConfig.writeStarter(entry.getKey().resolve(PackConfig.FILE_NAME), entry.getValue(), models, warnings);
      }

      Files.createDirectories(assetsDir);
      for (Map.Entry<String, PackStage> entry : stages.entrySet()) {
         PackStage stage = entry.getValue();
         Path root = assetsDir.resolve(entry.getKey());
         if (Files.isRegularFile(root.resolve("items.yml")) && !Files.isRegularFile(root.resolve(MARKER))) {
            errors.add("assets/" + entry.getKey() + " already exists and was not generated by the bbmodel importer; rename the bbmodel folder.");
            imported.removeIf(c -> c.pack().equals(entry.getKey()));
            continue;
         }
         if (stage.cosmetics == 0 && stage.hadError) {
            continue; // keep the previous good output rather than deleting it because of one typo
         }
         wipeGenerated(root);
         write(root.resolve(MARKER), "Generated by CosmeticSkin. Delete the .bbmodel to remove this pack.\n".getBytes(StandardCharsets.UTF_8));
         write(root.resolve("items.yml"), ("# GENERATED from .bbmodel files and pack.yml - edit those, not this file.\nitems:\n" + stage.itemsYaml).getBytes(StandardCharsets.UTF_8));
         for (Map.Entry<String, byte[]> generated : stage.files.entrySet()) {
            write(root.resolve(generated.getKey()), generated.getValue());
         }
      }

      // Packs whose bbmodels were all deleted: remove the generated leftovers.
      try (Stream<Path> dirs = Files.list(assetsDir)) {
         for (Path dir : dirs.filter(Files::isDirectory).toList()) {
            if (Files.isRegularFile(dir.resolve(MARKER)) && !stages.containsKey(dir.getFileName().toString())) {
               wipeGenerated(dir);
               Files.deleteIfExists(dir.resolve(MARKER));
               try {
                  Files.deleteIfExists(dir);
               } catch (IOException ignored) {
                  // leftover user files keep the directory; harmless
               }
            }
         }
      }

      return new Result(List.copyOf(imported), effects.toString(), List.copyOf(warnings), List.copyOf(errors));
   }

   private static ImportedCosmetic convert(
      Path file, String pack, PackConfig packConfig, AddonSlot folderSlot, PackStage stage, StringBuilder effectsOut, List<String> warnings, Set<String> usedIds, String material, int placeholderCmd
   ) throws IOException {
      JsonObject root;
      try {
         JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
         if (!parsed.isJsonObject()) {
            throw new IOException("not a Blockbench project (root is not an object)");
         }
         root = parsed.getAsJsonObject();
      } catch (JsonParseException exception) {
         throw new IOException("invalid JSON: " + exception.getMessage());
      }

      String stem = file.getFileName().toString();
      stem = stem.substring(0, stem.length() - ".bbmodel".length());
      String format = str(obj(root, "meta"), "model_format", "java_block");
      String label = file.getFileName().toString();
      if (!format.equals("java_block")) {
         warnings.add(label + ": model format '" + format + "' - only 'Java Block/Item' is fully supported; rotations/groups may be lost.");
      }

      JsonObject settings = obj(root, "cosmeticskin");
      PackConfig.Entry cfg = packConfig.entry(stem);
      String id = normalizeId(cfg.id() != null ? cfg.id() : str(settings, "id", sanitize(stem)), "cosmetic id");
      if (!usedIds.add(id)) {
         throw new IOException("duplicate cosmetic id '" + id + "'");
      }
      String displayName = cfg.displayName() != null ? cfg.displayName() : str(settings, "display_name", str(root, "name", id));
      // The type folder wins over pack.yml and the model's own setting: the Blockbench plugin writes slot HAT into every model by default.
      AddonSlot slot = folderSlot != null ? folderSlot : AddonSlot.parse(cfg.slot() != null ? cfg.slot() : str(settings, "slot", "HAT"));
      String permission = (cfg.permission() != null ? cfg.permission() : str(settings, "permission", "")).trim().toLowerCase(Locale.ROOT);
      if (!permission.isEmpty() && !ID.matcher(permission).matches()) {
         warnings.add(label + ": permission '" + permission + "' contains invalid characters and was ignored.");
         permission = "";
      }

      JsonObject resolution = obj(root, "resolution");
      double resW = num(resolution, "width", 16);
      double resH = num(resolution, "height", 16);

      // ---- textures ----
      List<Tex> textures = new ArrayList<>();
      JsonArray textureArray = arr(root, "textures");
      for (int i = 0; i < textureArray.size(); i++) {
         JsonObject t = textureArray.get(i).getAsJsonObject();
         String name = str(t, "name", "texture" + i);
         String bare = name.toLowerCase(Locale.ROOT).endsWith(".png") ? name.substring(0, name.length() - 4) : name;
         String skinId = null;
         if (t.has("cosmeticskin_skin") && t.get("cosmeticskin_skin").isJsonPrimitive() && !t.get("cosmeticskin_skin").getAsString().isBlank()) {
            skinId = t.get("cosmeticskin_skin").getAsString();
         }
         if (skinId == null) {
            skinId = cfg.skins().get(bare.toLowerCase(Locale.ROOT));
         }
         if (skinId == null && bare.toLowerCase(Locale.ROOT).startsWith("shader_") && bare.length() > "shader_".length()) {
            skinId = bare.substring("shader_".length());
         }
         if (skinId != null) {
            skinId = normalizeId(sanitize(skinId), "skin id");
         }
         byte[] png = readPng(t, file.getParent(), label + " texture '" + name + "'");
         BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
         if (image == null) {
            throw new IOException("texture '" + name + "' is not a valid PNG");
         }
         double uvW = num(t, "uv_width", resW);
         double uvH = num(t, "uv_height", resH);
         int frameTime = (int)Math.max(1, num(t, "frame_time", 1));
         textures.add(new Tex(i, bare, skinId, png, image, uvW, uvH, frameTime));
      }
      boolean anySkinTexture = textures.stream().anyMatch(t -> t.skinId() != null);

      // ---- "_mark" method: <name>.png + <name>_mark.png ----
      // The mark texture is never put on a face; its magenta pixels say where shader effects appear on <name>.png.
      Set<Integer> markIndexes = new LinkedHashSet<>();
      Map<Integer, Tex> markOf = new LinkedHashMap<>();
      for (Tex t : textures) {
         if (t.name().toLowerCase(Locale.ROOT).endsWith("_mark")) {
            String baseName = t.name().substring(0, t.name().length() - "_mark".length());
            Tex base = textures.stream().filter(o -> o.name().equals(baseName) && o != t).findFirst().orElse(null);
            if (base == null) {
               warnings.add(label + ": texture '" + t.name() + "' has no '" + baseName + "' partner; ignored.");
            } else if (base.image().getWidth() != t.image().getWidth() || base.image().getHeight() != t.image().getHeight()) {
               throw new IOException(
                  "texture '" + t.name() + "' is " + t.image().getWidth() + "x" + t.image().getHeight() + " but '" + baseName + "' is "
                     + base.image().getWidth() + "x" + base.image().getHeight() + "; the mark must be the same size so the magenta lines up"
               );
            } else {
               markOf.put(base.index(), t);
            }
            markIndexes.add(t.index());
         }
      }
      boolean markMode = !markOf.isEmpty();
      Map<Integer, double[]> sheetPlacement = new LinkedHashMap<>();
      Tex sheet = null;
      byte[] sheetMarkPng = null;
      if (markMode) {
         List<Tex> marked = textures.stream().filter(t -> markOf.containsKey(t.index())).toList();
         if (marked.stream().anyMatch(t -> isFrameStrip(t.image()))) {
            // Sprite sheet: frames stacked vertically (height = width x frames). The model's UVs cover ONE frame, so the sheet stays a
            // strip (the shader steps through it) and the face UVs are measured against the first frame, not the whole strip.
            if (marked.size() != 1) {
               throw new IOException(label + ": a sprite-sheet texture with a _mark partner must be the only marked texture in the model");
            }
            Tex strip = marked.get(0);
            validateSkinDimensions(strip);
            double frameWidth = strip.image().getWidth();
            sheetPlacement.put(strip.index(), new double[] {0, 0, frameWidth, frameWidth, frameWidth});
            sheetMarkPng = markOf.get(strip.index()).png();
            sheet = new Tex(-1, "default", "default", strip.png(), strip.image(), frameWidth, frameWidth, strip.frameTime());
            anySkinTexture = true;
         } else {
         int cw = marked.stream().mapToInt(t -> t.image().getWidth()).max().orElse(16);
         int ch = marked.stream().mapToInt(t -> t.image().getHeight()).max().orElse(16);
         int cols = (int)Math.ceil(Math.sqrt(marked.size()));
         int rows = (marked.size() + cols - 1) / cols;
         int side = 1;
         while (side < Math.max(cols * cw, rows * ch)) {
            side <<= 1;
         }
         BufferedImage sheetImage = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
         BufferedImage sheetMark = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
         for (int n = 0; n < marked.size(); n++) {
            Tex t = marked.get(n);
            int ox = n % cols * cw;
            int oy = n / cols * ch;
            sheetImage.setRGB(ox, oy, t.image().getWidth(), t.image().getHeight(), t.image().getRGB(0, 0, t.image().getWidth(), t.image().getHeight(), null, 0, t.image().getWidth()), 0, t.image().getWidth());
            BufferedImage markImage = markOf.get(t.index()).image();
            sheetMark.setRGB(ox, oy, markImage.getWidth(), markImage.getHeight(), markImage.getRGB(0, 0, markImage.getWidth(), markImage.getHeight(), null, 0, markImage.getWidth()), 0, markImage.getWidth());
            sheetPlacement.put(t.index(), new double[] {ox, oy, t.image().getWidth(), t.image().getHeight(), side});
         }
         ByteArrayOutputStream sheetBytes = new ByteArrayOutputStream();
         ImageIO.write(sheetImage, "png", sheetBytes);
         ByteArrayOutputStream markBytes = new ByteArrayOutputStream();
         ImageIO.write(sheetMark, "png", markBytes);
         sheetMarkPng = markBytes.toByteArray();
         sheet = new Tex(-1, "default", "default", sheetBytes.toByteArray(), sheetImage, side, side, 1);
         anySkinTexture = true;
         }
      }

      // ---- tint mode: no mark and no skin texture, but Blockbench tints ----
      // The texture the tinted faces use becomes the "default" skin; its mark is generated from those faces (docs/auto-mark.md), so the
      // artist only has to tint. Every effect then becomes a variant, exactly like the _mark method.
      boolean tintMode = false;
      if (!markMode && !anySkinTexture) {
         Map<Integer, Integer> tintedPerTexture = new LinkedHashMap<>();
         for (JsonElement rawElement : arr(root, "elements")) {
            if (!rawElement.isJsonObject() || !str(rawElement.getAsJsonObject(), "type", "cube").equals("cube")) {
               continue;
            }
            JsonObject faceMap = obj(rawElement.getAsJsonObject(), "faces");
            for (String direction : DIRECTIONS) {
               JsonObject face = obj(faceMap, direction);
               if (face.has("tint") && face.get("tint").isJsonPrimitive() && face.get("tint").getAsJsonPrimitive().isNumber() && face.get("tint").getAsInt() >= 0
                  && face.has("texture") && face.get("texture").isJsonPrimitive() && face.get("texture").getAsJsonPrimitive().isNumber()) {
                  tintedPerTexture.merge(face.get("texture").getAsInt(), 1, Integer::sum);
               }
            }
         }
         int best = tintedPerTexture.entrySet().stream().filter(entry -> entry.getKey() >= 0 && entry.getKey() < textures.size())
            .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(-1);
         if (best >= 0) {
            Tex chosen = textures.get(best);
            textures.set(best, new Tex(chosen.index(), chosen.name(), "default", chosen.png(), chosen.image(), chosen.uvW(), chosen.uvH(), chosen.frameTime()));
            anySkinTexture = true;
            tintMode = true;
         }
      }

      // ---- effects ----
      JsonObject effectObject = obj(settings, "effects");
      List<String> effectNames = new ArrayList<>();
      StringBuilder effectSource = new StringBuilder();
      for (Map.Entry<String, JsonElement> effect : effectObject.entrySet()) {
         String name = effect.getKey();
         if (!EFFECT_NAME.matcher(name).matches()) {
            throw new IOException("effect name '" + name + "' must match [a-z][a-z0-9_]*");
         }
         String source = effect.getValue().isJsonPrimitive() ? effect.getValue().getAsString().strip() : "";
         boolean plain = Pattern.compile("\\bvec3\\s+" + Pattern.quote(name) + "\\s*\\(\\s*vec2\\s+uv\\s*,\\s*float\\s+time\\s*\\)\\s*\\{").matcher(source).find();
         boolean filter = Pattern.compile("\\bvec4\\s+" + Pattern.quote(name) + "\\s*\\(\\s*vec4\\s+base\\s*,\\s*vec2\\s+uv\\s*,\\s*float\\s+time\\s*\\)\\s*\\{").matcher(source).find();
         if (!plain && !filter) {
            throw new IOException("effect '" + name + "' must declare: vec3 " + name + "(vec2 uv, float time) { ... } or vec4 " + name + "(vec4 base, vec2 uv, float time) { ... }");
         }
         effectNames.add(name);
         effectSource.append(source).append("\n\n");
      }
      // One shared GLSL block (what the Blockbench plugin writes): every vec3 name(vec2 uv, float time) in it becomes an effect.
      String sharedSource = str(settings, "effects_source", "").strip();
      if (!sharedSource.isEmpty()) {
         var matcher = EFFECT_FUNCTION.matcher(sharedSource);
         while (matcher.find()) {
            String name = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (effectNames.contains(name)) {
               throw new IOException("effect '" + name + "' is declared twice");
            }
            effectNames.add(name);
         }
         effectSource.append(sharedSource).append("\n\n");
      }
      if (!markMode && !anySkinTexture && effectNames.isEmpty()) {
         throw new IOException(
            "nothing to shade: mark a texture as a shader skin (set the texture property 'cosmeticskin_skin') or define an effect"
         );
      }
      if (!effectNames.isEmpty()) {
         effectsOut.append("// ---- from ").append(label).append(" ----\n").append(effectSource);
      }

      // ---- skins ----
      Map<String, Tex> skins = new LinkedHashMap<>();
      if (markMode) {
         skins.put("default", sheet);
      }
      for (Tex t : textures) {
         if (markMode || t.skinId() == null) {
            continue;
         }
         if (skins.put(t.skinId(), t) != null) {
            throw new IOException("two textures use skin id '" + t.skinId() + "'");
         }
         if (effectNames.contains(t.skinId())) {
            throw new IOException("skin id '" + t.skinId() + "' is also an effect name");
         }
         validateSkinDimensions(t);
      }

      // ---- model ----
      Set<Integer> staticUsed = new LinkedHashSet<>();
      JsonArray outElements = new JsonArray();
      boolean anySkinFace = false;
      warnOnGroupRotation(arr(root, "outliner"), warnings, label);
      for (JsonElement raw : arr(root, "elements")) {
         if (!raw.isJsonObject()) {
            continue;
         }
         JsonObject el = raw.getAsJsonObject();
         String type = str(el, "type", "cube");
         if (!type.equals("cube")) {
            warnings.add(label + ": element '" + str(el, "name", "?") + "' is a " + type + " and was skipped (only cubes are supported).");
            continue;
         }
         if (el.has("export") && el.get("export").isJsonPrimitive() && !el.get("export").getAsBoolean()) {
            continue;
         }
         String elementName = str(el, "name", "cube");
         double inflate = num(el, "inflate", 0);
         JsonObject out = new JsonObject();
         out.add("from", inflateArray(arr(el, "from"), -inflate, elementName));
         out.add("to", inflateArray(arr(el, "to"), inflate, elementName));
         JsonObject rotation = rotationOf(el, elementName);
         if (rotation != null) {
            out.add("rotation", rotation);
         }
         if (el.has("shade") && el.get("shade").isJsonPrimitive() && !el.get("shade").getAsBoolean()) {
            out.addProperty("shade", false);
         }
         JsonObject faces = new JsonObject();
         JsonObject sourceFaces = obj(el, "faces");
         for (String direction : DIRECTIONS) {
            JsonObject face = obj(sourceFaces, direction);
            if (!face.has("texture") || !face.get("texture").isJsonPrimitive() || face.get("texture").getAsJsonPrimitive().isBoolean()) {
               continue;
            }
            int textureIndex = face.get("texture").getAsInt();
            if (textureIndex < 0 || textureIndex >= textures.size()) {
               continue;
            }
            JsonArray uv = arr(face, "uv");
            if (uv.size() != 4) {
               continue;
            }
            Tex tex = textures.get(textureIndex);
            if (markIndexes.contains(textureIndex)) {
               continue;
            }
            double[] placed = markMode ? sheetPlacement.get(textureIndex) : null;
            boolean skinFace = markMode ? placed != null : (anySkinTexture ? tex.skinId() != null : true);
            JsonArray javaUv = new JsonArray();
            for (int k = 0; k < 4; k++) {
               // Java Block projects keep every face UV in the project resolution; a per-texture uv_width left over from another
               // format (e.g. 128 on a 16x16 project) is ignored by Blockbench, so it must be ignored here too. docs/uv-space.md
               double divisor = format.equals("java_block") ? (k % 2 == 0 ? resW : resH) : (k % 2 == 0 ? tex.uvW() : tex.uvH());
               double fraction = uv.get(k).getAsDouble() / divisor;
               if (placed != null) {
                  double origin = k % 2 == 0 ? placed[0] : placed[1];
                  double extent = k % 2 == 0 ? placed[2] : placed[3];
                  fraction = (origin + fraction * extent) / placed[4];
               }
               javaUv.add(round(fraction * 16.0));
            }
            JsonObject faceOut = new JsonObject();
            faceOut.add("uv", javaUv);
            if (skinFace) {
               faceOut.addProperty("texture", "#skin");
               anySkinFace = true;
            } else {
               faceOut.addProperty("texture", "#t" + tex.index());
               staticUsed.add(tex.index());
            }
            if (face.has("tint") && face.get("tint").isJsonPrimitive() && face.get("tint").getAsJsonPrimitive().isNumber() && face.get("tint").getAsInt() >= 0) {
               faceOut.addProperty("cosmeticskin_tint", true); // dyeable face; PackGenerator builds the dye model from it (docs/dyeing.md)
            }
            int faceRotation = (int)num(face, "rotation", 0);
            if (faceRotation != 0) {
               faceOut.addProperty("rotation", faceRotation);
            }
            faces.add(direction, faceOut);
         }
         if (faces.size() == 0) {
            continue;
         }
         out.add("faces", faces);
         outElements.add(out);
      }
      if (!anySkinFace) {
         throw new IOException("no face uses a shader texture; assign the skin texture to at least one face");
      }

      JsonObject model = new JsonObject();
      JsonObject modelTextures = new JsonObject();
      modelTextures.addProperty("skin", "cosmeticskin:skin_atlas");
      modelTextures.addProperty("particle", "#skin");
      for (int index : staticUsed) {
         Tex tex = textures.get(index);
         String textureId = id + "_" + sanitize(tex.name());
         stage.files.put("textures/" + textureId + ".png", tex.png());
         if (tex.image().getHeight() > tex.image().getWidth() && tex.image().getHeight() % tex.image().getWidth() == 0) {
            // A vertical strip of frames is an animated texture; without this file Minecraft would stretch the whole strip over the face.
            stage.files.put("textures/" + textureId + ".png.mcmeta", ("{\"animation\":{\"frametime\":" + tex.frameTime() + "}}\n").getBytes(StandardCharsets.UTF_8));
         }
         modelTextures.addProperty("t" + index, pack + ":" + textureId);
      }
      model.add("textures", modelTextures);
      model.add("elements", outElements);
      JsonObject display = displayOf(obj(root, "display"));
      if (display.size() > 0) {
         model.add("display", display);
      }
      if (slot == AddonSlot.BACKPACK) {
         // CosmeticsCore also wants a wearer-only "self" model that stays out of the wearer's own view: <id>_self.json
         JsonObject selfModel = model.deepCopy();
         lowerBackpack(model, backpackOffsetY, GEOMETRY_SCALE_MIN);
         lowerBackpack(selfModel, backpackOffsetY + backpackSelfOffsetY, SELF_GEOMETRY_SCALE_MIN);
         stage.files.put("models/" + id + "_self.json", (GSON.toJson(selfModel) + "\n").getBytes(StandardCharsets.UTF_8));
      }
      stage.files.put("models/" + id + ".json", (GSON.toJson(model) + "\n").getBytes(StandardCharsets.UTF_8));

      if (markMode) {
         stage.files.put("sources/" + id + "/default_mark.png", sheetMarkPng);
      }
      for (Tex skin : skins.values()) {
         String base = "sources/" + id + "/" + skin.skinId();
         stage.files.put(base + ".png", skin.png());
         if (skin.image().getHeight() > skin.image().getWidth()) {
            stage.files.put(base + ".png.mcmeta", ("{\"animation\":{\"frametime\":" + skin.frameTime() + "}}\n").getBytes(StandardCharsets.UTF_8));
         }
      }

      // ---- variants ----
      List<String> variants = new ArrayList<>();
      JsonArray declaredVariants = arr(settings, "variants");
      if (!cfg.variants().isEmpty()) {
         variants.addAll(cfg.variants());
      } else if (declaredVariants.size() > 0) {
         declaredVariants.forEach(v -> variants.add(v.getAsString()));
      } else if (markMode || tintMode) {
         // empty = every skin the registry knows for this model: default plus every built-in and custom effect
      } else {
         variants.addAll(skins.keySet().stream().sorted().toList());
         variants.addAll(effectNames);
      }
      if (variants.isEmpty() && !markMode && !tintMode) {
         throw new IOException("no skin variants to expose");
      }

      // ---- items.yml block ----
      StringBuilder yaml = stage.itemsYaml;
      yaml.append("  ").append(id).append(":\n");
      yaml.append("    material: ").append(material).append('\n');
      yaml.append("    custom-model-data: ").append(placeholderCmd).append('\n');
      yaml.append("    display-name: ").append(quote(displayName)).append('\n');
      yaml.append("    model: ").append(id).append(".json\n");
      yaml.append("    type: ").append(slot.cosmeticSkinType()).append('\n');
      if (!permission.isEmpty()) {
         yaml.append("    permission: ").append(quote(permission)).append('\n');
      }
      return new ImportedCosmetic(id, pack, displayName, slot, permission, List.copyOf(variants), file);
   }

   // ------------------------------------------------------------------ helpers

   private static String packName(Path root, Path file, boolean typeFolder, List<String> warnings) {
      Path relative = root.relativize(file);
      int packLevel = typeFolder ? 1 : 0; // hats/<pack>/x.bbmodel: the type folder is not the pack
      if (relative.getNameCount() < packLevel + 2) {
         return "imported";
      }
      String raw = relative.getName(packLevel).toString();
      String pack = sanitize(raw);
      if (!pack.equals(raw)) {
         warnings.add("Folder '" + raw + "' was normalised to pack name '" + pack + "'.");
      }
      return pack;
   }

   private static byte[] readPng(JsonObject texture, Path baseDir, String description) throws IOException {
      String source = str(texture, "source", "");
      int comma = source.indexOf("base64,");
      if (comma >= 0) {
         try {
            return Base64.getDecoder().decode(source.substring(comma + "base64,".length()).strip());
         } catch (IllegalArgumentException exception) {
            throw new IOException(description + " has corrupt embedded image data");
         }
      }
      String path = str(texture, "path", "");
      if (!path.isEmpty() && baseDir != null) {
         Path candidate = baseDir.resolve(path).normalize();
         if (Files.isRegularFile(candidate)) {
            return Files.readAllBytes(candidate);
         }
      }
      throw new IOException(description + " has no embedded image. In Blockbench use Save so textures are embedded, or place the PNG next to the .bbmodel");
   }

   /** True for an animation strip: power-of-two width, height a whole number (at least 2) of squares. */
   private static boolean isFrameStrip(BufferedImage image) {
      int w = image.getWidth();
      int h = image.getHeight();
      return w > 0 && h > w && h % w == 0;
   }

   private static void validateSkinDimensions(Tex tex) throws IOException {
      int w = tex.image().getWidth();
      int h = tex.image().getHeight();
      boolean pow2 = w > 0 && (w & (w - 1)) == 0 && h > 0 && (h & (h - 1)) == 0;
      if (!pow2) {
         throw new IOException("skin texture '" + tex.name() + "' is " + w + "x" + h + "; shader skins must have power-of-two sides (16, 32, 64, 128...)");
      }
      if (h < w || h % w != 0) {
         throw new IOException("skin texture '" + tex.name() + "' is " + w + "x" + h + "; height must be the width times a whole number of animation frames");
      }
   }

   private static JsonObject rotationOf(JsonObject element, String name) throws IOException {
      JsonArray rotation = arr(element, "rotation");
      if (rotation.size() != 3) {
         return null;
      }
      String[] axes = {"x", "y", "z"};
      int nonZero = -1;
      for (int i = 0; i < 3; i++) {
         if (Math.abs(rotation.get(i).getAsDouble()) > 1e-9) {
            if (nonZero >= 0) {
               throw new IOException("cube '" + name + "' is rotated on more than one axis; Java models allow one axis per cube (split it or use Java Block/Item format)");
            }
            nonZero = i;
         }
      }
      if (nonZero < 0) {
         return null;
      }
      double angle = rotation.get(nonZero).getAsDouble();
      if (Math.abs(angle) > 45.0 || Math.abs(angle / 22.5 - Math.rint(angle / 22.5)) > 1e-6) {
         throw new IOException("cube '" + name + "' has rotation " + angle + "; Minecraft only accepts -45..45 in steps of 22.5");
      }
      JsonObject out = new JsonObject();
      JsonArray origin = new JsonArray();
      JsonArray source = arr(element, "origin");
      for (int i = 0; i < 3; i++) {
         origin.add(round(source.size() == 3 ? source.get(i).getAsDouble() : 8.0));
      }
      out.add("origin", origin);
      out.addProperty("axis", axes[nonZero]);
      out.addProperty("angle", round(angle));
      if (element.has("rescale") && element.get("rescale").isJsonPrimitive() && element.get("rescale").getAsBoolean()) {
         out.addProperty("rescale", true);
      }
      return out;
   }

   private static void warnOnGroupRotation(JsonArray outliner, List<String> warnings, String label) {
      for (JsonElement node : outliner) {
         if (!node.isJsonObject()) {
            continue;
         }
         JsonObject group = node.getAsJsonObject();
         JsonArray rotation = arr(group, "rotation");
         for (JsonElement value : rotation) {
            if (Math.abs(value.getAsDouble()) > 1e-9) {
               warnings.add(label + ": group '" + str(group, "name", "?") + "' is rotated; group rotation is not applied to Java models. Rotate the cubes themselves.");
               break;
            }
         }
         warnOnGroupRotation(arr(group, "children"), warnings, label);
      }
   }

   /**
    * HMCCosmetics/CosmeticsCore lift a worn backpack item, so it floats unless the display is lowered. Minecraft clamps display
    * translation to -80..80, which a big model needs more than; so (like auto-rp-converter's backpack variants) the geometry is
    * scaled down around the display pivot and the display scale compensates, and whatever the clamp cannot reach is moved as
    * geometry shift (which the display scale multiplies). Ported from renderers.py _backpack_self_2_transform.
    */
   public static volatile double backpackOffsetY = -115.0;
   private static final double DISPLAY_PIVOT = 8.0;
   private static final double DISPLAY_SCALE_MAX = 4.0;
   private static final double GEOMETRY_SCALE_MIN = 0.5;

   private static double clampTranslation(double value) {
      return Math.max(-80.0, Math.min(80.0, value));
   }

   private static double[] rotateAxis(double[] v, char axis, double degrees) {
      double angle = Math.toRadians(degrees);
      double sin = Math.sin(angle);
      double cos = Math.cos(angle);
      return switch (axis) {
         case 'x' -> new double[] {v[0], v[1] * cos - v[2] * sin, v[1] * sin + v[2] * cos};
         case 'y' -> new double[] {v[0] * cos + v[2] * sin, v[1], -v[0] * sin + v[2] * cos};
         default -> new double[] {v[0] * cos - v[1] * sin, v[0] * sin + v[1] * cos, v[2]};
      };
   }

   private static double[] displayRotate(double[] v, double[] angles, boolean inverse) {
      if (inverse) {
         return rotateAxis(rotateAxis(rotateAxis(v, 'x', -angles[0]), 'y', -angles[1]), 'z', -angles[2]);
      }
      return rotateAxis(rotateAxis(rotateAxis(v, 'z', angles[2]), 'y', angles[1]), 'x', angles[0]);
   }

   private static double[] triple(JsonObject owner, String key, double fallback) {
      double[] out = {fallback, fallback, fallback};
      if (owner.has(key) && owner.get(key).isJsonArray() && owner.getAsJsonArray(key).size() == 3) {
         for (int i = 0; i < 3; i++) {
            out[i] = owner.getAsJsonArray(key).get(i).getAsDouble();
         }
      }
      return out;
   }

   private static JsonArray point(double[] values, double scale, double[] shift) {
      JsonArray out = new JsonArray();
      for (int i = 0; i < 3; i++) {
         out.add(round(values[i] * scale + shift[i]));
      }
      return out;
   }

   private static double[] asArray(JsonArray array) {
      return new double[] {array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble()};
   }

   /** Extra drop for the wearer-only CosmeticsCore model (config addon.backpack-self-offset-y); auto-rp-converter BACKPACK_SELF_2_WORLD_OFFSET_Y. */
   public static volatile double backpackSelfOffsetY = -51.0;
   private static final double SELF_GEOMETRY_SCALE_MIN = 0.25;

   private static void lowerBackpack(JsonObject model, double offsetY, double geometryScaleMin) {
      JsonObject display = model.has("display") ? model.getAsJsonObject("display") : new JsonObject();
      JsonArray elements = model.has("elements") ? model.getAsJsonArray("elements") : new JsonArray();
      model.add("display", display);
      JsonObject head = display.has("head") ? display.getAsJsonObject("head") : new JsonObject();
      double[] translation = triple(head, "translation", 0.0);
      double[] rotation = triple(head, "rotation", 0.0);
      double baseScale = triple(head, "scale", 1.0)[0];
      double[] target = {translation[0], translation[1] + offsetY, translation[2]};

      double[] mins = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
      double[] maxs = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
      for (JsonElement element : elements) {
         JsonObject cube = element.getAsJsonObject();
         double[] from = asArray(cube.getAsJsonArray("from"));
         double[] to = asArray(cube.getAsJsonArray("to"));
         for (int i = 0; i < 3; i++) {
            mins[i] = Math.min(mins[i], Math.min(from[i], to[i]));
            maxs[i] = Math.max(maxs[i], Math.max(from[i], to[i]));
         }
      }
      boolean hasGeometry = elements.size() > 0;

      double geometryScale = Math.max(geometryScaleMin, baseScale / DISPLAY_SCALE_MAX);
      double displayScale = Math.min(DISPLAY_SCALE_MAX, baseScale / geometryScale);
      double pivotShift = DISPLAY_PIVOT * (1.0 - geometryScale);
      double[] required = new double[3];
      for (int i = 0; i < 3; i++) {
         required[i] = (target[i] - clampTranslation(target[i])) / displayScale;
      }
      double[] rotatedRequired = displayRotate(required, rotation, true);
      double[] geometryShift = new double[3];
      for (int i = 0; i < 3; i++) {
         geometryShift[i] = pivotShift + rotatedRequired[i];
      }
      double[] legal = new double[3];
      if (hasGeometry) {
         for (int i = 0; i < 3; i++) {
            double minShift = -16.0 - mins[i] * geometryScale;
            double maxShift = 32.0 - maxs[i] * geometryScale;
            geometryShift[i] = Math.max(minShift, Math.min(maxShift, geometryShift[i]));
         }
         double[] pivotDelta = new double[3];
         for (int i = 0; i < 3; i++) {
            pivotDelta[i] = geometryShift[i] - pivotShift;
         }
         double[] actual = displayRotate(pivotDelta, rotation, false);
         for (int i = 0; i < 3; i++) {
            legal[i] = clampTranslation(target[i] - actual[i] * displayScale);
         }
         for (JsonElement element : elements) {
            JsonObject cube = element.getAsJsonObject();
            cube.add("from", point(asArray(cube.getAsJsonArray("from")), geometryScale, geometryShift));
            cube.add("to", point(asArray(cube.getAsJsonArray("to")), geometryScale, geometryShift));
            if (cube.has("rotation") && cube.get("rotation").isJsonObject() && cube.getAsJsonObject("rotation").has("origin")) {
               JsonObject cubeRotation = cube.getAsJsonObject("rotation");
               cubeRotation.add("origin", point(asArray(cubeRotation.getAsJsonArray("origin")), geometryScale, geometryShift));
            }
         }
      } else {
         for (int i = 0; i < 3; i++) {
            legal[i] = clampTranslation(target[i]);
         }
         displayScale = baseScale;
      }
      JsonArray translationOut = new JsonArray();
      JsonArray scaleOut = new JsonArray();
      for (int i = 0; i < 3; i++) {
         translationOut.add(round(legal[i]));
         scaleOut.add(round(displayScale));
      }
      head.add("translation", translationOut);
      head.add("scale", scaleOut);
      display.add("head", head);
   }

   private static JsonObject displayOf(JsonObject display) {
      JsonObject out = new JsonObject();
      for (Map.Entry<String, JsonElement> entry : display.entrySet()) {
         if (DISPLAY_KEYS.contains(entry.getKey()) && entry.getValue().isJsonObject()) {
            JsonObject transform = new JsonObject();
            for (String key : new String[] {"rotation", "translation", "scale"}) {
               JsonArray values = arr(entry.getValue().getAsJsonObject(), key);
               if (values.size() == 3) {
                  JsonArray rounded = new JsonArray();
                  for (JsonElement value : values) {
                     rounded.add(round(value.getAsDouble()));
                  }
                  transform.add(key, rounded);
               }
            }
            if (transform.size() > 0) {
               out.add(entry.getKey(), transform);
            }
         }
      }
      return out;
   }

   private static JsonArray inflateArray(JsonArray values, double delta, String name) throws IOException {
      if (values.size() != 3) {
         throw new IOException("cube '" + name + "' has no from/to");
      }
      JsonArray out = new JsonArray();
      for (JsonElement value : values) {
         out.add(round(value.getAsDouble() + delta));
      }
      return out;
   }

   private static void wipeGenerated(Path root) throws IOException {
      for (String name : new String[] {"models", "sources", "textures"}) {
         Path dir = root.resolve(name);
         if (Files.isDirectory(dir)) {
            try (Stream<Path> walk = Files.walk(dir)) {
               for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                  Files.deleteIfExists(path);
               }
            }
         }
      }
      Files.deleteIfExists(root.resolve("items.yml"));
   }

   private static void write(Path target, byte[] bytes) throws IOException {
      Files.createDirectories(target.getParent());
      Files.write(target, bytes);
   }

   public static String sanitize(String raw) {
      String lowered = raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "_").replaceAll("^_+|_+$", "");
      return lowered.isEmpty() ? "unnamed" : lowered;
   }

   public static String normalizeId(String raw, String kind) throws IOException {
      String normalized = raw.toLowerCase(Locale.ROOT);
      if (!raw.equals(normalized) || !ID.matcher(normalized).matches()) {
         throw new IOException("invalid " + kind + " '" + raw + "': use lowercase letters, digits, '.', '_' or '-'");
      }
      return normalized;
   }

   public static String quote(String value) {
      return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\"";
   }

   private static double round(double value) {
      return Math.round(value * 10000.0) / 10000.0;
   }

   private static JsonObject obj(JsonObject parent, String key) {
      return parent != null && parent.has(key) && parent.get(key).isJsonObject() ? parent.getAsJsonObject(key) : new JsonObject();
   }

   private static JsonArray arr(JsonObject parent, String key) {
      return parent != null && parent.has(key) && parent.get(key).isJsonArray() ? parent.getAsJsonArray(key) : new JsonArray();
   }

   private static String str(JsonObject parent, String key, String fallback) {
      return parent != null && parent.has(key) && parent.get(key).isJsonPrimitive() ? parent.get(key).getAsString() : fallback;
   }

   private static double num(JsonObject parent, String key, double fallback) {
      if (parent != null && parent.has(key) && parent.get(key).isJsonPrimitive()) {
         try {
            return parent.get(key).getAsDouble();
         } catch (NumberFormatException ignored) {
            return fallback;
         }
      }
      return fallback;
   }
}
