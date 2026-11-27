package net.mineskyproxy.database;

import com.velocitypowered.api.proxy.ProxyServer;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.discord.model.DiscordLink;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

public final class DualLinkRepository {

    private final MariaDbLinkRepository maria;
    private final MainframeLinkRepository mainframe;
    private final Logger logger;
    private final ProxyServer proxy;
    private final MineSkyProxy plugin;
    private final AtomicBoolean migrationRunning = new AtomicBoolean(false);

    public DualLinkRepository(
            MariaDbLinkRepository maria,
            MainframeLinkRepository mainframe,
            ProxyServer proxy,
            MineSkyProxy plugin,
            Logger logger
    ) {
        this.maria = maria;
        this.mainframe = mainframe;
        this.proxy = proxy;
        this.plugin = plugin;
        this.logger = logger;
    }

    public void connect(net.mineskyproxy.config.DatabaseSettings settings) {
        maria.connect(settings);
        mainframe.connect(settings);
    }

    public void shutdown() {
        maria.shutdown();
        mainframe.shutdown();
    }

    public Optional<DiscordLink> findByUuid(UUID uuid) {
        Optional<DiscordLink> central = maria.isEnabled() ? maria.findByUuid(uuid) : Optional.empty();

        if (!mainframe.isEnabled()) {
            return central;
        }

        Optional<DiscordLink> legacy = mainframe.findByUuid(uuid);
        if (legacy.isPresent() && legacy.get().isLinked()) {
            if (central.isEmpty() || !central.get().isLinked()) {
                backfillToMaria(legacy.get());
            }
            return legacy;
        }

        if (central.isPresent()) {
            return central;
        }
        return legacy;
    }

    public Optional<DiscordLink> findByDiscordId(String discordId) {
        if (maria.isEnabled()) {
            Optional<DiscordLink> central = maria.findByDiscordId(discordId);
            if (central.isPresent()) {
                return central;
            }
        }

        if (!mainframe.isEnabled()) {
            return Optional.empty();
        }

        Optional<DiscordLink> legacy = mainframe.findByDiscordId(discordId);
        if (legacy.isPresent() && legacy.get().isLinked()) {
            backfillToMaria(legacy.get());
        }
        return legacy;
    }

    public boolean saveLink(DiscordLink link) {
        boolean mariaOk = !maria.isEnabled() || maria.upsert(link);
        if (maria.isEnabled() && !mariaOk) {
            logger.warn("[DualWrite] Falha ao gravar vinculo no MariaDB para {}", link.getPlayerUuid());
        }

        writeLegacyAsync(link);
        return mariaOk || mainframe.isEnabled();
    }

    public boolean unlink(UUID uuid, String nickname) {
        DiscordLink unlinked = DiscordLink.unlinked(uuid, nickname);

        boolean mariaOk = !maria.isEnabled() || maria.upsert(unlinked);
        if (maria.isEnabled() && !mariaOk) {
            logger.warn("[DualWrite] Falha ao desvincular no MariaDB: {}", uuid);
        }

        proxy.getScheduler().buildTask(plugin, () -> {
            if (mainframe.isEnabled()) {
                mainframe.unlink(uuid, nickname, ok -> {
                    if (!ok) {
                        logger.warn("[DualWrite] Falha ao desvincular no Mainframe legado: {}", uuid);
                    }
                });
            }
        }).schedule();

        return mariaOk || mainframe.isEnabled();
    }

    public CompletableFuture<MigrationResult> migrateAllFromLegacy() {
        if (!migrationRunning.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(new MigrationResult(0, 0, true));
        }

        CompletableFuture<MigrationResult> future = new CompletableFuture<>();
        proxy.getScheduler().buildTask(plugin, () -> {
            int success = 0;
            int failed = 0;
            try {
                if (!mainframe.isEnabled()) {
                    future.complete(new MigrationResult(0, 0, false));
                    return;
                }
                List<DiscordLink> links = mainframe.findAllLinked();
                for (DiscordLink link : links) {
                    if (maria.isEnabled()) {
                        if (maria.upsert(link)) {
                            success++;
                        } else {
                            failed++;
                        }
                    } else {
                        failed++;
                    }
                }
                future.complete(new MigrationResult(success, failed, true));
            } catch (Exception e) {
                logger.error("[Migrate] Erro na migracao em lote", e);
                future.complete(new MigrationResult(success, failed, false));
            } finally {
                migrationRunning.set(false);
            }
        }).schedule();
        return future;
    }

    public boolean isMigrationRunning() {
        return migrationRunning.get();
    }

    public MariaDbLinkRepository maria() {
        return maria;
    }

    public MainframeLinkRepository mainframe() {
        return mainframe;
    }

    private void backfillToMaria(DiscordLink link) {
        if (!maria.isEnabled() || link == null || !link.isLinked()) {
            return;
        }
        boolean ok = maria.upsert(link);
        if (ok) {
            logger.info("[DualWrite] Backfill automatico para MariaDB: {} <-> {}", link.getLatestNickname(), link.getDiscordId());
        } else {
            logger.warn("[DualWrite] Falha no backfill automatico para {}", link.getPlayerUuid());
        }
    }

    private void writeLegacyAsync(DiscordLink link) {
        proxy.getScheduler().buildTask(plugin, () -> {
            if (!mainframe.isEnabled()) {
                return;
            }
            mainframe.upsertLink(link, ok -> {
                if (!ok) {
                    logger.warn("[DualWrite] Falha ao gravar vinculo no Mainframe legado para {}", link.getPlayerUuid());
                }
            });
        }).schedule();
    }

    public record MigrationResult(int success, int failed, boolean started) {
    }
}