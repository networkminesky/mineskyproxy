package net.mineskyproxy.database;

import net.mineskyproxy.config.DatabaseSettings;
import net.mineskyproxy.discord.model.DiscordLink;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Stub da API Mainframe para validar o fluxo de dual-write sem MongoClient real.
 */
class MainframeLinkRepositoryTest {

    @Test
    void connectSkipsWhenMainframeApiUnavailable() {
        MainframeLinkRepository repository = new MainframeLinkRepository(LoggerFactory.getLogger("test"));
        DatabaseSettings settings = new DatabaseSettings(
                false, "127.0.0.1", 3306, "minesky", "u", "p", 5,
                true
        );

        repository.connect(settings);
        assertFalse(repository.isEnabled());
        assertTrue(repository.findAllLinked().isEmpty());
    }

    @Test
    void stubbedMainframeStoreSupportsDualWriteSemantics() {
        StubMainframeStore stub = new StubMainframeStore();
        UUID uuid = UUID.randomUUID();
        DiscordLink link = new DiscordLink(uuid, "player", "777", "tag", "v");

        stub.upsertLink(link, ok -> assertTrue(ok));
        Optional<DiscordLink> found = stub.findByUuid(uuid);
        assertTrue(found.isPresent());
        assertEquals("777", found.get().getDiscordId());

        stub.unlink(uuid, "player", ok -> assertTrue(ok));
        DiscordLink unlinked = stub.findByUuid(uuid).orElseThrow();
        assertFalse(unlinked.isLinked());
    }

    static final class StubMainframeStore {
        private final Map<UUID, DiscordLink> store = new ConcurrentHashMap<>();

        void upsertLink(DiscordLink link, Consumer<Boolean> onComplete) {
            store.put(link.getPlayerUuid(), link);
            onComplete.accept(true);
        }

        void unlink(UUID uuid, String nickname, Consumer<Boolean> onComplete) {
            DiscordLink current = store.get(uuid);
            if (current != null) {
                store.put(uuid, current.unlinkedCopy());
            }
            onComplete.accept(true);
        }

        Optional<DiscordLink> findByUuid(UUID uuid) {
            return Optional.ofNullable(store.get(uuid));
        }

        List<DiscordLink> findAllLinked() {
            List<DiscordLink> linked = new ArrayList<>();
            for (DiscordLink link : store.values()) {
                if (link.isLinked()) {
                    linked.add(link);
                }
            }
            return linked;
        }
    }
}