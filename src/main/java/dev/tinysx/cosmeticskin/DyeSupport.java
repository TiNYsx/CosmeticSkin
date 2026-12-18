package dev.tinysx.cosmeticskin;

import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

/**
 * Dyeable cosmetics. A model whose faces carry a Blockbench "tint" is dyeable, but only its plain texture variant: the item's tint colour
 * normally carries the shader numbers, so a dyed item cannot also select an effect. docs/dyeing.md has the reasoning.
 */
public final class DyeSupport {
   public static final String FLAG = "cosmeticskin_tint";

   private DyeSupport() {
   }

   /** @return id of the skin that can be dyed (the "default" texture skin, else the first plain texture skin), or null when the model has no dyeable face. */
   public static String dyeSkinId(CosmeticDefinition cosmetic) {
      try {
         if (!Files.readString(cosmetic.modelFile()).contains("\"" + FLAG + "\"")) {
            return null;
         }
      } catch (IOException exception) {
         return null;
      }
      List<SkinDefinition> skins = cosmetic.skins();
      SkinDefinition preferred = cosmetic.skin("default");
      if (preferred != null && !preferred.procedural() && !preferred.filtered()) {
         return preferred.id();
      }
      return skins.stream().filter(skin -> !skin.procedural() && !skin.filtered()).map(SkinDefinition::id).findFirst().orElse(null);
   }

   public static String dyeModelPath(String modelPath) {
      return modelPath.substring(0, modelPath.length() - ".json".length()) + "_dye.json";
   }
}
