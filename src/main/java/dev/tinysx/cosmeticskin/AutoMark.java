package dev.tinysx.cosmeticskin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Builds the {@code <skin>_mark.png} of a model that has Blockbench tints but no hand drawn mark: the pixels covered by the tinted
 * #skin faces become magenta, so shader effects paint exactly the parts the artist tinted. docs/auto-mark.md
 */
public final class AutoMark {
   private static final int MAGENTA = 0xFFFF00FF;

   private AutoMark() {
   }

   /**
    * @param animated texture is a vertical frame strip of square frames: the faces' UV only covers the first frame, so the mask is repeated per frame
    * @return the written mark file, or null when the model has no tinted #skin face
    */
   public static Path generate(Path model, Path texture, boolean animated, Path target, List<String> warnings, String cosmeticId) throws IOException {
      JsonObject root = JsonParser.parseString(Files.readString(model)).getAsJsonObject();
      BufferedImage base = ImageIO.read(texture.toFile());
      if (base == null || !root.has("elements")) {
         return null;
      }
      int width = base.getWidth();
      int height = base.getHeight();
      int frameHeight = animated && height % width == 0 ? width : height;
      boolean[][] tinted = new boolean[frameHeight][width];
      boolean[][] plain = new boolean[frameHeight][width];
      boolean any = false;
      for (JsonElement element : root.getAsJsonArray("elements")) {
         JsonObject faces = element.getAsJsonObject().has("faces") ? element.getAsJsonObject().getAsJsonObject("faces") : new JsonObject();
         for (String direction : faces.keySet()) {
            JsonObject face = faces.getAsJsonObject(direction);
            if (!face.has("texture") || !face.get("texture").getAsString().equals("#skin") || !face.has("uv")) {
               continue;
            }
            JsonArray uv = face.getAsJsonArray("uv");
            if (uv.size() != 4) {
               continue;
            }
            boolean isTinted = face.has(DyeSupport.FLAG);
            int x0 = (int)Math.floor(Math.min(uv.get(0).getAsDouble(), uv.get(2).getAsDouble()) / 16.0 * width + 1.0E-6);
            int x1 = (int)Math.ceil(Math.max(uv.get(0).getAsDouble(), uv.get(2).getAsDouble()) / 16.0 * width - 1.0E-6);
            int y0 = (int)Math.floor(Math.min(uv.get(1).getAsDouble(), uv.get(3).getAsDouble()) / 16.0 * frameHeight + 1.0E-6);
            int y1 = (int)Math.ceil(Math.max(uv.get(1).getAsDouble(), uv.get(3).getAsDouble()) / 16.0 * frameHeight - 1.0E-6);
            for (int y = Math.max(0, y0); y < Math.min(frameHeight, y1); y++) {
               for (int x = Math.max(0, x0); x < Math.min(width, x1); x++) {
                  (isTinted ? tinted : plain)[y][x] = true;
                  any |= isTinted;
               }
            }
         }
      }
      if (!any) {
         return null;
      }
      BufferedImage mark = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
      int overlap = 0;
      for (int y = 0; y < height; y++) {
         for (int x = 0; x < width; x++) {
            int fy = y % frameHeight;
            if (tinted[fy][x]) {
               mark.setRGB(x, y, MAGENTA);
               if (plain[fy][x] && y < frameHeight) {
                  overlap++;
               }
            }
         }
      }
      if (overlap > 0) {
         warnings.add("Cosmetic '" + cosmeticId + "': " + overlap + " texture pixel(s) are used by both tinted and untinted faces, so shader effects will also appear on the untinted ones. Give the tinted faces their own texture area.");
      }
      Files.createDirectories(target.getParent());
      ImageIO.write(mark, "png", target.toFile());
      return target;
   }
}
