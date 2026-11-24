package dev.tinysx.cosmeticskin.model;

import java.nio.file.Path;

public record SkinDefinition(String id, Path textureFile, Path animationMetadataFile, ProceduralEffect effect) {
   public SkinDefinition(String id, Path textureFile, Path animationMetadataFile) {
      this(id, textureFile, animationMetadataFile, null);
   }

   public SkinDefinition(String id, Path textureFile, Path animationMetadataFile, ProceduralEffect effect) {
      if (textureFile == null == (effect == null)) {
         throw new IllegalArgumentException("A skin must have exactly one texture file or procedural effect.");
      } else if (effect != null && animationMetadataFile != null) {
         throw new IllegalArgumentException("A procedural skin cannot have PNG animation metadata.");
      } else {
         this.id = id;
         this.textureFile = textureFile;
         this.animationMetadataFile = animationMetadataFile;
         this.effect = effect;
      }
   }

   public static SkinDefinition procedural(ProceduralEffect effect) {
      return new SkinDefinition(effect.id(), null, null, effect);
   }

   public boolean animated() {
      return this.animationMetadataFile != null;
   }

   public boolean procedural() {
      return this.effect != null;
   }
}
