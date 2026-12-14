package net.mineskyproxy.managers;

import net.mineskyproxy.database.MariaDbLinkRepository;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class VanishManager {

    private static final String SCHEMA = """
            CREATE TABLE IF NOT EXISTS network_vanish (
                player_uuid VARCHAR(36) NOT NULL PRIMARY KEY,
                vanished TINYINT(1) NOT NULL,
                updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
            )
            """;

    /** Janela de coalescing: N toggles seguidos viram uma unica escrita. */
    private static final long PERSIST_DEBOUNCE_MS = 250L;

    private final Set<UUID> vanishedPlayers = ConcurrentHashMap.newKeySet();
    private final Path file;
    private final MariaDbLinkRepository database;
    private final Logger logger;
    private final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "minesky-vanish-persist");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicReference<ScheduledFuture<?>> pendingPersist = new AtomicReference<>();
    private volatile boolean shuttingDown;

    public VanishManager() {
        this.file = null;
        this.database = null;
        this.logger = null;
    }

    public VanishManager(Path dataDirectory, MariaDbLinkRepository database, Logger logger) {
        this.file = dataDirectory.resolve("vanish-state.txt");
        this.database = database;
        this.logger = logger;
    }

    public void load() {
        Set<UUID> fromFile = readFile();
        vanishedPlayers.addAll(fromFile);
        Set<UUID> fromDatabase = readDatabase();
        if (fromDatabase == null) {
            return;
        }
        if (fromDatabase.isEmpty() && !fromFile.isEmpty()) {
            schedulePersist();
            return;
        }
        vanishedPlayers.clear();
        vanishedPlayers.addAll(fromDatabase);
    }

    public void setVanished(UUID uuid, boolean vanished) {
        if (uuid == null) {
            return;
        }
        boolean changed = vanished ? vanishedPlayers.add(uuid) : vanishedPlayers.remove(uuid);
        if (changed) {
            schedulePersist();
        }
    }

    public boolean isVanished(UUID uuid) {
        return uuid != null && vanishedPlayers.contains(uuid);
    }

    public Set<UUID> snapshot() {
        return Set.copyOf(vanishedPlayers);
    }

    public void remove(UUID uuid) {
        setVanished(uuid, false);
    }

    public void clear() {
        if (vanishedPlayers.isEmpty()) {
            return;
        }
        vanishedPlayers.clear();
        schedulePersist();
    }

    /**
     * Grava o estado pendente e encerra o executor. Deve ser chamado apenas no shutdown da proxy.
     * Nao usa {@code Future.get()}: apenas {@code execute} + {@code awaitTermination}.
     */
    public void flush() {
        shuttingDown = true;
        ScheduledFuture<?> pending = pendingPersist.getAndSet(null);
        if (pending != null) {
            pending.cancel(false);
        }
        if (file == null) {
            io.shutdown();
            return;
        }
        try {
            io.execute(this::persistSyncSafe);
        } catch (RejectedExecutionException ignored) {
            // executor ja encerrado
        }
        io.shutdown();
        try {
            if (!io.awaitTermination(5L, TimeUnit.SECONDS) && logger != null) {
                logger.warn("[VANISH] Persistencia nao terminou em 5s; vanish-state.txt pode estar desatualizado.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void schedulePersist() {
        if (file == null || shuttingDown) {
            return;
        }
        try {
            ScheduledFuture<?> next = io.schedule(this::persistSyncSafe, PERSIST_DEBOUNCE_MS, TimeUnit.MILLISECONDS);
            ScheduledFuture<?> previous = pendingPersist.getAndSet(next);
            if (previous != null && previous != next) {
                previous.cancel(false);
            }
        } catch (RejectedExecutionException ignored) {
            pendingPersist.set(null);
        }
    }

    private void persistSyncSafe() {
        try {
            persistSync();
        } catch (Exception e) {
            if (logger != null) {
                logger.warn("[VANISH] Falha ao persistir estado de vanish: {}", e.getMessage());
            }
        }
    }

    private void persistSync() {
        writeFile();
        writeDatabase();
    }

    private Set<UUID> readFile() {
        Set<UUID> loaded = new HashSet<>();
        if (file == null || !Files.exists(file)) {
            return loaded;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank()) {
                    continue;
                }
                loaded.add(UUID.fromString(line.trim()));
            }
        } catch (Exception e) {
            if (logger != null) {
                logger.warn("[VANISH] Nao foi possivel ler {}: {}", file.getFileName(), e.getMessage());
            }
        }
        return loaded;
    }

    private void writeFile() {
        if (file == null) {
            return;
        }
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            StringBuilder body = new StringBuilder();
            for (UUID uuid : vanishedPlayers) {
                body.append(uuid).append('\n');
            }
            Files.writeString(temp, body.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException notAtomic) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            if (logger != null) {
                logger.warn("[VANISH] Falha ao gravar {}: {}", file.getFileName(), e.getMessage());
            }
        }
    }

    private Set<UUID> readDatabase() {
        if (database == null || !database.isEnabled()) {
            return null;
        }
        try (Connection connection = database.openConnection(); Statement statement = connection.createStatement()) {
            statement.execute(SCHEMA);
            try (ResultSet rows = statement.executeQuery("SELECT player_uuid FROM network_vanish WHERE vanished = 1")) {
                Set<UUID> loaded = new HashSet<>();
                while (rows.next()) {
                    loaded.add(UUID.fromString(rows.getString(1)));
                }
                return loaded;
            }
        } catch (Exception e) {
            if (logger != null) {
                logger.warn("[VANISH] MariaDB indisponivel, usando arquivo local: {}", e.getMessage());
            }
            return null;
        }
    }

    private void writeDatabase() {
        if (database == null || !database.isEnabled()) {
            return;
        }
        Set<UUID> snapshot = Set.copyOf(vanishedPlayers);
        try (Connection connection = database.openConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute(SCHEMA);
                statement.executeUpdate("DELETE FROM network_vanish");
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO network_vanish (player_uuid, vanished) VALUES (?, 1)")) {
                for (UUID uuid : snapshot) {
                    insert.setString(1, uuid.toString());
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            connection.commit();
        } catch (SQLException e) {
            if (logger != null) {
                logger.warn("[VANISH] Falha ao persistir no MariaDB: {}", e.getMessage());
            }
        }
    }
}