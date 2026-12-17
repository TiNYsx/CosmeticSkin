package dev.tinysx.cosmeticskin.runtime;

import dev.tinysx.cosmeticskin.CosmeticItemFactory;
import dev.tinysx.cosmeticskin.CosmeticSkinPlugin;
import dev.tinysx.cosmeticskin.api.event.CosmeticEquipEvent;
import dev.tinysx.cosmeticskin.api.event.CosmeticSkinChangeEvent;
import dev.tinysx.cosmeticskin.api.event.CosmeticUnequipEvent;
import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.CosmeticSlot;
import dev.tinysx.cosmeticskin.model.EquippedCosmetic;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import dev.tinysx.cosmeticskin.render.AttachmentMetrics;
import dev.tinysx.cosmeticskin.render.AttachmentRenderer;
import dev.tinysx.cosmeticskin.storage.CosmeticStorage;
import dev.tinysx.cosmeticskin.storage.StoredEquipment;
import dev.tinysx.cosmeticskin.storage.StoredOwnershipEditor;
import dev.tinysx.cosmeticskin.storage.StoredPlayerState;
import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import io.papermc.paper.event.player.PlayerUntrackEntityEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public final class CosmeticManager implements Listener {
   private final CosmeticSkinPlugin plugin;
   private final CosmeticItemFactory itemFactory;
   private final CosmeticStorage storage;
   private final AttachmentRenderer attachmentRenderer;
   private final ConcurrentHashMap<UUID, PlayerCosmeticSession> sessions = new ConcurrentHashMap<>();
   private final ConcurrentHashMap<UUID, Set<UUID>> trackedOwnersByViewer = new ConcurrentHashMap<>();

   public CosmeticManager(CosmeticSkinPlugin plugin, CosmeticItemFactory itemFactory, CosmeticStorage storage, AttachmentRenderer attachmentRenderer) {
      this.plugin = plugin;
      this.itemFactory = itemFactory;
      this.storage = storage;
      this.attachmentRenderer = attachmentRenderer;
   }

   public PlayerCosmeticSession session(UUID playerId) {
      return this.sessions.computeIfAbsent(playerId, PlayerCosmeticSession::new);
   }

   public void removeSession(Player player) {
      PlayerCosmeticSession removed = this.sessions.remove(player.getUniqueId());
      if (removed != null) {
         this.restoreAll(player, removed.snapshot());
      }
   }

   public CosmeticManager.EquipResult equip(Player wearer, CosmeticDefinition cosmetic, SkinDefinition skin) {
      CosmeticSlot slot = cosmetic.cosmeticSlot();
      if (slot == null) {
         return CosmeticManager.EquipResult.NOT_EQUIPPABLE;
      } else {
         EquippedCosmetic previous = this.session(wearer.getUniqueId()).equipped(slot);
         CosmeticEquipEvent event = new CosmeticEquipEvent(wearer, cosmetic, skin, previous);
         Bukkit.getPluginManager().callEvent(event);
         if (event.isCancelled()) {
            return CosmeticManager.EquipResult.CANCELLED;
         } else {
            ItemStack rendered = this.itemFactory.create(this.plugin.registry(), cosmetic, skin);
            this.session(wearer.getUniqueId()).equip(new EquippedCosmetic(cosmetic.id(), skin.id(), slot, rendered));
            if (cosmetic.type().attachment()) {
               this.attachmentRenderer.equip(wearer, cosmetic, rendered);
            }

            this.renderSlotToTrackedViewers(wearer, slot);
            this.save(this.session(wearer.getUniqueId()));
            return CosmeticManager.EquipResult.SUCCESS;
         }
      }
   }

   public boolean unequip(Player wearer, CosmeticSlot slot) {
      PlayerCosmeticSession session = this.session(wearer.getUniqueId());
      EquippedCosmetic equipped = session.equipped(slot);
      if (equipped == null) {
         return false;
      } else {
         CosmeticUnequipEvent event = new CosmeticUnequipEvent(wearer, equipped);
         Bukkit.getPluginManager().callEvent(event);
         if (event.isCancelled()) {
            return false;
         } else {
            session.unequip(slot);
            if (slot.equipmentSlot() == null) {
               this.attachmentRenderer.unequip(wearer, slot);
            } else {
               this.restoreSlotToTrackedViewers(wearer, slot);
            }

            this.save(session);
            return true;
         }
      }
   }

   public boolean changeSkin(Player wearer, String cosmeticId, SkinDefinition skin) {
      PlayerCosmeticSession state = this.session(wearer.getUniqueId());

      for (Entry<CosmeticSlot, EquippedCosmetic> entry : state.snapshot().entrySet()) {
         EquippedCosmetic equipped = entry.getValue();
         if (equipped.cosmeticId().equals(cosmeticId)) {
            CosmeticDefinition cosmetic = this.plugin.registry().cosmetic(cosmeticId);
            if (cosmetic == null) {
               return false;
            }

            CosmeticSkinChangeEvent event = new CosmeticSkinChangeEvent(wearer, cosmetic, equipped.skinId(), skin);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
               return false;
            }

            ItemStack rendered = this.itemFactory.create(this.plugin.registry(), cosmetic, skin);
            state.equip(new EquippedCosmetic(cosmetic.id(), skin.id(), entry.getKey(), rendered));
            if (cosmetic.type().attachment()) {
               this.attachmentRenderer.update(wearer, cosmetic, rendered);
            } else {
               this.renderSlotToTrackedViewers(wearer, entry.getKey());
            }

            this.save(state);
            return true;
         }
      }

      return false;
   }

   public boolean toggle(Player wearer) {
      PlayerCosmeticSession state = this.session(wearer.getUniqueId());
      state.enabled(!state.enabled());
      if (state.enabled()) {
         this.renderAllToTrackedViewers(wearer);
      } else {
         this.restoreAll(wearer, state.snapshot());
      }

      this.save(state);
      return state.enabled();
   }

   public void enabled(Player wearer, boolean enabled) {
      PlayerCosmeticSession state = this.session(wearer.getUniqueId());
      if (state.enabled() != enabled) {
         state.enabled(enabled);
         if (enabled) {
            this.renderAllToTrackedViewers(wearer);
         } else {
            this.restoreAll(wearer, state.snapshot());
         }

         this.save(state);
      }
   }

   public Map<CosmeticSlot, EquippedCosmetic> equipped(Player player) {
      return this.session(player.getUniqueId()).snapshot();
   }

   public boolean isLoaded(Player player) {
      return this.session(player.getUniqueId()).loaded();
   }

   public CosmeticManager.RuntimeMetrics metrics() {
      int equipped = this.sessions.values().stream().mapToInt(state -> state.snapshot().size()).sum();
      int trackingLinks = this.trackedOwnersByViewer.values().stream().mapToInt(Set::size).sum();
      return new CosmeticManager.RuntimeMetrics(this.sessions.size(), equipped, trackingLinks, this.attachmentRenderer.metrics());
   }

   public boolean isUnlocked(Player player, String cosmeticId) {
      return this.session(player.getUniqueId()).isUnlocked(cosmeticId);
   }

   public boolean isSkinUnlocked(Player player, String cosmeticId, String skinId) {
      return this.session(player.getUniqueId()).isSkinUnlocked(cosmeticId, skinId);
   }

   public boolean unlock(Player player, String cosmeticId) {
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      boolean changed = state.unlock(cosmeticId);
      if (changed) {
         this.save(state);
      }

      return changed;
   }

   public boolean revoke(Player player, String cosmeticId) {
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      boolean changed = state.revokeAll(cosmeticId);
      if (!changed) {
         return false;
      } else {
         for (Entry<CosmeticSlot, EquippedCosmetic> entry : state.snapshot().entrySet()) {
            if (entry.getValue().cosmeticId().equals(cosmeticId)) {
               state.unequip(entry.getKey());
               if (entry.getKey().equipmentSlot() == null) {
                  this.attachmentRenderer.unequip(player, entry.getKey());
               } else {
                  this.restoreSlotToTrackedViewers(player, entry.getKey());
               }
            }
         }

         this.save(state);
         return true;
      }
   }

   public boolean unlockSkin(Player player, String cosmeticId, String skinId) {
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      boolean changed = state.unlockSkin(cosmeticId, skinId);
      if (changed) {
         this.save(state);
      }

      return changed;
   }

   public boolean revokeSkin(Player player, CosmeticDefinition cosmetic, String skinId) {
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      boolean changed;
      if (state.isUnlocked(cosmetic.id())) {
         state.revoke(cosmetic.id());
         cosmetic.skins().stream().map(SkinDefinition::id).filter(id -> !id.equals(skinId)).forEach(id -> state.unlockSkin(cosmetic.id(), id));
         changed = true;
      } else {
         changed = state.revokeSkin(cosmetic.id(), skinId);
      }

      if (!changed) {
         return false;
      } else {
         state.snapshot()
            .entrySet()
            .stream()
            .filter(entry -> entry.getValue().cosmeticId().equals(cosmetic.id()) && entry.getValue().skinId().equals(skinId))
            .map(Entry::getKey)
            .toList()
            .forEach(slot -> {
               state.unequip(slot);
               if (slot.equipmentSlot() == null) {
                  this.attachmentRenderer.unequip(player, slot);
               } else {
                  this.restoreSlotToTrackedViewers(player, slot);
               }
            });
         this.save(state);
         return true;
      }
   }

   public CompletableFuture<Boolean> updateStoredOwnership(UUID playerId, CosmeticDefinition cosmetic, SkinDefinition skin, boolean grant) {
      return this.storage
         .load(playerId)
         .thenCompose(
            stored -> {
               StoredOwnershipEditor.Result mutation = StoredOwnershipEditor.update(
                  stored, cosmetic.id(), cosmetic.skins().stream().map(SkinDefinition::id).toList(), skin == null ? null : skin.id(), grant
               );
               return !mutation.changed() ? CompletableFuture.completedFuture(false) : this.storage.save(playerId, mutation.state()).thenApply(ignored -> true);
            }
         );
   }

   public boolean toggleFavorite(Player player, String cosmeticId) {
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      boolean favorite = state.toggleFavorite(cosmeticId);
      this.save(state);
      return favorite;
   }

   public boolean isFavorite(Player player, String cosmeticId) {
      return this.session(player.getUniqueId()).isFavorite(cosmeticId);
   }

   public boolean savePreset(Player player, String name) {
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      List<StoredEquipment> equipment = state.snapshot()
         .values()
         .stream()
         .map(value -> new StoredEquipment(value.slot().name(), value.cosmeticId(), value.skinId()))
         .toList();
      if (equipment.isEmpty()) {
         return false;
      } else {
         state.savePreset(name, equipment);
         this.save(state);
         return true;
      }
   }

   public boolean deletePreset(Player player, String name) {
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      boolean changed = state.deletePreset(name);
      if (changed) {
         this.save(state);
      }

      return changed;
   }

   public Set<String> presets(Player player) {
      return new TreeSet<>(this.session(player.getUniqueId()).presetsSnapshot().keySet());
   }

   public CosmeticManager.PresetLoadResult loadPreset(Player player, String name) {
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      List<StoredEquipment> saved = state.preset(name);
      if (saved == null) {
         return new CosmeticManager.PresetLoadResult(false, 0, 0);
      } else {
         new ArrayList<>(state.snapshot().keySet()).forEach(slot -> this.unequip(player, slot));
         int equippedCount = 0;
         int skipped = 0;

         for (StoredEquipment item : saved) {
            CosmeticDefinition cosmetic = this.plugin.registry().cosmetic(item.cosmeticId());
            SkinDefinition skin = cosmetic == null ? null : cosmetic.skin(item.skinId());
            if (cosmetic != null
               && skin != null
               && cosmetic.cosmeticSlot() != null
               && (cosmetic.permission().isBlank() || player.hasPermission("cosmeticskin.admin") || player.hasPermission(cosmetic.permission()))
               && (
                  !this.plugin.getConfig().getBoolean("ownership.require-unlock", true)
                     || player.hasPermission("cosmeticskin.admin")
                     || this.isSkinUnlocked(player, cosmetic.id(), skin.id())
               )) {
               if (this.equip(player, cosmetic, skin) == CosmeticManager.EquipResult.SUCCESS) {
                  equippedCount++;
               } else {
                  skipped++;
               }
            } else {
               skipped++;
            }
         }

         return new CosmeticManager.PresetLoadResult(true, equippedCount, skipped);
      }
   }

   public void markPackPending(Player player) {
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      state.packReady(false);
      this.restoreEveryTrackedOwnerForViewer(player);
   }

   public void refreshAll() {
      this.plugin
         .getServer()
         .getGlobalRegionScheduler()
         .run(
            this.plugin,
            ignored -> Bukkit.getOnlinePlayers()
               .forEach(player -> player.getScheduler().run(this.plugin, task -> this.renderAllToTrackedViewers(player), null))
         );
   }

   public void refreshOwner(Player player) {
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      this.attachmentRenderer.hideAll(player);
      if (state.enabled() && this.visibleInCurrentState(player)) {
         this.renderAllToTrackedViewers(player);
      } else {
         this.restoreAll(player, state.snapshot());
      }
   }

   public void reconcileRegistry() {
      this.plugin
         .getServer()
         .getGlobalRegionScheduler()
         .run(this.plugin, ignored -> Bukkit.getOnlinePlayers().forEach(player -> player.getScheduler().run(this.plugin, task -> {
            PlayerCosmeticSession state = this.session(player.getUniqueId());

            for (Entry<CosmeticSlot, EquippedCosmetic> entry : state.snapshot().entrySet()) {
               EquippedCosmetic equipped = entry.getValue();
               CosmeticDefinition cosmetic = this.plugin.registry().cosmetic(equipped.cosmeticId());
               if (cosmetic != null && cosmetic.cosmeticSlot() == entry.getKey()) {
                  SkinDefinition skin = cosmetic.skin(equipped.skinId());
                  if (skin == null) {
                     skin = cosmetic.skins().getFirst();
                  }

                  ItemStack rendered = this.itemFactory.create(this.plugin.registry(), cosmetic, skin);
                  state.equip(new EquippedCosmetic(cosmetic.id(), skin.id(), entry.getKey(), rendered));
                  if (cosmetic.type().attachment()) {
                     this.attachmentRenderer.update(player, cosmetic, rendered);
                  }
               } else {
                  state.unequip(entry.getKey());
                  if (entry.getKey().equipmentSlot() == null) {
                     this.attachmentRenderer.unequip(player, entry.getKey());
                  } else {
                     this.restoreSlotToTrackedViewers(player, entry.getKey());
                  }
               }
            }
         }, null)));
   }

   public void shutdown() {
      Bukkit.getOnlinePlayers().forEach(player -> {
         PlayerCosmeticSession state = this.sessions.get(player.getUniqueId());
         if (state != null) {
            player.getScheduler().run(this.plugin, ignored -> this.restoreAll(player, state.snapshot()), null);
         }
      });
      this.sessions.clear();
      this.trackedOwnersByViewer.clear();
      this.attachmentRenderer.shutdown();
      this.storage.close();
   }

   @EventHandler
   public void onJoin(PlayerJoinEvent event) {
      Player player = event.getPlayer();
      PlayerCosmeticSession state = this.session(player.getUniqueId());
      this.storage.load(player.getUniqueId()).whenComplete((stored, failure) -> player.getScheduler().run(this.plugin, ignored -> {
         if (failure != null) {
            this.plugin.getLogger().severe("Could not load cosmetics for " + player.getName() + ": " + failure.getMessage());
            state.loaded(true);
         } else {
            this.applyStoredState(player, state, stored);
         }
      }, null));
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent event) {
      UUID playerId = event.getPlayer().getUniqueId();
      PlayerCosmeticSession state = this.sessions.remove(playerId);
      if (state != null && state.loaded()) {
         this.storage.save(playerId, this.storedState(state)).exceptionally(failure -> {
            this.plugin.getLogger().severe("Could not save cosmetics for " + playerId + ": " + failure.getMessage());
            return null;
         });
      }

      this.trackedOwnersByViewer.remove(playerId);
      this.trackedOwnersByViewer.values().forEach(owners -> owners.remove(playerId));
      this.attachmentRenderer.removeViewer(event.getPlayer());
      this.attachmentRenderer.removeOwner(event.getPlayer());
   }

   @EventHandler
   public void onTrack(PlayerTrackEntityEvent event) {
      if (!event.isCancelled() && event.getEntity() instanceof Player wearer) {
         this.trackedOwnersByViewer.computeIfAbsent(event.getPlayer().getUniqueId(), ignored -> ConcurrentHashMap.newKeySet()).add(wearer.getUniqueId());
         this.renderToViewer(wearer, event.getPlayer(), this.session(wearer.getUniqueId()).snapshot());
      }
   }

   @EventHandler
   public void onUntrack(PlayerUntrackEntityEvent event) {
      if (event.getEntity() instanceof Player wearer) {
         Set<UUID> owners = this.trackedOwnersByViewer.get(event.getPlayer().getUniqueId());
         if (owners != null) {
            owners.remove(wearer.getUniqueId());
         }

         this.attachmentRenderer.hide(wearer, event.getPlayer());
      }
   }

   @EventHandler
   public void onChangedWorld(PlayerChangedWorldEvent event) {
      event.getPlayer().getScheduler().runDelayed(this.plugin, ignored -> this.refreshOwner(event.getPlayer()), null, 1L);
   }

   @EventHandler
   public void onRespawn(PlayerRespawnEvent event) {
      event.getPlayer().getScheduler().runDelayed(this.plugin, ignored -> this.refreshOwner(event.getPlayer()), null, 1L);
   }

   @EventHandler
   public void onGameModeChange(PlayerGameModeChangeEvent event) {
      event.getPlayer().getScheduler().runDelayed(this.plugin, ignored -> this.refreshOwner(event.getPlayer()), null, 1L);
   }

   @EventHandler
   public void onDeath(PlayerDeathEvent event) {
      this.attachmentRenderer.hideAll(event.getPlayer());
   }

   @EventHandler
   public void onPackStatus(PlayerResourcePackStatusEvent event) {
      if (this.plugin.isCurrentPack(event.getID())) {
         Player player = event.getPlayer();
         PlayerCosmeticSession state = this.session(player.getUniqueId());
         if (event.getStatus() == Status.SUCCESSFULLY_LOADED) {
            state.packReady(true);
            this.renderEveryTrackedOwnerForViewer(player);
         } else if (event.getStatus() == Status.DECLINED
            || event.getStatus() == Status.FAILED_DOWNLOAD
            || event.getStatus() == Status.INVALID_URL
            || event.getStatus() == Status.FAILED_RELOAD
            || event.getStatus() == Status.DISCARDED) {
            state.packReady(false);
            this.restoreEveryTrackedOwnerForViewer(player);
         }
      }
   }

   @EventHandler(
      priority = EventPriority.MONITOR,
      ignoreCancelled = true
   )
   public void onEquipmentChange(EntityEquipmentChangedEvent event) {
      if (event.getEntity() instanceof Player wearer) {
         PlayerCosmeticSession state = this.sessions.get(wearer.getUniqueId());
         if (state != null && state.enabled()) {
            for (EquipmentSlot equipmentSlot : event.getEquipmentChanges().keySet()) {
               CosmeticSlot slot = CosmeticSlot.fromEquipment(equipmentSlot);
               if (slot != null && state.equipped(slot) != null) {
                  this.renderSlotToTrackedViewers(wearer, slot);
               }
            }
         }
      }
   }

   private void renderAllToTrackedViewers(Player wearer) {
      this.renderToViewers(wearer, this.session(wearer.getUniqueId()).snapshot());
   }

   private void renderSlotToTrackedViewers(Player wearer, CosmeticSlot slot) {
      EquippedCosmetic equipped = this.session(wearer.getUniqueId()).equipped(slot);
      if (equipped != null) {
         this.renderToViewers(wearer, Map.of(slot, equipped));
      }
   }

   private void renderToViewers(Player wearer, Map<CosmeticSlot, EquippedCosmetic> cosmetics) {
      this.renderToViewer(wearer, wearer, cosmetics);

      for (Player viewer : wearer.getTrackedBy()) {
         this.renderToViewer(wearer, viewer, cosmetics);
      }
   }

   private void renderToViewer(Player wearer, Player viewer, Map<CosmeticSlot, EquippedCosmetic> cosmetics) {
      PlayerCosmeticSession wearerState = this.session(wearer.getUniqueId());
      PlayerCosmeticSession viewerState = this.session(viewer.getUniqueId());
      if (wearerState.enabled() && viewerState.packReady() && !cosmetics.isEmpty() && this.visibleInCurrentState(wearer)) {
         if (viewer.canSee(wearer)) {
            cosmetics.keySet().stream().filter(slot -> slot.equipmentSlot() == null).forEach(slot -> this.attachmentRenderer.show(wearer, viewer, slot));
            EnumMap<EquipmentSlot, ItemStack> changes = new EnumMap<>(EquipmentSlot.class);
            cosmetics.forEach((slot, cosmetic) -> {
               if (slot.equipmentSlot() != null) {
                  changes.put(slot.equipmentSlot(), cosmetic.renderedItem());
               }
            });
            if (!changes.isEmpty()) {
               viewer.getScheduler().run(this.plugin, ignored -> {
                  if (viewer.isOnline() && wearer.isOnline() && viewer.canSee(wearer)) {
                     viewer.sendEquipmentChange(wearer, changes);
                  }
               }, null);
            }
         }
      }
   }

   private void restoreAll(Player wearer, Map<CosmeticSlot, EquippedCosmetic> cosmetics) {
      if (!cosmetics.isEmpty()) {
         this.attachmentRenderer.hideAll(wearer);
         EnumMap<EquipmentSlot, ItemStack> actual = this.actualEquipment(wearer, cosmetics.keySet());
         if (!actual.isEmpty()) {
            this.sendActualToViewers(wearer, actual);
         }
      }
   }

   private void restoreSlotToTrackedViewers(Player wearer, CosmeticSlot slot) {
      EquipmentSlot equipmentSlot = slot.equipmentSlot();
      if (equipmentSlot != null) {
         this.sendActualToViewers(wearer, Map.of(equipmentSlot, this.actualItem(wearer, equipmentSlot)));
      }
   }

   private void sendActualToViewers(Player wearer, Map<EquipmentSlot, ItemStack> actual) {
      this.sendActual(wearer, wearer, actual);

      for (Player viewer : wearer.getTrackedBy()) {
         this.sendActual(wearer, viewer, actual);
      }
   }

   private void sendActual(Player wearer, Player viewer, Map<EquipmentSlot, ItemStack> actual) {
      viewer.getScheduler().run(this.plugin, ignored -> {
         if (viewer.isOnline() && wearer.isOnline()) {
            viewer.sendEquipmentChange(wearer, actual);
         }
      }, null);
   }

   private EnumMap<EquipmentSlot, ItemStack> actualEquipment(Player wearer, Iterable<CosmeticSlot> slots) {
      EnumMap<EquipmentSlot, ItemStack> result = new EnumMap<>(EquipmentSlot.class);

      for (CosmeticSlot slot : slots) {
         EquipmentSlot equipmentSlot = slot.equipmentSlot();
         if (equipmentSlot != null) {
            result.put(equipmentSlot, this.actualItem(wearer, equipmentSlot));
         }
      }

      return result;
   }

   private ItemStack actualItem(Player wearer, EquipmentSlot slot) {
      EntityEquipment equipment = wearer.getEquipment();
      ItemStack item = equipment == null ? null : equipment.getItem(slot);
      return item == null ? ItemStack.empty() : item.clone();
   }

   private void renderEveryTrackedOwnerForViewer(Player viewer) {
      this.forEachTrackedOwner(viewer, owner -> this.renderToViewer(owner, viewer, this.session(owner.getUniqueId()).snapshot()));
   }

   private void restoreEveryTrackedOwnerForViewer(Player viewer) {
      this.forEachTrackedOwner(viewer, owner -> {
         Map<CosmeticSlot, EquippedCosmetic> cosmetics = this.session(owner.getUniqueId()).snapshot();
         if (!cosmetics.isEmpty()) {
            EnumMap<EquipmentSlot, ItemStack> actual = this.actualEquipment(owner, cosmetics.keySet());
            if (!actual.isEmpty()) {
               this.sendActual(owner, viewer, actual);
            }

            this.attachmentRenderer.hide(owner, viewer);
         }
      });
   }

   private void forEachTrackedOwner(Player viewer, Consumer<Player> action) {
      Set<UUID> tracked = Set.copyOf(this.trackedOwnersByViewer.getOrDefault(viewer.getUniqueId(), Set.of()));
      this.plugin.getServer().getGlobalRegionScheduler().run(this.plugin, ignored -> {
         viewer.getScheduler().run(this.plugin, task -> action.accept(viewer), null);

         for (UUID ownerId : tracked) {
            Player owner = Bukkit.getPlayer(ownerId);
            if (owner != null) {
               owner.getScheduler().run(this.plugin, task -> action.accept(owner), null);
            }
         }
      });
   }

   private void applyStoredState(Player player, PlayerCosmeticSession state, StoredPlayerState stored) {
      state.clear();
      state.enabled(stored.enabled());
      state.replaceUnlocks(stored.unlocked());
      state.replaceFavorites(stored.favorites());
      state.replacePresets(stored.presets());

      for (StoredEquipment saved : stored.equipped()) {
         CosmeticSlot slot;
         try {
            slot = CosmeticSlot.parse(saved.slot());
         } catch (IllegalArgumentException var10) {
            continue;
         }

         CosmeticDefinition cosmetic = this.plugin.registry().cosmetic(saved.cosmeticId());
         if (cosmetic != null && cosmetic.cosmeticSlot() == slot) {
            SkinDefinition skin = cosmetic.skin(saved.skinId());
            if (skin == null) {
               skin = cosmetic.skins().getFirst();
            }

            ItemStack item = this.itemFactory.create(this.plugin.registry(), cosmetic, skin);
            state.equip(new EquippedCosmetic(cosmetic.id(), skin.id(), slot, item));
            if (cosmetic.type().attachment()) {
               this.attachmentRenderer.equip(player, cosmetic, item);
            }
         }
      }

      state.loaded(true);
      if (state.enabled()) {
         this.renderAllToTrackedViewers(player);
      }
   }

   private void save(PlayerCosmeticSession state) {
      if (state.loaded()) {
         this.storage.save(state.playerId(), this.storedState(state)).exceptionally(failure -> {
            this.plugin.getLogger().severe("Could not save cosmetics for " + state.playerId() + ": " + failure.getMessage());
            return null;
         });
      }
   }

   private StoredPlayerState storedState(PlayerCosmeticSession state) {
      List<StoredEquipment> equipped = state.snapshot()
         .values()
         .stream()
         .map(value -> new StoredEquipment(value.slot().name(), value.cosmeticId(), value.skinId()))
         .toList();
      return new StoredPlayerState(state.enabled(), equipped, state.unlockedSnapshot(), state.favoritesSnapshot(), state.presetsSnapshot());
   }

   private boolean visibleInCurrentState(Player wearer) {
      if (this.plugin.getConfig().getBoolean("visibility.hide-when-dead", true) && wearer.isDead()) {
         return false;
      } else {
         return this.plugin.getConfig().getStringList("visibility.disabled-worlds").contains(wearer.getWorld().getName())
            ? false
            : this.plugin
               .getConfig()
               .getStringList("visibility.disabled-gamemodes")
               .stream()
               .noneMatch(value -> value.equalsIgnoreCase(wearer.getGameMode().name()));
      }
   }

   public static enum EquipResult {
      SUCCESS,
      NOT_EQUIPPABLE,
      CANCELLED;

      private EquipResult() {
      }
   }

   public record PresetLoadResult(boolean found, int equipped, int skipped) {
   }

   public record RuntimeMetrics(int sessions, int equipped, int trackingLinks, AttachmentMetrics attachments) {
   }
}
