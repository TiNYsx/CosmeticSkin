package dev.tinysx.cosmeticskin.ui;

import dev.tinysx.cosmeticskin.CosmeticItemFactory;
import dev.tinysx.cosmeticskin.CosmeticSkinPlugin;
import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.EquippedCosmetic;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import dev.tinysx.cosmeticskin.runtime.CosmeticManager;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class WardrobeMenu implements Listener {
   private static final int PAGE_SIZE = 45;
   private final CosmeticSkinPlugin plugin;
   private final CosmeticManager manager;
   private final CosmeticItemFactory itemFactory;

   public WardrobeMenu(CosmeticSkinPlugin plugin, CosmeticManager manager, CosmeticItemFactory itemFactory) {
      this.plugin = plugin;
      this.manager = manager;
      this.itemFactory = itemFactory;
   }

   public void open(Player player) {
      this.open(player, 0);
   }

   private void open(Player player, int requestedPage) {
      if (!this.manager.isLoaded(player)) {
         player.sendMessage(Component.text("Your cosmetic data is still loading. Try again in a moment.", NamedTextColor.YELLOW));
      } else {
         List<CosmeticDefinition> cosmetics = new ArrayList<>(this.plugin.registry().all());
         cosmetics.sort(
            Comparator.<CosmeticDefinition, Boolean>comparing(cosmeticx -> this.manager.isFavorite(player, cosmeticx.id()))
               .reversed()
               .thenComparing(CosmeticDefinition::id)
         );
         int maxPage = Math.max(0, (cosmetics.size() - 1) / 45);
         int page = Math.max(0, Math.min(requestedPage, maxPage));
         WardrobeMenu.CosmeticHolder holder = new WardrobeMenu.CosmeticHolder(page);
         Inventory inventory = Bukkit.createInventory(holder, 54, Component.text("Cosmetics " + (page + 1) + "/" + (maxPage + 1), NamedTextColor.DARK_PURPLE));
         holder.inventory = inventory;
         int start = page * 45;

         for (int index = start; index < Math.min(start + 45, cosmetics.size()); index++) {
            CosmeticDefinition cosmetic = cosmetics.get(index);
            int slot = index - start;
            holder.cosmetics.put(slot, cosmetic.id());
            inventory.setItem(slot, this.cosmeticIcon(player, cosmetic));
         }

         if (page > 0) {
            inventory.setItem(45, this.button(Material.ARROW, "Previous page"));
         }

         inventory.setItem(49, this.button(Material.BARRIER, "Close"));
         if (page < maxPage) {
            inventory.setItem(53, this.button(Material.ARROW, "Next page"));
         }

         player.openInventory(inventory);
      }
   }

   private void openSkins(Player player, CosmeticDefinition cosmetic, int requestedPage) {
      int maxPage = Math.max(0, (cosmetic.skins().size() - 1) / 45);
      int page = Math.max(0, Math.min(requestedPage, maxPage));
      WardrobeMenu.SkinHolder holder = new WardrobeMenu.SkinHolder(cosmetic.id(), page);
      Inventory inventory = Bukkit.createInventory(holder, 54, Component.text(cosmetic.displayName() + " skins", NamedTextColor.DARK_PURPLE));
      holder.inventory = inventory;
      int start = page * 45;

      for (int index = start; index < Math.min(start + 45, cosmetic.skins().size()); index++) {
         SkinDefinition skin = cosmetic.skins().get(index);
         int slot = index - start;
         holder.skins.put(slot, skin.id());
         ItemStack icon = this.itemFactory.create(this.plugin.registry(), cosmetic, skin);
         ItemMeta meta = icon.getItemMeta();
         meta.displayName(Component.text(skin.id(), NamedTextColor.LIGHT_PURPLE));
         boolean unlocked = this.canUseSkin(player, cosmetic, skin);
         meta.lore(List.of(Component.text(unlocked ? "Click to equip this skin" : "Locked", unlocked ? NamedTextColor.GRAY : NamedTextColor.RED)));
         icon.setItemMeta(meta);
         inventory.setItem(slot, icon);
      }

      if (page > 0) {
         inventory.setItem(45, this.button(Material.ARROW, "Previous page"));
      }

      inventory.setItem(49, this.button(Material.BOOK, "Back to cosmetics"));
      if (page < maxPage) {
         inventory.setItem(53, this.button(Material.ARROW, "Next page"));
      }

      player.openInventory(inventory);
   }

   @EventHandler
   public void onClick(InventoryClickEvent event) {
      InventoryHolder holder = event.getView().getTopInventory().getHolder(false);
      if (holder instanceof WardrobeMenu.MenuHolder && event.getWhoClicked() instanceof Player player) {
         event.setCancelled(true);
         if (event.getRawSlot() >= 0 && event.getRawSlot() < event.getView().getTopInventory().getSize()) {
            if (holder instanceof WardrobeMenu.CosmeticHolder cosmetics) {
               this.clickCosmetic(player, cosmetics, event.getRawSlot(), event.getClick());
            } else if (holder instanceof WardrobeMenu.SkinHolder skins) {
               this.clickSkin(player, skins, event.getRawSlot());
            }
         }
      }
   }

   private void clickCosmetic(Player player, WardrobeMenu.CosmeticHolder holder, int slot, ClickType click) {
      if (slot == 45) {
         this.open(player, holder.page - 1);
      } else if (slot == 49) {
         player.closeInventory();
      } else if (slot == 53) {
         this.open(player, holder.page + 1);
      } else {
         CosmeticDefinition cosmetic = this.plugin.registry().cosmetic(holder.cosmetics.get(slot));
         if (cosmetic != null) {
            if (click == ClickType.MIDDLE || click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
               boolean favorite = this.manager.toggleFavorite(player, cosmetic.id());
               player.sendMessage(
                  Component.text(
                     (favorite ? "Favorited " : "Removed favorite ") + cosmetic.displayName() + ".", favorite ? NamedTextColor.GOLD : NamedTextColor.GRAY
                  )
               );
               this.open(player, holder.page);
            } else if (!this.canUseAnySkin(player, cosmetic)) {
               player.sendMessage(Component.text("You have not unlocked " + cosmetic.displayName() + ".", NamedTextColor.RED));
            } else if (click.isShiftClick()) {
               if (cosmetic.cosmeticSlot() != null && this.manager.unequip(player, cosmetic.cosmeticSlot())) {
                  player.sendMessage(Component.text("Unequipped " + cosmetic.displayName() + ".", NamedTextColor.GREEN));
                  this.open(player, holder.page);
               }
            } else if (click.isRightClick()) {
               this.openSkins(player, cosmetic, 0);
            } else {
               SkinDefinition first = cosmetic.skins().stream().filter(skin -> this.canUseSkin(player, cosmetic, skin)).findFirst().orElse(null);
               if (first != null) {
                  this.equip(player, cosmetic, first);
               }

               this.open(player, holder.page);
            }
         }
      }
   }

   private void clickSkin(Player player, WardrobeMenu.SkinHolder holder, int slot) {
      CosmeticDefinition cosmetic = this.plugin.registry().cosmetic(holder.cosmeticId);
      if (cosmetic == null) {
         this.open(player);
      } else if (slot == 45) {
         this.openSkins(player, cosmetic, holder.page - 1);
      } else if (slot == 49) {
         this.open(player);
      } else if (slot == 53) {
         this.openSkins(player, cosmetic, holder.page + 1);
      } else {
         SkinDefinition skin = cosmetic.skin(holder.skins.get(slot));
         if (skin != null && this.canUseSkin(player, cosmetic, skin)) {
            this.equip(player, cosmetic, skin);
            this.openSkins(player, cosmetic, holder.page);
         } else if (skin != null) {
            player.sendMessage(Component.text("You have not unlocked " + cosmetic.displayName() + " / " + skin.id() + ".", NamedTextColor.RED));
         }
      }
   }

   private void equip(Player player, CosmeticDefinition cosmetic, SkinDefinition skin) {
      CosmeticManager.EquipResult result = this.manager.equip(player, cosmetic, skin);
      switch (result) {
         case SUCCESS:
            player.sendMessage(Component.text("Equipped " + cosmetic.displayName() + " / " + skin.id() + ".", NamedTextColor.GREEN));
            break;
         case NOT_EQUIPPABLE:
            player.sendMessage(Component.text("That item is not a wearable cosmetic.", NamedTextColor.RED));
            break;
         case CANCELLED:
            player.sendMessage(Component.text("Another plugin cancelled that equip operation.", NamedTextColor.YELLOW));
      }
   }

   private boolean canUseAnySkin(Player player, CosmeticDefinition cosmetic) {
      return cosmetic.skins().stream().anyMatch(skin -> this.canUseSkin(player, cosmetic, skin));
   }

   private boolean canUseSkin(Player player, CosmeticDefinition cosmetic, SkinDefinition skin) {
      boolean permitted = cosmetic.permission().isBlank() || player.hasPermission("cosmeticskin.admin") || player.hasPermission(cosmetic.permission());
      return permitted
         && (
            !this.plugin.getConfig().getBoolean("ownership.require-unlock", true)
               || player.hasPermission("cosmeticskin.admin")
               || this.manager.isSkinUnlocked(player, cosmetic.id(), skin.id())
         );
   }

   private ItemStack cosmeticIcon(Player player, CosmeticDefinition cosmetic) {
      EquippedCosmetic equipped = cosmetic.cosmeticSlot() == null ? null : this.manager.equipped(player).get(cosmetic.cosmeticSlot());
      SkinDefinition skin = equipped != null && equipped.cosmeticId().equals(cosmetic.id()) ? cosmetic.skin(equipped.skinId()) : cosmetic.skins().getFirst();
      if (skin == null) {
         skin = cosmetic.skins().getFirst();
      }

      ItemStack icon = this.itemFactory.create(this.plugin.registry(), cosmetic, skin);
      ItemMeta meta = icon.getItemMeta();
      boolean unlocked = this.canUseAnySkin(player, cosmetic);
      meta.lore(
         List.of(
            Component.text(unlocked ? "Unlocked" : "Locked", unlocked ? NamedTextColor.GREEN : NamedTextColor.RED),
            Component.text(
               equipped != null && equipped.cosmeticId().equals(cosmetic.id()) ? "Equipped: " + equipped.skinId() : "Left click: equip", NamedTextColor.GRAY
            ),
            Component.text("Right click: choose skin", NamedTextColor.GRAY),
            Component.text("Shift click: unequip slot", NamedTextColor.DARK_GRAY),
            Component.text(
               this.manager.isFavorite(player, cosmetic.id()) ? "Favorite (Q to remove)" : "Press Q: favorite",
               this.manager.isFavorite(player, cosmetic.id()) ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY
            )
         )
      );
      icon.setItemMeta(meta);
      return icon;
   }

   private ItemStack button(Material material, String name) {
      ItemStack item = new ItemStack(material);
      ItemMeta meta = item.getItemMeta();
      meta.displayName(Component.text(name, NamedTextColor.LIGHT_PURPLE));
      item.setItemMeta(meta);
      return item;
   }

   private static final class CosmeticHolder implements WardrobeMenu.MenuHolder {
      private final int page;
      private final Map<Integer, String> cosmetics = new HashMap<>();
      private Inventory inventory;

      private CosmeticHolder(int page) {
         this.page = page;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private sealed interface MenuHolder extends InventoryHolder permits WardrobeMenu.CosmeticHolder, WardrobeMenu.SkinHolder {
   }

   private static final class SkinHolder implements WardrobeMenu.MenuHolder {
      private final String cosmeticId;
      private final int page;
      private final Map<Integer, String> skins = new HashMap<>();
      private Inventory inventory;

      private SkinHolder(String cosmeticId, int page) {
         this.cosmeticId = cosmeticId;
         this.page = page;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
