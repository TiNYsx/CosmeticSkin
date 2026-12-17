package dev.tinysx.cosmeticskin.storage;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class StoredOwnershipEditor {
   private StoredOwnershipEditor() {
   }

   public static StoredOwnershipEditor.Result update(
      StoredPlayerState stored, String cosmeticId, List<String> availableSkins, String selectedSkin, boolean grant
   ) {
      Set<String> entitlements = new HashSet<>(stored.unlocked());
      List<StoredEquipment> equipped = new ArrayList<>(stored.equipped());
      boolean changed;
      if (grant && selectedSkin == null) {
         changed = entitlements.removeIf(value -> value.startsWith(cosmeticId + "/"));
         changed |= entitlements.add(cosmeticId);
      } else if (grant) {
         changed = !entitlements.contains(cosmeticId) && entitlements.add(cosmeticId + "/" + selectedSkin);
      } else if (selectedSkin == null) {
         changed = entitlements.remove(cosmeticId);
         changed |= entitlements.removeIf(value -> value.startsWith(cosmeticId + "/"));
         if (changed) {
            equipped.removeIf(item -> item.cosmeticId().equals(cosmeticId));
         }
      } else if (entitlements.remove(cosmeticId)) {
         availableSkins.stream().filter(id -> !id.equals(selectedSkin)).forEach(id -> entitlements.add(cosmeticId + "/" + id));
         equipped.removeIf(item -> item.cosmeticId().equals(cosmeticId) && item.skinId().equals(selectedSkin));
         changed = true;
      } else {
         changed = entitlements.remove(cosmeticId + "/" + selectedSkin);
         if (changed) {
            equipped.removeIf(item -> item.cosmeticId().equals(cosmeticId) && item.skinId().equals(selectedSkin));
         }
      }

      return !changed
         ? new StoredOwnershipEditor.Result(false, stored)
         : new StoredOwnershipEditor.Result(true, new StoredPlayerState(stored.enabled(), equipped, entitlements, stored.favorites(), stored.presets()));
   }

   public record Result(boolean changed, StoredPlayerState state) {
   }
}
