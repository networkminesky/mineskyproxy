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
import org.slf4j.Logger;

import java.util.Optional;

public class PluginMessageListener {

    private final ProxyServer proxy;
    private final Logger logger;

    public PluginMessageListener(ProxyServer proxy, Logger logger) {
        this.proxy = proxy;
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

            if (subChannel.equals(ProxyChannel.MSG_PLAYER_COUNT)) {
                handlePlayerCount(serverConnection, in.readUTF());
            } else {
                logger.warn("Sub-canal desconhecido recebido em minesky:network: {}", subChannel);
            }
        } catch (Exception e) {
            logger.error("Erro ao processar PluginMessage em minesky:network", e);
        }
    }

    private void handlePlayerCount(ServerConnection serverConnection, String serverName) {
        int count = "ALL".equalsIgnoreCase(serverName)
                ? proxy.getPlayerCount()
                : proxy.getServer(serverName).map(s -> s.getPlayersConnected().size()).orElse(0);

        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF(ProxyChannel.MSG_PLAYER_COUNT);
        out.writeUTF(serverName);
        out.writeInt(count);

        serverConnection.sendPluginMessage(ProxyChannel.IDENTIFIER, out.toByteArray());
    }
}