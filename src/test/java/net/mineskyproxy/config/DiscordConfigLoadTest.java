package net.mineskyproxy.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DiscordConfigLoadTest {

    @Test
    void loadsStaffAndLogsChannels(@TempDir Path tempDir) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/discord-config-sample.yml")) {
            assertNotNull(in, "discord-config-sample.yml deve existir em test resources");
            Files.copy(in, tempDir.resolve("config.yml"));
        }

        ProxyConfig config = new ProxyConfig(tempDir, LoggerFactory.getLogger("test"));
        config.load();

        DiscordSettings discord = config.getDiscordSettings();
        assertEquals("999888777", discord.getLogsChannelId());
        assertEquals("222", discord.getStaffChannelId());
    }
}