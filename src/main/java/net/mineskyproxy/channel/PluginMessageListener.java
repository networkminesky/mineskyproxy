package net.mineskyproxy.channel;

import com.google.common.io.ByteArrayDataInput;
import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.mineskyproxy.managers.VanishManager;
import net.mineskyproxy.vanish.VanishCoordinator;
import net.mineskyproxy.vanish.VanishFrames;
import org.slf4j.Logger;

import java.util.Optional;

public class PluginMessageListener {

    private final ProxyServer proxy;
    private final VanishManager vanishManager;
    private final VanishCoordinator vanishCoordinator;
    private final Logger logger;

    public PluginMessageListener(ProxyServer proxy, VanishManager vanishManager, VanishCoordinator vanishCoordinator, Logger logger) {
        this.proxy = proxy;
        this.vanishManager = vanishManager;
        this.vanishCoordinator = vanishCoordinator;
        this.logger = logger;
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!event.getIdentifier().equals(ProxyChannel.IDENTIFIER)) {
            return;
        }

        event.setResult(PluginMessageEvent.ForwardResult.handled());

        if (!(event.getSource() instanceof ServerConnection serverConnection)) {
            return;
        }

        if (event.getData().length > VanishFrames.MAX_FRAME_BYTES) {
            logger.warn("[VANISH][WARN] {} enviou frame de {} bytes (limite {}). Descartado antes do parse.",
                    serverConnection.getServerInfo().getName(), event.getData().length, VanishFrames.MAX_FRAME_BYTES);
            return;
        }

        try {
            ByteArrayDataInput in = ByteStreams.newDataInput(event.getData());
            String subChannel = in.readUTF();

            switch (subChannel) {
                case ProxyChannel.MSG_CONNECT -> handleConnect(serverConnection.getPlayer(), in.readUTF());
                case ProxyChannel.MSG_PLAYER_COUNT -> handlePlayerCount(serverConnection, in.readUTF());
                case VanishFrames.SUB_SYNC, VanishFrames.SUB_QUERY, VanishFrames.SUB_HELLO,
                     VanishFrames.SUB_SYNC2, VanishFrames.SUB_HELLO2 -> {
                    if (vanishCoordinator != null) {
                        vanishCoordinator.accepts(event.getData(), serverConnection);
                    }
                }
                case ProxyChannel.SUB_VANISH_UPDATE ->
                        logger.warn("[VANISH] vanish-update sem HMAC ignorado. Atualize AnarchyVanish e MineSkyVanish.");
                default -> logger.warn("Sub-canal desconhecido recebido em minesky:network: {}", subChannel);
            }
        } catch (Exception e) {
            logger.error("Erro ao processar PluginMessage em minesky:network", e);
        }
    }

    private void handleConnect(Player player, String targetServer) {
        Optional<RegisteredServer> serverOpt = proxy.getServer(targetServer);
        if (serverOpt.isEmpty()) {
            logger.warn("Servidor '{}' não encontrado no proxy ao tentar conectar {}.", targetServer, player.getUsername());
            player.sendMessage(Component.text("Servidor '" + targetServer + "' indisponível no momento.", NamedTextColor.RED));
            return;
        }

        player.createConnectionRequest(serverOpt.get()).connect().thenAccept(result -> {
            if (!result.isSuccessful()) {
                Component reason = result.getReasonComponent()
                        .orElse(Component.text("Não foi possível conectar ao servidor " + targetServer + ".", NamedTextColor.RED));
                player.sendMessage(reason);
            }
        });
    }

    private void handlePlayerCount(ServerConnection serverConnection, String serverName) {
        int count;
        if ("ALL".equalsIgnoreCase(serverName)) {
            count = (int) proxy.getAllPlayers().stream()
                    .filter(p -> vanishManager == null || !vanishManager.isVanished(p.getUniqueId()))
                    .count();
        } else {
            count = proxy.getServer(serverName)
                    .map(s -> (int) s.getPlayersConnected().stream()
                            .filter(p -> vanishManager == null || !vanishManager.isVanished(p.getUniqueId()))
                            .count())
                    .orElse(0);
        }

        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF(ProxyChannel.MSG_PLAYER_COUNT);
        out.writeUTF(serverName);
        out.writeInt(count);

        serverConnection.sendPluginMessage(ProxyChannel.IDENTIFIER, out.toByteArray());
    }
}