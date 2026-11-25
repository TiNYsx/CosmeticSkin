package dev.tinysx.cosmeticskin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.tinysx.cosmeticskin.model.AttachmentTransform;
import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.CosmeticType;
import dev.tinysx.cosmeticskin.model.ProceduralEffect;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.EquipmentSlot;

public final class CosmeticRegistry {
   private static final Pattern ID = Pattern.compile("[a-z0-9._-]+");
   private final Map<String, CosmeticDefinition> cosmetics;
   private final List<ProceduralEffect> proceduralEffects;

   private CosmeticRegistry(Map<String, CosmeticDefinition> cosmetics, List<ProceduralEffect> proceduralEffects) {
      this.cosmetics = Map.copyOf(cosmetics);
      this.proceduralEffects = List.copyOf(proceduralEffects);
   }

   public static CosmeticRegistry load(Path assetsDirectory) throws IOException {
      return load(assetsDirectory, ProceduralEffectFile.empty());
   }

   public static CosmeticRegistry load(Path assetsDirectory, ProceduralEffectFile effectFile) throws IOException {
      if (!Files.isDirectory(assetsDirectory)) {
         throw new IOException("Missing assets directory: " + assetsDirectory);
      } else {
         Map<String, CosmeticDefinition> loaded = new LinkedHashMap<>();

         try (Stream<Path> directories = Files.list(assetsDirectory)) {
            for (Path namespaceRoot : directories.filter(x$0 -> Files.isDirectory(x$0))
               .sorted(Comparator.comparing(path -> path.getFileName().toString()))
               .toList()) {
               Path itemsFile = namespaceRoot.resolve("items.yml");
               if (Files.isRegularFile(itemsFile)) {
                  String namespace = normalizeId(namespaceRoot.getFileName().toString(), "pack directory name");
                  loadPack(itemsFile, namespace, namespaceRoot, effectFile.effects(), loaded);
               }
            }
         }

         if (loaded.isEmpty()) {
            throw new IOException("No assets/<pack>/items.yml files with cosmetics were found.");
         } else {
            int textureSkinCount = loaded.values().stream().flatMap(cosmeticx -> cosmeticx.skins().stream()).mapToInt(skin -> skin.procedural() ? 0 : 1).sum();
            int selectorCount = textureSkinCount + (int)effectFile.effects().stream().filter(effect -> !effect.filter()).count();
            if (selectorCount > 255) {
               throw new IOException(
                  "The shader selector supports at most 255 selectors; found "
                     + textureSkinCount
                     + " texture skins plus "
                     + effectFile.effects().stream().filter(effect -> !effect.filter()).count()
                     + " shared procedural skins."
               );
            } else {
               for (CosmeticDefinition cosmetic : loaded.values()) {
                  validateModel(assetsDirectory, cosmetic);
               }

               return new CosmeticRegistry(loaded, effectFile.effects().stream().filter(effect -> !effect.filter()).toList());
            }
         }
      }
   }

   private static void loadPack(
      Path itemsFile, String namespace, Path namespaceRoot, List<ProceduralEffect> proceduralEffects, Map<String, CosmeticDefinition> loaded
   ) throws IOException {
      YamlConfiguration yaml = YamlConfiguration.loadConfiguration(itemsFile.toFile());
      ConfigurationSection root = yaml.getConfigurationSection("items");
      if (root == null) {
         throw new IOException(itemsFile + " has no 'items' section.");
      } else {
         for (String rawId : root.getKeys(false)) {
            String id = normalizeId(rawId, "cosmetic");
            if (loaded.containsKey(id)) {
               throw new IOException("Duplicate cosmetic id '" + id + "' in " + itemsFile + ". Cosmetic IDs are global.");
            }

            ConfigurationSection section = root.getConfigurationSection(rawId);
            if (section != null) {
               Material material = Material.matchMaterial(section.getString("material", ""));
               if (material == null || material == Material.AIR || material == Material.CAVE_AIR || material == Material.VOID_AIR) {
                  throw new IOException("Invalid material for cosmetic '" + id + "'.");
               }

               int customModelData = section.getInt("custom-model-data", -1);
               if (customModelData < 0) {
                  throw new IOException("custom-model-data must be non-negative for cosmetic '" + id + "'.");
               }

               String declaredNamespace = section.getString("pack");
               if (declaredNamespace != null && !declaredNamespace.isBlank() && !normalizeId(declaredNamespace, "pack name").equals(namespace)) {
                  throw new IOException("The optional pack value for '" + id + "' must match directory '" + namespace + "'.");
               }

               String modelPath = section.getString("model", id + ".json").replace('\\', '/');
               if (!modelPath.endsWith(".json")) {
                  throw new IOException("Model for '" + id + "' must end in .json.");
               }

               Path model = namespaceRoot.resolve("models").resolve(modelPath).normalize();
               requireInside(namespaceRoot.resolve("models"), model);
               if (!Files.isRegularFile(model)) {
                  throw new IOException("Missing model for '" + id + "': " + model);
               }

               Path skinDirectory = namespaceRoot.resolve("sources").resolve(id);
               List<SkinDefinition> skins = withProceduralSkins(loadSkins(skinDirectory), proceduralEffects, id);
               if (skins.isEmpty()) {
                  throw new IOException("No PNG skins or procedural effects are available for cosmetic '" + id + "'.");
               }

               String displayName = section.getString("display-name", id);
               EquipmentSlot equipmentSlot = parseSlot(section.getString("slot"), id);
               CosmeticType type = parseType(section.getString("type"), equipmentSlot, id);
               if (equipmentSlot == null) {
                  equipmentSlot = type.defaultSlot();
               }

               if (type.attachment() && equipmentSlot != null) {
                  throw new IOException("Attachment cosmetic '" + id + "' cannot also use equipment slot " + equipmentSlot + ".");
               }

               if (!type.attachment() && type != CosmeticType.ITEM && equipmentSlot != type.defaultSlot()) {
                  throw new IOException("Cosmetic '" + id + "' type " + type + " requires slot " + type.defaultSlot() + ", not " + equipmentSlot + ".");
               }

               AttachmentTransform attachment = parseAttachment(section, type, id);
               String permission = section.getString("permission", "").trim().toLowerCase(Locale.ROOT);
               if (!permission.isEmpty() && !ID.matcher(permission).matches()) {
                  throw new IOException("Invalid permission node '" + permission + "' for cosmetic '" + id + "'.");
               }

               loaded.put(
                  id,
                  new CosmeticDefinition(
                     id, namespace, modelPath, material, customModelData, displayName, namespaceRoot, model, equipmentSlot, type, attachment, permission, skins
                  )
               );
            }
         }
      }
   }

   private static void validateModel(Path assetsDirectory, CosmeticDefinition cosmetic) throws IOException {
      JsonObject root;
      try {
         JsonElement parsed = JsonParser.parseString(Files.readString(cosmetic.modelFile()));
         if (!parsed.isJsonObject()) {
            throw new IOException("Model '" + cosmetic.id() + "' must contain a JSON object.");
         }

         root = parsed.getAsJsonObject();
      } catch (JsonParseException var7) {
         throw new IOException("Invalid JSON in model '" + cosmetic.id() + "': " + var7.getMessage(), var7);
      }

      JsonObject textures = root.has("textures") && root.get("textures").isJsonObject() ? root.getAsJsonObject("textures") : null;
      if (textures != null && textures.has("skin") && textures.get("skin").isJsonPrimitive()) {
         if (!Files.readString(cosmetic.modelFile()).contains("#skin")) {
            throw new IOException("Model '" + cosmetic.id() + "' must use #skin on at least one model face.");
         } else {
            for (Entry<String, JsonElement> entry : textures.entrySet()) {
               if (!entry.getKey().equals("skin") && entry.getValue().isJsonPrimitive()) {
                  String reference = entry.getValue().getAsString();
                  if (!reference.startsWith("#")) {
                     validateResourceReference(assetsDirectory, cosmetic, reference, "texture", ".png");
                  }
               }
            }

            if (root.has("parent") && root.get("parent").isJsonPrimitive()) {
               validateResourceReference(assetsDirectory, cosmetic, root.get("parent").getAsString(), "model", ".json");
            }
         }
      } else {
         throw new IOException("Model '" + cosmetic.id() + "' must declare textures.skin for the #skin marker.");
      }
   }

   private static void validateResourceReference(Path assetsDirectory, CosmeticDefinition cosmetic, String reference, String directory, String extension) throws IOException {
      int separator = reference.indexOf(58);
      String namespace = separator < 0 ? "minecraft" : reference.substring(0, separator);
      String path = separator < 0 ? reference : reference.substring(separator + 1);
      if (!namespace.equals("minecraft")) {
         normalizeId(namespace, directory + " namespace");
         if (!namespace.equals(cosmetic.namespace())) {
            throw new IOException(
               "Model '"
                  + cosmetic.id()
                  + "' references custom "
                  + directory
                  + " '"
                  + reference
                  + "' outside its own namespace. Move it under assets/"
                  + cosmetic.namespace()
                  + "/"
                  + directory
                  + "s and use "
                  + cosmetic.namespace()
                  + ":<path>."
            );
         } else if (!directory.equals("texture") || !path.startsWith("item/") && !path.startsWith("block/")) {
            Path namespaceRoot = assetsDirectory.resolve(namespace).normalize();
            Path resource = namespaceRoot.resolve(directory + "s").resolve(path + extension).normalize();
            requireInside(namespaceRoot.resolve(directory + "s"), resource);
            if (!Files.isRegularFile(resource)) {
               throw new IOException("Model '" + cosmetic.id() + "' references missing " + directory + " '" + reference + "' (expected " + resource + ").");
            }
         } else {
            throw new IOException(
               "Model '"
                  + cosmetic.id()
                  + "' uses custom texture '"
                  + reference
                  + "' in a reserved atlas subtree. Move the PNG directly under assets/"
                  + cosmetic.namespace()
                  + "/textures and remove the item/ or block/ prefix."
            );
         }
      }
   }

   private static List<SkinDefinition> loadSkins(Path directory) throws IOException {
      if (!Files.isDirectory(directory)) {
         return List.of();
      } else {
         List<SkinDefinition> result = new ArrayList<>();

         try (Stream<Path> paths = Files.list(directory)) {
            for (Path texture : paths.filter(x$0 -> Files.isRegularFile(x$0))
               .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
               .filter(path -> !path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith("_mark.png"))
               .sorted(Comparator.comparing(path -> path.getFileName().toString()))
               .toList()) {
               String fileName = texture.getFileName().toString();
               String skinId = normalizeId(fileName.substring(0, fileName.length() - 4), "skin");
               validateSkinDimensions(texture);
               Path metadata = texture.resolveSibling(fileName + ".mcmeta");
               // <skin>_mark.png next to <skin>.png: magenta pixels = where shader effects may appear (same size as the skin).
               Path mark = texture.resolveSibling(fileName.substring(0, fileName.length() - 4) + "_mark.png");
               if (Files.isRegularFile(mark)) {
                  requireSameSize(texture, mark);
               } else {
                  mark = null;
               }
               result.add(new SkinDefinition(skinId, texture, Files.isRegularFile(metadata) ? metadata : null, null, mark));
            }
         }

         return List.copyOf(result);
      }
   }

   private static List<SkinDefinition> withProceduralSkins(List<SkinDefinition> textureSkins, List<ProceduralEffect> proceduralEffects, String cosmeticId) throws IOException {
      List<SkinDefinition> result = new ArrayList<>(textureSkins);

      SkinDefinition filterBase = textureSkins.stream().filter(skin -> skin.id().equals("default")).findFirst().orElse(textureSkins.isEmpty() ? null : textureSkins.getFirst());
      // A "<skin>_mark.png" partner marks (in magenta) where effects may appear: every plain effect is then applied to
      // those pixels only, and the rest of the texture stays as drawn.
      boolean masked = filterBase != null && filterBase.markFile() != null;

      for (ProceduralEffect effect : proceduralEffects) {
         if (textureSkins.stream().anyMatch(skin -> skin.id().equals(effect.id()))) {
            throw new IOException("Texture skin '" + cosmeticId + "/" + effect.id() + "' uses a reserved built-in procedural skin id.");
         }

         if (effect.filter()) {
            // A filter effect recolours this cosmetic's own texture ("default" if present, else the first one).
            if (filterBase != null) {
               result.add(SkinDefinition.filtered(effect, filterBase));
            }
         } else if (masked) {
            result.add(SkinDefinition.filtered(effect.asKeyed(), filterBase));
         } else {
            result.add(SkinDefinition.procedural(effect));
         }
      }

      return List.copyOf(result);
   }

   private static void requireSameSize(Path texture, Path mark) throws IOException {
      BufferedImage base = ImageIO.read(texture.toFile());
      BufferedImage markImage = ImageIO.read(mark.toFile());
      if (base == null || markImage == null) {
         throw new IOException("Invalid PNG: " + (base == null ? texture : mark));
      }
      if (base.getWidth() != markImage.getWidth() || base.getHeight() != markImage.getHeight()) {
         throw new IOException(
            "Mark texture " + mark.getFileName() + " is " + markImage.getWidth() + "x" + markImage.getHeight() + " but " + texture.getFileName() + " is "
               + base.getWidth() + "x" + base.getHeight() + "; they must be the same size so the magenta lines up."
         );
      }
   }

   private static void validateSkinDimensions(Path texture) throws IOException {
      BufferedImage image = ImageIO.read(texture.toFile());
      if (image == null) {
         throw new IOException("Invalid PNG skin: " + texture);
      } else {
         int width = image.getWidth();
         int height = image.getHeight();
         if (!isPowerOfTwo(width) || !isPowerOfTwo(height)) {
            throw new IOException("Skin dimensions must be powers of two: " + texture + " is " + width + "x" + height + ".");
         } else if (height < width || height % width != 0) {
            throw new IOException("Skin height must be the width times a whole number of vertical frames: " + texture + " is " + width + "x" + height + ".");
         }
      }
   }

   private static boolean isPowerOfTwo(int value) {
      return value > 0 && (value & value - 1) == 0;
   }

   private static String normalizeId(String raw, String kind) throws IOException {
      String normalized = raw.toLowerCase(Locale.ROOT);
      if (raw.equals(normalized) && ID.matcher(normalized).matches()) {
         return normalized;
      } else {
         throw new IOException("Invalid " + kind + " id '" + raw + "'. Use lowercase letters, digits, '.', '_' or '-'.");
      }
   }

   private static EquipmentSlot parseSlot(String raw, String cosmeticId) throws IOException {
      if (raw != null && !raw.isBlank() && !raw.equalsIgnoreCase("none")) {
         try {
            return EquipmentSlot.valueOf(raw.toUpperCase(Locale.ROOT));
         } catch (IllegalArgumentException var3) {
            throw new IOException("Invalid equipment slot '" + raw + "' for cosmetic '" + cosmeticId + "'.");
         }
      } else {
         return null;
      }
   }

   private static CosmeticType parseType(String raw, EquipmentSlot slot, String cosmeticId) throws IOException {
      if (raw != null && !raw.isBlank()) {
         try {
            return CosmeticType.parse(raw);
         } catch (IllegalArgumentException var4) {
            throw new IOException("Invalid cosmetic type '" + raw + "' for cosmetic '" + cosmeticId + "'.");
         }
      } else {
         try {
            return CosmeticType.infer(slot);
         } catch (IllegalArgumentException var5) {
            throw new IOException("Cannot infer cosmetic type for '" + cosmeticId + "'.", var5);
         }
      }
   }

   private static AttachmentTransform parseAttachment(ConfigurationSection section, CosmeticType type, String cosmeticId) throws IOException {
      AttachmentTransform defaults = AttachmentTransform.defaults(type);
      ConfigurationSection attachment = section.getConfigurationSection("attachment");
      if (attachment == null) {
         return defaults;
      } else {
         List<Double> offset = attachment.getDoubleList("offset");
         List<Double> scale = attachment.getDoubleList("scale");
         List<Double> rotation = attachment.getDoubleList("rotation");
         requireVector(offset, "offset", cosmeticId);
         requireVector(scale, "scale", cosmeticId);
         requireVector(rotation, "rotation", cosmeticId);
         int interval = attachment.getInt("update-interval-ticks", defaults.updateIntervalTicks());
         if (interval >= 1 && interval <= 20) {
            return new AttachmentTransform(
               value(offset, 0, defaults.x()),
               value(offset, 1, defaults.y()),
               value(offset, 2, defaults.z()),
               (float)value(scale, 0, defaults.scaleX()),
               (float)value(scale, 1, defaults.scaleY()),
               (float)value(scale, 2, defaults.scaleZ()),
               (float)value(rotation, 0, defaults.pitch()),
               (float)value(rotation, 1, defaults.yaw()),
               (float)value(rotation, 2, defaults.roll()),
               interval
            );
         } else {
            throw new IOException("attachment.update-interval-ticks for '" + cosmeticId + "' must be between 1 and 20.");
         }
      }
   }

   private static void requireVector(List<Double> values, String name, String cosmeticId) throws IOException {
      if (!values.isEmpty() && values.size() != 3) {
         throw new IOException("attachment." + name + " for '" + cosmeticId + "' must contain exactly 3 numbers.");
      }
   }

   private static double value(List<Double> values, int index, double fallback) {
      return values.isEmpty() ? fallback : values.get(index);
   }

   private static void requireInside(Path root, Path candidate) throws IOException {
      Path normalizedRoot = root.toAbsolutePath().normalize();
      Path normalizedCandidate = candidate.toAbsolutePath().normalize();
      if (!normalizedCandidate.startsWith(normalizedRoot)) {
         throw new IOException("Model path leaves the source/models directory: " + candidate);
      }
   }

   public CosmeticDefinition cosmetic(String id) {
      return this.cosmetics.get(id.toLowerCase(Locale.ROOT));
   }

   public List<CosmeticDefinition> all() {
      return this.cosmetics.values().stream().sorted(Comparator.comparing(CosmeticDefinition::id)).toList();
   }

   public int skinIndex(CosmeticDefinition cosmetic, SkinDefinition skin) {
      int index = 0;

      for (CosmeticDefinition candidate : this.all()) {
         for (SkinDefinition candidateSkin : candidate.skins()) {
            if (!candidateSkin.procedural()) {
               if (candidate.equals(cosmetic) && candidateSkin.equals(skin)) {
                  return index;
               }

               index++;
            }
         }
      }

      if (skin.procedural()) {
         int effectIndex = this.proceduralEffects.indexOf(skin.effect());
         if (effectIndex >= 0) {
            return index + effectIndex;
         }
      }

      throw new IllegalArgumentException("Skin is not registered: " + cosmetic.id() + "/" + skin.id());
   }
}
