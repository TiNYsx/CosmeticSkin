package dev.tinysx.cosmeticskin.storage;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public interface CosmeticStorage extends AutoCloseable {
   CompletableFuture<Void> initialize();

   CompletableFuture<StoredPlayerState> load(UUID var1);

   CompletableFuture<Void> save(UUID var1, StoredPlayerState var2);

   @Override
   void close();
}
