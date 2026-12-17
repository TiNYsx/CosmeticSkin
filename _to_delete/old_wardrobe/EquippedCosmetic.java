package dev.tinysx.cosmeticskin.model;

import org.bukkit.inventory.ItemStack;

public record EquippedCosmetic(String cosmeticId, String skinId, CosmeticSlot slot, ItemStack renderedItem) {
   public EquippedCosmetic(String cosmeticId, String skinId, CosmeticSlot slot, ItemStack renderedItem) {
      renderedItem = renderedItem.clone();
      this.cosmeticId = cosmeticId;
      this.skinId = skinId;
      this.slot = slot;
      this.renderedItem = renderedItem;
   }

   public ItemStack renderedItem() {
      return this.renderedItem.clone();
   }
}
