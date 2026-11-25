package dev.tinysx.cosmeticskin.model;

/**
 * One GLSL effect function.
 *
 * @param filter false: {@code vec3 name(vec2 uv, float time)} paints the whole face.
 *               true: {@code vec4 name(vec4 base, vec2 uv, float time)} receives the cosmetic's own texture pixel and returns the
 *               final colour and alpha, so transparency of the texture is kept and the texture can be recoloured.
 */
public record ProceduralEffect(String id, String functionName, String sourceFile, boolean filter) {
   public ProceduralEffect(String id, String functionName, String sourceFile) {
      this(id, functionName, sourceFile, false);
   }
}
