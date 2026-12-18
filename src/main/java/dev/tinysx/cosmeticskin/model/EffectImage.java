package dev.tinysx.cosmeticskin.model;

import java.nio.file.Path;

/**
 * A companion picture of an effect: {@code effects/**}{@code /<name>.png}. Effects read it as {@code image_<name>(uv)}.
 * docs/effect-images.md
 */
public record EffectImage(String name, Path file, int width, int height) {
   /** GLSL function that samples this picture. */
   public String function() {
      return "image_" + this.name;
   }
}
