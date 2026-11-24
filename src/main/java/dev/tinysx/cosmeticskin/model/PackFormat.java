package dev.tinysx.cosmeticskin.model;

public record PackFormat(int major, int minor) {
   public String jsonValue() {
      return "[" + this.major + "," + this.minor + "]";
   }
}
