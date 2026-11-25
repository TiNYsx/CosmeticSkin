package dev.tinysx.cosmeticskin.model;

/**
 * One GLSL effect function.
 *
 * @param filter false: {@code vec3 name(vec2 uv, float time)} paints the whole face.
 *               true: runs on the cosmetic's own texture pixel and so keeps its transparency.
 * @param keyed  only with {@code filter}: the function is a plain {@code vec3 name(vec2 uv, float time)} effect that is applied
 *               to the texture's magenta pixels only; every other pixel keeps its texture colour.
 *               Otherwise a filter is {@code vec4 name(vec4 base, vec2 uv, float time)} and receives the pixel itself.
 */
public record ProceduralEffect(String id, String functionName, String sourceFile, boolean filter, boolean keyed) {
   public ProceduralEffect(String id, String functionName, String sourceFile, boolean filter) {
      this(id, functionName, sourceFile, filter, false);
   }

   public ProceduralEffect(String id, String functionName, String sourceFile) {
      this(id, functionName, sourceFile, false, false);
   }

   /** This plain effect, restricted to the magenta pixels of the cosmetic's texture. */
   public ProceduralEffect asKeyed() {
      return new ProceduralEffect(this.id, this.functionName, this.sourceFile, true, true);
   }
}
