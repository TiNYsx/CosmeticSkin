package dev.tinysx.cosmeticskin.compat;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

/**
 * Keeps serverbound packets in wire order when NativePackets (used by CosmeticsCore) delivers a listened-to packet late.
 *
 * <p>Observed with CosmeticsCore 1.3.16 + NativePackets 0.1.15 on Paper 26.3: a movement packet is handed on 35-50 ms late, so the
 * ClientTickEnd that followed it on the wire arrives first. Vanilla then sees two position packets in one client tick and kicks the player
 * with "Invalid move player packet received". Details: docs/nativepackets-order.md.
 *
 * <p>The guard records the order before NativePackets and releases packets in that order after it. Nothing is changed or dropped; packets
 * are only held back for a few milliseconds. Packets that never come out of NativePackets are given up on after {@code timeoutNs}.
 * All state is touched on the connection's event loop only.
 */
public final class NativePacketsOrderGuard implements Listener {
   private static final String PRE = "cosmeticskin_order_pre";
   private static final String POST = "cosmeticskin_order_post";

   private final Plugin plugin;
   private final long timeoutNs;

   public NativePacketsOrderGuard(Plugin plugin, long timeoutMs) {
      this.plugin = plugin;
      this.timeoutNs = Math.max(10L, timeoutMs) * 1_000_000L;
   }

   /** @param mode AUTO (only when NativePackets is installed), ON or OFF */
   public static boolean wanted(String mode) {
      String value = mode == null ? "AUTO" : mode.trim().toUpperCase(java.util.Locale.ROOT);
      return switch (value) {
         case "OFF", "FALSE", "NONE" -> false;
         case "ON", "TRUE" -> true;
         default -> Bukkit.getPluginManager().getPlugin("NativePackets") != null;
      };
   }

   private static Field findField(Class<?> type, String typeName) {
      for (Class<?> k = type; k != null; k = k.getSuperclass()) {
         for (Field field : k.getDeclaredFields()) {
            if (field.getType().getName().equals(typeName)) {
               field.setAccessible(true);
               return field;
            }
         }
      }
      return null;
   }

   @EventHandler(priority = EventPriority.LOWEST)
   public void onJoin(PlayerJoinEvent event) {
      Player player = event.getPlayer();
      try {
         Object handle = player.getClass().getMethod("getHandle").invoke(player);
         Object listener = findField(handle.getClass(), "net.minecraft.server.network.ServerGamePacketListenerImpl").get(handle);
         Object connection = findField(listener.getClass(), "net.minecraft.network.Connection").get(listener);
         Channel channel = (Channel) findField(connection.getClass(), "io.netty.channel.Channel").get(connection);
         String name = player.getName();
         channel.eventLoop().execute(() -> this.install(channel, name));
      } catch (Throwable failure) {
         this.plugin.getLogger().fine("Order guard could not attach to " + player.getName() + ": " + failure);
      }
   }

   private void install(Channel channel, String name) {
      var pipeline = channel.pipeline();
      if (pipeline.get(PRE) != null) {
         pipeline.remove(PRE);
      }
      if (pipeline.get(POST) != null) {
         pipeline.remove(POST);
      }
      if (pipeline.get("nativepackets") == null || pipeline.get("packet_handler") == null) {
         return; // NativePackets is not in this connection's pipeline: nothing to guard
      }
      State state = new State(name, this.timeoutNs, this.plugin.getLogger());
      pipeline.addBefore("nativepackets", PRE, new Pre(state));
      pipeline.addBefore("packet_handler", POST, new Post(state));
   }

   private static final class Entry {
      final Object message;
      final long seen = System.nanoTime();
      boolean arrived;

      Entry(Object message) {
         this.message = message;
      }
   }

   private static final class State {
      final String name;
      final long timeoutNs;
      final Logger logger;
      /** One entry per occurrence: ClientTickEnd is a singleton object, so identity alone cannot tell two of them apart. */
      final ArrayDeque<Entry> order = new ArrayDeque<>();
      boolean timerArmed;
      boolean logged;

      State(String name, long timeoutNs, Logger logger) {
         this.name = name;
         this.timeoutNs = timeoutNs;
         this.logger = logger;
      }

      boolean anyHeld() {
         for (Entry entry : this.order) {
            if (entry.arrived) {
               return true;
            }
         }
         return false;
      }

      void purge(long now) {
         while (!this.order.isEmpty()) {
            Entry head = this.order.peekFirst();
            if (head.arrived || now - head.seen < this.timeoutNs) {
               return;
            }
            this.order.pollFirst();
         }
      }

      void drain(ChannelHandlerContext context) {
         this.purge(System.nanoTime());
         while (!this.order.isEmpty() && this.order.peekFirst().arrived) {
            Entry head = this.order.pollFirst();
            context.fireChannelRead(head.message);
            this.purge(System.nanoTime());
         }
         if (this.anyHeld() && !this.timerArmed) {
            this.timerArmed = true;
            context.executor().schedule(() -> {
               this.timerArmed = false;
               this.drain(context);
            }, Math.max(1L, this.timeoutNs / 4), TimeUnit.NANOSECONDS);
         }
      }
   }

   private static final class Pre extends ChannelInboundHandlerAdapter {
      private final State state;

      Pre(State state) {
         this.state = state;
      }

      @Override
      public void channelRead(ChannelHandlerContext context, Object message) {
         if (message.getClass().getName().startsWith("net.minecraft.network.protocol.")) {
            this.state.order.addLast(new Entry(message));
         }
         context.fireChannelRead(message);
      }
   }

   private static final class Post extends ChannelInboundHandlerAdapter {
      private final State state;

      Post(State state) {
         this.state = state;
      }

      @Override
      public void channelRead(ChannelHandlerContext context, Object message) {
         Entry match = null;
         for (Entry entry : this.state.order) {
            if (!entry.arrived && entry.message == message) {
               match = entry;
               break;
            }
         }
         if (match == null) {
            context.fireChannelRead(message); // not seen before NativePackets (replaced or injected): pass it on untouched
            return;
         }
         if (this.state.order.peekFirst() == match) {
            this.state.order.pollFirst();
            context.fireChannelRead(message);
            this.state.drain(context);
            return;
         }
         match.arrived = true;
         if (!this.state.logged) {
            this.state.logged = true;
            this.state.logger.info("[compat] NativePackets delivered a packet late for " + this.state.name + "; keeping packets in wire order.");
         }
         this.state.drain(context);
      }
   }
}
