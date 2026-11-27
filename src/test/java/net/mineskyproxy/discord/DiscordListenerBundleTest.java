package net.mineskyproxy.discord;

import net.dv8tion.jda.api.hooks.EventListener;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.config.ProxyConfig;
import net.mineskyproxy.database.DualLinkRepository;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DiscordListenerBundleTest {

    @Test
    void exposesExactlyFourListeners() {
        DiscordService service = new DiscordService(
                null,
                null,
                new ProxyConfig(java.nio.file.Path.of("."), LoggerFactory.getLogger("test")),
                null,
                LoggerFactory.getLogger("test")
        );
        DiscordListenerBundle bundle = new DiscordListenerBundle(service);
        EventListener[] listeners = bundle.asArray();
        assertEquals(4, listeners.length);
    }
}