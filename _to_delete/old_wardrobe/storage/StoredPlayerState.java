package dev.tinysx.cosmeticskin.storage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record StoredPlayerState(
   boolean enabled, List<StoredEquipment> equipped, Set<String> unlocked, Set<String> favorites, Map<String, List<StoredEquipment>> presets
) {
   public StoredPlayerState(
      boolean enabled, List<StoredEquipment> equipped, Set<String> unlocked, Set<String> favorites, Map<String, List<StoredEquipment>> presets
   ) {
      equipped = List.copyOf(equipped);
      unlocked = Set.copyOf(unlocked);
      favorites = Set.copyOf(favorites);
      Map<String, List<StoredEquipment>> copied = new LinkedHashMap<>();
      presets.forEach((name, items) -> copied.put(name, List.copyOf(items)));
      presets = Map.copyOf(copied);
      this.enabled = enabled;
      this.equipped = equipped;
      this.unlocked = unlocked;
      this.favorites = favorites;
      this.presets = presets;
   }

   public StoredPlayerState(boolean enabled, List<StoredEquipment> equipped, Set<String> unlocked) {
      this(enabled, equipped, unlocked, Set.of(), Map.of());
   }

   public static StoredPlayerState empty() {
      return new StoredPlayerState(true, List.of(), Set.of(), Set.of(), Map.of());
   }
}
