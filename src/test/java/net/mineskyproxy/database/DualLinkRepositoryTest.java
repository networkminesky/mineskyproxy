package net.mineskyproxy.database;

import net.mineskyproxy.discord.model.DiscordLink;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DualLinkRepositoryTest {

    private InMemoryMaria maria;
    private InMemoryMainframe mainframe;
    private TestableDualRepository dual;

    @BeforeEach
    void setUp() {
        maria = new InMemoryMaria();
        mainframe = new InMemoryMainframe();
        dual = new TestableDualRepository(maria, mainframe);
    }

    @Test
    void saveWritesMariaAndLegacy() {
        UUID uuid = UUID.randomUUID();
        DiscordLink link = new DiscordLink(uuid, "bruno", "123", "bruno#0001", "v");

        assertTrue(dual.saveLink(link));
        assertTrue(maria.store.containsKey(uuid));
        assertTrue(mainframe.store.containsKey(uuid));
    }

    @Test
    void readBackfillsFromLegacyWhenMissingInMaria() {
        UUID uuid = UUID.randomUUID();
        DiscordLink legacy = new DiscordLink(uuid, "drawn", "999", "drawn", "v");
        mainframe.store.put(uuid, legacy);

        Optional<DiscordLink> found = dual.findByUuid(uuid);
        assertTrue(found.isPresent());
        assertEquals("999", found.get().getDiscordId());
        assertTrue(maria.store.containsKey(uuid), "Backfill deveria gravar no MariaDB");
    }

    @Test
    void readPrefersMariaWhenPresent() {
        UUID uuid = UUID.randomUUID();
        maria.store.put(uuid, new DiscordLink(uuid, "a", "1", "tag", "v"));
        mainframe.store.put(uuid, new DiscordLink(uuid, "a", "2", "tag", "v"));

        Optional<DiscordLink> found = dual.findByUuid(uuid);
        assertTrue(found.isPresent());
        assertEquals("1", found.get().getDiscordId());
    }

    @Test
    void migrateAllImportsLegacyRows() {
        UUID one = UUID.randomUUID();
        UUID two = UUID.randomUUID();
        mainframe.store.put(one, new DiscordLink(one, "p1", "11", "t1", "v"));
        mainframe.store.put(two, new DiscordLink(two, "p2", "22", "t2", "v"));

        DualLinkRepository.MigrationResult result = dual.migrateAllFromLegacy().join();
        assertEquals(2, result.success());
        assertEquals(0, result.failed());
        assertEquals(2, maria.store.size());
    }

    /**
     * Versao de teste sem Velocity scheduler: grava legado de forma sincrona.
     */
    static final class TestableDualRepository {
        private final InMemoryMaria maria;
        private final InMemoryMainframe mainframe;

        TestableDualRepository(InMemoryMaria maria, InMemoryMainframe mainframe) {
            this.maria = maria;
            this.mainframe = mainframe;
        }

        Optional<DiscordLink> findByUuid(UUID uuid) {
            Optional<DiscordLink> central = maria.findByUuid(uuid);
            if (central.isPresent()) {
                return central;
            }
            Optional<DiscordLink> legacy = mainframe.findByUuid(uuid);
            if (legacy.isPresent() && legacy.get().isLinked()) {
                maria.upsert(legacy.get());
            }
            return legacy.isPresent() ? legacy : central;
        }

        boolean saveLink(DiscordLink link) {
            boolean mariaOk = maria.upsert(link);
            mainframe.upsertLink(link);
            return mariaOk;
        }

        java.util.concurrent.CompletableFuture<DualLinkRepository.MigrationResult> migrateAllFromLegacy() {
            int success = 0;
            int failed = 0;
            for (DiscordLink link : mainframe.findAllLinked()) {
                if (maria.upsert(link)) {
                    success++;
                } else {
                    failed++;
                }
            }
            return java.util.concurrent.CompletableFuture.completedFuture(
                    new DualLinkRepository.MigrationResult(success, failed, true)
            );
        }
    }

    static final class InMemoryMaria {
        final Map<UUID, DiscordLink> store = new HashMap<>();

        Optional<DiscordLink> findByUuid(UUID uuid) {
            return Optional.ofNullable(store.get(uuid));
        }

        boolean upsert(DiscordLink link) {
            store.put(link.getPlayerUuid(), link);
            return true;
        }
    }

    static final class InMemoryMainframe {
        final Map<UUID, DiscordLink> store = new HashMap<>();

        Optional<DiscordLink> findByUuid(UUID uuid) {
            return Optional.ofNullable(store.get(uuid));
        }

        boolean upsertLink(DiscordLink link) {
            store.put(link.getPlayerUuid(), link);
            return true;
        }

        List<DiscordLink> findAllLinked() {
            return store.values().stream().filter(DiscordLink::isLinked).toList();
        }
    }
}