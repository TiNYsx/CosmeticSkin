package dev.tinysx.cosmeticskin;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PackHttpServer implements AutoCloseable {
   private final String bindAddress;
   private final int port;
   private final HttpServer server;
   private final ExecutorService executor;
   private volatile PackBuildResult currentPack;

   public PackHttpServer(String bindAddress, int port) throws IOException {
      this.bindAddress = bindAddress;
      this.port = port;
      this.server = HttpServer.create(new InetSocketAddress(bindAddress, port), 0);
      this.server.createContext("/CosmeticSkin.zip", this::servePack);
      this.executor = Executors.newVirtualThreadPerTaskExecutor();
      this.server.setExecutor(this.executor);
   }

   public void start() {
      this.server.start();
   }

   public void update(PackBuildResult pack) {
      this.currentPack = pack;
   }

   public boolean serves(String bindAddress, int port) {
      return this.bindAddress.equals(bindAddress) && this.port == port;
   }

   public String bindAddress() {
      return this.bindAddress;
   }

   public int port() {
      return this.port;
   }

   private void servePack(HttpExchange exchange) throws IOException {
      HttpExchange var2 = exchange;

      label77: {
         label78: {
            try {
               if (!exchange.getRequestMethod().equalsIgnoreCase("GET")) {
                  exchange.sendResponseHeaders(405, -1L);
                  break label77;
               }

               PackBuildResult pack = this.currentPack;
               if (pack != null && Files.isRegularFile(pack.zipFile())) {
                  long size = Files.size(pack.zipFile());
                  exchange.getResponseHeaders().set("Content-Type", "application/zip");
                  exchange.getResponseHeaders().set("Cache-Control", "no-cache, no-store, must-revalidate");
                  exchange.getResponseHeaders().set("ETag", "\"" + pack.sha1Hex() + "\"");
                  exchange.sendResponseHeaders(200, size);

                  try (OutputStream output = exchange.getResponseBody()) {
                     Files.copy(pack.zipFile(), output);
                     break label78;
                  }
               }

               exchange.sendResponseHeaders(404, -1L);
            } catch (Throwable var12) {
               if (exchange != null) {
                  try {
                     var2.close();
                  } catch (Throwable var9) {
                     var12.addSuppressed(var9);
                  }
               }

               throw var12;
            }

            if (exchange != null) {
               exchange.close();
            }

            return;
         }

         if (exchange != null) {
            exchange.close();
         }

         return;
      }

      if (exchange != null) {
         exchange.close();
      }
   }

   @Override
   public void close() {
      this.server.stop(0);
      this.executor.shutdownNow();
   }
}
