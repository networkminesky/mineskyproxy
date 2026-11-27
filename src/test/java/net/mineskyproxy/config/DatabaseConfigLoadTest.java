package net.mineskyproxy.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseConfigLoadTest {

    @Test
    void loadsMainframeLegacyEnabledOnlyWithoutConnectionUri(@TempDir Path tempDir) throws IOException {
        String yaml = """
                event-server: eventos
                survival-server: survival
                fallback-hub: hub
                database:
                  mariadb:
                    enabled: false
                  mainframe-legacy:
                    enabled: true
                discord:
                  enabled: false
                messages:
                  prefix: test
                """;
        Files.writeString(tempDir.resolve("config.yml"), yaml);

        ProxyConfig config = new ProxyConfig(tempDir, LoggerFactory.getLogger("test"));
        config.load();

        DatabaseSettings database = config.getDatabaseSettings();
        assertTrue(database.isMainframeEnabled());
        assertFalse(database.isMariaEnabled());
    }
}