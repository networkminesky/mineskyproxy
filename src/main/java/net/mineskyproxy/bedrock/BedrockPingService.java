package net.mineskyproxy.bedrock;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.channel.ProxyChannel;
import org.slf4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Coleta o ping real (RakNet) dos jogadores Bedrock via Geyser e envia,
 * em lote por servidor backend, pelo canal {@code minesky:bedrockping}.
 */
public final class BedrockPingService {

    private static final Duration PERIOD = Duration.ofSeconds(2);
    private static final Duration POST_CONNECT_DELAY = Duration.ofSeconds(1);

    private final Object plugin;
    private final ProxyServer proxy;
    private final Logger logger;
    private final BedrockPingSource pingSource;
    private ScheduledTask periodicTask;
    private volatile boolean active;

    public BedrockPingService(Object plugin, ProxyServer proxy, Logger logger) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.logger = logger;
        this.pingSource = createPingSource();
    }

    private BedrockPingSource createPingSource() {
        if (!MineSkyProxy.GEYSER_AVAILABLE) {
            logger.info("Geyser API não disponível; envio de ping Bedrock desabilitado.");
            return null;
        }
        try {
            return new GeyserPingSource();
        } catch (Throwable t) {
            logger.warn("Falha ao inicializar a API do Geyser; ping Bedrock desabilitado: {}", t.getMessage());
            return null;
        }
    }

    public void start() {
        if (active) {
            return;
        }
        active = true;
        periodicTask = proxy.getScheduler().buildTask(plugin, this::sendAll)
                .repeat(PERIOD)
                .schedule();
    }

    public void shutdown() {
        active = false;
        if (periodicTask != null) {
            periodicTask.cancel();
            periodicTask = null;
        }
    }

    @Subscribe
    public void onServerPostConnect(ServerPostConnectEvent event) {
        if (!active || pingSource == null) {
            return;
        }
        Player player = event.getPlayer();
        proxy.getScheduler().buildTask(plugin, () -> {
            if (!active) {
                return;
            }
            player.getCurrentServer().ifPresent(connection -> sendForServer(connection.getServer()));
        }).delay(POST_CONNECT_DELAY).schedule();
    }

    /**
     * Bloqueia qualquer mensagem recebida nesse canal (clientes/jogadores ou
     * backends) de ser encaminhada: apenas o proxy emite dados aqui.
     */
    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!event.getIdentifier().equals(ProxyChannel.BEDROCK_PING_IDENTIFIER)) {
            return;
        }
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (event.getSource() instanceof Player player) {
            logger.debug("Bloqueada mensagem não autorizada no canal {} enviada por {}",
                    ProxyChannel.BEDROCK_PING_CHANNEL_NAME, player.getUsername());
        }
    }

    private void sendAll() {
        if (!active || pingSource == null) {
            return;
        }
        for (RegisteredServer server : proxy.getAllServers()) {
            if (server.getPlayersConnected().isEmpty()) {
                continue;
            }
            sendForServer(server);
        }
    }

    private void sendForServer(RegisteredServer server) {
        if (!active || pingSource == null) {
            return;
        }
        List<BedrockPingEntry> entries = new ArrayList<>();
        for (Player player : server.getPlayersConnected()) {
            UUID uuid = player.getUniqueId();
            int ping;
            try {
                ping = pingSource.ping(uuid);
            } catch (Throwable ignored) {
                continue;
            }
            if (ping > 0) {
                entries.add(new BedrockPingEntry(uuid, ping));
            }
        }
        if (entries.isEmpty()) {
            return;
        }

        byte[] payload;
        try {
            payload = encode(entries);
        } catch (IOException e) {
            logger.warn("Falha ao montar payload de ping Bedrock para {}: {}",
                    server.getServerInfo().getName(), e.getMessage());
            return;
        }

        try {
            server.sendPluginMessage(ProxyChannel.BEDROCK_PING_IDENTIFIER, payload);
        } catch (Throwable t) {
            logger.debug("Não foi possível enviar ping Bedrock para {}: {}",
                    server.getServerInfo().getName(), t.getMessage());
        }
    }

    private static byte[] encode(List<BedrockPingEntry> entries) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(4 + entries.size() * 20);
        try (DataOutputStream out = new DataOutputStream(buffer)) {
            out.writeInt(entries.size());
            for (BedrockPingEntry entry : entries) {
                out.writeLong(entry.uuid().getMostSignificantBits());
                out.writeLong(entry.uuid().getLeastSignificantBits());
                out.writeInt(entry.ping());
            }
        }
        return buffer.toByteArray();
    }

    private record BedrockPingEntry(UUID uuid, int ping) {}
}
