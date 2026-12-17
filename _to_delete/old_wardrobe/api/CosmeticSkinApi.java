package dev.tinysx.cosmeticskin.api;

import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.CosmeticSlot;
import dev.tinysx.cosmeticskin.model.EquippedCosmetic;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.entity.Player;

public interface CosmeticSkinApi {
   List<CosmeticDefinition> cosmetics();

   Optional<CosmeticDefinition> cosmetic(String var1);

   CompletableFuture<CosmeticSkinApi.EquipResult> equip(Player var1, String var2, String var3);

   CompletableFuture<Boolean> unequip(Player var1, CosmeticSlot var2);

   CompletableFuture<Boolean> unlock(Player var1, String var2);

   CompletableFuture<Boolean> revoke(Player var1, String var2);

   CompletableFuture<Boolean> unlockSkin(Player var1, String var2, String var3);

   CompletableFuture<Boolean> revokeSkin(Player var1, String var2, String var3);

   CompletableFuture<Boolean> grant(UUID var1, String var2, String var3);

   CompletableFuture<Boolean> revoke(UUID var1, String var2, String var3);

   CompletableFuture<Map<CosmeticSlot, EquippedCosmetic>> equipped(Player var1);

   CompletableFuture<Boolean> isUnlocked(Player var1, String var2);

   CompletableFuture<Boolean> isSkinUnlocked(Player var1, String var2, String var3);

   CompletableFuture<Boolean> setEnabled(Player var1, boolean var2);

   CompletableFuture<Boolean> toggleFavorite(Player var1, String var2);

   CompletableFuture<Set<String>> favorites(Player var1);

   CompletableFuture<Boolean> savePreset(Player var1, String var2);

   CompletableFuture<CosmeticSkinApi.PresetLoadResult> loadPreset(Player var1, String var2);

   CompletableFuture<Boolean> deletePreset(Player var1, String var2);

   CompletableFuture<Set<String>> presets(Player var1);

   public static enum EquipResult {
      SUCCESS,
      PLAYER_UNAVAILABLE,
      DATA_LOADING,
      UNKNOWN_COSMETIC,
      UNKNOWN_SKIN,
      NO_PERMISSION,
      LOCKED,
      NOT_EQUIPPABLE,
      CANCELLED;

      private EquipResult() {
      }
   }

   public record PresetLoadResult(boolean found, int equipped, int skipped) {
   }
}
