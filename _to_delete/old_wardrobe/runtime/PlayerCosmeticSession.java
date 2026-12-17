package dev.tinysx.cosmeticskin.runtime;

import dev.tinysx.cosmeticskin.model.CosmeticSlot;
import dev.tinysx.cosmeticskin.model.EquippedCosmetic;
import dev.tinysx.cosmeticskin.storage.StoredEquipment;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class PlayerCosmeticSession {
   private final UUID playerId;
   private final EnumMap<CosmeticSlot, EquippedCosmetic> equipped = new EnumMap<>(CosmeticSlot.class);
   private final Set<String> unlocked = new HashSet<>();
   private final Set<String> favorites = new HashSet<>();
   private final Map<String, List<StoredEquipment>> presets = new LinkedHashMap<>();
   private volatile boolean packReady;
   private volatile boolean enabled = true;
   private volatile boolean loaded;

   public PlayerCosmeticSession(UUID playerId) {
      this.playerId = playerId;
   }

   public UUID playerId() {
      return this.playerId;
   }

   public boolean packReady() {
      return this.packReady;
   }

   public void packReady(boolean packReady) {
      this.packReady = packReady;
   }

   public boolean enabled() {
      return this.enabled;
   }

   public boolean loaded() {
      return this.loaded;
   }

   public void loaded(boolean loaded) {
      this.loaded = loaded;
   }

   public void enabled(boolean enabled) {
      this.enabled = enabled;
   }

   public synchronized EquippedCosmetic equip(EquippedCosmetic cosmetic) {
      return this.equipped.put(cosmetic.slot(), cosmetic);
   }

   public synchronized EquippedCosmetic unequip(CosmeticSlot slot) {
      return this.equipped.remove(slot);
   }

   public synchronized void clear() {
      this.equipped.clear();
   }

   public synchronized EquippedCosmetic equipped(CosmeticSlot slot) {
      return this.equipped.get(slot);
   }

   public synchronized Map<CosmeticSlot, EquippedCosmetic> snapshot() {
      return Map.copyOf(this.equipped);
   }

   public synchronized boolean unlock(String cosmeticId) {
      boolean changed = this.unlocked.removeIf(value -> value.startsWith(cosmeticId + "/"));
      return this.unlocked.add(cosmeticId) || changed;
   }

   public synchronized boolean revoke(String cosmeticId) {
      return this.unlocked.remove(cosmeticId);
   }

   public synchronized boolean isUnlocked(String cosmeticId) {
      return this.unlocked.contains(cosmeticId);
   }

   public synchronized boolean isSkinUnlocked(String cosmeticId, String skinId) {
      return this.unlocked.contains(cosmeticId) || this.unlocked.contains(this.entitlement(cosmeticId, skinId));
   }

   public synchronized boolean unlockSkin(String cosmeticId, String skinId) {
      return this.unlocked.contains(cosmeticId) ? false : this.unlocked.add(this.entitlement(cosmeticId, skinId));
   }

   public synchronized boolean revokeSkin(String cosmeticId, String skinId) {
      return this.unlocked.remove(this.entitlement(cosmeticId, skinId));
   }

   public synchronized boolean revokeAll(String cosmeticId) {
      boolean changed = this.unlocked.remove(cosmeticId);
      return changed | this.unlocked.removeIf(value -> value.startsWith(cosmeticId + "/"));
   }

   private String entitlement(String cosmeticId, String skinId) {
      return cosmeticId + "/" + skinId;
   }

   public synchronized void replaceUnlocks(Set<String> cosmeticIds) {
      this.unlocked.clear();
      this.unlocked.addAll(cosmeticIds);
   }

   public synchronized Set<String> unlockedSnapshot() {
      return Set.copyOf(this.unlocked);
   }

   public synchronized boolean toggleFavorite(String cosmeticId) {
      if (!this.favorites.add(cosmeticId)) {
         this.favorites.remove(cosmeticId);
         return false;
      } else {
         return true;
      }
   }

   public synchronized boolean isFavorite(String cosmeticId) {
      return this.favorites.contains(cosmeticId);
   }

   public synchronized void replaceFavorites(Set<String> cosmeticIds) {
      this.favorites.clear();
      this.favorites.addAll(cosmeticIds);
   }

   public synchronized Set<String> favoritesSnapshot() {
      return Set.copyOf(this.favorites);
   }

   public synchronized void savePreset(String name, List<StoredEquipment> equipment) {
      this.presets.put(name, List.copyOf(equipment));
   }

   public synchronized boolean deletePreset(String name) {
      return this.presets.remove(name) != null;
   }

   public synchronized List<StoredEquipment> preset(String name) {
      return this.presets.get(name);
   }

   public synchronized void replacePresets(Map<String, List<StoredEquipment>> replacement) {
      this.presets.clear();
      replacement.forEach((name, equipment) -> this.presets.put(name, List.copyOf(equipment)));
   }

   public synchronized Map<String, List<StoredEquipment>> presetsSnapshot() {
      Map<String, List<StoredEquipment>> result = new LinkedHashMap<>();
      this.presets.forEach((name, equipment) -> result.put(name, List.copyOf(equipment)));
      return Map.copyOf(result);
   }
}
