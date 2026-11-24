package dev.tinysx.cosmeticskin;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

public final class DemoAssets {
   private DemoAssets() {
   }

   public static void createIfMissing(Path skinDirectory) throws IOException {
      Files.createDirectories(skinDirectory);
      Path purple = skinDirectory.resolve("purple.png");
      Path wood = skinDirectory.resolve("wood.png");
      Path lava = skinDirectory.resolve("lava.png");
      if (!Files.exists(purple)) {
         writePurple(purple);
      }

      if (!Files.exists(wood)) {
         writeWood(wood);
      }

      if (!Files.exists(lava)) {
         writeLava(lava);
      }

      Path lavaMeta = skinDirectory.resolve("lava.png.mcmeta");
      if (!Files.exists(lavaMeta)) {
         Files.writeString(lavaMeta, "{\"animation\":{\"frametime\":3}}\n", StandardCharsets.UTF_8);
      }
   }

   private static void writePurple(Path path) throws IOException {
      BufferedImage image = new BufferedImage(16, 16, 2);

      for (int y = 0; y < 16; y++) {
         for (int x = 0; x < 16; x++) {
            int shade = 70 + (x + y) % 4 * 12;
            image.setRGB(x, y, new Color(shade + 35, 30, shade + 65, 255).getRGB());
         }
      }

      ImageIO.write(image, "png", path.toFile());
   }

   private static void writeWood(Path path) throws IOException {
      BufferedImage image = new BufferedImage(16, 16, 2);

      for (int y = 0; y < 16; y++) {
         for (int x = 0; x < 16; x++) {
            int band = (y / 3 + x / 8) % 2;
            Color color = band == 0 ? new Color(116, 75, 38) : new Color(151, 103, 55);
            image.setRGB(x, y, color.getRGB());
         }
      }

      ImageIO.write(image, "png", path.toFile());
   }

   private static void writeLava(Path path) throws IOException {
      BufferedImage image = new BufferedImage(16, 64, 2);
      Color[] colors = new Color[]{new Color(255, 85, 0), new Color(255, 145, 0), new Color(255, 205, 35), new Color(210, 45, 0)};

      for (int frame = 0; frame < 4; frame++) {
         for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
               int index = Math.floorMod(x / 3 + y / 2 + frame, colors.length);
               image.setRGB(x, frame * 16 + y, colors[index].getRGB());
            }
         }
      }

      ImageIO.write(image, "png", path.toFile());
   }
}
