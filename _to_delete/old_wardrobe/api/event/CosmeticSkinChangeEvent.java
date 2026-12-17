package dev.tinysx.cosmeticskin.api.event;

import dev.tinysx.cosmeticskin.model.CosmeticDefinition;
import dev.tinysx.cosmeticskin.model.SkinDefinition;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

public final class CosmeticSkinChangeEvent extends PlayerEvent implements Cancellable {
   private static final HandlerList HANDLERS = new HandlerList();
   private final CosmeticDefinition cosmetic;
   private final String previousSkinId;
   private final SkinDefinition skin;
   private boolean cancelled;

   public CosmeticSkinChangeEvent(Player player, CosmeticDefinition cosmetic, String previousSkinId, SkinDefinition skin) {
      super(player);
      this.cosmetic = cosmetic;
      this.previousSkinId = previousSkinId;
      this.skin = skin;
   }

   public CosmeticDefinition cosmetic() {
      return this.cosmetic;
   }

   public String previousSkinId() {
      return this.previousSkinId;
   }

   public SkinDefinition skin() {
      return this.skin;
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
