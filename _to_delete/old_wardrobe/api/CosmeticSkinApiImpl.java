package dev.tinysx.cosmeticskin.api;

import dev.tinysx.cosmeticskin.CosmeticSkinPlugin;
import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.CosmeticSlot;
import dev.tinysx.cosmeticskin.model.EquippedCosmetic;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import dev.tinysx.cosmeticskin.runtime.CosmeticManager;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.bukkit.entity.Player;

public final class CosmeticSkinApiImpl implements CosmeticSkinApi {
   private final CosmeticSkinPlugin plugin;
   private final CosmeticManager manager;

   public CosmeticSkinApiImpl(CosmeticSkinPlugin plugin, CosmeticManager manager) {
      this.plugin = plugin;
      this.manager = manager;
   }

   @Override
   public List<CosmeticDefinition> cosmetics() {
      return this.plugin.registry().all();
   }

   @Override
   public Optional<CosmeticDefinition> cosmetic(String id) {
      return Optional.ofNullable(this.plugin.registry().cosmetic(id));
   }

   @Override
   public CompletableFuture<CosmeticSkinApi.EquipResult> equip(Player player, String cosmeticId, String skinId) {
      return this.onPlayer(
         player,
         () -> {
            if (!this.manager.isLoaded(player)) {
               return CosmeticSkinApi.EquipResult.DATA_LOADING;
            } else {
               CosmeticDefinition cosmetic = this.plugin.registry().cosmetic(cosmeticId);
               if (cosmetic == null) {
                  return CosmeticSkinApi.EquipResult.UNKNOWN_COSMETIC;
               } else {
                  SkinDefinition skin = skinId != null && !skinId.isBlank() ? cosmetic.skin(skinId) : cosmetic.skins().getFirst();
                  if (skin == null) {
                     return CosmeticSkinApi.EquipResult.UNKNOWN_SKIN;
                  } else if (!cosmetic.permission().isBlank() && !player.hasPermission("cosmeticskin.admin") && !player.hasPermission(cosmetic.permission())) {
                     return CosmeticSkinApi.EquipResult.NO_PERMISSION;
                  } else if (this.plugin.getConfig().getBoolean("ownership.require-unlock", true)
                     && !player.hasPermission("cosmeticskin.admin")
                     && !this.manager.isSkinUnlocked(player, cosmetic.id(), skin.id())) {
                     return CosmeticSkinApi.EquipResult.LOCKED;
                  } else {
                     return switch (this.manager.equip(player, cosmetic, skin)) {
                        case SUCCESS -> CosmeticSkinApi.EquipResult.SUCCESS;
                        case NOT_EQUIPPABLE -> CosmeticSkinApi.EquipResult.NOT_EQUIPPABLE;
                        case CANCELLED -> CosmeticSkinApi.EquipResult.CANCELLED;
                     };
                  }
               }
            }
         },
         CosmeticSkinApi.EquipResult.PLAYER_UNAVAILABLE
      );
   }

   @Override
   public CompletableFuture<Boolean> unequip(Player player, CosmeticSlot slot) {
      return this.onPlayer(player, () -> this.manager.unequip(player, slot), false);
   }

   @Override
   public CompletableFuture<Boolean> unlock(Player player, String cosmeticId) {
      return this.onPlayer(player, () -> this.plugin.registry().cosmetic(cosmeticId) != null && this.manager.unlock(player, cosmeticId), false);
   }

   @Override
   public CompletableFuture<Boolean> revoke(Player player, String cosmeticId) {
      return this.onPlayer(player, () -> this.manager.revoke(player, cosmeticId), false);
   }

   @Override
   public CompletableFuture<Boolean> unlockSkin(Player player, String cosmeticId, String skinId) {
      return this.onPlayer(player, () -> {
         CosmeticDefinition cosmetic = this.plugin.registry().cosmetic(cosmeticId);
         return cosmetic != null && cosmetic.skin(skinId) != null && this.manager.unlockSkin(player, cosmetic.id(), skinId);
      }, false);
   }

   @Override
   public CompletableFuture<Boolean> revokeSkin(Player player, String cosmeticId, String skinId) {
      return this.onPlayer(player, () -> {
         CosmeticDefinition cosmetic = this.plugin.registry().cosmetic(cosmeticId);
         return cosmetic != null && cosmetic.skin(skinId) != null && this.manager.revokeSkin(player, cosmetic, skinId);
      }, false);
   }

   @Override
   public CompletableFuture<Boolean> grant(UUID playerId, String cosmeticId, String skinId) {
      return this.updateOwnership(playerId, cosmeticId, skinId, true);
   }

   @Override
   public CompletableFuture<Boolean> revoke(UUID playerId, String cosmeticId, String skinId) {
      return this.updateOwnership(playerId, cosmeticId, skinId, false);
   }

   private CompletableFuture<Boolean> updateOwnership(UUID playerId, String cosmeticId, String skinId, boolean grant) {
      CosmeticDefinition cosmetic = this.plugin.registry().cosmetic(cosmeticId);
      SkinDefinition skin = cosmetic != null && skinId != null && !skinId.isBlank() ? cosmetic.skin(skinId) : null;
      if (cosmetic != null && (skinId == null || skinId.isBlank() || skin != null)) {
         Player online = this.plugin.getServer().getPlayer(playerId);
         return online != null
            ? this.onPlayer(
               online,
               () -> !this.manager.isLoaded(online)
                  ? false
                  : skin == null
                     ? (grant ? this.manager.unlock(online, cosmetic.id()) : this.manager.revoke(online, cosmetic.id()))
                     : (grant ? this.manager.unlockSkin(online, cosmetic.id(), skin.id()) : this.manager.revokeSkin(online, cosmetic, skin.id())),
               false
            )
            : this.manager.updateStoredOwnership(playerId, cosmetic, skin, grant);
      } else {
         return CompletableFuture.completedFuture(false);
      }
   }

   @Override
   public CompletableFuture<Map<CosmeticSlot, EquippedCosmetic>> equipped(Player player) {
      return this.onPlayer(player, () -> this.manager.equipped(player), Map.of());
   }

   @Override
   public CompletableFuture<Boolean> isUnlocked(Player player, String cosmeticId) {
      return this.onPlayer(player, () -> this.manager.isLoaded(player) && this.manager.isUnlocked(player, cosmeticId), false);
   }

   @Override
   public CompletableFuture<Boolean> isSkinUnlocked(Player player, String cosmeticId, String skinId) {
      return this.onPlayer(player, () -> this.manager.isLoaded(player) && this.manager.isSkinUnlocked(player, cosmeticId, skinId), false);
   }

   @Override
   public CompletableFuture<Boolean> setEnabled(Player player, boolean enabled) {
      return this.onPlayer(player, () -> {
         if (!this.manager.isLoaded(player)) {
            return false;
         } else {
            this.manager.enabled(player, enabled);
            return true;
         }
      }, false);
   }

   @Override
   public CompletableFuture<Boolean> toggleFavorite(Player player, String cosmeticId) {
      return this.onPlayer(
         player,
         () -> this.manager.isLoaded(player) && this.plugin.registry().cosmetic(cosmeticId) != null && this.manager.toggleFavorite(player, cosmeticId),
         false
      );
   }

   @Override
   public CompletableFuture<Set<String>> favorites(Player player) {
      return this.onPlayer(player, () -> this.manager.isLoaded(player) ? this.manager.session(player.getUniqueId()).favoritesSnapshot() : Set.of(), Set.of());
   }

   @Override
   public CompletableFuture<Boolean> savePreset(Player player, String name) {
      return this.onPlayer(player, () -> this.manager.isLoaded(player) && this.validPresetName(name) && this.manager.savePreset(player, name), false);
   }

   @Override
   public CompletableFuture<CosmeticSkinApi.PresetLoadResult> loadPreset(Player player, String name) {
      return this.onPlayer(player, () -> {
         if (this.manager.isLoaded(player) && this.validPresetName(name)) {
            CosmeticManager.PresetLoadResult result = this.manager.loadPreset(player, name);
            return new CosmeticSkinApi.PresetLoadResult(result.found(), result.equipped(), result.skipped());
         } else {
            return new CosmeticSkinApi.PresetLoadResult(false, 0, 0);
         }
      }, new CosmeticSkinApi.PresetLoadResult(false, 0, 0));
   }

   @Override
   public CompletableFuture<Boolean> deletePreset(Player player, String name) {
      return this.onPlayer(player, () -> this.manager.isLoaded(player) && this.validPresetName(name) && this.manager.deletePreset(player, name), false);
   }

   @Override
   public CompletableFuture<Set<String>> presets(Player player) {
      return this.onPlayer(player, () -> this.manager.isLoaded(player) ? this.manager.presets(player) : Set.of(), Set.of());
   }

   private boolean validPresetName(String name) {
      return name != null && name.matches("[a-z0-9_-]{1,32}");
   }

   private <T> CompletableFuture<T> onPlayer(Player player, Supplier<T> operation, T retiredValue) {
      CompletableFuture<T> result = new CompletableFuture<>();
      player.getScheduler().run(this.plugin, ignored -> {
         try {
            result.complete(operation.get());
         } catch (Throwable var4x) {
            result.completeExceptionally(var4x);
         }
      }, () -> result.complete(retiredValue));
      return result;
   }
}
