package dev.tinysx.cosmeticskin;

import dev.tinysx.cosmeticskin.model.PackFormat;
import java.nio.file.Path;
import java.util.HexFormat;

public record PackBuildResult(Path zipFile, byte[] sha1, int cosmetics, int skins, PackFormat format) {
   public PackBuildResult(Path zipFile, byte[] sha1, int cosmetics, int skins, PackFormat format) {
      sha1 = (byte[])sha1.clone();
      this.zipFile = zipFile;
      this.sha1 = sha1;
      this.cosmetics = cosmetics;
      this.skins = skins;
      this.format = format;
   }

   public byte[] sha1() {
      return (byte[])this.sha1.clone();
   }

   public String sha1Hex() {
      return HexFormat.of().formatHex(this.sha1);
   }
}
