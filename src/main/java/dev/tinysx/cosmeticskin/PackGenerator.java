package dev.tinysx.cosmeticskin;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.addon.AddonEntry;
import dev.tinysx.cosmeticskin.addon.AddonPackRequest;
import dev.tinysx.cosmeticskin.addon.ItemDefinitionWriter;
import dev.tinysx.cosmeticskin.model.PackFormat;
import dev.tinysx.cosmeticskin.model.EffectImage;
import dev.tinysx.cosmeticskin.model.ProceduralEffect;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

public final class PackGenerator {
   private static final int ATLAS_COLUMNS = 16;
   private static final List<String> DEFAULT_EFFECT_IDS = List.of(
      "matrix",
      "golden_aura",
      "diamond_rain",
      "meteor",
      "clouds",
      "aurora",
      "galaxy",
      "nebula",
      "plasma",
      "rainbow_wave",
      "hologram",
      "glitch",
      "cyber_grid",
      "synthwave_sunset",
      "electric_storm",
      "arcane_runes",
      "portal",
      "enchanted_stars",
      "fireflies",
      "snowfall",
      "rain_window",
      "ocean_waves",
      "lava_flow",
      "toxic_slime",
      "frozen_ice",
      "crystalline",
      "marble",
      "wood_grain",
      "camouflage",
      "checker_pulse",
      "lenticular_ore"
   );
   private static final List<String> DEFAULT_EFFECT_FUNCTIONS = List.of(
      "matrixSkin",
      "goldenAuraSkin",
      "diamondRainSkin",
      "meteorSkin",
      "cloudSkin",
      "auroraSkin",
      "galaxySkin",
      "nebulaSkin",
      "plasmaSkin",
      "rainbowWaveSkin",
      "hologramSkin",
      "glitchSkin",
      "cyberGridSkin",
      "synthwaveSunsetSkin",
      "electricStormSkin",
      "arcaneRunesSkin",
      "portalSkin",
      "enchantedStarsSkin",
      "firefliesSkin",
      "snowfallSkin",
      "rainWindowSkin",
      "oceanWavesSkin",
      "lavaFlowSkin",
      "toxicSlimeSkin",
      "frozenIceSkin",
      "crystallineSkin",
      "marbleSkin",
      "woodGrainSkin",
      "camouflageSkin",
      "checkerPulseSkin",
      "lenticularOreSkin"
   );
   private static final Pattern SKIN_FACE = Pattern.compile("\\{[^{}]*\\\"texture\\\"\\s*:\\s*\\\"#skin\\\"[^{}]*}");
   private static final Pattern FACE_UV = Pattern.compile("(\\\"uv\\\"\\s*:\\s*\\[)([^]]+)(])");
   private static final java.util.logging.Logger LOG = java.util.logging.Logger.getLogger("CosmeticSkin");

   /** 26.3 item vertex shader: vanilla 26.3 layout (#include, locations, OIT/glint defines) plus the skin marker. */
   private static final String VERTEX_26_3 = """
      #version 330
      #extension GL_ARB_separate_shader_objects : require

      #include <minecraft:light.glsl>
      #include <minecraft:fog.glsl>
      #include <minecraft:dynamictransforms.glsl>
      #include <minecraft:projection.glsl>
      #include <minecraft:sample_lightmap.glsl>

      layout(location = 0) in vec3 Position;
      layout(location = 1) in vec4 Color;
      layout(location = 2) in vec2 UV0;
      layout(location = 3) in ivec2 UV1;
      layout(location = 4) in ivec2 UV2;
      #ifdef GLINT_SPECIAL
      layout(location = 5) in vec2 UV3;
      #endif
      layout(location = 6) in vec3 Normal;

      #ifndef OIT_ALPHA_ONLY
      uniform sampler2D Sampler1;
      uniform sampler2D Sampler2;

      layout(location = 0) out float sphericalVertexDistance;
      layout(location = 1) out float cylindricalVertexDistance;
      #endif
      layout(location = 2) out vec4 vertexColor;
      #ifndef OIT_ALPHA_ONLY
      layout(location = 3) out vec4 lightMapColor;
      layout(location = 4) out vec4 overlayColor;
      #endif

      layout(location = 5) out vec2 texCoord0;
      #ifdef GLINT
      layout(location = 6) out vec2 texCoordGlint;
      #endif
      layout(location = 7) flat out int skinSelector;
      layout(location = 8) out vec3 cskinViewDirection;
      layout(location = 9) out vec3 cskinSurfaceNormal;

      void main() {
          vec3 viewPosition = (ModelViewMat * vec4(Position, 1.0)).xyz;
          gl_Position = ProjMat * vec4(viewPosition, 1.0);

          #ifndef OIT_ALPHA_ONLY
          sphericalVertexDistance = fog_spherical_distance(Position);
          cylindricalVertexDistance = fog_cylindrical_distance(Position);
          #endif
          bool marked = abs(Color.b * 255.0 - 254.0) < 0.5 && Color.g > 0.0 && Color.g < 0.999 && Color.r > 0.0;
          skinSelector = marked ? ((int(round(Color.r * 255.0)) - 1) | ((int(round(Color.g * 255.0)) - 1) << 8)) : -1;
          vec4 renderColor = marked ? vec4(1.0) : Color;
          vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, renderColor);
          #ifndef OIT_ALPHA_ONLY
          lightMapColor = sample_lightmap(Sampler2, UV2);
          overlayColor = texelFetch(Sampler1, UV1, 0);
          #endif

          texCoord0 = UV0;
          cskinViewDirection = -viewPosition;
          cskinSurfaceNormal = transpose(inverse(mat3(ModelViewMat))) * Normal;
          #ifdef GLINT
          #ifdef GLINT_SPECIAL
          texCoordGlint = (TextureMat * vec4(UV3, 0.0, 1.0)).xy;
          #else
          texCoordGlint = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
          #endif
          #endif
      }
      """;
   private static final String FRAGMENT_26_3_HEAD = """
      #version 330
      #extension GL_ARB_separate_shader_objects : require

      #include <minecraft:globals.glsl>
      #include <minecraft:fog.glsl>
      #include <minecraft:dynamictransforms.glsl>
      #include <minecraft:oit.glsl>

      uniform sampler2D Sampler0;

      #ifdef GLINT
      uniform sampler2D GlintSampler;
      #endif

      #ifndef OIT_ALPHA_ONLY
      layout(location = 0) in float sphericalVertexDistance;
      layout(location = 1) in float cylindricalVertexDistance;
      #endif
      layout(location = 2) in vec4 vertexColor;
      #ifndef OIT_ALPHA_ONLY
      layout(location = 3) in vec4 lightMapColor;
      layout(location = 4) in vec4 overlayColor;
      #endif
      layout(location = 5) in vec2 texCoord0;
      #ifdef GLINT
      layout(location = 6) in vec2 texCoordGlint;
      #endif
      layout(location = 7) flat in int skinSelector;
      layout(location = 8) in vec3 cskinViewDirection;
      layout(location = 9) in vec3 cskinSurfaceNormal;

      #ifndef OIT_ALPHA_ONLY
      layout(location = 0) out vec4 fragColor;
      #endif

      """;
   private static final String FRAGMENT_26_3_MAIN = """
      #ifndef OIT_ALPHA_ONLY
      vec4 calculateFinalColor(vec4 color, bool procedural) {
          color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
          if (!procedural) color *= lightMapColor;

          #ifdef GLINT
          vec4 glintColor = GlintAlpha * texture(GlintSampler, texCoordGlint);
          color.rgb += glintColor.rgb * glintColor.rgb;
          #endif

          #ifdef OIT_ACCUMULATE
          color = sampleColorForAccumulation(color);
          vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
          #else
          vec4 fogColor = FogColor;
          #endif

          return apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
      }
      #endif

      void main() {
        vec2 sampleUv = texCoord0;
        vec2 texturePixels = vec2(textureSize(Sampler0, 0));
        vec4 color;
        bool procedural = false;
        /*CSKIN_SELECT*/
        #ifdef ALPHA_CUTOUT
        if (color.a < ALPHA_CUTOUT) {
          discard;
        }
        #endif

        color *= vertexColor * ColorModulator;

        #ifdef GLINT
        color.a = max(color.a, GlintAlpha);
        #endif

        #ifdef OIT_ALPHA_ONLY
        executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
        #else
        fragColor = calculateFinalColor(color, procedural);
        #endif
      }
      """;
   private final Path outputDirectory;
   private Map<String, Integer> slots;
   private List<EffectImage> effectImages = List.of();

   /** Persisted selector numbers (see SelectorSlots); without them skins are numbered by position. */
   public PackGenerator withSlots(Map<String, Integer> slots) {
      this.slots = slots;
      return this;
   }

   /** Pictures from the effects folder (docs/effect-images.md); only the ones an effect calls end up in the pack. */
   public PackGenerator withImages(List<EffectImage> images) {
      this.effectImages = images == null ? List.of() : List.copyOf(images);
      return this;
   }

   public PackGenerator(Path outputDirectory) {
      this.outputDirectory = outputDirectory;
   }

   public PackBuildResult build(List<CosmeticDefinition> cosmetics, VersionProfile profile) throws IOException {
      return this.build(cosmetics, profile, null);
   }

   public PackBuildResult build(List<CosmeticDefinition> cosmetics, VersionProfile profile, AddonPackRequest addon) throws IOException {
      if (cosmetics.isEmpty()) {
         throw new IOException("No valid cosmetics are configured.");
      } else if (!profile.hasShader()) {
         return this.buildCompat(cosmetics, profile, addon);
      } else {
         List<PackGenerator.SkinEntry> skins = this.flatten(cosmetics);
         if (skins.isEmpty()) {
            throw new IOException("No texture or procedural skins were found.");
         } else {
            List<PackGenerator.SkinEntry> textureSkins = skins.stream().filter(entry -> !entry.skin().procedural() && !entry.skin().filtered()).toList();
            List<ProceduralEffect> proceduralEffects = skins.stream()
               .filter(entry -> entry.skin().procedural())
               .map(entry -> entry.skin().effect())
               .distinct()
               .toList();
            List<ProceduralEffect> filterEffects = skins.stream()
               .filter(entry -> entry.skin().filtered())
               .map(entry -> entry.skin().effect())
               .distinct()
               .toList();
            List<Path> markFiles = filterEffects.isEmpty() ? List.<Path>of() : textureSkins.stream()
               .filter(entry -> entry.skin().markFile() != null)
               .map(entry -> entry.skin().markFile())
               .distinct()
               .toList();
            int proceduralSelectors = proceduralEffects.size();
            PackGenerator.SlotLayout layout = this.layoutSlots(textureSkins, proceduralEffects, filterEffects);
            List<PackGenerator.SkinEntry> slotSkins = layout.skins();
            int selectorCount = slotSkins.size();
            if (textureSkins.size() > SelectorSlots.MAX_TEXTURES || proceduralSelectors + filterEffects.size() > SelectorSlots.MAX_EFFECTS) {
               throw new IOException(
                  "The item shader supports at most " + SelectorSlots.MAX_TEXTURES + " textures and " + SelectorSlots.MAX_EFFECTS + " effects; found "
                     + textureSkins.size() + " textures and " + (proceduralSelectors + filterEffects.size()) + " effects. See docs/limits.md."
               );
            } else {
               String effectSource = java.util.stream.Stream.concat(proceduralEffects.stream(), filterEffects.stream()).map(ProceduralEffect::sourceFile).findFirst().orElse("");
               PackGenerator.Atlas atlas = this.createAtlas(slotSkins, markFiles, ProceduralEffectFile.usedImages(effectSource, this.effectImages));
               Files.createDirectories(this.outputDirectory);
               Path temporaryZip = this.outputDirectory.resolve("CosmeticSkin.zip.tmp");
               Files.deleteIfExists(temporaryZip);

               try (
                  OutputStream fileOut = new BufferedOutputStream(Files.newOutputStream(temporaryZip));
                  ZipOutputStream zip = new ZipOutputStream(fileOut, StandardCharsets.UTF_8);
               ) {
                  this.writeText(zip, "pack.mcmeta", this.packMetadata(profile));
                  this.writeBytes(zip, "assets/cosmeticskin/textures/skin_atlas.png", atlas.png());
                  this.writeText(zip, "assets/cosmeticskin/textures/skin_atlas.png.mcmeta", this.atlasMetadata(atlas));
                  this.writeText(zip, itemAtlasPath(profile), this.blockAtlasDefinition(cosmetics, Set.of(), true));
                  this.writeText(zip, "assets/minecraft/shaders/core/item.vsh", this.vertexShaderFor(profile.shader()));
                  this.writeText(
                     zip,
                     "assets/minecraft/shaders/core/item.fsh",
                     this.fragmentShaderFor(profile.shader(), this.configurableFragmentShader(atlas, slotSkins, layout, proceduralEffects, filterEffects, markFiles))
                        .replace("/*CSKIN_SELECT*/", this.selectLogic(!filterEffects.isEmpty()))
                  );
                  this.copyReusableAssets(zip, cosmetics);

                  for (CosmeticDefinition cosmetic : cosmetics) {
                     this.writeCosmetic(zip, cosmetic, atlas, layout);
                  }

                  if (addon != null && !addon.entries().isEmpty()) {
                     this.writeAddonItemDefinition(zip, cosmetics, layout, addon);
                  }
               } catch (IOException var21) {
                  Files.deleteIfExists(temporaryZip);
                  throw var21;
               }

               return this.finishZip(temporaryZip, cosmetics.size(), skins.size(), profile.format());
            }
         }
      }
   }

   /**
    * Addon mode: the provider plugin (HMCCosmetics / CosmeticsCore) hands out {@code material + custom-model-data},
    * so the skin selector cannot come from the item's components. Instead each custom-model-data value maps to our
    * model with the selector baked in as a constant tint.
    */
   private void writeAddonItemDefinition(
      ZipOutputStream zip, List<CosmeticDefinition> cosmetics, PackGenerator.SlotLayout layout, AddonPackRequest addon
   ) throws IOException {
      Map<String, CosmeticDefinition> byId = new HashMap<>();
      cosmetics.forEach(cosmetic -> byId.put(cosmetic.id(), cosmetic));
      List<ItemDefinitionWriter.Entry> entries = new ArrayList<>();
      for (AddonEntry entry : addon.entries()) {
         CosmeticDefinition cosmetic = byId.get(entry.cosmeticId());
         SkinDefinition skin = cosmetic == null ? null : cosmetic.skin(entry.skinId());
         if (skin == null) {
            continue;
         }
         int[] tint = layout.tintOf(cosmetic, skin);
         String modelId = cosmetic.modelPath().substring(0, cosmetic.modelPath().length() - ".json".length());
         boolean dyed = skin.id().equals(DyeSupport.dyeSkinId(cosmetic)) && !skin.procedural() && !skin.filtered();
         int color = dyed ? ItemDefinitionWriter.DYE_TINT : ItemDefinitionWriter.selectorColor(tint[0], tint[1]);
         String entryModel = cosmetic.namespace() + ":" + (dyed ? modelId + "_dye" : modelId);
         entries.add(new ItemDefinitionWriter.Entry(entry.cmd(), entryModel, color));
         if (addon.perEntryModels()) {
            this.writeText(zip, perEntryPath(entry), ItemDefinitionWriter.buildSingle(entryModel, color));
         }
         if (entry.hasSelf() && cosmetic.hasSelfModel()) {
            String selfId = cosmetic.selfModelPath().substring(0, cosmetic.selfModelPath().length() - ".json".length());
            entries.add(new ItemDefinitionWriter.Entry(entry.selfCmd(), cosmetic.namespace() + ":" + (dyed ? selfId + "_dye" : selfId), color));
         }
      }
      if (!entries.isEmpty()) {
         this.writeText(
            zip,
            "assets/minecraft/items/" + addon.material().toLowerCase(Locale.ROOT) + ".json",
            ItemDefinitionWriter.build(addon.material(), entries, addon.existingDefinition())
         );
      }
   }

   /**
    * Gives every distinct texture a cell and every effect an effect number, both persisted (see SelectorSlots). The shader indexes its
    * tables by these numbers, so a number that is no longer used stays empty instead of letting others move (owned items carry them).
    */
   private PackGenerator.SlotLayout layoutSlots(List<PackGenerator.SkinEntry> textureSkins, List<ProceduralEffect> procedural, List<ProceduralEffect> filters) {
      Map<String, Integer> numbers = this.slots;
      if (numbers == null) {
         List<String> keys = new ArrayList<>();
         textureSkins.forEach(entry -> keys.add(CosmeticRegistry.textureKey(entry.cosmetic().id(), entry.skin().id())));
         procedural.forEach(effect -> keys.add(CosmeticRegistry.effectKey(effect)));
         filters.forEach(effect -> keys.add(CosmeticRegistry.effectKey(effect)));
         numbers = SelectorSlots.sequential(keys);
      }
      int size = 0;
      Map<String, Integer> textureSlot = new HashMap<>();
      for (PackGenerator.SkinEntry entry : textureSkins) {
         String key = CosmeticRegistry.textureKey(entry.cosmetic().id(), entry.skin().id());
         Integer slot = numbers.get(key);
         if (slot == null) {
            throw new IllegalStateException("No texture number for " + key);
         }
         textureSlot.put(key, slot);
         size = Math.max(size, slot + 1);
      }
      List<PackGenerator.SkinEntry> skins = new ArrayList<>(Collections.nCopies(size, (PackGenerator.SkinEntry)null));
      for (PackGenerator.SkinEntry entry : textureSkins) {
         skins.set(textureSlot.get(CosmeticRegistry.textureKey(entry.cosmetic().id(), entry.skin().id())), entry);
      }
      Map<String, Integer> effectCode = new HashMap<>();
      int codes = 1;
      List<ProceduralEffect> all = new ArrayList<>(procedural);
      all.addAll(filters);
      for (ProceduralEffect effect : all) {
         Integer code = numbers.get(CosmeticRegistry.effectKey(effect));
         if (code == null) {
            throw new IllegalStateException("No effect number for " + CosmeticRegistry.effectKey(effect));
         }
         effectCode.put(CosmeticRegistry.effectKey(effect), code);
         codes = Math.max(codes, code + 1);
      }
      int[] kind = new int[codes];
      int[] index = new int[codes];
      for (int i = 0; i < procedural.size(); i++) {
         kind[effectCode.get(CosmeticRegistry.effectKey(procedural.get(i)))] = 1;
         index[effectCode.get(CosmeticRegistry.effectKey(procedural.get(i)))] = i;
      }
      for (int i = 0; i < filters.size(); i++) {
         kind[effectCode.get(CosmeticRegistry.effectKey(filters.get(i)))] = 2;
         index[effectCode.get(CosmeticRegistry.effectKey(filters.get(i)))] = i;
      }
      return new PackGenerator.SlotLayout(skins, kind, index, textureSlot, effectCode);
   }

   /** @param kind per effect number: 0 none, 1 whole-face procedural effect, 2 filter on the texture; @param index position in that kind's dispatch */
   private record SlotLayout(List<PackGenerator.SkinEntry> skins, int[] kind, int[] index, Map<String, Integer> textureSlot, Map<String, Integer> effectCode) {
      /** @return {texture number, effect number}; procedural skins read no texture so they use 0. */
      int[] tintOf(CosmeticDefinition cosmetic, SkinDefinition skin) {
         int texture = skin.procedural() ? 0 : this.textureSlot.get(CosmeticRegistry.textureKeyOf(cosmetic, skin));
         int effect = skin.effect() == null ? 0 : this.effectCode.get(CosmeticRegistry.effectKey(skin.effect()));
         return new int[]{texture, effect};
      }
   }

   /** Pack path of the per-entry item definition that {@link AddonEntry#itemModel()} names. */
   private static String perEntryPath(AddonEntry entry) {
      return "assets/cosmeticskin/items/" + entry.itemModel().substring("cosmeticskin:".length()) + ".json";
   }

   private PackBuildResult finishZip(Path temporaryZip, int cosmeticCount, int skinCount, PackFormat format) throws IOException {
      byte[] digest = this.sha1(temporaryZip);
      String digestHex = HexFormat.of().formatHex(digest);
      Path immutableZip = this.outputDirectory.resolve("CosmeticSkin-" + digestHex + ".zip");
      this.moveAtomically(temporaryZip, immutableZip);
      Path stableTemporary = this.outputDirectory.resolve("CosmeticSkin.zip.publish");
      Path stableZip = this.outputDirectory.resolve("CosmeticSkin.zip");

      try {
         Files.copy(immutableZip, stableTemporary, StandardCopyOption.REPLACE_EXISTING);
         this.moveAtomically(stableTemporary, stableZip);
      } catch (IOException exception) {
         Files.deleteIfExists(stableTemporary);
         throw exception;
      }

      return new PackBuildResult(immutableZip, digest, cosmeticCount, skinCount, format);
   }

   /**
    * Versions without a core/item shader (1.21 - 1.21.11): one model per texture skin, each pointing at its own PNG.
    * Procedural effects need the shader and are skipped.
    */
   private PackBuildResult buildCompat(List<CosmeticDefinition> cosmetics, VersionProfile profile, AddonPackRequest addon) throws IOException {
      List<PackGenerator.SkinEntry> textureSkins = this.flatten(cosmetics).stream().filter(entry -> !entry.skin().procedural() && !entry.skin().filtered()).toList();
      long skipped = this.flatten(cosmetics).stream().filter(entry -> entry.skin().procedural() || entry.skin().filtered()).count();
      if (skipped > 0) {
         LOG.warning("Minecraft " + profile.version() + " has no item shader: " + skipped + " procedural effect skin(s) are skipped (only texture skins work below 26.1).");
      }
      if (textureSkins.isEmpty()) {
         throw new IOException("Minecraft " + profile.version() + " has no item shader, so only texture skins work, and none were found.");
      }
      Files.createDirectories(this.outputDirectory);
      Path temporaryZip = this.outputDirectory.resolve("CosmeticSkin.zip.tmp");
      Files.deleteIfExists(temporaryZip);
      Set<String> sprites = new HashSet<>();
      Map<String, String> modelOf = new HashMap<>();
      try (
         OutputStream fileOut = new BufferedOutputStream(Files.newOutputStream(temporaryZip));
         ZipOutputStream zip = new ZipOutputStream(fileOut, StandardCharsets.UTF_8);
      ) {
         this.writeText(zip, "pack.mcmeta", this.packMetadata(profile));
         this.copyReusableAssets(zip, cosmetics);
         for (PackGenerator.SkinEntry entry : textureSkins) {
            CosmeticDefinition cosmetic = entry.cosmetic();
            SkinDefinition skin = entry.skin();
            String sprite = "skins/" + cosmetic.id() + "/" + skin.id();
            sprites.add("cosmeticskin:" + sprite);
            this.copyFile(zip, "assets/cosmeticskin/textures/" + sprite + ".png", skin.textureFile());
            if (skin.animated()) {
               this.copyFile(zip, "assets/cosmeticskin/textures/" + sprite + ".png.mcmeta", skin.animationMetadataFile());
            }
            String base = cosmetic.modelPath().substring(0, cosmetic.modelPath().length() - ".json".length());
            String model = withoutTintFlags(Files.readString(cosmetic.modelFile(), StandardCharsets.UTF_8))
               .replaceAll("(\"skin\"\\s*:\\s*)\"[^\"]*\"", "$1\"cosmeticskin:" + sprite + "\"");
            this.writeText(zip, "assets/" + cosmetic.namespace() + "/models/" + base + "__" + skin.id() + ".json", model);
            modelOf.put(cosmetic.id() + "/" + skin.id(), cosmetic.namespace() + ":" + base + "__" + skin.id());
         }
         this.writeText(zip, itemAtlasPath(profile), this.blockAtlasDefinition(cosmetics, sprites, false));
         if (addon != null && !addon.entries().isEmpty()) {
            List<ItemDefinitionWriter.Entry> entries = new ArrayList<>();
            for (AddonEntry entry : addon.entries()) {
               String model = modelOf.get(entry.cosmeticId() + "/" + entry.skinId());
               if (model != null) {
                  entries.add(new ItemDefinitionWriter.Entry(entry.cmd(), model, ItemDefinitionWriter.NO_TINT));
                  if (addon.perEntryModels() && profile.itemDefinitions()) {
                     this.writeText(zip, perEntryPath(entry), ItemDefinitionWriter.buildSingle(model, ItemDefinitionWriter.NO_TINT));
                  }
               }
            }
            String material = addon.material().toLowerCase(Locale.ROOT);
            if (!entries.isEmpty() && profile.itemDefinitions()) {
               this.writeText(zip, "assets/minecraft/items/" + material + ".json", ItemDefinitionWriter.build(addon.material(), entries, addon.existingDefinition()));
            } else if (!entries.isEmpty()) {
               this.writeText(zip, "assets/minecraft/models/item/" + material + ".json", ItemDefinitionWriter.buildLegacy(addon.material(), entries, null));
            }
         }
      } catch (IOException exception) {
         Files.deleteIfExists(temporaryZip);
         throw exception;
      }
      return this.finishZip(temporaryZip, cosmetics.size(), textureSkins.size(), profile.format());
   }

   private String vertexShaderFor(VersionProfile.Shader shader) {
      String v2 = this.atlasVertexShader();
      return switch (shader) {
         case ITEM_26_1 -> v2.replace("uniform sampler2D Sampler1;\n", "").replace("out vec4 overlayColor;\n", "").replace("  overlayColor = texelFetch(Sampler1, UV1, 0);\n", "");
         case ITEM_26_3 -> VERTEX_26_3;
         default -> v2;
      };
   }

   private String fragmentShaderFor(VersionProfile.Shader shader, String fragment26_2) throws IOException {
      switch (shader) {
         case ITEM_26_1:
            return fragment26_2.replace("in vec4 overlayColor;\n", "").replace("  color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);\n", "");
         case ITEM_26_3:
            int commonStart = fragment26_2.indexOf("const float CELL_W");
            int mainStart = fragment26_2.indexOf("void main()");
            if (commonStart < 0 || mainStart < commonStart) {
               throw new IOException("Could not convert the item shader for 26.3.");
            }
            return FRAGMENT_26_3_HEAD + fragment26_2.substring(commonStart, mainStart) + FRAGMENT_26_3_MAIN;
         default:
            return fragment26_2;
      }
   }

   private void moveAtomically(Path source, Path destination) throws IOException {
      try {
         Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException var4) {
         Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
      }
   }

   private List<PackGenerator.SkinEntry> flatten(List<CosmeticDefinition> cosmetics) {
      List<PackGenerator.SkinEntry> result = new ArrayList<>();

      for (CosmeticDefinition cosmetic : cosmetics) {
         for (SkinDefinition skin : cosmetic.skins()) {
            result.add(new PackGenerator.SkinEntry(cosmetic, skin));
         }
      }

      return result;
   }

   /**
    * The procedural shaders read their UVs relative to the atlas origin, which only holds when the skin sprite is the first one Minecraft stitches
    * into the items atlas (top-left). The stitcher places the tallest sprites first, so the skin atlas is padded with transparent rows to be taller
    * than any texture a typical pack (Nexo, Oraxen, ItemsAdder, ...) adds. Padding below the cells changes nothing else.
    */
   private static final int MIN_ATLAS_HEIGHT = 1024;

   /**
    * Another plugin may re-register the skin sprite at a different spot of the items atlas (ItemsAdder copies it to its own sprite, for example), so
    * the shader cannot assume the sprite starts at the atlas origin. One extra cell holds a coordinate map: its pixel (x, y) stores x and y as 12-bit
    * numbers (red = x low byte, green = y low byte, blue = high nibbles). The shader reads the map pixel that lies at the same offset inside the map
    * cell as the fragment does inside the model's cell, which gives the sprite origin back (see cskinLocalUv). docs/sprite-origin.md has the details.
    */
   private static final int PLACEHOLDER_COORD_CELL = 1;

   private static BufferedImage coordinateMap(int width, int height) {
      BufferedImage map = new BufferedImage(width, height, 2);
      for (int y = 0; y < height; y++) {
         for (int x = 0; x < width; x++) {
            int blue = x >> 8 & 15 | (y >> 8 & 15) << 4;
            map.setRGB(x, y, 0xFF000000 | (x & 255) << 16 | (y & 255) << 8 | blue);
         }
      }
      return map;
   }

   private PackGenerator.Atlas createAtlas(List<PackGenerator.SkinEntry> skins, List<Path> markFiles, List<EffectImage> effectPictures) throws IOException {
      if (skins.stream().allMatch(Objects::isNull)) {
         return this.createProceduralPlaceholderAtlas(effectPictures);
      } else {
         List<BufferedImage> images = new ArrayList<>();
         List<PackGenerator.FrameData> frameData = new ArrayList<>();
         int cellWidth = 0;
         int cellHeight = 0;

         for (PackGenerator.SkinEntry entry : skins) {
            if (entry == null) {
               images.add(null); // unused selector number: stays an empty cell so later skins do not move
               frameData.add(new PackGenerator.FrameData(1, 1));
               continue;
            }
            BufferedImage image = ImageIO.read(entry.skin().textureFile().toFile());
            if (image == null) {
               throw new IOException("Invalid PNG skin: " + entry.skin().textureFile());
            }

            if (this.isPowerOfTwo(image.getWidth()) && this.isPowerOfTwo(image.getHeight())) {
               if (image.getHeight() >= image.getWidth() && image.getHeight() % image.getWidth() == 0) {
                  images.add(image);
                  cellWidth = Math.max(cellWidth, image.getWidth());
                  cellHeight = Math.max(cellHeight, image.getHeight());
                  int frames = Math.max(1, image.getHeight() / image.getWidth());
                  int frametime = this.readFrameTime(entry.skin());
                  frameData.add(new PackGenerator.FrameData(frames, frametime));
                  continue;
               }

               throw new IOException("Skin height must contain whole vertical frames: " + entry.skin().textureFile());
            }

            throw new IOException("Skin dimensions must be powers of two: " + entry.skin().textureFile());
         }

         // Mark textures follow the selector cells in the atlas (cell index = skins.size() + position); they are not selectors.
         for (Path markFile : markFiles) {
            BufferedImage mark = ImageIO.read(markFile.toFile());
            if (mark == null || !this.isPowerOfTwo(mark.getWidth()) || !this.isPowerOfTwo(mark.getHeight())) {
               throw new IOException("Invalid mark texture (power-of-two PNG needed): " + markFile);
            }
            images.add(mark);
            cellWidth = Math.max(cellWidth, mark.getWidth());
         }
         // Skins of different resolutions share one atlas: smaller ones are enlarged (nearest neighbour) to the widest skin.
         // Model UVs are fractions of the texture, so the enlarged skin looks the same; animation frames stay whole.
         List<BufferedImage> scaled = new ArrayList<>();
         cellHeight = 0;
         for (BufferedImage image : images) {
            BufferedImage fitted = image == null ? new BufferedImage(cellWidth, cellWidth, 2) : image.getWidth() == cellWidth ? image : upscale(image, cellWidth / image.getWidth());
            scaled.add(fitted);
            cellHeight = Math.max(cellHeight, fitted.getHeight());
         }
         int coordCell = scaled.size();
         scaled.add(coordinateMap(cellWidth, cellHeight));
         images = scaled;

         int rows = this.nextPowerOfTwo((images.size() + 16 - 1) / 16);
         PackGenerator.ImageLayout pictures = this.layoutImages(effectPictures, cellWidth * 16, cellHeight * rows);
         long atlasWidth = pictures.width();
         long atlasHeight = Math.max((long)pictures.height(), (long)MIN_ATLAS_HEIGHT);
         if (atlasWidth <= 16384L && atlasHeight <= 16384L) {
            BufferedImage atlas = new BufferedImage(pictures.width(), (int)atlasHeight, 2);
            Graphics2D graphics = atlas.createGraphics();

            try {
               graphics.setComposite(AlphaComposite.Clear);
               graphics.fillRect(0, 0, atlas.getWidth(), atlas.getHeight());
               graphics.setComposite(AlphaComposite.SrcOver);

               graphics.setComposite(AlphaComposite.Src);
               for (int index = 0; index < images.size(); index++) {
                  int x = index % 16 * cellWidth;
                  int y = index / 16 * cellHeight;
                  graphics.drawImage(images.get(index), x, y, null);
               }
               this.drawImages(graphics, pictures.placements());
            } finally {
               graphics.dispose();
            }

            ByteArrayOutputStream var22 = new ByteArrayOutputStream();
            if (!ImageIO.write(atlas, "png", var22)) {
               throw new IOException("No PNG writer is available.");
            } else {
               return new PackGenerator.Atlas(var22.toByteArray(), cellWidth, cellHeight, atlas.getWidth(), atlas.getHeight(), frameData, coordCell, pictures.placements());
            }
         } else {
            throw new IOException(
               "Generated skin atlas would be "
                  + atlasWidth
                  + "x"
                  + atlasHeight
                  + ", exceeding the supported 16384x16384 limit. Reduce skin dimensions or animation frames."
            );
         }
      }
   }

   private static BufferedImage upscale(BufferedImage source, int factor) {
      BufferedImage result = new BufferedImage(source.getWidth() * factor, source.getHeight() * factor, 2);
      for (int y = 0; y < result.getHeight(); y++) {
         for (int x = 0; x < result.getWidth(); x++) {
            result.setRGB(x, y, source.getRGB(x / factor, y / factor));
         }
      }
      return result;
   }

   private PackGenerator.Atlas createProceduralPlaceholderAtlas(List<EffectImage> effectPictures) throws IOException {
      int cellWidth = 16;
      int cellHeight = 16;
      PackGenerator.ImageLayout pictures = this.layoutImages(effectPictures, cellWidth * 16, cellHeight);
      if (pictures.width() > 16384 || pictures.height() > 16384) {
         throw new IOException("The effect pictures need a " + pictures.width() + "x" + pictures.height() + " atlas, over the 16384x16384 limit. Use fewer or smaller pictures.");
      }
      BufferedImage atlas = new BufferedImage(pictures.width(), Math.max(pictures.height(), MIN_ATLAS_HEIGHT), 2);
      Graphics2D graphics = atlas.createGraphics();

      try {
         graphics.setColor(Color.WHITE);
         graphics.fillRect(0, 0, atlas.getWidth(), atlas.getHeight());
         graphics.drawImage(coordinateMap(cellWidth, cellHeight), cellWidth * PLACEHOLDER_COORD_CELL, 0, null);
         graphics.setComposite(AlphaComposite.Src);
         this.drawImages(graphics, pictures.placements());
      } finally {
         graphics.dispose();
      }

      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      if (!ImageIO.write(atlas, "png", bytes)) {
         throw new IOException("No PNG writer is available.");
      } else {
         return new PackGenerator.Atlas(bytes.toByteArray(), cellWidth, cellHeight, atlas.getWidth(), atlas.getHeight(), List.of(), PLACEHOLDER_COORD_CELL, pictures.placements());
      }
   }

   /**
    * Effect pictures sit below the skin cells, packed left to right in shelves (tallest first). They are read with texelFetch from the
    * shader (image_<name>), so they need no spacing and no power-of-two size. The atlas gets as wide as the widest picture needs.
    */
   private PackGenerator.ImageLayout layoutImages(List<EffectImage> pictures, int minWidth, int startY) {
      if (pictures.isEmpty()) {
         return new PackGenerator.ImageLayout(List.of(), minWidth, startY);
      }
      int width = minWidth;
      for (EffectImage picture : pictures) {
         width = Math.max(width, picture.width());
      }
      width = this.nextPowerOfTwo(width);
      List<EffectImage> ordered = new ArrayList<>(pictures);
      ordered.sort(java.util.Comparator.comparingInt(EffectImage::height).reversed().thenComparing(EffectImage::name));
      List<PackGenerator.ImagePlacement> placements = new ArrayList<>();
      int cursorX = 0;
      int shelfY = startY;
      int shelfHeight = 0;
      for (EffectImage picture : ordered) {
         if (cursorX > 0 && cursorX + picture.width() > width) {
            shelfY += shelfHeight;
            cursorX = 0;
            shelfHeight = 0;
         }
         placements.add(new PackGenerator.ImagePlacement(picture, cursorX, shelfY));
         cursorX += picture.width();
         shelfHeight = Math.max(shelfHeight, picture.height());
      }
      return new PackGenerator.ImageLayout(placements, width, this.nextPowerOfTwo(shelfY + shelfHeight));
   }

   private void drawImages(Graphics2D graphics, List<PackGenerator.ImagePlacement> placements) throws IOException {
      for (PackGenerator.ImagePlacement placement : placements) {
         BufferedImage picture = ImageIO.read(placement.image().file().toFile());
         if (picture == null) {
            throw new IOException("Invalid PNG picture: " + placement.image().file());
         }
         graphics.drawImage(picture, placement.x(), placement.y(), null);
      }
   }

   private boolean isPowerOfTwo(int value) {
      return value > 0 && (value & value - 1) == 0;
   }

   private int nextPowerOfTwo(int value) {
      int result = 1;

      while (result < value) {
         result <<= 1;
      }

      return result;
   }

   private int readFrameTime(SkinDefinition skin) throws IOException {
      if (!skin.animated()) {
         return 1;
      } else {
         try {
            JsonElement parsed = JsonParser.parseString(Files.readString(skin.animationMetadataFile(), StandardCharsets.UTF_8));
            if (parsed.isJsonObject() && parsed.getAsJsonObject().has("animation") && parsed.getAsJsonObject().get("animation").isJsonObject()) {
               JsonObject animation = parsed.getAsJsonObject().getAsJsonObject("animation");
               if (animation.has("frames")) {
                  throw new IOException("Custom animation frame sequences are not supported by the shader: " + skin.animationMetadataFile());
               } else if (animation.has("interpolate") && animation.get("interpolate").getAsBoolean()) {
                  throw new IOException("Interpolated animation frames are not supported by the shader: " + skin.animationMetadataFile());
               } else {
                  int frameTime = animation.has("frametime") ? animation.get("frametime").getAsInt() : 1;
                  if (frameTime < 1) {
                     throw new IOException("animation.frametime must be at least 1: " + skin.animationMetadataFile());
                  } else {
                     return frameTime;
                  }
               }
            } else {
               throw new IOException("Animation metadata must contain an animation object: " + skin.animationMetadataFile());
            }
         } catch (IllegalStateException | NumberFormatException | JsonParseException var5) {
            throw new IOException("Invalid animation metadata " + skin.animationMetadataFile() + ": " + var5.getMessage(), var5);
         }
      }
   }

   private static final Pattern TINT_FLAG = Pattern.compile(",\\s*\"" + DyeSupport.FLAG + "\"\\s*:\\s*true");
   private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

   private static String withoutTintFlags(String model) {
      return TINT_FLAG.matcher(model).replaceAll("");
   }

   private void writeCosmetic(ZipOutputStream zip, CosmeticDefinition cosmetic, PackGenerator.Atlas atlas, PackGenerator.SlotLayout layout) throws IOException {
      String raw = Files.readString(cosmetic.modelFile(), StandardCharsets.UTF_8);
      String model = withoutTintFlags(raw).replaceAll("(\"skin\"\\s*:\\s*)\"[^\"]*\"", "$1\"cosmeticskin:skin_atlas\"");
      model = this.remapSkinUvsToFirstAtlasCell(model, cosmetic.id(), atlas)
         .replaceAll("(\"texture\"\\s*:\\s*\"#skin\")(?!\\s*,\\s*\"tintindex\"\\s*:)", "$1, \"tintindex\": 0");
      this.writeText(zip, "assets/" + cosmetic.namespace() + "/models/" + cosmetic.modelPath(), model);
      String dyeSkin = DyeSupport.dyeSkinId(cosmetic);
      Integer dyeCell = dyeSkin == null ? null : layout.textureSlot().get(CosmeticRegistry.textureKey(cosmetic.id(), dyeSkin));
      if (dyeCell != null) {
         this.writeText(zip, "assets/" + cosmetic.namespace() + "/models/" + DyeSupport.dyeModelPath(cosmetic.modelPath()), this.dyeModel(raw, cosmetic.id(), atlas, dyeCell));
      }
      if (cosmetic.hasSelfModel()) {
         String selfRaw = Files.readString(cosmetic.selfModelFile(), StandardCharsets.UTF_8);
         String self = withoutTintFlags(selfRaw).replaceAll("(\"skin\"\\s*:\\s*)\"[^\"]*\"", "$1\"cosmeticskin:skin_atlas\"");
         self = this.remapSkinUvsToFirstAtlasCell(self, cosmetic.id(), atlas)
            .replaceAll("(\"texture\"\\s*:\\s*\"#skin\")(?!\\s*,\\s*\"tintindex\"\\s*:)", "$1, \"tintindex\": 0");
         this.writeText(zip, "assets/" + cosmetic.namespace() + "/models/" + cosmetic.selfModelPath(), self);
         if (dyeCell != null) {
            this.writeText(zip, "assets/" + cosmetic.namespace() + "/models/" + DyeSupport.dyeModelPath(cosmetic.selfModelPath()), this.dyeModel(selfRaw, cosmetic.id(), atlas, dyeCell));
         }
      }
      String modelId = cosmetic.modelPath().substring(0, cosmetic.modelPath().length() - ".json".length());
      String itemDefinition = "{\n  \"model\": {\n    \"type\": \"minecraft:model\",\n    \"model\": \""
         + cosmetic.namespace()
         + ":"
         + modelId
         + "\",\n    \"tints\": [{\"type\": \"minecraft:custom_model_data\", \"index\": 0, \"default\": 16777215}]\n  }\n}\n";
      this.writeText(zip, "assets/cosmeticskin/items/generated/" + cosmetic.id() + ".json", itemDefinition);
      if (dyeCell != null) {
         this.writeText(zip, "assets/cosmeticskin/items/generated/" + cosmetic.id() + "_dye.json",
            ItemDefinitionWriter.buildSingle(cosmetic.namespace() + ":" + DyeSupport.dyeModelPath(cosmetic.modelPath()).replace(".json", ""), ItemDefinitionWriter.DYE_TINT));
      }
   }

   /**
    * The dyeable twin of a model: no shader involved, so the item's dye colour reaches the faces as an ordinary tint. Its #skin faces point
    * straight at the texture's own atlas cell (first animation frame) instead of relying on the shader's selector, and only the faces that
    * had a Blockbench tint get tintindex 0. Effects are not available on this variant. docs/dyeing.md
    */
   private String dyeModel(String raw, String cosmeticId, PackGenerator.Atlas atlas, int cell) throws IOException {
      JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
      if (root.has("textures") && root.getAsJsonObject("textures").has("skin")) {
         root.getAsJsonObject("textures").addProperty("skin", "cosmeticskin:skin_atlas");
      }
      double scaleX = (double)atlas.cellWidth() / atlas.width();
      double scaleY = (double)atlas.cellWidth() / atlas.height();
      double offsetX = (cell % 16) * (double)atlas.cellWidth() / atlas.width() * 16.0;
      double offsetY = (cell / 16) * (double)atlas.cellHeight() / atlas.height() * 16.0;
      JsonArray elements = root.has("elements") ? root.getAsJsonArray("elements") : new JsonArray();
      for (JsonElement element : elements) {
         JsonObject faces = element.getAsJsonObject().has("faces") ? element.getAsJsonObject().getAsJsonObject("faces") : new JsonObject();
         for (String direction : faces.keySet()) {
            JsonObject face = faces.getAsJsonObject(direction);
            boolean tinted = face.has(DyeSupport.FLAG);
            face.remove(DyeSupport.FLAG);
            face.remove("tintindex");
            if (face.has("texture") && face.get("texture").getAsString().equals("#skin")) {
               if (!face.has("uv") || face.getAsJsonArray("uv").size() != 4) {
                  throw new IOException("Every #skin face in model '" + cosmeticId + "' must have exactly four uv values.");
               }
               JsonArray uv = face.getAsJsonArray("uv");
               JsonArray mapped = new JsonArray();
               for (int index = 0; index < 4; index++) {
                  double value = uv.get(index).getAsDouble() * (index % 2 == 0 ? scaleX : scaleY) + (index % 2 == 0 ? offsetX : offsetY);
                  mapped.add(new java.math.BigDecimal(value).setScale(6, java.math.RoundingMode.HALF_UP).stripTrailingZeros());
               }
               face.add("uv", mapped);
            }
            if (tinted) {
               face.addProperty("tintindex", 0);
            }
         }
      }
      return PRETTY.toJson(root) + "\n";
   }

   private String remapSkinUvsToFirstAtlasCell(String model, String cosmeticId, PackGenerator.Atlas atlas) throws IOException {
      double scaleX = (double)atlas.cellWidth() / atlas.width();
      double scaleY = (double)atlas.cellWidth() / atlas.height();
      Matcher faces = SKIN_FACE.matcher(model);
      StringBuffer remappedModel = new StringBuffer();

      while (faces.find()) {
         String face = faces.group();
         Matcher uv = FACE_UV.matcher(face);
         if (!uv.find()) {
            throw new IOException("Every #skin face in model '" + cosmeticId + "' must have an explicit four-number uv array.");
         }

         String[] values = uv.group(2).split(",", -1);
         if (values.length != 4) {
            throw new IOException("Every #skin face in model '" + cosmeticId + "' must have exactly four uv values.");
         }

         for (int index = 0; index < values.length; index++) {
            try {
               double value = Double.parseDouble(values[index].trim());
               values[index] = this.formatJsonNumber(value * (index % 2 == 0 ? scaleX : scaleY));
            } catch (NumberFormatException var16) {
               throw new IOException("Invalid uv number on a #skin face in model '" + cosmeticId + "'.", var16);
            }
         }

         String remappedUv = uv.group(1) + String.join(", ", values) + uv.group(3);
         String remappedFace = uv.replaceFirst(Matcher.quoteReplacement(remappedUv));
         faces.appendReplacement(remappedModel, Matcher.quoteReplacement(remappedFace));
      }

      faces.appendTail(remappedModel);
      return remappedModel.toString();
   }

   private String formatJsonNumber(double value) {
      return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
   }

   private void copyReusableAssets(ZipOutputStream zip, List<CosmeticDefinition> cosmetics) throws IOException {
      Map<String, PackGenerator.NamespaceAssets> namespaces = new HashMap<>();

      for (CosmeticDefinition cosmetic : cosmetics) {
         PackGenerator.NamespaceAssets assets = namespaces.computeIfAbsent(
            cosmetic.namespace(), ignored -> new PackGenerator.NamespaceAssets(cosmetic.namespaceRoot(), new HashSet<>())
         );
         assets.generatedModels().add(cosmetic.modelPath());
         if (cosmetic.hasSelfModel()) {
            assets.generatedModels().add(cosmetic.selfModelPath());
         }
      }

      for (Entry<String, PackGenerator.NamespaceAssets> entry : namespaces.entrySet()) {
         String namespace = entry.getKey();
         PackGenerator.NamespaceAssets assets = entry.getValue();
         this.copyTree(zip, assets.root().resolve("textures"), "assets/" + namespace + "/textures/", Set.of());
         this.copyTree(zip, assets.root().resolve("models"), "assets/" + namespace + "/models/", assets.generatedModels());
      }
   }

   private void copyTree(ZipOutputStream zip, Path root, String destinationPrefix, Set<String> excludedRelativePaths) throws IOException {
      if (Files.isDirectory(root)) {
         try (Stream<Path> paths = Files.walk(root)) {
            for (Path file : paths.filter(x$0 -> Files.isRegularFile(x$0)).toList()) {
               String relative = root.relativize(file).toString().replace('\\', '/');
               if (!excludedRelativePaths.contains(relative)) {
                  this.copyFile(zip, destinationPrefix + relative, file);
               }
            }
         }
      }
   }

   private void copyFile(ZipOutputStream zip, String entryName, Path source) throws IOException {
      this.putEntry(zip, entryName);

      try (InputStream input = new BufferedInputStream(Files.newInputStream(source))) {
         input.transferTo(zip);
      }

      zip.closeEntry();
   }

   private String atlasVertexShader() {
      return "#version 330\n#moj_import <minecraft:light.glsl>\n#moj_import <minecraft:fog.glsl>\n#moj_import <minecraft:dynamictransforms.glsl>\n#moj_import <minecraft:projection.glsl>\n#moj_import <minecraft:sample_lightmap.glsl>\nin vec3 Position;\nin vec4 Color;\nin vec2 UV0;\nin ivec2 UV1;\nin ivec2 UV2;\nin vec3 Normal;\nuniform sampler2D Sampler1;\nuniform sampler2D Sampler2;\nout float sphericalVertexDistance;\nout float cylindricalVertexDistance;\nout vec4 vertexColor;\nout vec4 lightMapColor;\nout vec4 overlayColor;\nflat out int skinSelector;\nout vec2 texCoord0;\nout vec3 cskinViewDirection;\nout vec3 cskinSurfaceNormal;\nvoid main() {\n  vec3 viewPosition = (ModelViewMat * vec4(Position, 1.0)).xyz;\n  gl_Position = ProjMat * vec4(viewPosition, 1.0);\n  sphericalVertexDistance = fog_spherical_distance(Position);\n  cylindricalVertexDistance = fog_cylindrical_distance(Position);\n  bool marked = abs(Color.b * 255.0 - 254.0) < 0.5 && Color.g > 0.0 && Color.g < 0.999 && Color.r > 0.0;\n  skinSelector = marked ? ((int(round(Color.r * 255.0)) - 1) | ((int(round(Color.g * 255.0)) - 1) << 8)) : -1;\n  vec4 renderColor = marked ? vec4(1.0) : Color;\n  vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, renderColor);\n  lightMapColor = sample_lightmap(Sampler2, UV2);\n  overlayColor = texelFetch(Sampler1, UV1, 0);\n  texCoord0 = UV0;\n  cskinViewDirection = -viewPosition;\n  cskinSurfaceNormal = transpose(inverse(mat3(ModelViewMat))) * Normal;\n}\n";
   }

   public static String defaultEffectsSource() {
      PackGenerator generator = new PackGenerator(Path.of("."));
      PackGenerator.Atlas placeholder = new PackGenerator.Atlas(new byte[0], 16, 16, 256, 16, List.of(), PLACEHOLDER_COORD_CELL, List.of());
      String template = generator.atlasFragmentShader(placeholder, 0, DEFAULT_EFFECT_IDS.size(), DEFAULT_EFFECT_IDS.size());
      int functionsStart = template.indexOf("vec3 matrixSkin");
      int dispatchStart = template.indexOf("vec4 proceduralSkin", functionsStart);
      if (functionsStart >= 0 && dispatchStart >= 0) {
         String source = template.substring(functionsStart, dispatchStart).strip();

         for (int index = 0; index < DEFAULT_EFFECT_IDS.size(); index++) {
            source = source.replace("vec3 " + DEFAULT_EFFECT_FUNCTIONS.get(index) + "(", "vec3 " + DEFAULT_EFFECT_IDS.get(index) + "(");
         }

         return "// CosmeticSkin procedural effects (Minecraft 26.1 and newer).\n// Every top-level function with this exact signature becomes a skin:\n// vec3 skin_id(vec2 uv, float time)\n// uv is the model face UV in the 0..1 range; time is animated seconds.\n// Texture filter (26.1+): vec4 skin_id(vec4 base, vec2 uv, float time) receives the cosmetic's own texture pixel\n// (base.a = its transparency) and returns the final rgba, e.g. return vec4(grey, base.a);\n// Available helpers: hash21, valueNoise, fbm, rotate2, spectrum,\n// cskinViewFacing(), cskinViewNormal(), and cskinViewDirectionNormalized().\n// Edit constants, delete complete functions, or add functions, then run /cskin reload.\n\n"
            + source
            + "\n";
      } else {
         throw new IllegalStateException("Could not extract bundled procedural effects.");
      }
   }

   public static String defaultEffectFunction(String effectId) {
      String source = defaultEffectsSource();
      String signature = "vec3 " + effectId + "(vec2 uv, float time)";
      int start = source.indexOf(signature);
      if (start < 0) {
         throw new IllegalArgumentException("Unknown bundled procedural effect '" + effectId + "'.");
      } else {
         int openingBrace = source.indexOf(123, start + signature.length());
         int depth = 0;

         for (int index = openingBrace; index < source.length(); index++) {
            char character = source.charAt(index);
            if (character == '{') {
               depth++;
            } else if (character == '}') {
               if (--depth == 0) {
                  return source.substring(start, index + 1) + "\n";
               }
            }
         }

         throw new IllegalStateException("Bundled procedural effect '" + effectId + "' is incomplete.");
      }
   }

   private String configurableFragmentShader(
      PackGenerator.Atlas atlas,
      List<PackGenerator.SkinEntry> textureSkins,
      PackGenerator.SlotLayout layout,
      List<ProceduralEffect> effects,
      List<ProceduralEffect> filterEffects,
      List<Path> markFiles
   ) throws IOException {
      List<ProceduralEffect> allEffects = new ArrayList<>(effects);
      allEffects.addAll(filterEffects);
      String effectSource = allEffects.isEmpty() ? "" : allEffects.getFirst().sourceFile();
      if (allEffects.stream().anyMatch(effect -> !effect.sourceFile().equals(effectSource))) {
         throw new IOException("Procedural effects must come from one effects.glsl file.");
      } else {
         String template = this.atlasFragmentShader(atlas, textureSkins.size(), effects.size(), Math.max(1, textureSkins.size()));
         String kinds = java.util.Arrays.stream(layout.kind()).mapToObj(Integer::toString).collect(Collectors.joining(","));
         String indexes = java.util.Arrays.stream(layout.index()).mapToObj(Integer::toString).collect(Collectors.joining(","));
         template = template.replace(
            "const int FRAME_COUNTS[",
            "const int EFFECT_COUNT = " + layout.kind().length + ";\nconst int EFFECT_KIND[" + layout.kind().length + "] = int[](" + kinds + ");\nconst int EFFECT_INDEX[" + layout.index().length + "] = int[](" + indexes + ");\nconst int FRAME_COUNTS["
         );
         int functionsStart = template.indexOf("vec3 matrixSkin");
         int dispatchStart = template.indexOf("vec4 proceduralSkin", functionsStart);
         int mainStart = template.indexOf("void main()", dispatchStart);
         if (functionsStart >= 0 && dispatchStart >= 0 && mainStart >= 0) {
            String main = template.substring(mainStart);
            return template.substring(0, functionsStart)
               + this.imageHelpers(atlas.images())
               + effectSource
               + (effectSource.isBlank() ? "" : "\n")
               + this.proceduralDispatch(effects)
               + "\n\n"
               + this.filterDispatch(textureSkins, filterEffects, markFiles)
               + main;
         } else {
            throw new IOException("Could not assemble the configurable item shader.");
         }
      }
   }

   /**
    * Tables + dispatch for filter effects. FILTER_EFFECT[textureSelector] is the filter index (or -1 for a plain texture);
    * MASK_CELL[textureSelector] is the atlas cell of that skin's {@code _mark} texture (or -1).
    */
   private String filterDispatch(List<PackGenerator.SkinEntry> textureSkins, List<ProceduralEffect> filterEffects, List<Path> markFiles) {
      if (filterEffects.isEmpty()) {
         return "";
      }
      StringBuilder marks = new StringBuilder();
      for (PackGenerator.SkinEntry entry : textureSkins) {
         if (marks.length() > 0) {
            marks.append(',');
         }
         int markIndex = entry != null && entry.skin().markFile() != null ? markFiles.indexOf(entry.skin().markFile()) : -1;
         marks.append(markIndex < 0 ? -1 : textureSkins.size() + markIndex);
      }
      int size = Math.max(1, textureSkins.size());
      StringBuilder shader = new StringBuilder();
      shader.append("const int MASK_CELL[").append(size).append("] = int[](").append(marks.length() == 0 ? "-1" : marks).append(");\n\n");
      if (filterEffects.stream().anyMatch(ProceduralEffect::keyed)) {
         shader.append("float keyMask(vec4 mark) {\n  return (1.0 - smoothstep(0.05, 0.25, distance(mark.rgb, vec3(1.0, 0.0, 1.0)))) * mark.a;\n}\n\n");
      }
      shader.append("vec4 filterSkin(int effect, vec4 base, vec4 mark, vec2 uv, float time) {\n");
      for (int index = 0; index < filterEffects.size(); index++) {
         ProceduralEffect filter = filterEffects.get(index);
         if (filter.keyed()) {
            shader.append("  if (effect == ").append(index).append(") {\n    float key = keyMask(mark);\n    if (key <= 0.0) return base;\n")
               .append("    return vec4(mix(base.rgb, ").append(filter.functionName()).append("(uv, time), key), base.a);\n  }\n");
         } else {
            shader.append("  if (effect == ").append(index).append(") return ").append(filter.functionName()).append("(base, uv, time);\n");
         }
      }
      return shader.append("  return base;\n}\n\n").toString();
   }

   /**
    * The shader's per-fragment choice. The tint carries a texture number (low byte) and an effect number (second byte):
    * effect kind 1 paints the whole face procedurally, kind 2 filters the texture pixel (needs the mark cell), otherwise the plain texture cell.
    */
   private String selectLogic(boolean hasFilters) {
      String filter = hasFilters
         ? "          if (kind == 2) {\n"
            + "            vec4 markPixel = vec4(0.0);\n"
            + "            int markCell = MASK_CELL[selector];\n"
            + "            if (markCell >= 0) {\n"
            + "              vec2 markOffset = vec2(mod(float(markCell), COLUMNS) * CELL_W, floor(float(markCell) / COLUMNS) * CELL_H + float(frame) * CELL_W);\n"
            + "              markPixel = texture(Sampler0, texCoord0 + markOffset / texturePixels);\n"
            + "            }\n"
            + "            color = filterSkin(EFFECT_INDEX[fx], color, markPixel, cskinLocalUv(texturePixels), GameTime * 1200.0);\n"
            + "          }\n"
         : "";
      return "if (skinSelector >= 0) {\n"
         + "          int selector = min(skinSelector & 255, SELECTOR_COUNT - 1);\n"
         + "          int fx = min(skinSelector >> 8, EFFECT_COUNT - 1);\n"
         + "          int kind = EFFECT_KIND[fx];\n"
         + "          if (kind == 1) {\n"
         + "            int effect = min(EFFECT_INDEX[fx], PROCEDURAL_SKIN_COUNT - 1);\n"
         + "            vec2 localUv = cskinLocalUv(texturePixels);\n"
         + "            float time = GameTime * 1200.0;\n"
         + "            color = proceduralSkin(effect, localUv, time);\n"
         + "            procedural = true;\n"
         + "          } else {\n"
         + "            float cellX = mod(float(selector), COLUMNS);\n"
         + "            float cellY = floor(float(selector) / COLUMNS);\n"
         + "            int frameCount = FRAME_COUNTS[selector];\n"
         + "            int frameTime = FRAME_TIMES[selector];\n"
         + "            int frame = int(floor(GameTime * 24000.0 / float(frameTime))) % frameCount;\n"
         + "            vec2 targetOffset = vec2(cellX * CELL_W, cellY * CELL_H + float(frame) * CELL_W);\n"
         + "            sampleUv = texCoord0 + targetOffset / texturePixels;\n"
         + "            color = texture(Sampler0, sampleUv);\n"
         + filter
         + "          }\n"
         + "        } else {\n"
         + "          color = texture(Sampler0, sampleUv);\n"
         + "        }\n";
   }

   /**
    * GLSL for the effect pictures: image_<name>(uv) returns the picture colour at uv (0..1, top-left origin, edge pixels repeat outside) and
    * image_<name>_size() its size in pixels. The sprite may sit anywhere in the items atlas, so its origin is read back from the coordinate cell
    * (as cskinLocalUv does). Pictures are fetched texel by texel from mip 0 and averaged over the pixel footprint, so a 2K picture on a small
    * item does not shimmer. docs/effect-images.md
    */
   private String imageHelpers(List<PackGenerator.ImagePlacement> placements) {
      if (placements.isEmpty()) {
         return "";
      }
      StringBuilder shader = new StringBuilder();
      shader.append("ivec2 cskinSpriteOrigin() {\n")
         .append("  ivec2 pixel = ivec2(floor(texCoord0 * vec2(textureSize(Sampler0, 0))));\n")
         .append("  ivec2 texel = pixel + ivec2(int(mod(COORD_CELL, COLUMNS) * CELL_W), int(floor(COORD_CELL / COLUMNS) * CELL_H));\n")
         .append("  vec4 coordinate = texelFetch(Sampler0, texel, 0);\n")
         .append("  if (coordinate.a < 0.99) return ivec2(0);\n")
         .append("  ivec3 bytes = ivec3(floor(coordinate.rgb * 255.0 + 0.5));\n")
         .append("  ivec2 local = ivec2(bytes.x + 256 * (bytes.z & 15), bytes.y + 256 * (bytes.z >> 4));\n")
         .append("  if (local.x >= int(CELL_W) || local.y >= int(CELL_H)) return ivec2(0);\n")
         .append("  return pixel - local;\n")
         .append("}\n\n")
         .append("vec4 cskinImageTexel(ivec2 base, ivec2 size, ivec2 at) {\n")
         .append("  vec4 texel = texelFetch(Sampler0, base + clamp(at, ivec2(0), size - 1), 0);\n")
         .append("  return vec4(texel.rgb * texel.a, texel.a);\n")
         .append("}\n\n")
         .append("vec4 cskinImage(ivec4 rect, vec2 uv) {\n")
         .append("  ivec2 base = cskinSpriteOrigin() + rect.xy;\n")
         .append("  ivec2 size = rect.zw;\n")
         .append("  vec2 point = uv * vec2(size);\n")
         .append("  vec2 spread = max(abs(dFdx(point)), abs(dFdy(point)));\n")
         .append("  float footprint = clamp(max(spread.x, spread.y), 1.0, 16.0);\n")
         .append("  int taps = min(int(ceil(footprint)), 4);\n")
         .append("  vec4 sum = vec4(0.0);\n")
         .append("  for (int row = 0; row < taps; row++) {\n")
         .append("    for (int column = 0; column < taps; column++) {\n")
         .append("      vec2 shifted = point + ((vec2(float(column), float(row)) + 0.5) / float(taps) - 0.5) * footprint - 0.5;\n")
         .append("      ivec2 corner = ivec2(floor(shifted));\n")
         .append("      vec2 blend = fract(shifted);\n")
         .append("      sum += mix(mix(cskinImageTexel(base, size, corner), cskinImageTexel(base, size, corner + ivec2(1, 0)), blend.x),\n")
         .append("                 mix(cskinImageTexel(base, size, corner + ivec2(0, 1)), cskinImageTexel(base, size, corner + ivec2(1, 1)), blend.x), blend.y);\n")
         .append("    }\n")
         .append("  }\n")
         .append("  sum /= float(taps * taps);\n")
         .append("  return vec4(sum.rgb / max(sum.a, 0.0001), sum.a);\n")
         .append("}\n\n");
      for (PackGenerator.ImagePlacement placement : placements) {
         EffectImage image = placement.image();
         shader.append("vec4 ").append(image.function()).append("(vec2 uv) { return cskinImage(ivec4(")
            .append(placement.x()).append(", ").append(placement.y()).append(", ").append(image.width()).append(", ").append(image.height()).append("), uv); }\n")
            .append("vec2 ").append(image.function()).append("_size() { return vec2(").append(image.width()).append(".0, ").append(image.height()).append(".0); }\n");
      }
      return shader.append("\n").toString();
   }

   private String proceduralDispatch(List<ProceduralEffect> effects) {
      StringBuilder shader = new StringBuilder("vec4 proceduralSkin(int effect, vec2 uv, float time) {\n");

      for (int index = 0; index < effects.size(); index++) {
         ProceduralEffect effect = effects.get(index);
         shader.append("  if (effect == ").append(index).append(") return vec4(").append(effect.functionName()).append("(uv, time), 1.0);\n");
      }

      return shader.append("  return vec4(1.0);\n}").toString();
   }

   private String atlasFragmentShader(PackGenerator.Atlas atlas, int textureSkinCount, int proceduralCount, int selectorCount) {
      int frameArraySize = Math.max(1, atlas.frameData().size());
      return "#version 330\n#moj_import <minecraft:fog.glsl>\n#moj_import <minecraft:dynamictransforms.glsl>\n#moj_import <minecraft:globals.glsl>\nuniform sampler2D Sampler0;\nin float sphericalVertexDistance;\nin float cylindricalVertexDistance;\nin vec4 vertexColor;\nin vec4 lightMapColor;\nin vec4 overlayColor;\nflat in int skinSelector;\nin vec2 texCoord0;\nin vec3 cskinViewDirection;\nin vec3 cskinSurfaceNormal;\nout vec4 fragColor;\nconst float CELL_W = %d.0;\nconst float CELL_H = %d.0;\nconst float ATLAS_W = %d.0;\nconst float ATLAS_H = %d.0;\nconst float COLUMNS = %d.0;\nconst float COORD_CELL = %d.0;\nconst int TEXTURE_SKIN_COUNT = %d;\nconst int PROCEDURAL_SKIN_COUNT = %d;\nconst int SELECTOR_COUNT = %d;\nconst int FRAME_COUNTS[%d] = int[](%s);\nconst int FRAME_TIMES[%d] = int[](%s);\n\nfloat hash21(vec2 p) {\n  p = fract(p * vec2(123.34, 456.21));\n  p += dot(p, p + 45.32);\n  return fract(p.x * p.y);\n}\n\nfloat valueNoise(vec2 p) {\n  vec2 i = floor(p);\n  vec2 f = fract(p);\n  f = f * f * (3.0 - 2.0 * f);\n  return mix(mix(hash21(i), hash21(i + vec2(1.0, 0.0)), f.x),\n             mix(hash21(i + vec2(0.0, 1.0)), hash21(i + vec2(1.0, 1.0)), f.x), f.y);\n}\n\nfloat fbm(vec2 p) {\n  float value = 0.0;\n  float amplitude = 0.5;\n  for (int octave = 0; octave < 4; octave++) {\n    value += valueNoise(p) * amplitude;\n    p = p * 2.03 + vec2(17.1, 9.2);\n    amplitude *= 0.5;\n  }\n  return value;\n}\n\nvec3 cskinViewNormal() {\n  return normalize(cskinSurfaceNormal);\n}\n\nvec3 cskinViewDirectionNormalized() {\n  return normalize(cskinViewDirection);\n}\n\nfloat cskinViewFacing() {\n  return clamp(dot(cskinViewNormal(), cskinViewDirectionNormalized()), 0.0, 1.0);\n}\n\nvec2 cskinLocalUv(vec2 texturePixels) {\n  vec2 pixel = texCoord0 * texturePixels;\n  vec2 fallback = pixel / CELL_W;\n  ivec2 texel = ivec2(floor(pixel)) + ivec2(int(mod(COORD_CELL, COLUMNS) * CELL_W), int(floor(COORD_CELL / COLUMNS) * CELL_H));\n  vec4 coordinate = texelFetch(Sampler0, texel, 0);\n  if (coordinate.a < 0.99) return fallback;\n  ivec3 bytes = ivec3(floor(coordinate.rgb * 255.0 + 0.5));\n  vec2 local = vec2(float(bytes.x + 256 * (bytes.z & 15)), float(bytes.y + 256 * (bytes.z >> 4)));\n  if (local.x >= CELL_W || local.y >= CELL_H) return fallback;\n  return (pixel - (floor(pixel) - local)) / CELL_W;\n}\n\nvec3 matrixSkin(vec2 uv, float time) {\n  vec2 grid = vec2(18.0, 24.0);\n  vec2 scaled = uv * grid;\n  vec2 cell = floor(scaled);\n  vec2 within = fract(scaled);\n  float columnSeed = hash21(vec2(cell.x, 4.7));\n  float speed = 0.16 + columnSeed * 0.24;\n  float stream = fract(cell.y / grid.y - time * speed + columnSeed);\n  float trail = exp(-stream * 5.5);\n  float head = 1.0 - smoothstep(0.0, 0.075, stream);\n  vec2 glyphPixel = floor(within * vec2(4.0, 6.0));\n  float glyphSeed = hash21(cell * 13.7 + glyphPixel + floor(time * 3.0));\n  float glyph = step(0.48, glyphSeed)\n              * step(0.10, within.x) * step(within.x, 0.90)\n              * step(0.08, within.y) * step(within.y, 0.92);\n  vec3 background = vec3(0.002, 0.012, 0.004);\n  vec3 green = mix(vec3(0.0, 0.18, 0.035), vec3(0.15, 1.0, 0.35), head);\n  return background + green * glyph * (0.22 + 1.35 * trail);\n}\n\nvec3 goldenAuraSkin(vec2 uv, float time) {\n  vec2 centered = uv - 0.5;\n  float radius = length(centered);\n  float rays = 0.5 + 0.5 * sin(atan(centered.y, centered.x) * 12.0 - time * 2.2);\n  float pulse = 0.5 + 0.5 * sin(time * 3.0 - radius * 24.0);\n  float sweep = pow(max(0.0, 1.0 - abs(fract(uv.x * 0.65 + uv.y * 0.35 - time * 0.16) - 0.5) * 10.0), 3.0);\n  float spark = pow(hash21(floor(uv * 24.0) + floor(time * 5.0)), 24.0);\n  vec3 base = mix(vec3(0.18, 0.055, 0.002), vec3(1.0, 0.54, 0.025), 0.35 + 0.65 * pulse);\n  return base + vec3(1.0, 0.72, 0.18) * rays * (1.0 - radius) * 0.42\n              + vec3(1.0, 0.94, 0.62) * (sweep + spark * 1.8);\n}\n\nvec3 diamondRainSkin(vec2 uv, float time) {\n  vec3 background = mix(vec3(0.002, 0.025, 0.055), vec3(0.01, 0.20, 0.28), uv.y);\n  vec2 grid = vec2(9.0, 12.0);\n  vec2 moving = uv * grid;\n  float column = floor(moving.x);\n  moving.y -= time * (1.3 + hash21(vec2(column, 1.0)) * 2.2);\n  vec2 cell = floor(moving);\n  vec2 within = fract(moving) - 0.5;\n  within.x += (hash21(vec2(cell.y, column)) - 0.5) * 0.45;\n  float diamondDistance = abs(within.x) + abs(within.y);\n  float diamond = 1.0 - smoothstep(0.17, 0.26, diamondDistance);\n  float glow = exp(-diamondDistance * 10.0) * 0.7;\n  float twinkle = 0.55 + 0.45 * sin(time * 7.0 + hash21(cell) * 24.0);\n  return background + vec3(0.18, 0.86, 1.0) * glow\n              + vec3(0.72, 1.0, 1.0) * diamond * (0.75 + twinkle);\n}\n\nvec3 meteorSkin(vec2 uv, float time) {\n  vec3 color = mix(vec3(0.002, 0.001, 0.006), vec3(0.19, 0.006, 0.002), uv.y);\n  color += vec3(0.20, 0.008, 0.001) * fbm(uv * 5.0 + vec2(time * 0.025, 0.0));\n  vec2 direction = normalize(vec2(1.0, 1.0));\n  vec2 perpendicular = vec2(-direction.y, direction.x);\n  for (int meteor = 0; meteor < 3; meteor++) {\n    float seed = float(meteor) * 0.317;\n    float phase = fract(time * (0.10 + seed * 0.035) + seed);\n    vec2 headPosition = vec2(-0.25 + phase * 1.5, -0.20 + phase * 1.45 + seed * 0.24);\n    vec2 delta = uv - headPosition;\n    float behind = dot(delta, -direction);\n    float across = abs(dot(delta, perpendicular));\n    float tail = exp(-across * 72.0) * exp(-behind * 7.0)\n               * step(0.0, behind) * step(behind, 0.72);\n    float head = exp(-dot(delta, delta) * 720.0);\n    color += vec3(1.0, 0.10, 0.012) * tail * 0.8;\n    color += vec3(1.0, 0.72, 0.22) * head * 2.2;\n  }\n  return color;\n}\n\nvec3 cloudSkin(vec2 uv, float time) {\n  vec3 sky = mix(vec3(0.055, 0.29, 0.72), vec3(0.43, 0.78, 1.0), 1.0 - uv.y);\n  vec2 drift = uv * vec2(3.5, 4.5) + vec2(time * 0.055, 0.0);\n  float cloudField = fbm(drift) * 0.75 + fbm(drift * 1.9 + 8.0) * 0.25;\n  float clouds = smoothstep(0.47, 0.67, cloudField + (0.5 - abs(uv.y - 0.52)) * 0.13);\n  float shade = smoothstep(0.43, 0.62, cloudField);\n  return mix(sky, vec3(0.68, 0.78, 0.86), clouds * 0.42)\n       + vec3(0.90, 0.96, 1.0) * clouds * (0.45 + 0.38 * shade);\n}\n\nmat2 rotate2(float angle) {\n  float sine = sin(angle);\n  float cosine = cos(angle);\n  return mat2(cosine, -sine, sine, cosine);\n}\n\nvec3 spectrum(float value) {\n  return 0.52 + 0.48 * cos(6.2831853 * (value + vec3(0.0, 0.33, 0.67)));\n}\n\nvec3 auroraSkin(vec2 uv, float time) {\n  float wave = 0.52 + sin(uv.x * 8.0 + time * 0.35) * 0.08\n                     + (fbm(vec2(uv.x * 4.0 + time * 0.04, 2.0)) - 0.5) * 0.22;\n  float curtain = exp(-abs(uv.y - wave) * 19.0);\n  float core = exp(-abs(uv.y - wave) * 48.0);\n  float folds = 0.48 + 0.52 * pow(0.5 + 0.5 * sin(uv.x * 31.0 - time), 2.0);\n  vec3 sky = mix(vec3(0.001, 0.012, 0.009), vec3(0.008, 0.075, 0.047), 1.0 - uv.y);\n  vec3 emerald = mix(vec3(0.015, 0.72, 0.30), vec3(0.16, 1.0, 0.62), uv.x);\n  return sky + emerald * curtain * folds * 1.35 + vec3(0.58, 1.0, 0.78) * core * 0.72;\n}\n\nvec3 galaxySkin(vec2 uv, float time) {\n  vec2 p = rotate2(time * 0.035) * (uv - 0.5);\n  float radius = length(p);\n  float angle = atan(p.y, p.x);\n  float arms = pow(0.5 + 0.5 * sin(angle * 3.0 - radius * 25.0), 4.0) * exp(-radius * 2.4);\n  float core = exp(-radius * 13.0);\n  vec2 starCell = floor(uv * 34.0);\n  float stars = pow(hash21(starCell), 35.0) * (0.55 + 0.45 * sin(time * 4.0 + hash21(starCell) * 20.0));\n  return vec3(0.003, 0.002, 0.018) + vec3(0.28, 0.12, 0.65) * arms\n       + vec3(0.42, 0.68, 1.0) * core + vec3(1.0, 0.88, 0.72) * stars;\n}\n\nvec3 nebulaSkin(vec2 uv, float time) {\n  vec2 p = uv * 3.2 + vec2(time * 0.018, -time * 0.011);\n  float warp = fbm(p + fbm(p * 1.7));\n  float cloud = smoothstep(0.30, 0.82, warp);\n  vec3 color = mix(vec3(0.006, 0.002, 0.025), vec3(0.56, 0.04, 0.72), cloud);\n  color += vec3(0.02, 0.52, 0.80) * pow(max(0.0, 1.0 - abs(warp - 0.53) * 6.0), 2.0);\n  return color;\n}\n\nvec3 plasmaSkin(vec2 uv, float time) {\n  vec2 p = (uv - 0.5) * 7.0;\n  float value = sin(p.x + time) + sin(p.y - time * 1.3)\n              + sin(length(p + vec2(sin(time), cos(time))) * 2.2 - time * 1.7);\n  return spectrum(value * 0.115 + time * 0.035);\n}\n\nvec3 rainbowWaveSkin(vec2 uv, float time) {\n  float bend = sin(uv.x * 8.0 - time * 1.4) * 0.09;\n  float bands = uv.y + bend + sin(uv.x * 19.0 + time) * 0.018;\n  vec3 rainbow = spectrum(bands * 1.7 - time * 0.07);\n  float shine = 0.72 + 0.28 * sin((uv.x + uv.y) * 24.0 - time * 2.0);\n  return rainbow * shine;\n}\n\nvec3 hologramSkin(vec2 uv, float time) {\n  float scan = 0.72 + 0.28 * step(0.55, fract(uv.y * 64.0 - time * 7.0));\n  float grid = max(1.0 - smoothstep(0.0, 0.055, abs(fract(uv.x * 10.0) - 0.5)),\n                   1.0 - smoothstep(0.0, 0.055, abs(fract(uv.y * 14.0) - 0.5)));\n  float flicker = step(0.035, hash21(vec2(floor(time * 18.0), floor(uv.y * 12.0))));\n  return vec3(0.008, 0.10, 0.13) + vec3(0.05, 0.92, 1.0) * (0.32 + grid * 0.62) * scan * flicker;\n}\n\nvec3 glitchSkin(vec2 uv, float time) {\n  float slice = floor(uv.y * 18.0);\n  float tick = floor(time * 10.0);\n  float jump = (hash21(vec2(slice, tick)) - 0.5) * step(0.78, hash21(vec2(tick, slice + 4.0))) * 0.22;\n  vec2 shifted = vec2(fract(uv.x + jump), uv.y);\n  float blocks = step(0.48, hash21(floor(shifted * vec2(15.0, 22.0)) + tick));\n  float bars = step(0.84, fract(uv.y * 37.0 + time * 5.0));\n  return vec3(blocks * 0.78 + bars, blocks * 0.12, (1.0 - blocks) * 0.72 + bars * 0.45);\n}\n\nvec3 cyberGridSkin(vec2 uv, float time) {\n  vec2 p = uv - vec2(0.5, 0.24);\n  float depth = max(0.045, p.y + 0.18);\n  vec2 gridUv = vec2(p.x / depth, 0.32 / depth + time * 0.8);\n  vec2 lines = abs(fract(gridUv * vec2(5.0, 1.8)) - 0.5);\n  float grid = 1.0 - smoothstep(0.015, 0.075, min(lines.x, lines.y));\n  float horizon = exp(-abs(uv.y - 0.24) * 75.0);\n  return vec3(0.003, 0.004, 0.025) + vec3(0.0, 0.78, 1.0) * grid * step(0.23, uv.y)\n       + vec3(0.95, 0.04, 0.72) * horizon;\n}\n\nvec3 synthwaveSunsetSkin(vec2 uv, float time) {\n  vec3 sky = mix(vec3(0.045, 0.005, 0.16), vec3(0.95, 0.08, 0.42), uv.y);\n  vec2 sunDelta = uv - vec2(0.5, 0.42);\n  float sun = 1.0 - smoothstep(0.18, 0.19, length(sunDelta));\n  sun *= step(0.18, fract((uv.y + time * 0.012) * 22.0));\n  vec2 floorUv = vec2((uv.x - 0.5) / max(0.06, uv.y - 0.61), 0.16 / max(0.06, uv.y - 0.61) + time * 0.4);\n  vec2 floorLines = abs(fract(floorUv * vec2(3.0, 1.0)) - 0.5);\n  float grid = (1.0 - smoothstep(0.025, 0.07, min(floorLines.x, floorLines.y))) * step(0.61, uv.y);\n  return sky + vec3(1.0, 0.55, 0.08) * sun + vec3(0.15, 0.35, 1.0) * grid;\n}\n\nvec3 electricStormSkin(vec2 uv, float time) {\n  float tick = floor(time * 2.2);\n  float boltX = 0.5 + sin(uv.y * 18.0 + tick * 2.7) * 0.035\n                     + (hash21(vec2(floor(uv.y * 18.0), tick)) - 0.5) * 0.13;\n  float distanceToBolt = abs(uv.x - boltX);\n  float bolt = exp(-distanceToBolt * 115.0);\n  float flash = pow(hash21(vec2(tick, 7.0)), 10.0);\n  vec3 storm = mix(vec3(0.006, 0.008, 0.025), vec3(0.12, 0.16, 0.28), fbm(uv * 4.0 + time * 0.08));\n  return storm + vec3(0.42, 0.72, 1.0) * bolt * 2.1 + vec3(0.30, 0.38, 0.56) * flash;\n}\n\nvec3 arcaneRunesSkin(vec2 uv, float time) {\n  vec2 p = uv - 0.5;\n  float radius = length(p);\n  float angle = atan(p.y, p.x);\n  float ring = exp(-abs(radius - 0.31 - sin(angle * 8.0 + time) * 0.012) * 95.0);\n  float runes = step(0.48, fract(angle * 2.55 + time * 0.12))\n              * exp(-abs(radius - 0.39) * 65.0);\n  float spokes = pow(abs(sin(angle * 6.0 - time * 0.7)), 28.0) * step(0.12, radius) * step(radius, 0.43);\n  return vec3(0.018, 0.003, 0.055) + vec3(0.58, 0.16, 1.0) * (ring + runes + spokes * 0.65);\n}\n\nvec3 portalSkin(vec2 uv, float time) {\n  vec2 p = uv - 0.5;\n  float radius = length(p);\n  float angle = atan(p.y, p.x);\n  float spiral = 0.5 + 0.5 * sin(angle * 7.0 - radius * 39.0 + time * 2.2);\n  float rim = exp(-abs(radius - 0.38) * 36.0);\n  float center = exp(-radius * 5.5);\n  return vec3(0.008, 0.0, 0.025) + vec3(0.42, 0.04, 0.95) * spiral * rim\n       + vec3(0.02, 0.75, 1.0) * center * (0.45 + spiral);\n}\n\nvec3 enchantedStarsSkin(vec2 uv, float time) {\n  vec2 cell = floor(uv * 28.0);\n  vec2 within = fract(uv * 28.0) - 0.5;\n  float seed = hash21(cell);\n  float star = pow(max(0.0, 1.0 - (abs(within.x) + abs(within.y)) * 3.8), 7.0)\n             * step(0.87, seed) * (0.55 + 0.45 * sin(time * 5.0 + seed * 30.0));\n  vec3 sky = mix(vec3(0.008, 0.002, 0.035), vec3(0.09, 0.015, 0.18), uv.y);\n  return sky + mix(vec3(0.45, 0.62, 1.0), vec3(1.0, 0.54, 0.96), seed) * star * 2.2;\n}\n\nvec3 firefliesSkin(vec2 uv, float time) {\n  vec3 color = mix(vec3(0.002, 0.018, 0.008), vec3(0.015, 0.075, 0.025), uv.y);\n  for (int fly = 0; fly < 7; fly++) {\n    float seed = float(fly) * 7.31;\n    vec2 position = 0.5 + 0.42 * vec2(sin(time * (0.31 + seed * 0.003) + seed),\n                                        cos(time * (0.23 + seed * 0.004) + seed * 1.7));\n    float glow = exp(-length(uv - position) * 65.0);\n    color += vec3(0.68, 1.0, 0.12) * glow * (0.5 + 0.5 * sin(time * 4.0 + seed));\n  }\n  return color;\n}\n\nvec3 snowfallSkin(vec2 uv, float time) {\n  vec3 color = mix(vec3(0.015, 0.035, 0.11), vec3(0.12, 0.22, 0.38), 1.0 - uv.y);\n  for (int layer = 0; layer < 3; layer++) {\n    float scale = 8.0 + float(layer) * 6.0;\n    vec2 moving = uv * scale + vec2(sin(time * 0.3 + float(layer)) * 0.5,\n                                     -time * (0.65 + float(layer) * 0.28));\n    vec2 cell = floor(moving);\n    vec2 within = fract(moving) - vec2(hash21(cell), hash21(cell + 9.0));\n    float snow = exp(-dot(within, within) * (95.0 + float(layer) * 35.0));\n    color += vec3(0.78, 0.90, 1.0) * snow * (0.42 + float(layer) * 0.2);\n  }\n  return color;\n}\n\nvec3 rainWindowSkin(vec2 uv, float time) {\n  vec3 background = mix(vec3(0.018, 0.04, 0.075), vec3(0.10, 0.18, 0.23), 1.0 - uv.y);\n  vec2 grid = uv * vec2(17.0, 9.0);\n  float column = floor(grid.x);\n  grid.y -= time * (1.6 + hash21(vec2(column, 2.0)) * 2.0);\n  vec2 within = fract(grid) - vec2(0.5, hash21(vec2(column, floor(grid.y))));\n  float drop = exp(-within.x * within.x * 190.0 - within.y * within.y * 24.0);\n  float streak = exp(-within.x * within.x * 260.0) * (1.0 - smoothstep(-0.2, 0.5, within.y)) * 0.28;\n  return background + vec3(0.34, 0.68, 0.92) * (drop + streak);\n}\n\nvec3 oceanWavesSkin(vec2 uv, float time) {\n  float waveA = sin(uv.x * 16.0 - time * 1.5 + sin(uv.y * 8.0)) * 0.5 + 0.5;\n  float waveB = sin(uv.x * 27.0 + time * 1.1 + uv.y * 13.0) * 0.5 + 0.5;\n  float foam = pow(max(0.0, waveA * 0.72 + waveB * 0.45 - 0.78), 3.0) * 8.0;\n  vec3 water = mix(vec3(0.002, 0.08, 0.18), vec3(0.02, 0.48, 0.67), waveA * 0.55 + waveB * 0.25);\n  return water + vec3(0.68, 0.94, 1.0) * foam;\n}\n\nvec3 lavaFlowSkin(vec2 uv, float time) {\n  vec2 p = uv * 4.0 + vec2(0.0, -time * 0.12);\n  float flow = fbm(p + vec2(fbm(p + time * 0.04), fbm(p + 8.0)));\n  float cracks = pow(max(0.0, 1.0 - abs(flow - 0.52) * 8.0), 2.2);\n  vec3 rock = mix(vec3(0.008, 0.003, 0.002), vec3(0.12, 0.018, 0.002), flow);\n  return rock + vec3(1.0, 0.19, 0.005) * cracks + vec3(1.0, 0.72, 0.06) * pow(cracks, 4.0);\n}\n\nvec3 toxicSlimeSkin(vec2 uv, float time) {\n  vec2 p = uv * 5.0 + vec2(time * 0.035, -time * 0.06);\n  float slime = fbm(p + fbm(p * 1.8));\n  vec2 bubbleCell = floor(uv * 10.0);\n  vec2 bubbleUv = fract(uv * 10.0) - 0.5;\n  float bubble = exp(-abs(length(bubbleUv) - 0.22) * 55.0) * step(0.72, hash21(bubbleCell));\n  return mix(vec3(0.006, 0.055, 0.002), vec3(0.26, 1.0, 0.015), smoothstep(0.25, 0.78, slime))\n       + vec3(0.62, 1.0, 0.14) * bubble;\n}\n\nvec3 frozenIceSkin(vec2 uv, float time) {\n  vec2 p = (uv - 0.5) * 7.0;\n  float cracks = min(abs(sin(p.x * 1.7 + sin(p.y * 1.3))),\n                     abs(sin(p.y * 1.9 - p.x * 0.72)));\n  cracks = 1.0 - smoothstep(0.0, 0.095, cracks);\n  float frost = fbm(uv * 8.0 + vec2(time * 0.01, 0.0));\n  vec3 ice = mix(vec3(0.13, 0.42, 0.62), vec3(0.68, 0.91, 1.0), frost);\n  return ice + vec3(0.82, 0.97, 1.0) * cracks;\n}\n\nvec3 crystallineSkin(vec2 uv, float time) {\n  vec2 grid = uv * 8.0;\n  vec2 cell = floor(grid);\n  vec2 within = fract(grid);\n  float diagonal = step(within.x, within.y);\n  float facet = hash21(cell + diagonal * 3.17);\n  float edge = 1.0 - smoothstep(0.0, 0.055, min(min(within.x, within.y),\n              min(1.0 - within.x, min(1.0 - within.y, abs(within.x - within.y)))));\n  vec3 crystal = mix(vec3(0.06, 0.34, 0.52), vec3(0.52, 0.92, 1.0), facet);\n  float glint = pow(max(0.0, sin(time * 2.5 + facet * 12.0)), 18.0);\n  return crystal + vec3(0.78, 1.0, 1.0) * (edge * 0.65 + glint);\n}\n\nvec3 marbleSkin(vec2 uv, float time) {\n  vec2 p = uv * 4.0;\n  float veins = sin((p.x + fbm(p * 1.8 + time * 0.012) * 1.7) * 8.0);\n  float darkVein = pow(1.0 - abs(veins), 7.0);\n  vec3 stone = mix(vec3(0.58, 0.61, 0.66), vec3(0.94, 0.95, 0.92), fbm(p * 2.4));\n  return mix(stone, vec3(0.12, 0.15, 0.21), darkVein * 0.82);\n}\n\nvec3 woodGrainSkin(vec2 uv, float time) {\n  vec2 p = (uv - 0.5) * vec2(3.0, 7.0);\n  p.x += (fbm(p * 1.4 + vec2(time * 0.008, 0.0)) - 0.5) * 0.5;\n  float rings = fract(length(p * vec2(1.8, 0.55)) * 5.0 + fbm(p * 2.0));\n  float grain = smoothstep(0.08, 0.32, rings) * smoothstep(0.94, 0.58, rings);\n  return mix(vec3(0.10, 0.028, 0.006), vec3(0.52, 0.19, 0.035), grain);\n}\n\nvec3 camouflageSkin(vec2 uv, float time) {\n  float field = fbm(uv * 5.5 + vec2(time * 0.012, 0.0));\n  vec3 dark = vec3(0.045, 0.075, 0.025);\n  vec3 middle = vec3(0.19, 0.29, 0.075);\n  vec3 light = vec3(0.46, 0.43, 0.20);\n  return field < 0.42 ? dark : (field < 0.63 ? middle : light);\n}\n\nvec3 checkerPulseSkin(vec2 uv, float time) {\n  vec2 p = rotate2(sin(time * 0.45) * 0.28) * (uv - 0.5) + 0.5;\n  vec2 cell = floor(p * 12.0);\n  float checker = mod(cell.x + cell.y, 2.0);\n  float pulse = 0.5 + 0.5 * sin(time * 2.8 - length(uv - 0.5) * 24.0);\n  vec3 first = mix(vec3(0.015, 0.01, 0.04), vec3(0.16, 0.02, 0.30), pulse);\n  vec3 second = mix(vec3(0.03, 0.55, 0.72), vec3(0.95, 0.10, 0.64), pulse);\n  return mix(first, second, checker);\n}\n\nvec3 lenticularOreSkin(vec2 uv, float time) {\n  vec3 normal = cskinViewNormal();\n  vec3 viewDirection = cskinViewDirectionNormalized();\n  float facing = cskinViewFacing();\n  float horizontalAngle = atan(normal.x, normal.z) / 6.28318530718 + 0.5;\n  float verticalAngle = asin(clamp(normal.y, -1.0, 1.0)) / 3.14159265359 + 0.5;\n  float orbit = fract(horizontalAngle + verticalAngle * 0.22);\n  float carousel = orbit * 7.0;\n  int oreIndex = int(floor(carousel));\n  int nextOreIndex = (oreIndex + 1) %% 7;\n  float blendAmount = fract(carousel);\n  blendAmount = blendAmount * blendAmount * (3.0 - 2.0 * blendAmount);\n\n  vec3 oreColors[7];\n  oreColors[0] = vec3(0.10, 0.12, 0.14);       // coal\n  oreColors[1] = vec3(0.83, 0.66, 0.48);       // iron\n  oreColors[2] = vec3(1.00, 0.71, 0.08);       // gold\n  oreColors[3] = vec3(0.95, 0.035, 0.02);      // redstone\n  oreColors[4] = vec3(0.02, 0.95, 0.31);       // emerald\n  oreColors[5] = vec3(0.08, 0.91, 1.00);       // diamond\n  oreColors[6] = vec3(0.08, 0.20, 0.94);       // lapis\n\n  vec2 circularMotion = vec2(cos(orbit * 6.28318530718), sin(orbit * 6.28318530718))\n                      * (0.025 + (1.0 - facing) * 0.035);\n  vec2 parallax = (normal.xy - viewDirection.xy) * (0.028 + (1.0 - facing) * 0.038)\n                + circularMotion;\n  vec2 baseUv = (uv + parallax) * 9.0;\n  vec2 pCurrent = baseUv + vec2(float(oreIndex) * 2.71, float(oreIndex) * 4.13);\n  vec2 pNext = baseUv + vec2(float(nextOreIndex) * 2.71, float(nextOreIndex) * 4.13);\n\n  float broadCurrent = fbm(pCurrent * 0.58 + fbm(pCurrent * 0.31) * 2.4);\n  float broadNext = fbm(pNext * 0.58 + fbm(pNext * 0.31) * 2.4);\n  float fineCurrent = fbm(pCurrent * 1.85 + vec2(broadCurrent * 3.1));\n  float fineNext = fbm(pNext * 1.85 + vec2(broadNext * 3.1));\n  float oreCurrent = smoothstep(0.59, 0.76, broadCurrent * 0.72 + fineCurrent * 0.38);\n  float oreNext = smoothstep(0.59, 0.76, broadNext * 0.72 + fineNext * 0.38);\n  float stoneCurrent = fbm(pCurrent * 0.72 + vec2(8.2, 3.7));\n  float stoneNext = fbm(pNext * 0.72 + vec2(8.2, 3.7));\n  vec3 darkStone = vec3(0.105, 0.115, 0.125);\n  vec3 lightStone = vec3(0.31, 0.33, 0.35);\n  vec3 currentLayer = mix(mix(darkStone, lightStone, stoneCurrent),\n                          oreColors[oreIndex] * (0.72 + fineCurrent * 0.62), oreCurrent);\n  vec3 nextLayer = mix(mix(darkStone, lightStone, stoneNext),\n                       oreColors[nextOreIndex] * (0.72 + fineNext * 0.62), oreNext);\n  vec3 result = mix(currentLayer, nextLayer, blendAmount);\n\n  float ore = mix(oreCurrent, oreNext, blendAmount);\n  float fineVein = mix(fineCurrent, fineNext, blendAmount);\n  vec3 oreColor = mix(oreColors[oreIndex], oreColors[nextOreIndex], blendAmount);\n  float edgeGlow = smoothstep(0.48, 0.78, fineVein) - smoothstep(0.78, 0.93, fineVein);\n  float movingGlint = pow(max(0.0, sin((uv.x + uv.y) * 28.0\n                      - orbit * 43.98229715 + time * 0.38)), 18.0);\n  vec3 iridescence = spectrum(orbit * 2.0 + verticalAngle + facing * 0.35);\n  result += oreColor * edgeGlow * ore * 0.42;\n  result += iridescence * (1.0 - facing) * (0.08 + ore * 0.24);\n  result += vec3(1.0, 0.94, 0.72) * movingGlint * ore * 0.55;\n  return result;\n}\n\nvec4 proceduralSkin(int effect, vec2 uv, float time) {\n  if (effect == 0) return vec4(matrixSkin(uv, time), 1.0);\n  if (effect == 1) return vec4(goldenAuraSkin(uv, time), 1.0);\n  if (effect == 2) return vec4(diamondRainSkin(uv, time), 1.0);\n  if (effect == 3) return vec4(meteorSkin(uv, time), 1.0);\n  if (effect == 4) return vec4(cloudSkin(uv, time), 1.0);\n  if (effect == 5) return vec4(auroraSkin(uv, time), 1.0);\n  if (effect == 6) return vec4(galaxySkin(uv, time), 1.0);\n  if (effect == 7) return vec4(nebulaSkin(uv, time), 1.0);\n  if (effect == 8) return vec4(plasmaSkin(uv, time), 1.0);\n  if (effect == 9) return vec4(rainbowWaveSkin(uv, time), 1.0);\n  if (effect == 10) return vec4(hologramSkin(uv, time), 1.0);\n  if (effect == 11) return vec4(glitchSkin(uv, time), 1.0);\n  if (effect == 12) return vec4(cyberGridSkin(uv, time), 1.0);\n  if (effect == 13) return vec4(synthwaveSunsetSkin(uv, time), 1.0);\n  if (effect == 14) return vec4(electricStormSkin(uv, time), 1.0);\n  if (effect == 15) return vec4(arcaneRunesSkin(uv, time), 1.0);\n  if (effect == 16) return vec4(portalSkin(uv, time), 1.0);\n  if (effect == 17) return vec4(enchantedStarsSkin(uv, time), 1.0);\n  if (effect == 18) return vec4(firefliesSkin(uv, time), 1.0);\n  if (effect == 19) return vec4(snowfallSkin(uv, time), 1.0);\n  if (effect == 20) return vec4(rainWindowSkin(uv, time), 1.0);\n  if (effect == 21) return vec4(oceanWavesSkin(uv, time), 1.0);\n  if (effect == 22) return vec4(lavaFlowSkin(uv, time), 1.0);\n  if (effect == 23) return vec4(toxicSlimeSkin(uv, time), 1.0);\n  if (effect == 24) return vec4(frozenIceSkin(uv, time), 1.0);\n  if (effect == 25) return vec4(crystallineSkin(uv, time), 1.0);\n  if (effect == 26) return vec4(marbleSkin(uv, time), 1.0);\n  if (effect == 27) return vec4(woodGrainSkin(uv, time), 1.0);\n  if (effect == 28) return vec4(camouflageSkin(uv, time), 1.0);\n  if (effect == 29) return vec4(checkerPulseSkin(uv, time), 1.0);\n  return vec4(lenticularOreSkin(uv, time), 1.0);\n}\n\nvoid main() {\n  vec2 sampleUv = texCoord0;\n  vec2 texturePixels = vec2(textureSize(Sampler0, 0));\n  vec4 color;\n  bool procedural = false;\n  /*CSKIN_SELECT*/\n#ifdef ALPHA_CUTOUT\n  if (color.a < ALPHA_CUTOUT) discard;\n#endif\n  color *= vertexColor * ColorModulator;\n  color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);\n  if (!procedural) color *= lightMapColor;\n  fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance,\n                        FogEnvironmentalStart, FogEnvironmentalEnd,\n                        FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);\n}\n"
         .formatted(
            atlas.cellWidth(),
            atlas.cellHeight(),
            atlas.width(),
            atlas.height(),
            16,
            atlas.coordCell(),
            textureSkinCount,
            proceduralCount,
            selectorCount,
            frameArraySize,
            this.frameCounts(atlas),
            frameArraySize,
            this.frameTimes(atlas)
         );
   }

   private String frameCounts(PackGenerator.Atlas atlas) {
      return atlas.frameData().isEmpty() ? "1" : atlas.frameData().stream().map(data -> Integer.toString(data.frames())).collect(Collectors.joining(","));
   }

   private String frameTimes(PackGenerator.Atlas atlas) {
      return atlas.frameData().isEmpty() ? "1" : atlas.frameData().stream().map(data -> Integer.toString(data.frametime())).collect(Collectors.joining(","));
   }

   private String packMetadata(VersionProfile profile) {
      PackFormat format = profile.format();
      if (profile.legacyMetadata()) {
         return "{\n  \"pack\": {\n    \"description\": \"Generated by CosmeticSkin\",\n    \"pack_format\": " + format.major() + "\n  }\n}\n";
      }
      return "{\n  \"pack\": {\n    \"description\": \"Generated by CosmeticSkin\",\n    \"min_format\": "
         + format.jsonValue()
         + ",\n    \"max_format\": "
         + format.jsonValue()
         + "\n  }\n}\n";
   }

   private String atlasMetadata(PackGenerator.Atlas atlas) {
      return "{\n  \"animation\": {\n    \"width\": " + atlas.width() + ",\n    \"height\": " + atlas.height() + ",\n    \"frames\": [0]\n  }\n}\n";
   }

   /** 1.21.11 (pack format 75) split item sprites out of the blocks atlas; item models must register theirs in items.json. */
   private static String itemAtlasPath(VersionProfile profile) {
      return profile.format().major() >= 75 ? "assets/minecraft/atlases/items.json" : "assets/minecraft/atlases/blocks.json";
   }

   private String blockAtlasDefinition(List<CosmeticDefinition> cosmetics, Set<String> extraSprites, boolean includeSkinAtlas) throws IOException {
      Set<String> sprites = new HashSet<>(extraSprites);
      if (includeSkinAtlas) {
         sprites.add("cosmeticskin:skin_atlas");
      }
      Map<String, Path> namespaceRoots = new HashMap<>();

      for (CosmeticDefinition cosmetic : cosmetics) {
         namespaceRoots.putIfAbsent(cosmetic.namespace(), cosmetic.namespaceRoot());
      }

      for (Entry<String, Path> namespace : namespaceRoots.entrySet()) {
         Path textures = namespace.getValue().resolve("textures");
         if (Files.isDirectory(textures)) {
            try (Stream<Path> paths = Files.walk(textures)) {
               for (Path file : paths.filter(x$0 -> Files.isRegularFile(x$0)).toList()) {
                  String relative = textures.relativize(file).toString().replace('\\', '/');
                  if (relative.toLowerCase(Locale.ROOT).endsWith(".png")) {
                     String texturePath = relative.substring(0, relative.length() - ".png".length());
                     if (!texturePath.startsWith("block/") && !texturePath.startsWith("item/")) {
                        sprites.add(namespace.getKey() + ":" + texturePath);
                     }
                  }
               }
            }
         }
      }

      List<String> orderedSprites = sprites.stream().sorted().toList();
      StringBuilder json = new StringBuilder("{\n  \"sources\": [\n");

      for (int index = 0; index < orderedSprites.size(); index++) {
         json.append("    {\"type\": \"minecraft:single\", \"resource\": \"").append(orderedSprites.get(index)).append("\"}");
         json.append(index + 1 < orderedSprites.size() ? ",\n" : "\n");
      }

      return json.append("  ]\n}\n").toString();
   }

   private void writeText(ZipOutputStream zip, String entryName, String content) throws IOException {
      this.writeBytes(zip, entryName, content.getBytes(StandardCharsets.UTF_8));
   }

   private void writeBytes(ZipOutputStream zip, String entryName, byte[] content) throws IOException {
      this.putEntry(zip, entryName);

      try (InputStream input = new ByteArrayInputStream(content)) {
         input.transferTo(zip);
      }

      zip.closeEntry();
   }

   private void putEntry(ZipOutputStream zip, String entryName) throws IOException {
      ZipEntry entry = new ZipEntry(entryName.replace('\\', '/').toLowerCase(Locale.ROOT));
      entry.setTime(0L);
      zip.putNextEntry(entry);
   }

   private byte[] sha1(Path path) throws IOException {
      try {
         MessageDigest digest = MessageDigest.getInstance("SHA-1");

         try (InputStream input = new DigestInputStream(Files.newInputStream(path), digest)) {
            input.transferTo(OutputStream.nullOutputStream());
         }

         return digest.digest();
      } catch (NoSuchAlgorithmException var8) {
         throw new IllegalStateException("The JVM does not provide SHA-1", var8);
      }
   }

   private record Atlas(byte[] png, int cellWidth, int cellHeight, int width, int height, List<PackGenerator.FrameData> frameData, int coordCell, List<PackGenerator.ImagePlacement> images) {
   }

   private record ImagePlacement(EffectImage image, int x, int y) {
   }

   private record ImageLayout(List<PackGenerator.ImagePlacement> placements, int width, int height) {
   }

   private record FrameData(int frames, int frametime) {
   }

   private record NamespaceAssets(Path root, Set<String> generatedModels) {
   }

   private record SkinEntry(CosmeticDefinition cosmetic, SkinDefinition skin) {
   }
}
