package dev.tinysx.cosmeticskin.addon.provider;

import dev.tinysx.cosmeticskin.addon.AddonEntry;
import dev.tinysx.cosmeticskin.addon.AddonSlot;
import dev.tinysx.cosmeticskin.addon.BbModelImporter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** HMCCosmetics: plugins/HMCCosmetics/cosmetics/*.yml and menus/*.yml, every file in those folders is loaded. */
public final class HmcCosmeticsAdapter implements ProviderAdapter {
   static final String FILE = "cosmeticskin.yml";
   /** Menu id of the first page; later pages are cosmeticskin_2, cosmeticskin_3, ... (the file name is the menu id). */
   public static final String MENU = "cosmeticskin";
   private static final int ROWS = 6;
   private static final int PER_PAGE = (ROWS - 1) * 9;
   private static final int MAX_PAGES = 50;

   private final boolean writeMenu;

   public HmcCosmeticsAdapter() {
      this(true);
   }

   public HmcCosmeticsAdapter(boolean writeMenu) {
      this.writeMenu = writeMenu;
   }

   @Override
   public String pluginName() {
      return "HMCCosmetics";
   }

   @Override
   public boolean supports(AddonSlot slot) {
      return slot.hmcSlot() != null;
   }

   @Override
   public String defaultReloadCommand() {
      return "cosmetic reload";
   }

   @Override
   public List<String> write(Path pluginsDirectory, List<AddonEntry> entries) throws IOException {
      Path file = pluginsDirectory.resolve("HMCCosmetics").resolve("cosmetics").resolve(FILE);
      StringBuilder yaml = new StringBuilder(GENERATED_MARKER).append(" - edit the .bbmodel files, not this file.\n");
      List<String> warnings = new ArrayList<>();
      for (AddonEntry entry : entries) {
         if (entry.slot().hmcSlot() == null) {
            warnings.add("HMCCosmetics has no " + entry.slot() + " slot; '" + entry.key() + "' was skipped.");
            continue;
         }
         String permission = entry.permission().isEmpty() ? "hmccosmetics." + entry.key() : entry.permission();
         yaml.append(entry.key()).append(":\n");
         yaml.append("  slot: ").append(entry.slot().hmcSlot()).append('\n');
         yaml.append("  permission: ").append(BbModelImporter.quote(permission)).append('\n');
         if (entry.dyeable()) {
            yaml.append("  dyeable: true\n"); // HMCC then sets dyed_color, which the dye skin's item definition reads
         }
         appendItem(yaml, "item", entry);
         if (entry.slot() == AddonSlot.BACKPACK) {
            appendItem(yaml, "firstperson-item", entry);
         }
      }
      ProviderAdapter.writeGenerated(file, yaml.toString());
      writeMenus(pluginsDirectory.resolve("HMCCosmetics").resolve("menus"), entries, this.writeMenu, warnings);
      return warnings;
   }

   /** One browsable menu listing every exported cosmetic, 45 per page with previous/next buttons in the bottom row. */
   static void writeMenus(Path menus, List<AddonEntry> entries, boolean enabled, List<String> warnings) throws IOException {
      int pages = enabled ? Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE) : 0;
      if (pages > MAX_PAGES) {
         warnings.add("Only the first " + MAX_PAGES * PER_PAGE + " cosmetics fit in the generated HMC menu.");
         pages = MAX_PAGES;
      }
      for (int page = 1; page <= pages; page++) {
         StringBuilder yaml = new StringBuilder(GENERATED_MARKER).append(" - rebuilt whenever cosmetics change, do not edit.\n");
         yaml.append("title: ").append(BbModelImporter.quote("<white>CosmeticSkin" + (pages > 1 ? " (" + page + "/" + pages + ")" : ""))).append('\n');
         yaml.append("rows: ").append(ROWS).append("\nitems:\n");
         int from = (page - 1) * PER_PAGE;
         int to = Math.min(entries.size(), from + PER_PAGE);
         for (int index = from; index < to; index++) {
            AddonEntry entry = entries.get(index);
            yaml.append("  ").append(entry.key()).append(":\n");
            yaml.append("    slots:\n      - ").append(index - from).append('\n');
            yaml.append("    item:\n");
            yaml.append("      material: ").append(entry.material()).append('\n');
            yaml.append("      model-data: ").append(entry.cmd()).append('\n');
            yaml.append("      name: ").append(BbModelImporter.quote(entry.displayName())).append('\n');
            yaml.append("      amount: 1\n");
            yaml.append("    type: cosmetic\n    cosmetic: ").append(entry.key()).append('\n');
         }
         if (page > 1) {
            appendButton(yaml, "previous_page", (ROWS - 1) * 9, "<gray>Previous page", pageMenu(page - 1));
         }
         if (page < pages) {
            appendButton(yaml, "next_page", ROWS * 9 - 1, "<gray>Next page", pageMenu(page + 1));
         }
         ProviderAdapter.writeGenerated(menus.resolve(pageMenu(page) + ".yml"), yaml.toString());
      }
      // Pages left over from a longer cosmetic list, or every page when the menu was switched off.
      for (int page = pages + 1; page <= MAX_PAGES; page++) {
         ProviderAdapter.deleteGenerated(menus.resolve(pageMenu(page) + ".yml"));
      }
   }

   private static String pageMenu(int page) {
      return page == 1 ? MENU : MENU + "_" + page;
   }

   private static void appendButton(StringBuilder yaml, String key, int slot, String name, String menu) {
      yaml.append("  ").append(key).append(":\n");
      yaml.append("    slots:\n      - ").append(slot).append('\n');
      yaml.append("    item:\n      material: ARROW\n      name: ").append(BbModelImporter.quote(name)).append("\n      amount: 1\n");
      yaml.append("    type: empty\n    actions:\n      any:\n");
      yaml.append("        - \"[MENU] ").append(menu).append("\"\n");
      yaml.append("        - \"[SOUND] minecraft:ui.button.click 1 1\"\n");
   }

   private static void appendItem(StringBuilder yaml, String key, AddonEntry entry) {
      yaml.append("  ").append(key).append(":\n");
      yaml.append("    material: ").append(entry.material()).append('\n');
      yaml.append("    model-data: ").append(entry.cmd()).append('\n');
      yaml.append("    name: ").append(BbModelImporter.quote(entry.displayName())).append('\n');
      yaml.append("    amount: 1\n");
   }
}
