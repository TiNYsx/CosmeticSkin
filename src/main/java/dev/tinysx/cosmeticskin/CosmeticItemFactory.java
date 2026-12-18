package dev.tinysx.cosmeticskin;

import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.inventory.meta.components.EquippableComponent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

public final class CosmeticItemFactory {
   private final NamespacedKey itemKey;
   private final NamespacedKey skinKey;

   public CosmeticItemFactory(Plugin plugin) {
      this.itemKey = new NamespacedKey(plugin, "item");
      this.skinKey = new NamespacedKey(plugin, "skin");
   }

   public ItemStack create(CosmeticRegistry registry, CosmeticDefinition cosmetic, SkinDefinition skin) {
      ItemStack stack = new ItemStack(cosmetic.material());
      ItemMeta meta = stack.getItemMeta();
      CustomModelDataComponent customModelData = meta.getCustomModelDataComponent();
      customModelData.setFloats(List.of((float)cosmetic.customModelData()));
      customModelData.setStrings(List.of("cosmeticskin:" + cosmetic.id(), skin.id()));
      boolean dyeable = skin.id().equals(DyeSupport.dyeSkinId(cosmetic)) && !skin.procedural() && !skin.filtered();
      int[] tint = dyeable ? new int[]{0, 0} : registry.tint(cosmetic, skin);
      if (tint[0] >= 255 || tint[1] >= 254) {
         throw new IllegalStateException("The item shader supports at most 255 textures and 253 effects.");
      } else {
         if (!dyeable) {
            customModelData.setColors(List.of(Color.fromRGB(tint[0] + 1, tint[1] + 1, 254)));
         }
         meta.setCustomModelDataComponent(customModelData);
         // The dyeable variant reads the item's dyed colour instead of shader numbers (see DyeSupport).
         meta.setItemModel(new NamespacedKey("cosmeticskin", "generated/" + cosmetic.id() + (dyeable ? "_dye" : "")));
         if (cosmetic.equipmentSlot() != null) {
            EquippableComponent equippable = meta.getEquippable();
            equippable.setSlot(cosmetic.equipmentSlot());
            equippable.setSwappable(true);
            equippable.setDispensable(true);
            equippable.setDamageOnHurt(false);
            meta.setEquippable(equippable);
         }

         meta.displayName(Component.text(cosmetic.displayName(), NamedTextColor.LIGHT_PURPLE));
         meta.getPersistentDataContainer().set(this.itemKey, PersistentDataType.STRING, cosmetic.id());
         meta.getPersistentDataContainer().set(this.skinKey, PersistentDataType.STRING, skin.id());
         stack.setItemMeta(meta);
         return stack;
      }
   }
}
