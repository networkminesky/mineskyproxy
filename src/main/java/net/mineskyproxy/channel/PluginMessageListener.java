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
import org.slf4j.Logger;

import java.util.Optional;
import java.util.UUID;

public class PluginMessageListener {

    private final ProxyServer proxy;
    private final VanishManager vanishManager;
    private final Logger logger;

    public PluginMessageListener(ProxyServer proxy, VanishManager vanishManager, Logger logger) {
        this.proxy = proxy;
        this.vanishManager = vanishManager;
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

        try {
            ByteArrayDataInput in = ByteStreams.newDataInput(event.getData());
            String subChannel = in.readUTF();

            switch (subChannel) {
                case ProxyChannel.MSG_CONNECT -> handleConnect(serverConnection.getPlayer(), in.readUTF());
                case ProxyChannel.MSG_PLAYER_COUNT -> handlePlayerCount(serverConnection, in.readUTF());
                case ProxyChannel.SUB_VANISH_UPDATE -> handleVanish(serverConnection.getPlayer(), in.readBoolean());
                default -> logger.warn("Sub-canal desconhecido recebido em minesky:proxy: {}", subChannel);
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

    private void handleVanish(Player player, boolean vanished) {
        try {
            UUID uuid = player.getUniqueId();
            vanishManager.setVanished(uuid, vanished);
            logger.debug("[VANISH] Atualizado status de vanish para {}: {}", uuid, vanished);
        } catch (IllegalArgumentException ex) {
            logger.warn("[VANISH] UUID inválido recebido em vanish-update: {}", player.getUniqueId().toString());
        }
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