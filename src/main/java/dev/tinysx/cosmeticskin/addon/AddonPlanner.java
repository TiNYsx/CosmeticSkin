package dev.tinysx.cosmeticskin.addon;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Decides which (cosmetic, skin) pairs become provider items and which custom-model-data each one gets. */
public final class AddonPlanner {
   private AddonPlanner() {
   }

   /**
    * @param skinsOf   skin ids the loaded registry actually knows for a cosmetic id (texture skins + effects)
    * @param taken     custom-model-data values already used by other plugins for {@code material}
    */
   public static List<AddonEntry> plan(
      List<BbModelImporter.ImportedCosmetic> cosmetics,
      Function<String, Set<String>> skinsOf,
      String material,
      CmdAllocator allocator,
      Set<Integer> taken,
      List<String> warnings,
      java.util.function.Predicate<String> hasSelfModel,
      java.util.function.Function<String, String> dyeSkinOf
   ) {
      List<AddonEntry> entries = new ArrayList<>();
      for (BbModelImporter.ImportedCosmetic cosmetic : cosmetics) {
         Set<String> known = skinsOf.apply(cosmetic.id());
         boolean first = true;
         List<String> variants = cosmetic.variants().isEmpty() && known != null ? new ArrayList<>(known) : cosmetic.variants();
         for (String variant : variants) {
            if (known == null || !known.contains(variant)) {
               warnings.add("Cosmetic '" + cosmetic.id() + "' lists variant '" + variant + "' but no such skin or effect exists; skipped.");
               continue;
            }
            String key = first ? cosmetic.id() : cosmetic.id() + "_" + variant;
            int cmd = allocator.allocate(cosmetic.id() + "/" + variant, taken);
            String name = first ? cosmetic.displayName() : cosmetic.displayName() + " (" + variant.replace('_', ' ') + ")";
            int selfCmd = cosmetic.slot() == AddonSlot.BACKPACK && hasSelfModel.test(cosmetic.id()) ? allocator.allocate(cosmetic.id() + "/" + variant + "/self", taken) : AddonEntry.NO_SELF;
            entries.add(new AddonEntry(key, cosmetic.id(), variant, name, cosmetic.slot(), material, cmd, permissionOf(cosmetic, variant, dyeSkinOf), selfCmd, variant.equals(dyeSkinOf.apply(cosmetic.id()))));
            first = false;
         }
      }
      return entries;
   }

   /**
    * An explicit "permission" on the cosmetic is shared by all its variants, as before. Without one every variant gets its own node:
    * {@code <cosmetic>.<skin>}, and the dyeable skin gets {@code <cosmetic>.dye} (one node for every colour).
    */
   static String permissionOf(BbModelImporter.ImportedCosmetic cosmetic, String variant, java.util.function.Function<String, String> dyeSkinOf) {
      if (!cosmetic.permission().isEmpty()) {
         return cosmetic.permission();
      }
      String dyeSkin = dyeSkinOf.apply(cosmetic.id());
      return cosmetic.id() + "." + (variant.equals(dyeSkin) ? "dye" : variant);
   }
}
