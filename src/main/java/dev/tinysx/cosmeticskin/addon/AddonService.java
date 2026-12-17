package dev.tinysx.cosmeticskin.addon;

import com.google.gson.JsonObject;
import dev.tinysx.cosmeticskin.CosmeticRegistry;
import dev.tinysx.cosmeticskin.PackBuildResult;
import dev.tinysx.cosmeticskin.addon.provider.ProviderAdapter;
import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.Plugin;

/**
 * Addon mode: CosmeticSkin acts as the shader/pack back end for another cosmetics plugin.
 * Flow per rebuild: import .bbmodel files -> load registry -> plan custom-model-data -> build pack ->
 * write the provider's config -> hand the pack to Nexo/Oraxen/ItemsAdder (or serve it ourselves).
 */
public final class AddonService {
   private final Plugin plugin;
   private final Logger log;
   private volatile boolean watching;
   private String lastFingerprint = "";
   private String pendingFingerprint = "";

   public AddonService(Plugin plugin) {
      this.plugin = plugin;
      this.log = plugin.getLogger();
   }

   /** Parsed {@code addon:} and {@code integration:} config sections. */
   public record Settings(
      boolean enabled, String provider, Path bbmodelDirectory, String material, int cmdStart, int watchSeconds, String providerReloadCommand,
      String integrationTarget, String shaderConflict, String integrationReloadCommand
   ) {
   }

   public Settings settings() {
      FileConfiguration config = this.plugin.getConfig();
      Path data = this.plugin.getDataFolder().toPath();
      return new Settings(
         config.getBoolean("addon.enabled", false),
         config.getString("addon.provider", "NONE"),
         data.resolve(config.getString("addon.bbmodel-folder", "bbmodels")),
         config.getString("addon.material", "ECHO_SHARD").trim().toUpperCase(Locale.ROOT),
         config.getInt("addon.cmd-start", 7_700_000),
         config.getInt("addon.watch-interval-seconds", 10),
         config.getString("addon.provider-reload-command", "").trim(),
         config.getString("integration.target", "AUTO"),
         config.getString("integration.shader-conflict", "WARN").trim().toUpperCase(Locale.ROOT),
         config.getString("integration.reload-command", "").trim()
      );
   }

   private Path data() {
      return this.plugin.getDataFolder().toPath();
   }

   private Path pluginsDirectory() {
      return this.plugin.getDataFolder().toPath().toAbsolutePath().getParent();
   }

   // ------------------------------------------------------------------ rebuild steps

   /** Step 1 (before the registry loads): convert .bbmodel files and (re)write effects.generated.glsl. Returns null when addon mode is off. */
   public BbModelImporter.Result importBbModels() throws IOException {
      Settings settings = this.settings();
      if (!settings.enabled()) {
         return null;
      }
      BbModelImporter.backpackSelfOffsetY = this.plugin.getConfig().getDouble("addon.backpack-self-offset-y", -51.0);
      BbModelImporter.backpackOffsetY = this.plugin.getConfig().getDouble("addon.backpack-offset-y", -115.0);
      BbModelImporter.Result result = BbModelImporter.importAll(settings.bbmodelDirectory(), this.data().resolve("assets"), settings.material());
      Path generated = this.data().resolve("effects.generated.glsl");
      if (result.effectsSource().isBlank()) {
         Files.deleteIfExists(generated);
      } else {
         Files.writeString(generated, "// GENERATED from .bbmodel files. Do not edit; edit the bbmodel's shader settings.\n" + result.effectsSource(), StandardCharsets.UTF_8);
      }
      result.warnings().forEach(message -> this.log.warning("[bbmodel] " + message));
      result.errors().forEach(message -> this.log.severe("[bbmodel] " + message));
      this.log.info("[bbmodel] Imported " + result.cosmetics().size() + " cosmetic(s) from " + settings.bbmodelDirectory().getFileName() + "/.");
      return result;
   }

   /** Step 2 (after the registry loads): allocate custom-model-data, scan for conflicts, build the request for the pack generator. */
   private static boolean isCosmeticsCore(String provider) {
      String name = provider == null ? "" : provider.trim().toUpperCase(java.util.Locale.ROOT);
      return name.equals("CMC") || name.equals("COSMETICSCORE") || name.equals("COSMETICS_CORE");
   }

   public AddonPackRequest planPack(CosmeticRegistry registry, BbModelImporter.Result imported, boolean shaderAvailable) throws IOException {
      Settings settings = this.settings();
      if (!settings.enabled()) {
         return null;
      }
      List<String> warnings = new ArrayList<>();
      List<BbModelImporter.ImportedCosmetic> toExport = new ArrayList<>();
      Set<String> importedIds = new HashSet<>();
      if (imported != null) {
         for (BbModelImporter.ImportedCosmetic cosmetic : imported.cosmetics()) {
            toExport.add(cosmetic);
            importedIds.add(cosmetic.id());
         }
      }
      if (this.plugin.getConfig().getBoolean("addon.export-existing-cosmetics", true)) {
         toExport.addAll(existingCosmetics(registry, importedIds, shaderAvailable, warnings));
      }
      if (toExport.isEmpty()) {
         warnings.forEach(message -> this.log.warning("[addon] " + message));
         return null;
      }
      Optional<PackIntegration.Plan> plan = this.integrationPlan(settings);
      List<Path> roots = plan.map(PackIntegration.Plan::scanRoots).orElse(List.of());
      Set<String> ignore = plan.map(p -> PackIntegration.previouslyExported(this.data(), p.target())).orElse(Set.of());
      Optional<JsonObject> existing = ConflictScanner.readItemDefinition(roots, settings.material(), ignore);
      Set<Integer> taken = ItemDefinitionWriter.thresholds(existing.orElse(null));

      CmdAllocator allocator = new CmdAllocator(this.data().resolve("addon-cmd.properties"), settings.cmdStart());
      List<AddonEntry> entries = AddonPlanner.plan(toExport, id -> skinIds(registry, id, shaderAvailable), settings.material(), allocator, taken, warnings, id -> isCosmeticsCore(settings.provider()) && registry.cosmetic(id) != null && registry.cosmetic(id).hasSelfModel());
      allocator.save();
      warnings.forEach(message -> this.log.warning("[addon] " + message));

      if (plan.isPresent()) {
         List<ConflictScanner.Finding> findings = ConflictScanner.scan(plan.get().target().pluginName(), roots, settings.material(), ignore);
         boolean blocking = false;
         for (ConflictScanner.Finding finding : findings) {
            blocking |= finding.blocking();
            this.log.warning("[conflict] " + finding.plugin() + ": " + finding.path() + " " + finding.detail());
         }
         if (blocking && settings.shaderConflict().equals("FAIL")) {
            throw new IOException("Shader conflict with " + plan.get().target().pluginName() + " (integration.shader-conflict is FAIL). See the log above.");
         }
      }
      return new AddonPackRequest(settings.material(), entries, existing.orElse(null));
   }

   /**
    * Step 3 (after the pack is built): write the provider's config and deliver the pack.
    *
    * @return true when the pack was handed to Nexo/Oraxen/ItemsAdder, so CosmeticSkin must NOT also send/serve it
    */
   public boolean deliver(PackBuildResult pack, AddonPackRequest request) throws IOException {
      Settings settings = this.settings();
      if (!settings.enabled() || request == null) {
         return false;
      }
      Optional<ProviderAdapter> adapter = ProviderAdapter.byName(settings.provider(), this.plugin.getConfig().getBoolean("addon.hmc-menu", true));
      if (adapter.isPresent()) {
         if (!Bukkit.getPluginManager().isPluginEnabled(adapter.get().pluginName()) && !Files.isDirectory(this.pluginsDirectory().resolve(adapter.get().pluginName()))) {
            this.log.warning("[addon] Provider " + adapter.get().pluginName() + " is not installed; its config was not written.");
         } else {
            List<String> warnings = adapter.get().write(this.pluginsDirectory(), request.entries());
            warnings.forEach(message -> this.log.warning("[addon] " + message));
            this.log.info("[addon] Wrote " + request.entries().size() + " item(s) into " + adapter.get().pluginName() + "'s config.");
            this.reloadProviderIfChanged(settings, adapter.get(), request.entries());
         }
      } else if (!settings.provider().equalsIgnoreCase("NONE")) {
         this.log.warning("[addon] Unknown addon.provider '" + settings.provider() + "'. Use HMC, COSMETICSCORE or NONE.");
      }

      Optional<PackIntegration.Plan> plan = this.integrationPlan(settings);
      if (plan.isEmpty()) {
         return false;
      }
      String where = PackIntegration.export(plan.get(), pack.zipFile(), this.data());
      this.log.info("[addon] Delivered the pack to " + plan.get().target().pluginName() + " (" + where + "). Players receive it through that plugin's pack.");
      String command = settings.integrationReloadCommand().isEmpty() ? plan.get().target().defaultReloadCommand() : settings.integrationReloadCommand();
      if (!command.equalsIgnoreCase("none")) {
         this.dispatch(command, 20L);
      }
      return true;
   }

   private Optional<PackIntegration.Plan> integrationPlan(Settings settings) {
      Set<String> enabled = Stream.of("Nexo", "Oraxen", "ItemsAdder")
         .filter(name -> Bukkit.getPluginManager().isPluginEnabled(name))
         .collect(Collectors.toSet());
      return PackIntegration.choose(this.pluginsDirectory(), enabled, settings.integrationTarget());
   }

   /**
    * Cosmetics defined by hand in plugins/CosmeticSkin/assets/&lt;namespace&gt;/items.yml (not imported from a .bbmodel). They become provider items
    * too, so the demo/default packs show up in HMCCosmetics/CosmeticsCore without a .bbmodel. Needs at least one skin and a slot the providers know.
    */
   private static List<BbModelImporter.ImportedCosmetic> existingCosmetics(
      CosmeticRegistry registry, Set<String> skip, boolean shaderAvailable, List<String> warnings
   ) {
      List<BbModelImporter.ImportedCosmetic> result = new ArrayList<>();
      for (CosmeticDefinition cosmetic : registry.all()) {
         if (skip.contains(cosmetic.id())) {
            continue;
         }
         AddonSlot slot = switch (cosmetic.type()) {
            case HAT -> AddonSlot.HAT;
            case BACKPACK -> AddonSlot.BACKPACK;
            case BALLOON -> AddonSlot.BALLOON;
            case OFF_HAND -> AddonSlot.OFFHAND;
            default -> null;
         };
         if (slot == null) {
            warnings.add("Existing cosmetic '" + cosmetic.id() + "' has type " + cosmetic.type() + ", which HMC/CosmeticsCore cannot wear here; not exported.");
            continue;
         }
         List<String> variants = new ArrayList<>();
         for (SkinDefinition skin : cosmetic.skins()) {
            if (shaderAvailable || (!skin.procedural() && !skin.filtered())) {
               variants.add(skin.id());
            }
         }
         if (variants.isEmpty()) {
            warnings.add("Existing cosmetic '" + cosmetic.id() + "' has no usable skin (needs a 'skin' texture slot); not exported.");
            continue;
         }
         String permission = cosmetic.permission() == null ? "" : cosmetic.permission();
         result.add(new BbModelImporter.ImportedCosmetic(cosmetic.id(), cosmetic.namespace(), cosmetic.displayName(), slot, permission, variants, null));
      }
      return result;
   }

   private static Set<String> skinIds(CosmeticRegistry registry, String cosmeticId, boolean shaderAvailable) {
      CosmeticDefinition cosmetic = registry.cosmetic(cosmeticId);
      if (cosmetic == null) {
         return null;
      }
      Set<String> ids = new java.util.LinkedHashSet<>();
      for (SkinDefinition skin : cosmetic.skins()) {
         if (shaderAvailable || (!skin.procedural() && !skin.filtered())) {
            ids.add(skin.id());
         }
      }
      return ids;
   }

   // ------------------------------------------------------------------ provider reload

   private void reloadProviderIfChanged(Settings settings, ProviderAdapter adapter, List<AddonEntry> entries) {
      String fingerprint = fingerprintOf(entries);
      Path stored = this.data().resolve("generated").resolve("provider.hash");
      try {
         String previous = Files.isRegularFile(stored) ? Files.readString(stored, StandardCharsets.UTF_8).strip() : "";
         if (previous.equals(fingerprint)) {
            return;
         }
         Files.createDirectories(stored.getParent());
         Files.writeString(stored, fingerprint, StandardCharsets.UTF_8);
      } catch (IOException exception) {
         this.log.fine("Could not persist provider hash: " + exception.getMessage());
      }
      String command = settings.providerReloadCommand().isEmpty() ? adapter.defaultReloadCommand() : settings.providerReloadCommand();
      if (!command.equalsIgnoreCase("none")) {
         this.dispatch(command, 60L);
      }
   }

   private void dispatch(String command, long delayTicks) {
      Bukkit.getGlobalRegionScheduler()
         .runDelayed(this.plugin, task -> {
            this.log.info("[addon] Running: /" + command);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
         }, delayTicks);
   }

   private static String fingerprintOf(List<AddonEntry> entries) {
      try {
         MessageDigest digest = MessageDigest.getInstance("SHA-1");
         for (AddonEntry entry : entries) {
            digest.update((entry.key() + "|" + entry.slot() + "|" + entry.material() + "|" + entry.cmd() + "|" + entry.displayName() + "|" + entry.permission() + "\n")
               .getBytes(StandardCharsets.UTF_8));
         }
         return HexFormat.of().formatHex(digest.digest());
      } catch (NoSuchAlgorithmException exception) {
         throw new IllegalStateException(exception);
      }
   }

   // ------------------------------------------------------------------ folder watcher

   /**
    * Polls the bbmodel folder and calls {@code onChange} once a change has been stable for two polls
    * (so a half-written Blockbench save is never imported). Does nothing when watching is disabled.
    */
   public void startWatching(Runnable onChange) {
      Settings settings = this.settings();
      if (!settings.enabled() || settings.watchSeconds() <= 0 || this.watching) {
         return;
      }
      this.watching = true;
      this.lastFingerprint = this.folderFingerprint(settings.bbmodelDirectory());
      long period = settings.watchSeconds();
      Bukkit.getAsyncScheduler().runAtFixedRate(this.plugin, task -> {
         if (!this.plugin.isEnabled()) {
            task.cancel();
            return;
         }
         String now = this.folderFingerprint(this.settings().bbmodelDirectory());
         if (now.equals(this.lastFingerprint)) {
            this.pendingFingerprint = "";
         } else if (now.equals(this.pendingFingerprint)) {
            this.lastFingerprint = now;
            this.pendingFingerprint = "";
            this.log.info("[bbmodel] Change detected, rebuilding...");
            onChange.run();
         } else {
            this.pendingFingerprint = now;
         }
      }, period, period, TimeUnit.SECONDS);
   }

   private String folderFingerprint(Path directory) {
      if (!Files.isDirectory(directory)) {
         return "";
      }
      try (Stream<Path> walk = Files.walk(directory, 2)) {
         return walk.filter(Files::isRegularFile)
            .filter(path -> { String n = path.getFileName().toString().toLowerCase(Locale.ROOT); return n.endsWith(".bbmodel") || n.equals("pack.yml"); })
            .sorted()
            .map(path -> {
               try {
                  return path + "|" + Files.size(path) + "|" + Files.getLastModifiedTime(path).toMillis();
               } catch (IOException exception) {
                  return path.toString();
               }
            })
            .collect(Collectors.joining("\n"));
      } catch (IOException exception) {
         return "";
      }
   }
}
