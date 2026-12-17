package dev.tinysx.cosmeticskin.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class SqliteCosmeticStorage implements CosmeticStorage {
   private final String jdbcUrl;
   private final ExecutorService executor;

   public SqliteCosmeticStorage(Path databaseFile) throws IOException {
      Path absolute = databaseFile.toAbsolutePath().normalize();
      Files.createDirectories(absolute.getParent());
      this.jdbcUrl = "jdbc:sqlite:" + absolute;
      this.executor = Executors.newSingleThreadExecutor(runnable -> {
         Thread thread = new Thread(runnable, "CosmeticSkin-Storage");
         thread.setDaemon(true);
         return thread;
      });
   }

   @Override
   public CompletableFuture<Void> initialize() {
      return this.run(
         () -> {
            try (
               Connection connection = this.connect();
               Statement statement = connection.createStatement();
            ) {
               statement.executeUpdate(
                  "CREATE TABLE IF NOT EXISTS player_preferences (\n    player_uuid TEXT PRIMARY KEY,\n    cosmetics_enabled INTEGER NOT NULL DEFAULT 1\n)\n"
               );
               statement.executeUpdate(
                  "CREATE TABLE IF NOT EXISTS equipped_cosmetics (\n    player_uuid TEXT NOT NULL,\n    slot TEXT NOT NULL,\n    cosmetic_id TEXT NOT NULL,\n    skin_id TEXT NOT NULL,\n    PRIMARY KEY (player_uuid, slot)\n)\n"
               );
               statement.executeUpdate(
                  "CREATE TABLE IF NOT EXISTS cosmetic_unlocks (\n    player_uuid TEXT NOT NULL,\n    cosmetic_id TEXT NOT NULL,\n    unlocked_at INTEGER NOT NULL,\n    PRIMARY KEY (player_uuid, cosmetic_id)\n)\n"
               );
               statement.executeUpdate(
                  "CREATE TABLE IF NOT EXISTS favorite_cosmetics (\n    player_uuid TEXT NOT NULL,\n    cosmetic_id TEXT NOT NULL,\n    PRIMARY KEY (player_uuid, cosmetic_id)\n)\n"
               );
               statement.executeUpdate(
                  "CREATE TABLE IF NOT EXISTS cosmetic_presets (\n    player_uuid TEXT NOT NULL,\n    preset_name TEXT NOT NULL,\n    slot TEXT NOT NULL,\n    cosmetic_id TEXT NOT NULL,\n    skin_id TEXT NOT NULL,\n    PRIMARY KEY (player_uuid, preset_name, slot)\n)\n"
               );
               statement.executeUpdate("PRAGMA user_version = 2");
            }
         }
      );
   }

   @Override
   public CompletableFuture<StoredPlayerState> load(UUID playerId) {
      return this.supply(
         () -> {
            boolean enabled = true;
            List<StoredEquipment> equipped = new ArrayList<>();
            Set<String> unlocked = new LinkedHashSet<>();
            Set<String> favorites = new LinkedHashSet<>();
            Map<String, List<StoredEquipment>> presets = new LinkedHashMap<>();

            try (Connection connection = this.connect()) {
               try (PreparedStatement statement = connection.prepareStatement("SELECT cosmetics_enabled FROM player_preferences WHERE player_uuid = ?")) {
                  statement.setString(1, playerId.toString());

                  try (ResultSet result = statement.executeQuery()) {
                     if (result.next()) {
                        enabled = result.getInt(1) != 0;
                     }
                  }
               }

               try (PreparedStatement statement = connection.prepareStatement(
                     "SELECT slot, cosmetic_id, skin_id FROM equipped_cosmetics WHERE player_uuid = ? ORDER BY slot"
                  )) {
                  statement.setString(1, playerId.toString());

                  try (ResultSet resultx = statement.executeQuery()) {
                     while (resultx.next()) {
                        equipped.add(new StoredEquipment(resultx.getString(1), resultx.getString(2), resultx.getString(3)));
                     }
                  }
               }

               try (PreparedStatement statement = connection.prepareStatement(
                     "SELECT cosmetic_id FROM cosmetic_unlocks WHERE player_uuid = ? ORDER BY cosmetic_id"
                  )) {
                  statement.setString(1, playerId.toString());

                  try (ResultSet resultx = statement.executeQuery()) {
                     while (resultx.next()) {
                        unlocked.add(resultx.getString(1));
                     }
                  }
               }

               try (PreparedStatement statement = connection.prepareStatement(
                     "SELECT cosmetic_id FROM favorite_cosmetics WHERE player_uuid = ? ORDER BY cosmetic_id"
                  )) {
                  statement.setString(1, playerId.toString());

                  try (ResultSet resultx = statement.executeQuery()) {
                     while (resultx.next()) {
                        favorites.add(resultx.getString(1));
                     }
                  }
               }

               try (PreparedStatement statement = connection.prepareStatement(
                     "SELECT preset_name, slot, cosmetic_id, skin_id FROM cosmetic_presets WHERE player_uuid = ? ORDER BY preset_name, slot"
                  )) {
                  statement.setString(1, playerId.toString());

                  try (ResultSet resultx = statement.executeQuery()) {
                     while (resultx.next()) {
                        presets.computeIfAbsent(resultx.getString(1), ignored -> new ArrayList<>())
                           .add(new StoredEquipment(resultx.getString(2), resultx.getString(3), resultx.getString(4)));
                     }
                  }
               }
            }

            return new StoredPlayerState(enabled, equipped, unlocked, favorites, presets);
         }
      );
   }

   @Override
   public CompletableFuture<Void> save(UUID playerId, StoredPlayerState state) {
      return this.run(
         () -> {
            try (Connection connection = this.connect()) {
               connection.setAutoCommit(false);

               try {
                  try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO player_preferences(player_uuid, cosmetics_enabled) VALUES (?, ?)\nON CONFLICT(player_uuid) DO UPDATE SET cosmetics_enabled = excluded.cosmetics_enabled\n"
                     )) {
                     statement.setString(1, playerId.toString());
                     statement.setInt(2, state.enabled() ? 1 : 0);
                     statement.executeUpdate();
                  }

                  try (PreparedStatement statement = connection.prepareStatement("DELETE FROM equipped_cosmetics WHERE player_uuid = ?")) {
                     statement.setString(1, playerId.toString());
                     statement.executeUpdate();
                  }

                  try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO equipped_cosmetics(player_uuid, slot, cosmetic_id, skin_id)\nVALUES (?, ?, ?, ?)\n"
                     )) {
                     for (StoredEquipment equipped : state.equipped()) {
                        statement.setString(1, playerId.toString());
                        statement.setString(2, equipped.slot());
                        statement.setString(3, equipped.cosmeticId());
                        statement.setString(4, equipped.skinId());
                        statement.addBatch();
                     }

                     statement.executeBatch();
                  }

                  try (PreparedStatement statement = connection.prepareStatement("DELETE FROM cosmetic_unlocks WHERE player_uuid = ?")) {
                     statement.setString(1, playerId.toString());
                     statement.executeUpdate();
                  }

                  try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO cosmetic_unlocks(player_uuid, cosmetic_id, unlocked_at)\nVALUES (?, ?, ?)\n"
                     )) {
                     long now = System.currentTimeMillis();

                     for (String cosmeticId : state.unlocked()) {
                        statement.setString(1, playerId.toString());
                        statement.setString(2, cosmeticId);
                        statement.setLong(3, now);
                        statement.addBatch();
                     }

                     statement.executeBatch();
                  }

                  this.deletePlayerRows(connection, "favorite_cosmetics", playerId);

                  try (PreparedStatement statement = connection.prepareStatement("INSERT INTO favorite_cosmetics(player_uuid, cosmetic_id) VALUES (?, ?)")) {
                     for (String cosmeticId : state.favorites()) {
                        statement.setString(1, playerId.toString());
                        statement.setString(2, cosmeticId);
                        statement.addBatch();
                     }

                     statement.executeBatch();
                  }

                  this.deletePlayerRows(connection, "cosmetic_presets", playerId);

                  try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO cosmetic_presets(player_uuid, preset_name, slot, cosmetic_id, skin_id)\nVALUES (?, ?, ?, ?, ?)\n"
                     )) {
                     for (Entry<String, List<StoredEquipment>> preset : state.presets().entrySet()) {
                        for (StoredEquipment item : preset.getValue()) {
                           statement.setString(1, playerId.toString());
                           statement.setString(2, preset.getKey());
                           statement.setString(3, item.slot());
                           statement.setString(4, item.cosmeticId());
                           statement.setString(5, item.skinId());
                           statement.addBatch();
                        }
                     }

                     statement.executeBatch();
                  }

                  connection.commit();
               } catch (SQLException var43) {
                  connection.rollback();
                  throw var43;
               } finally {
                  connection.setAutoCommit(true);
               }
            }
         }
      );
   }

   private void deletePlayerRows(Connection connection, String table, UUID playerId) throws SQLException {
      try (PreparedStatement statement = connection.prepareStatement("DELETE FROM " + table + " WHERE player_uuid = ?")) {
         statement.setString(1, playerId.toString());
         statement.executeUpdate();
      }
   }

   private Connection connect() throws SQLException {
      Connection connection = DriverManager.getConnection(this.jdbcUrl);

      try (Statement statement = connection.createStatement()) {
         statement.execute("PRAGMA journal_mode = WAL");
         statement.execute("PRAGMA busy_timeout = 5000");
         statement.execute("PRAGMA foreign_keys = ON");
      }

      return connection;
   }

   private CompletableFuture<Void> run(SqliteCosmeticStorage.SqlRunnable task) {
      return CompletableFuture.runAsync(() -> {
         try {
            task.run();
         } catch (Exception var2) {
            throw new CompletionException(var2);
         }
      }, this.executor);
   }

   private <T> CompletableFuture<T> supply(SqliteCosmeticStorage.SqlSupplier<T> task) {
      return CompletableFuture.supplyAsync(() -> {
         try {
            return task.get();
         } catch (Exception var2) {
            throw new CompletionException(var2);
         }
      }, this.executor);
   }

   @Override
   public void close() {
      this.executor.shutdown();

      try {
         if (!this.executor.awaitTermination(5L, TimeUnit.SECONDS)) {
            this.executor.shutdownNow();
         }
      } catch (InterruptedException var2) {
         this.executor.shutdownNow();
         Thread.currentThread().interrupt();
      }
   }

   @FunctionalInterface
   private interface SqlRunnable {
      void run() throws Exception;
   }

   @FunctionalInterface
   private interface SqlSupplier<T> {
      T get() throws Exception;
   }
}
