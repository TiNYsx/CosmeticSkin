package dev.tinysx.cosmeticskin;

import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.addon.AddonPackRequest;
import dev.tinysx.cosmeticskin.addon.AddonService;
import dev.tinysx.cosmeticskin.addon.BbModelImporter;
import dev.tinysx.cosmeticskin.model.PackFormat;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public final class CosmeticSkinPlugin extends JavaPlugin implements Listener, TabExecutor {
   private volatile CosmeticRegistry registry;
   private volatile PackBuildResult currentPack;
   private PackHttpServer httpServer;
   private volatile boolean hostFailed;
   private CosmeticItemFactory itemFactory;
   private UUID currentPackId;
   private final AddonService addon = new AddonService(this);
   private volatile boolean packDeliveredByAnotherPlugin;

   public CosmeticSkinPlugin() {
   }

   public void onEnable() {
      this.saveDefaultConfig();
      this.migrateConfig();
      VersionProfile profile = VersionProfile.detect(Bukkit.getMinecraftVersion(), this.getConfig().getInt("pack-format-override", 0)).orElse(null);
      if (profile == null) {
         this.getLogger().severe("Unsupported Minecraft version " + Bukkit.getMinecraftVersion()
            + ". Supported: 1.21 to 26.3 (set pack-format-override to try a newer version).");
         this.getServer().getPluginManager().disablePlugin(this);
      } else {
         this.getLogger().info("Minecraft " + profile.version() + ": pack format " + profile.format().jsonValue() + ", item shader " + profile.shader() + ".");
         if (profile.hasShader()) {
            this.itemFactory = new CosmeticItemFactory(this);
         }
         if (!this.getConfig().getBoolean("addon.enabled", false)) {
            // The demo cosmetic and the bundled effects would only add noise (and id clashes) to a pack built from .bbmodel files.
            this.prepareExampleFiles();
            this.prepareDefaultEffects();
         }
         Objects.requireNonNull(this.getCommand("cosmeticskin"), "cosmeticskin command").setExecutor(this);
         Objects.requireNonNull(this.getCommand("cosmeticskin"), "cosmeticskin command").setTabCompleter(this);
         Bukkit.getPluginManager().registerEvents(this, this);
         try {
            this.rebuild();
         } catch (Exception var2) {
            // Stay enabled: fixing the file and running /cosmeticskin reload (or saving the .bbmodel again) rebuilds the pack.
            this.getLogger().severe("Initial resource-pack build failed: " + var2.getMessage());
            this.getLogger().severe("CosmeticSkin stays loaded. Fix the problem above, then run /cosmeticskin reload.");
         }

         this.addon.startWatching(this::autoRebuild);
      }
   }

   private void migrateConfig() {
      int savedVersion = this.getConfig().contains("config-version", true) ? this.getConfig().getInt("config-version") : 0;
      this.getConfig().options().copyDefaults(true);
      if (savedVersion < 3) {
         this.getConfig().set("config-version", 3);
         this.saveConfig();
         this.getLogger().info("Updated config.yml defaults to version 3 (adds addon: and integration: sections).");
      }
   }

   public void onDisable() {
      this.stopHttpServer();
   }

   private void prepareExampleFiles() {
      try {
         Path data = this.getDataFolder().toPath();
         Path namespaceRoot = data.resolve("assets/cosmeticskin");
         Path modelDirectory = namespaceRoot.resolve("models");
         Path skinDirectory = namespaceRoot.resolve("sources/witch_hat");
         Files.createDirectories(modelDirectory);
         Files.createDirectories(namespaceRoot.resolve("textures"));
         Files.createDirectories(skinDirectory);
         Path packItems = namespaceRoot.resolve("items.yml");
         if (!Files.exists(packItems)) {
            Path legacyItems = data.resolve("items.yml");
            if (Files.isRegularFile(legacyItems)) {
               Files.copy(legacyItems, packItems);
            } else {
               try (InputStream input = this.getResource("items.yml")) {
                  if (input == null) {
                     throw new IOException("Bundled example items.yml is missing.");
                  }

                  Files.copy(input, packItems, StandardCopyOption.REPLACE_EXISTING);
               }
            }
         }

         Path model = modelDirectory.resolve("witch_hat.json");
         if (!Files.exists(model)) {
            Path legacyModel = data.resolve("source/models/witch_hat.json");
            if (Files.isRegularFile(legacyModel)) {
               Files.copy(legacyModel, model, StandardCopyOption.REPLACE_EXISTING);
            } else {
               try (InputStream input = this.getResource("examples/witch_hat.json")) {
                  if (input == null) {
                     throw new IOException("Bundled example model is missing.");
                  }

                  Files.copy(input, model, StandardCopyOption.REPLACE_EXISTING);
               }
            }
         }

         this.copyLegacySkins(data.resolve("source/skins/witch_hat"), skinDirectory);
         DemoAssets.createIfMissing(skinDirectory);
      } catch (IOException var15) {
         throw new IllegalStateException("Could not create example files", var15);
      }
   }

   private void prepareDefaultEffects() {
      Path data = this.getDataFolder().toPath();
      Path marker = data.resolve(".effects-installed-v1");
      Path effects = data.resolve("effects.glsl");

      try {
         Files.createDirectories(data);
         if (!Files.exists(marker)) {
            if (!Files.exists(effects)) {
               this.writeEffectsAtomically(effects, PackGenerator.defaultEffectsSource());
            }

            Files.writeString(marker, "Bundled procedural effects installed once by CosmeticSkin 0.3.1.\n", StandardCharsets.UTF_8);
         }

         this.migrateLenticularOreEffect(data, effects);
         this.migrateSmoothLenticularOreEffect(data, effects);
      } catch (IOException var5) {
         throw new IllegalStateException("Could not install editable effects.glsl", var5);
      }
   }

   private void migrateLenticularOreEffect(Path data, Path effects) throws IOException {
      Path marker = data.resolve(".effects-lenticular-ore-installed-v1");
      if (!Files.exists(marker)) {
         if (Files.isRegularFile(effects)) {
            ProceduralEffectFile parsed = ProceduralEffectFile.load(effects);
            boolean alreadyPresent = parsed.effects().stream().anyMatch(effect -> effect.id().equals("lenticular_ore"));
            if (!alreadyPresent) {
               String migrated = parsed.source()
                  + (parsed.source().isBlank() ? "" : "\n")
                  + "// Added once by CosmeticSkin 0.3.2. Delete or edit this function freely.\n"
                  + PackGenerator.defaultEffectFunction("lenticular_ore");
               this.writeEffectsAtomically(effects, migrated);
            }
         }

         Files.writeString(marker, "Lenticular ore default checked once by CosmeticSkin 0.3.2.\n", StandardCharsets.UTF_8);
      }
   }

   private void migrateSmoothLenticularOreEffect(Path data, Path effects) throws IOException {
      Path marker = data.resolve(".effects-lenticular-ore-smooth-v1");
      if (!Files.exists(marker)) {
         if (Files.isRegularFile(effects)) {
            String source = Files.readString(effects, StandardCharsets.UTF_8);
            String legacyLine = "float angleBand = floor(fract(horizontalAngle + verticalAngle * 0.22) * 7.0);";
            if (source.contains(legacyLine)) {
               String migrated = this.replaceEffectFunction(source, "lenticular_ore", PackGenerator.defaultEffectFunction("lenticular_ore"));
               this.writeEffectsAtomically(effects, migrated);
            }
         }

         Files.writeString(marker, "Smooth lenticular ore migration checked once by CosmeticSkin 0.3.3.\n", StandardCharsets.UTF_8);
      }
   }

   private String replaceEffectFunction(String source, String effectId, String replacement) throws IOException {
      String signature = "vec3 " + effectId + "(vec2 uv, float time)";
      int start = source.indexOf(signature);
      if (start < 0) {
         return source;
      } else {
         int openingBrace = source.indexOf(123, start + signature.length());
         int depth = 0;

         for (int index = openingBrace; index < source.length(); index++) {
            char character = source.charAt(index);
            if (character == '{') {
               depth++;
            } else if (character == '}') {
               if (--depth == 0) {
                  return source.substring(0, start) + replacement.stripTrailing() + source.substring(index + 1);
               }
            }
         }

         throw new IOException("Could not migrate incomplete lenticular_ore function in effects.glsl.");
      }
   }

   private void writeEffectsAtomically(Path effects, String source) throws IOException {
      Path temporary = effects.resolveSibling("effects.glsl.installing");
      Files.writeString(temporary, source, StandardCharsets.UTF_8);

      try {
         Files.move(temporary, effects, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException var5) {
         Files.move(temporary, effects, StandardCopyOption.REPLACE_EXISTING);
      }
   }

   private void copyLegacySkins(Path legacyDirectory, Path destination) throws IOException {
      if (Files.isDirectory(legacyDirectory)) {
         try (Stream<Path> files = Files.list(legacyDirectory)) {
            for (Path file : files.filter(x$0 -> Files.isRegularFile(x$0)).toList()) {
               Path target = destination.resolve(file.getFileName().toString());
               if (!Files.exists(target)) {
                  Files.copy(file, target);
               }
            }
         }
      }
   }

   private synchronized void rebuild() throws IOException {
      this.reloadConfig();
      Path data = this.getDataFolder().toPath();
      BbModelImporter.Result importedBbModels = this.addon.importBbModels();
      ProceduralEffectFile effectFile = ProceduralEffectFile.loadAll(data.resolve("effects.glsl"), data.resolve("effects.generated.glsl"));
      CosmeticRegistry loadedRegistry = CosmeticRegistry.load(data.resolve("assets"), effectFile);
      int override = this.getConfig().getInt("pack-format-override", 0);
      String minecraftVersion = Bukkit.getMinecraftVersion();
      VersionProfile profile = VersionProfile.detect(minecraftVersion, override)
         .orElseThrow(
            () -> new IOException(
               "Unsupported Minecraft version " + minecraftVersion + ". Supported: 1.21 to 26.3. Set pack-format-override only after checking that version's resource-pack format."
            )
         );
      PackFormat format = profile.format();
      PackGenerator generator = new PackGenerator(data.resolve("generated"));
      AddonPackRequest addonRequest = this.addon.planPack(loadedRegistry, importedBbModels, profile.hasShader());
      PackBuildResult builtPack = generator.build(loadedRegistry.all(), profile, addonRequest);
      this.packDeliveredByAnotherPlugin = this.addon.deliver(builtPack, addonRequest);
      if (this.packDeliveredByAnotherPlugin) {
         this.stopHttpServer();
      } else {
         this.hostFailed = false;
         try {
            this.restartHttpServer(builtPack);
         } catch (IOException | RuntimeException hostFailure) {
            this.hostFailed = true;
            // The pack is built either way; a busy port must not take the whole plugin down.
            this.getLogger().warning("Could not start the built-in pack web server on port " + this.getConfig().getInt("http.port", 8163) + " ("
               + hostFailure.getMessage() + "). Players will not receive the pack from CosmeticSkin until you change http.port, "
               + "or set http.enabled: false if another plugin (ItemsAdder, Nexo, Oraxen, another server) hosts your pack.");
         }
      }
      this.registry = loadedRegistry;
      this.currentPack = builtPack;
      this.currentPackId = UUID.nameUUIDFromBytes(("CosmeticSkin:" + minecraftVersion).getBytes(StandardCharsets.UTF_8));
      this.cleanupOldGeneratedPacks(data.resolve("generated"), builtPack.zipFile());
      this.getLogger()
         .info(
            "Generated "
               + this.currentPack.zipFile()
               + " for Minecraft "
               + minecraftVersion
               + " (pack "
               + format.major()
               + "."
               + format.minor()
               + ") with "
               + this.currentPack.cosmetics()
               + " cosmetic(s), "
               + this.currentPack.skins()
               + " skin(s), SHA-1 "
               + this.currentPack.sha1Hex()
               + "."
         );
   }

   /** Called by the bbmodel folder watcher; same work as /cosmeticskin reload, minus chat output. */
   private void autoRebuild() {
      try {
         this.rebuild();
         this.resendToOnlinePlayers();
      } catch (Exception exception) {
         this.getLogger().severe("Automatic rebuild failed: " + exception.getMessage());
      }
   }

   private void cleanupOldGeneratedPacks(Path generatedDirectory, Path current) {
      try (Stream<Path> files = Files.list(generatedDirectory)) {
         files.filter(x$0 -> Files.isRegularFile(x$0))
            .filter(path -> path.getFileName().toString().startsWith("CosmeticSkin-"))
            .filter(path -> path.getFileName().toString().endsWith(".zip"))
            .filter(path -> !path.toAbsolutePath().normalize().equals(current.toAbsolutePath().normalize()))
            .forEach(path -> {
               try {
                  Files.deleteIfExists(path);
               } catch (IOException var3x) {
                  this.getLogger().fine("Could not remove old generated pack " + path + ": " + var3x.getMessage());
               }
            });
      } catch (IOException var8) {
         this.getLogger().fine("Could not scan old generated packs: " + var8.getMessage());
      }
   }

   private void restartHttpServer(PackBuildResult pack) throws IOException {
      if (!this.getConfig().getBoolean("http.enabled", true)) {
         this.stopHttpServer();
      } else {
         String bindAddress = this.getConfig().getString("http.bind-address", "0.0.0.0");
         int port = this.getConfig().getInt("http.port", 8163);
         if (this.httpServer != null && this.httpServer.serves(bindAddress, port)) {
            this.httpServer.update(pack);
         } else {
            PackHttpServer previous = this.httpServer;
            PackBuildResult previousPack = this.currentPack;
            boolean previousStopped = previous != null && previous.port() == port;
            if (previousStopped) {
               previous.close();
               this.httpServer = null;
            }

            PackHttpServer replacement = null;

            try {
               replacement = new PackHttpServer(bindAddress, port);
               replacement.update(pack);
               replacement.start();
            } catch (RuntimeException | IOException var11) {
               if (replacement != null) {
                  replacement.close();
               }

               if (previousStopped) {
                  try {
                     PackHttpServer rollback = new PackHttpServer(previous.bindAddress(), previous.port());
                     rollback.update(previousPack);
                     rollback.start();
                     this.httpServer = rollback;
                  } catch (RuntimeException | IOException var10) {
                     var11.addSuppressed(var10);
                  }
               }

               throw var11;
            }

            if (previous != null && !previousStopped) {
               previous.close();
            }

            this.httpServer = replacement;
         }
      }
   }

   private void stopHttpServer() {
      if (this.httpServer != null) {
         this.httpServer.close();
         this.httpServer = null;
      }
   }

   @EventHandler
   public void onJoin(PlayerJoinEvent event) {
      if (this.getConfig().getBoolean("resource-pack.send-on-join", true)) {
         Player player = event.getPlayer();
         player.getScheduler().runDelayed(this, ignored -> this.sendPack(player), null, 10L);
      }
   }

   private void resendToOnlinePlayers() {
      if (this.packDeliveredByAnotherPlugin) {
         return;
      }
      this.getServer()
         .getGlobalRegionScheduler()
         .run(this, ignored -> Bukkit.getOnlinePlayers().forEach(player -> player.getScheduler().run(this, task -> this.sendPack(player), null)));
   }

   private void sendPack(Player player) {
      if (this.currentPack != null && !this.packDeliveredByAnotherPlugin && !this.hostFailed) {
         String url = this.getConfig().getString("http.public-url", "");
         if (url != null && !url.isBlank()) {
            boolean force = this.getConfig().getBoolean("resource-pack.force", true);
            String prompt = this.getConfig().getString("resource-pack.prompt", "CosmeticSkin resource pack");
            player.addResourcePack(this.currentPackId, url, this.currentPack.sha1(), prompt, force);
         } else {
            this.getLogger().warning("Cannot send resource pack: http.public-url is empty.");
         }
      }
   }

   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      if (args.length == 0) {
         sender.sendMessage(Component.text("Usage: /" + label + " <give|validate|reload>", NamedTextColor.YELLOW));
         return true;
      }

      if (this.registry == null && !args[0].equalsIgnoreCase("reload")) {
         sender.sendMessage(Component.text("CosmeticSkin has not loaded yet (see the console). Fix the error, then run /" + label + " reload.", NamedTextColor.RED));
         return true;
      }

      return switch (args[0].toLowerCase(Locale.ROOT)) {
         case "reload" -> this.reloadCommand(sender);
         case "give" -> this.giveCommand(sender, label, args);
         case "validate" -> this.validateCommand(sender);
         default -> {
            sender.sendMessage(Component.text("Unknown subcommand. Use give, validate or reload.", NamedTextColor.RED));
            yield true;
         }
      };
   }

   private boolean reloadCommand(CommandSender sender) {
      if (!sender.hasPermission("cosmeticskin.reload")) {
         sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
         return true;
      } else {
         this.sendMessage(sender, Component.text("Rebuilding the resource pack asynchronously...", NamedTextColor.YELLOW));
         this.getServer()
            .getAsyncScheduler()
            .runNow(
               this,
               ignored -> {
                  try {
                     this.rebuild();
                     PackBuildResult built = this.currentPack;
                                 this.resendToOnlinePlayers();
                     this.sendMessage(
                        sender,
                        Component.text("Generated and resent the resource pack: " + built.skins() + " skin(s), SHA-1 " + built.sha1Hex(), NamedTextColor.GREEN)
                     );
                  } catch (Exception var4) {
                     this.sendMessage(sender, Component.text("Reload failed: " + var4.getMessage(), NamedTextColor.RED));
                     this.getLogger().severe("Reload failed: " + var4.getMessage());
                  }
               }
            );
         return true;
      }
   }

   private void sendMessage(CommandSender sender, Component message) {
      if (sender instanceof Player player) {
         player.getScheduler().run(this, ignored -> player.sendMessage(message), null);
      } else {
         this.getServer().getGlobalRegionScheduler().run(this, ignored -> sender.sendMessage(message));
      }
   }

   private boolean giveCommand(CommandSender sender, String label, String[] args) {
      if (!sender.hasPermission("cosmeticskin.give")) {
         sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
         return true;
      } else if (this.itemFactory == null) {
         sender.sendMessage(Component.text("/" + label + " give needs Minecraft 26.1 or newer. Hand items out with HMCCosmetics or CosmeticsCore instead.", NamedTextColor.RED));
         return true;
      } else if (args.length < 3) {
         sender.sendMessage(Component.text("Usage: /" + label + " give <item> <skin> [player]", NamedTextColor.YELLOW));
         return true;
      } else {
         CosmeticDefinition cosmetic = this.registry.cosmetic(args[1]);
         if (cosmetic == null) {
            sender.sendMessage(Component.text("Unknown cosmetic '" + args[1] + "'.", NamedTextColor.RED));
            return true;
         } else {
            SkinDefinition skin = cosmetic.skin(args[2].toLowerCase(Locale.ROOT));
            if (skin == null) {
               sender.sendMessage(Component.text("Unknown skin '" + args[2] + "' for " + cosmetic.id() + ".", NamedTextColor.RED));
               return true;
            } else {
               Player target;
               if (args.length >= 4) {
                  target = Bukkit.getPlayerExact(args[3]);
                  if (target == null) {
                     sender.sendMessage(Component.text("Player '" + args[3] + "' is not online.", NamedTextColor.RED));
                     return true;
                  }
               } else {
                  if (!(sender instanceof Player player)) {
                     sender.sendMessage(Component.text("Console must provide a player: /" + label + " give <item> <skin> <player>", NamedTextColor.YELLOW));
                     return true;
                  }

                  target = player;
               }

               ItemStack item = this.itemFactory.create(this.registry, cosmetic, skin);
               target.getScheduler().run(this, ignored -> {
                  Map<Integer, ItemStack> leftovers = target.getInventory().addItem(new ItemStack[]{item});
                  leftovers.values().forEach(leftover -> target.getWorld().dropItemNaturally(target.getLocation(), leftover));
                  this.sendMessage(sender, Component.text("Gave " + target.getName() + " " + cosmetic.id() + "/" + skin.id() + ".", NamedTextColor.GREEN));
               }, () -> this.sendMessage(sender, Component.text("Could not give the item because that player is no longer available.", NamedTextColor.RED)));
               return true;
            }
         }
      }
   }

   private boolean validateCommand(CommandSender sender) {
      if (!sender.hasPermission("cosmeticskin.reload")) {
         sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
         return true;
      } else {
         this.sendMessage(sender, Component.text("Validating all cosmetic packs asynchronously...", NamedTextColor.YELLOW));
         this.getServer()
            .getAsyncScheduler()
            .runNow(
               this,
               ignored -> {
                  try {
                     Path data = this.getDataFolder().toPath();
                     ProceduralEffectFile effectFile = ProceduralEffectFile.loadAll(data.resolve("effects.glsl"), data.resolve("effects.generated.glsl"));
                     CosmeticRegistry checked = CosmeticRegistry.load(data.resolve("assets"), effectFile);
                     VersionProfile profile = VersionProfile.detect(Bukkit.getMinecraftVersion(), this.getConfig().getInt("pack-format-override", 0))
                        .orElseThrow(() -> new IOException("Unsupported Minecraft version " + Bukkit.getMinecraftVersion()));
                     PackBuildResult result = new PackGenerator(data.resolve("generated/validation")).build(checked.all(), profile);
                     long bytes = Files.size(result.zipFile());
                     this.sendMessage(
                        sender,
                        Component.text(
                           "Validation passed: " + result.cosmetics() + " cosmetic(s), " + result.skins() + " skin(s), " + bytes + " byte generated pack.",
                           NamedTextColor.GREEN
                        )
                     );
                  } catch (Exception var10) {
                     this.sendMessage(sender, Component.text("Validation failed: " + var10.getMessage(), NamedTextColor.RED));
                     this.getLogger().warning("Pack validation failed: " + var10.getMessage());
                  }
               }
            );
         return true;
      }
   }

   public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
      if (this.registry == null) {
         return List.of();
      }
      if (args.length == 1) {
         return this.filter(List.of("give", "validate", "reload"), args[0]);
      } else if (args[0].equalsIgnoreCase("give")) {
         if (args.length == 2) {
            return this.filter(this.registry.all().stream().map(CosmeticDefinition::id).toList(), args[1]);
         } else if (args.length == 3) {
            CosmeticDefinition cosmetic = this.registry.cosmetic(args[1]);
            return cosmetic == null ? List.of() : this.filter(cosmetic.skins().stream().map(SkinDefinition::id).toList(), args[2]);
         } else if (args.length == 4) {
            return this.filter(Bukkit.getOnlinePlayers().stream().<String>map(Player::getName).toList(), args[3]);
         }
      }

      return List.of();
   }

   private List<String> filter(List<String> values, String prefix) {
      String normalized = prefix.toLowerCase(Locale.ROOT);
      return values.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(normalized)).toList();
   }

   public CosmeticRegistry registry() {
      return this.registry;
   }

   public boolean isCurrentPack(UUID packId) {
      return this.currentPackId != null && this.currentPackId.equals(packId);
   }
}
