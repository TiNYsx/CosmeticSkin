package dev.tinysx.cosmeticskin.api.event;

import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.EquippedCosmetic;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

public final class CosmeticEquipEvent extends PlayerEvent implements Cancellable {
   private static final HandlerList HANDLERS = new HandlerList();
   private final CosmeticDefinition cosmetic;
   private final SkinDefinition skin;
   private final EquippedCosmetic previous;
   private boolean cancelled;

   public CosmeticEquipEvent(Player player, CosmeticDefinition cosmetic, SkinDefinition skin) {
      this(player, cosmetic, skin, null);
   }

   public CosmeticEquipEvent(Player player, CosmeticDefinition cosmetic, SkinDefinition skin, EquippedCosmetic previous) {
      super(player);
      this.cosmetic = cosmetic;
      this.skin = skin;
      this.previous = previous;
   }

   public CosmeticDefinition cosmetic() {
      return this.cosmetic;
   }

   public SkinDefinition skin() {
      return this.skin;
   }

   public EquippedCosmetic previous() {
      return this.previous;
   }

   public boolean isCancelled() {
      return this.cancelled;
   }

   public void setCancelled(boolean cancelled) {
      this.cancelled = cancelled;
   }

   public HandlerList getHandlers() {
      return HANDLERS;
   }

   public static HandlerList getHandlerList() {
      return HANDLERS;
   }
}
