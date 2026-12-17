package dev.tinysx.cosmeticskin.api.event;

import dev.tinysx.cosmeticskin.model.EquippedCosmetic;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

public final class CosmeticUnequipEvent extends PlayerEvent implements Cancellable {
   private static final HandlerList HANDLERS = new HandlerList();
   private final EquippedCosmetic cosmetic;
   private boolean cancelled;

   public CosmeticUnequipEvent(Player player, EquippedCosmetic cosmetic) {
      super(player);
      this.cosmetic = cosmetic;
   }

   public EquippedCosmetic cosmetic() {
      return this.cosmetic;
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
