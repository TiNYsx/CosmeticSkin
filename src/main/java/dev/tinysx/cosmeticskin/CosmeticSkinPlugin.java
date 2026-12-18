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
         this.addon.prepareBbmodelFolders();
         if (!this.getConfig().getBoolean("addon.enabled", false)) {
            // The demo cosmetic and the bundled effects would only add noise (and id clashes) to a pack built from .bbmodel files.
            this.prepareExampleFiles();
            this.prepareDefaultEffects();
         }
         Objects.requireNonNull(this.getCommand("cosmeticskin"), "cosmeticskin command").setExecutor(this);
         Objects.requireNonNull(this.getCommand("cosmeticskin"), "cosmeticskin command").setTabCompleter(this);
         Bukkit.getPluginManager().registerEvents(this, this);
         if (dev.tinysx.cosmeticskin.compat.NativePacketsOrderGuard.wanted(this.getConfig().getString("compat.native-packets-order-guard", "AUTO"))) {
            Bukkit.getPluginManager().registerEvents(
               new dev.tinysx.cosmeticskin.compat.NativePacketsOrderGuard(this, this.getConfig().getLong("compat.order-guard-timeout-ms", 100L)), this);
            this.getLogger().info("[compat] NativePackets inbound order guard active (compat.native-packets-order-guard).");
         }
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
      boolean changed = false;
      if (savedVersion < 3) {
         this.getLogger().info("Updated config.yml defaults to version 3 (adds addon: and integration: sections).");
         changed = true;
      }
      if (savedVersion < 4) {
         // 8163 is ItemsAdder's default pack port, so the old default clashed with it. Only the old default values are moved.
         if (this.getConfig().getInt("http.port", 28163) == 8163) {
            this.getConfig().set("http.port", 28163);
            String url = this.getConfig().getString("http.public-url", "");
            if (url != null && url.contains(":8163/")) {
               this.getConfig().set("http.public-url", url.replace(":8163/", ":28163/"));
            }
            this.getLogger().info("Moved the pack web server from port 8163 (ItemsAdder's default) to 28163. Open that port instead of 8163 if players connect from outside.");
         }
         changed = true;
      }
      if (changed) {
         this.getConfig().set("config-version", 4);
         this.saveConfig();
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

   /**
    * The effects folder is the only thing this needs to know about: a folder that does not exist yet (and no effects.glsl) is a fresh install and gets the
    * bundled effects, one file each. An existing folder is never refilled, so deleting effects stays deleted without any marker file. docs/effects-folder.md
    */
   private void prepareDefaultEffects() {
      Path data = this.getDataFolder().toPath();
      Path folder = data.resolve("effects");
      Path readme = folder.resolve("README.txt");
      try {
         Files.createDirectories(data);
         boolean fresh = !Files.exists(folder) && !Files.exists(data.resolve("effects.glsl"));
         Files.createDirectories(folder);
         if (fresh) {
            EffectSplitter.installDefaults(folder, PackGenerator.defaultEffectsSource());
         }
         if (!Files.exists(readme)) {
            Files.writeString(readme, String.join("\n",
               "Drop effect files here: one or more GLSL functions per .glsl file, then run /cosmeticskin reload.",
               "Every effect applies to every cosmetic automatically (a variant per effect).",
               "",
               "  vec3 my_effect(vec2 uv, float time) { ... }                       paints the whole face (or the marked/tinted pixels)",
               "  vec4 my_filter(vec4 base, vec2 uv, float time) { ... }            recolours the texture pixel",
               "",
               "- The function name is the effect id and must be unique across all files and effects.glsl.",
               "- Files whose name starts with _ are read first: use them for helper functions other files need.",
               "- Rename a file to something not ending in .glsl (for example my_effect.glsl.off) to switch it off.",
               "- Sub folders (up to 3 levels) are read too. No #version, uniform, main or sampler declarations.",
               "- effects.glsl in the plugin folder is still read as well.",
               "- Details: docs/effects-folder.md in the project, and docs/limits.md for the 253 effect limit.",
               ""), StandardCharsets.UTF_8);
         }
         // Marker files of the one-time effects.glsl migrations of 0.3.x; nothing reads them any more.
         for (String leftover : List.of(".effects-installed-v1", ".effects-lenticular-ore-installed-v1", ".effects-lenticular-ore-smooth-v1")) {
            Files.deleteIfExists(data.resolve(leftover));
         }
      } catch (IOException exception) {
         throw new IllegalStateException("Could not prepare the effects folder", exception);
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
      this.lastImportErrors = importedBbModels == null ? List.of() : importedBbModels.errors();
      ProceduralEffectFile effectFile = ProceduralEffectFile.loadAll(data.resolve("effects.glsl"), data.resolve("effects.generated.glsl"), data.resolve("effects"));
      CosmeticRegistry loadedRegistry = CosmeticRegistry.load(data.resolve("assets"), effectFile);
      java.util.Set<String> usedPictures = effectFile.usedImages().stream().map(dev.tinysx.cosmeticskin.model.EffectImage::name).collect(java.util.stream.Collectors.toSet());
      effectFile.images().stream().filter(image -> !usedPictures.contains(image.name())).forEach(
         image -> this.getLogger().info("Picture " + image.name() + ".png in the effects folder is not used by any effect (no image_" + image.name() + "() call), so it is left out of the pack.")
      );
      loadedRegistry.warnings().forEach(warning -> this.getLogger().warning(warning));
      loadedRegistry.useSlots(new SelectorSlots(data.resolve("selector-slots.properties")).assign(loadedRegistry.selectorKeys()));
      int override = this.getConfig().getInt("pack-format-override", 0);
      String minecraftVersion = Bukkit.getMinecraftVersion();
      VersionProfile profile = VersionProfile.detect(minecraftVersion, override)
         .orElseThrow(
            () -> new IOException(
               "Unsupported Minecraft version " + minecraftVersion + ". Supported: 1.21 to 26.3. Set pack-format-override only after checking that version's resource-pack format."
            )
         );
      PackFormat format = profile.format();
      PackGenerator generator = new PackGenerator(data.resolve("generated")).withSlots(loadedRegistry.slots()).withImages(effectFile.images());
      AddonPackRequest addonRequest = this.addon.planPack(loadedRegistry, importedBbModels, profile.hasShader());
      PackBuildResult builtPack = generator.build(loadedRegistry.all(), profile, addonRequest);
      boolean wasHostingOwnPack = this.currentPackId != null && !this.packDeliveredByAnotherPlugin;
      this.packDeliveredByAnotherPlugin = this.addon.deliver(builtPack, addonRequest);
      if (this.packDeliveredByAnotherPlugin) {
         if (wasHostingOwnPack) {
            // Players who joined before the pack moved to ItemsAdder/Nexo/Oraxen still carry our standalone copy, stacked under theirs.
            this.removeOwnPackFromOnlinePlayers(this.currentPackId);
         }
         this.stopHttpServer();
      } else {
         this.hostFailed = false;
         try {
            this.restartHttpServer(builtPack);
         } catch (IOException | RuntimeException hostFailure) {
            this.hostFailed = true;
            // The pack is built either way; a busy port must not take the whole plugin down.
            this.getLogger().warning("Could not start the built-in pack web server on port " + this.getConfig().getInt("http.port", 28163) + " ("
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
         int port = this.getConfig().getInt("http.port", 28163);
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
   public void onPackStatus(org.bukkit.event.player.PlayerResourcePackStatusEvent event) {
      this.getLogger().info("[pack] " + event.getPlayer().getName() + " -> " + event.getStatus() + " (pack " + event.getID() + (event.getID().equals(this.currentPackId) ? ", ours" : ", not ours") + ")");
   }

   @EventHandler
   public void onJoin(PlayerJoinEvent event) {
      if (this.getConfig().getBoolean("resource-pack.send-on-join", true)) {
         Player player = event.getPlayer();
         player.getScheduler().runDelayed(this, ignored -> this.sendPack(player), null, 10L);
      }
   }

   private void removeOwnPackFromOnlinePlayers(UUID packId) {
      this.getServer()
         .getGlobalRegionScheduler()
         .run(this, ignored -> Bukkit.getOnlinePlayers().forEach(player -> player.getScheduler().run(this, task -> player.removeResourcePack(packId), null)));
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
            this.getLogger().info("[pack] sending " + this.currentPackId + " to " + player.getName() + " from " + url);
            player.addResourcePack(this.currentPackId, url, this.currentPack.sha1(), prompt, force);
         } else {
            this.getLogger().warning("Cannot send resource pack: http.public-url is empty.");
         }
      }
   }

   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      if (args.length == 0) {
         sender.sendMessage(Component.text("Usage: /" + label + " <give|dye|effects|validate|reload>", NamedTextColor.YELLOW));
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
         case "dye" -> this.dyeCommand(sender, label, args);
         case "effects" -> this.effectsCommand(sender, label, args);
         default -> {
            sender.sendMessage(Component.text("Unknown subcommand. Use give, dye, effects, validate or reload.", NamedTextColor.RED));
            yield true;
         }
      };
   }

   /** Errors of the last .bbmodel import: a model that fails keeps its previous output, so they are repeated in the reload message. */
   private volatile List<String> lastImportErrors = List.of();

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
                     if (!this.lastImportErrors.isEmpty()) {
                        this.sendMessage(
                           sender,
                           Component.text(
                              this.lastImportErrors.size() + " .bbmodel file(s) could not be imported, so their previous output (if any) is still in the pack: "
                                 + String.join(" | ", this.lastImportErrors),
                              NamedTextColor.RED
                           )
                        );
                     }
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

   /** /cosmeticskin dye <#RRGGBB|reset> [player]: sets or clears the dyed colour of the item in the main hand. Only dyeable variants show it (docs/dyeing.md). */
   private boolean dyeCommand(CommandSender sender, String label, String[] args) {
      if (!sender.hasPermission("cosmeticskin.dye")) {
         sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
         return true;
      } else if (args.length < 2) {
         sender.sendMessage(Component.text("Usage: /" + label + " dye <#RRGGBB|reset> [player]  (item in the main hand)", NamedTextColor.YELLOW));
         return true;
      }
      org.bukkit.Color color = null;
      if (!args[1].equalsIgnoreCase("reset")) {
         String hex = args[1].startsWith("#") ? args[1].substring(1) : args[1];
         if (!hex.matches("[0-9a-fA-F]{6}")) {
            sender.sendMessage(Component.text("Use a six digit hex colour such as #FF8800, or 'reset'.", NamedTextColor.RED));
            return true;
         }
         color = org.bukkit.Color.fromRGB(Integer.parseInt(hex, 16));
      }
      Player target;
      if (args.length >= 3) {
         target = Bukkit.getPlayerExact(args[2]);
         if (target == null) {
            sender.sendMessage(Component.text("Player '" + args[2] + "' is not online.", NamedTextColor.RED));
            return true;
         }
      } else if (sender instanceof Player player) {
         target = player;
      } else {
         sender.sendMessage(Component.text("Console must provide a player: /" + label + " dye <#RRGGBB|reset> <player>", NamedTextColor.YELLOW));
         return true;
      }
      org.bukkit.Color finalColor = color;
      target.getScheduler().run(this, ignored -> {
         ItemStack held = target.getInventory().getItemInMainHand();
         if (held.getType().isAir()) {
            this.sendMessage(sender, Component.text(target.getName() + " holds no item.", NamedTextColor.RED));
            return;
         }
         if (finalColor == null) {
            held.resetData(io.papermc.paper.datacomponent.DataComponentTypes.DYED_COLOR);
         } else {
            held.setData(io.papermc.paper.datacomponent.DataComponentTypes.DYED_COLOR, io.papermc.paper.datacomponent.item.DyedItemColor.dyedItemColor(finalColor));
         }
         target.getInventory().setItemInMainHand(held);
         this.sendMessage(sender, Component.text((finalColor == null ? "Cleared the dye of " : "Dyed ") + target.getName() + "'s item.", NamedTextColor.GREEN));
      }, () -> this.sendMessage(sender, Component.text("That player is no longer available.", NamedTextColor.RED)));
      return true;
   }

   /** /cosmeticskin effects split: moves the functions of effects.glsl into one file per effect under effects/ (docs/effects-folder.md). */
   private boolean effectsCommand(CommandSender sender, String label, String[] args) {
      if (!sender.hasPermission("cosmeticskin.reload")) {
         sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
         return true;
      } else if (args.length < 2 || !args[1].equalsIgnoreCase("split")) {
         sender.sendMessage(Component.text("Usage: /" + label + " effects split  (moves effects.glsl into one file per effect in the effects folder)", NamedTextColor.YELLOW));
         return true;
      }
      this.getServer().getAsyncScheduler().runNow(this, ignored -> {
         try {
            String result = EffectSplitter.split(this.getDataFolder().toPath());
            this.sendMessage(sender, Component.text(result + " Run /" + label + " reload to apply.", NamedTextColor.GREEN));
         } catch (Exception exception) {
            this.sendMessage(sender, Component.text("Could not split: " + exception.getMessage(), NamedTextColor.RED));
         }
      });
      return true;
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
                     ProceduralEffectFile effectFile = ProceduralEffectFile.loadAll(data.resolve("effects.glsl"), data.resolve("effects.generated.glsl"), data.resolve("effects"));
                     CosmeticRegistry checked = CosmeticRegistry.load(data.resolve("assets"), effectFile);
                     VersionProfile profile = VersionProfile.detect(Bukkit.getMinecraftVersion(), this.getConfig().getInt("pack-format-override", 0))
                        .orElseThrow(() -> new IOException("Unsupported Minecraft version " + Bukkit.getMinecraftVersion()));
                     PackBuildResult result = new PackGenerator(data.resolve("generated/validation")).withImages(effectFile.images()).build(checked.all(), profile);
                     long bytes = Files.size(result.zipFile());
                     this.sendMessage(
                        sender,
                        Component.text(
                           "Validation passed: " + result.cosmetics() + " cosmetic(s), " + result.skins() + " skin(s), " + bytes + " byte generated pack."
                              + (checked.warnings().isEmpty() ? "" : " Warnings: " + String.join(" | ", checked.warnings())),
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
         return this.filter(List.of("give", "dye", "effects", "validate", "reload"), args[0]);
      } else if (args[0].equalsIgnoreCase("effects")) {
         if (args.length == 2) {
            return this.filter(List.of("split"), args[1]);
         }
      } else if (args[0].equalsIgnoreCase("dye")) {
         if (args.length == 2) {
            return this.filter(List.of("reset", "#FF0000", "#00AAFF", "#FFD700", "#8A2BE2"), args[1]);
         } else if (args.length == 3) {
            return this.filter(Bukkit.getOnlinePlayers().stream().<String>map(Player::getName).toList(), args[2]);
         }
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
