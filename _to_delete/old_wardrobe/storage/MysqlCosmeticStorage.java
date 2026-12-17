package dev.tinysx.cosmeticskin.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class MysqlCosmeticStorage implements CosmeticStorage {
   private final HikariDataSource dataSource;
   private final ExecutorService executor;

   public MysqlCosmeticStorage(String host, int port, String database, String username, String password, int poolSize, long connectionTimeoutMs, String sslMode) {
      HikariConfig config = new HikariConfig();
      config.setPoolName("CosmeticSkin-MySQL");
      config.setJdbcUrl(buildJdbcUrl(host, port, database, sslMode));
      config.setDriverClassName("org.mariadb.jdbc.Driver");
      config.setUsername(requireNonBlank(username, "storage.mysql.username"));
      config.setPassword(password == null ? "" : password);
      config.setMaximumPoolSize(Math.clamp((long)poolSize, 2, 32));
      config.setMinimumIdle(1);
      config.setConnectionTimeout(Math.clamp(connectionTimeoutMs, 2500L, 60000L));
      config.setValidationTimeout(2500L);
      config.setKeepaliveTime(60000L);
      config.setInitializationFailTimeout(-1L);
      this.dataSource = new HikariDataSource(config);
      this.executor = Executors.newFixedThreadPool(Math.min(4, Math.max(2, poolSize)), runnable -> {
         Thread thread = new Thread(runnable, "CosmeticSkin-MySQL-Worker");
         thread.setDaemon(true);
         return thread;
      });
   }

   static String buildJdbcUrl(String host, int port, String database, String sslMode) {
      String checkedHost = requireNonBlank(host, "storage.mysql.host");
      String checkedDatabase = requireNonBlank(database, "storage.mysql.database");
      if (checkedHost.contains("/")
         || checkedHost.contains("?")
         || checkedHost.contains("#")
         || checkedDatabase.contains("/")
         || checkedDatabase.contains("?")
         || checkedDatabase.contains("#")) {
         throw new IllegalArgumentException("MySQL host and database cannot contain '/', '?' or '#'.");
      } else if (port >= 1 && port <= 65535) {
         String mode = requireNonBlank(sslMode, "storage.mysql.ssl-mode").toLowerCase(Locale.ROOT);
         if (!Set.of("disable", "trust", "verify-ca", "verify-full").contains(mode)) {
            throw new IllegalArgumentException("storage.mysql.ssl-mode must be disable, trust, verify-ca, or verify-full.");
         } else {
            return "jdbc:mariadb://"
               + checkedHost
               + ":"
               + port
               + "/"
               + checkedDatabase
               + "?sslMode="
               + mode
               + "&tcpKeepAlive=true&useUnicode=true&characterEncoding=utf8";
         }
      } else {
         throw new IllegalArgumentException("storage.mysql.port must be between 1 and 65535.");
      }
   }

   private static String requireNonBlank(String value, String key) {
      if (value != null && !value.isBlank()) {
         return value.trim();
      } else {
         throw new IllegalArgumentException(key + " cannot be empty.");
      }
   }

   @Override
   public CompletableFuture<Void> initialize() {
      return this.run(
         () -> {
            try (
               Connection connection = this.dataSource.getConnection();
               Statement statement = connection.createStatement();
            ) {
               statement.executeUpdate(
                  "CREATE TABLE IF NOT EXISTS player_preferences (\n    player_uuid VARCHAR(36) PRIMARY KEY,\n    cosmetics_enabled BOOLEAN NOT NULL DEFAULT TRUE\n) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4\n"
               );
               statement.executeUpdate(
                  "CREATE TABLE IF NOT EXISTS equipped_cosmetics (\n    player_uuid VARCHAR(36) NOT NULL,\n    slot VARCHAR(32) NOT NULL,\n    cosmetic_id VARCHAR(191) NOT NULL,\n    skin_id VARCHAR(191) NOT NULL,\n    PRIMARY KEY (player_uuid, slot)\n) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4\n"
               );
               statement.executeUpdate(
                  "CREATE TABLE IF NOT EXISTS cosmetic_unlocks (\n    player_uuid VARCHAR(36) NOT NULL,\n    cosmetic_id VARCHAR(191) NOT NULL,\n    unlocked_at BIGINT NOT NULL,\n    PRIMARY KEY (player_uuid, cosmetic_id)\n) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4\n"
               );
               statement.executeUpdate(
                  "CREATE TABLE IF NOT EXISTS favorite_cosmetics (\n    player_uuid VARCHAR(36) NOT NULL,\n    cosmetic_id VARCHAR(191) NOT NULL,\n    PRIMARY KEY (player_uuid, cosmetic_id)\n) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4\n"
               );
               statement.executeUpdate(
                  "CREATE TABLE IF NOT EXISTS cosmetic_presets (\n    player_uuid VARCHAR(36) NOT NULL,\n    preset_name VARCHAR(64) NOT NULL,\n    slot VARCHAR(32) NOT NULL,\n    cosmetic_id VARCHAR(191) NOT NULL,\n    skin_id VARCHAR(191) NOT NULL,\n    PRIMARY KEY (player_uuid, preset_name, slot)\n) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4\n"
               );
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

            try (Connection connection = this.dataSource.getConnection()) {
               try (PreparedStatement statement = connection.prepareStatement("SELECT cosmetics_enabled FROM player_preferences WHERE player_uuid = ?")) {
                  statement.setString(1, playerId.toString());

                  try (ResultSet result = statement.executeQuery()) {
                     if (result.next()) {
                        enabled = result.getBoolean(1);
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
            try (Connection connection = this.dataSource.getConnection()) {
               connection.setAutoCommit(false);

               try {
                  try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO player_preferences(player_uuid, cosmetics_enabled) VALUES (?, ?)\nON DUPLICATE KEY UPDATE cosmetics_enabled = ?\n"
                     )) {
                     statement.setString(1, playerId.toString());
                     statement.setBoolean(2, state.enabled());
                     statement.setBoolean(3, state.enabled());
                     statement.executeUpdate();
                  }

                  this.deletePlayerRows(connection, "equipped_cosmetics", playerId);

                  try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO equipped_cosmetics(player_uuid, slot, cosmetic_id, skin_id) VALUES (?, ?, ?, ?)\n"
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

                  this.deletePlayerRows(connection, "cosmetic_unlocks", playerId);

                  try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO cosmetic_unlocks(player_uuid, cosmetic_id, unlocked_at) VALUES (?, ?, ?)\n"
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
               } catch (SQLException var35) {
                  connection.rollback();
                  throw var35;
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

   private CompletableFuture<Void> run(MysqlCosmeticStorage.SqlRunnable task) {
      return CompletableFuture.runAsync(() -> {
         try {
            task.run();
         } catch (Exception var2) {
            throw new CompletionException(var2);
         }
      }, this.executor);
   }

   private <T> CompletableFuture<T> supply(MysqlCosmeticStorage.SqlSupplier<T> task) {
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
      } catch (InterruptedException var5) {
         this.executor.shutdownNow();
         Thread.currentThread().interrupt();
      } finally {
         this.dataSource.close();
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
