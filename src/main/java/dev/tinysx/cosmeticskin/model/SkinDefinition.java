package dev.tinysx.cosmeticskin.model;

import java.nio.file.Path;

/**
 * A skin is one of: a texture (PNG), a procedural effect that paints everything (no texture), or a texture with a
 * filter effect ({@link ProceduralEffect#filter()}) applied on top of it in the shader.
 */
public record SkinDefinition(String id, Path textureFile, Path animationMetadataFile, ProceduralEffect effect) {
   public SkinDefinition(String id, Path textureFile, Path animationMetadataFile) {
      this(id, textureFile, animationMetadataFile, null);
   }

   public SkinDefinition(String id, Path textureFile, Path animationMetadataFile, ProceduralEffect effect) {
      if (textureFile == null && effect == null) {
         throw new IllegalArgumentException("A skin must have a texture file or a procedural effect.");
      } else if (textureFile != null && effect != null && !effect.filter()) {
         throw new IllegalArgumentException("A texture skin can only carry a filter effect.");
      } else if (textureFile == null && effect.filter()) {
         throw new IllegalArgumentException("A filter effect needs the texture it filters.");
      } else if (textureFile == null && animationMetadataFile != null) {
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

   /** The texture of {@code base} with {@code effect} (a filter effect) applied on top. */
   public static SkinDefinition filtered(ProceduralEffect effect, SkinDefinition base) {
      return new SkinDefinition(effect.id(), base.textureFile(), base.animationMetadataFile(), effect);
   }

   public boolean animated() {
      return this.animationMetadataFile != null;
   }

   /** True for effects that paint everything and have no texture; they have no texture-atlas cell. */
   public boolean procedural() {
      return this.textureFile == null;
   }

   /** True for a texture with a filter effect on top (needs the item shader; skipped below 26.1). */
   public boolean filtered() {
      return this.textureFile != null && this.effect != null;
   }
}
