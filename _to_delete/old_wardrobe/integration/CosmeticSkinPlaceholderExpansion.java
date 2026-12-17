package dev.tinysx.cosmeticskin.integration;

import dev.tinysx.cosmeticskin.CosmeticSkinPlugin;
import dev.tinysx.cosmeticskin.model.CosmeticSlot;
import dev.tinysx.cosmeticskin.model.EquippedCosmetic;
import dev.tinysx.cosmeticskin.runtime.CosmeticManager;
import dev.tinysx.cosmeticskin.runtime.PlayerCosmeticSession;
import java.util.Locale;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class CosmeticSkinPlaceholderExpansion extends PlaceholderExpansion {
   private final CosmeticSkinPlugin plugin;
   private final CosmeticManager manager;

   public CosmeticSkinPlaceholderExpansion(CosmeticSkinPlugin plugin, CosmeticManager manager) {
      this.plugin = plugin;
      this.manager = manager;
   }

   @NotNull
   public String getIdentifier() {
      return "cosmeticskin";
   }

   @NotNull
   public String getAuthor() {
      return String.join(", ", this.plugin.getPluginMeta().getAuthors());
   }

   @NotNull
   public String getVersion() {
      return this.plugin.getPluginMeta().getVersion();
   }

   public boolean persist() {
      return true;
   }

   @Nullable
   public String onRequest(OfflinePlayer offlinePlayer, @NotNull String parameters) {
      Player player = offlinePlayer == null ? null : offlinePlayer.getPlayer();
      if (player != null && this.manager.isLoaded(player)) {
         PlayerCosmeticSession state = this.manager.session(player.getUniqueId());
         String query = parameters.toLowerCase(Locale.ROOT);
         if (query.equals("enabled")) {
            return Boolean.toString(state.enabled());
         } else if (query.equals("equipped_count")) {
            return Integer.toString(state.snapshot().size());
         } else if (query.equals("preset_count")) {
            return Integer.toString(state.presetsSnapshot().size());
         } else if (query.startsWith("unlocked_")) {
            return Boolean.toString(state.isUnlocked(query.substring("unlocked_".length())));
         } else if (query.startsWith("favorite_")) {
            return Boolean.toString(state.isFavorite(query.substring("favorite_".length())));
         } else if (query.startsWith("equipped_")) {
            EquippedCosmetic equipped = this.equipped(state, query.substring("equipped_".length()));
            return equipped == null ? "" : equipped.cosmeticId();
         } else if (query.startsWith("skin_")) {
            EquippedCosmetic equipped = this.equipped(state, query.substring("skin_".length()));
            return equipped == null ? "" : equipped.skinId();
         } else {
            return null;
         }
      } else {
         return "";
      }
   }

   private EquippedCosmetic equipped(PlayerCosmeticSession state, String slotName) {
      try {
         return state.equipped(CosmeticSlot.parse(slotName));
      } catch (IllegalArgumentException var4) {
         return null;
      }
   }
}
