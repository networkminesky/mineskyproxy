package net.mineskyproxy.kick;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.mineskyproxy.channel.ProxyChannel;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * Recebe o canal interno {@code minesky:kick} de um backend
 * (MineSkyPunishments) e desconecta o jogador do proxy inteiro com a mesma
 * tela de kick.
 */
public final class KickSyncService {

    private final ProxyServer proxy;
    private final Logger logger;

    public KickSyncService(ProxyServer proxy, Logger logger) {
        this.proxy = proxy;
        this.logger = logger;
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!event.getIdentifier().equals(ProxyChannel.KICK_IDENTIFIER)) {
            return;
        }

        // Nada nesse canal deve ser encaminhado para o outro lado.
        event.setResult(PluginMessageEvent.ForwardResult.handled());

        // Anti-spoof: apenas servidores backend podem solicitar kicks.
        if (!(event.getSource() instanceof ServerConnection)) {
            if (event.getSource() instanceof Player player) {
                logger.debug("Bloqueada mensagem não autorizada no canal {} enviada por {}",
                        ProxyChannel.KICK_CHANNEL_NAME, player.getUsername());
            }
            return;
        }

        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(event.getData()))) {
            boolean hasUuid = in.readBoolean();
            UUID uuid = null;
            if (hasUuid) {
                long msb = in.readLong();
                long lsb = in.readLong();
                uuid = new UUID(msb, lsb);
            }
            String targetName = in.readUTF();
            String kickComponentJson = in.readUTF();

            handleKick(uuid, targetName, kickComponentJson);
        } catch (IOException | RuntimeException e) {
            logger.debug("Payload inválido recebido em {}: {}", ProxyChannel.KICK_CHANNEL_NAME, e.getMessage());
        }
    }

    private void handleKick(UUID uuid, String targetName, String kickComponentJson) {
        Optional<Player> target = Optional.empty();
        if (uuid != null) {
            target = proxy.getPlayer(uuid);
        }
        if (target.isEmpty() && targetName != null && !targetName.isBlank()) {
            target = proxy.getPlayer(targetName);
        }
        if (target.isEmpty()) {
            logger.debug("Kick ignorado: jogador '{}' não está online no proxy.", targetName);
            return;
        }

        Player player = target.get();
        Component reason = deserializeReason(kickComponentJson);
        player.disconnect(reason);
        logger.info("Jogador '{}' desconectado do proxy via {}.", player.getUsername(),
                ProxyChannel.KICK_CHANNEL_NAME);
    }

    private Component deserializeReason(String json) {
        if (json == null || json.isBlank()) {
            return Component.text("Você foi desconectado do servidor.", NamedTextColor.RED);
        }
        try {
            Component parsed = GsonComponentSerializer.gson().deserialize(json);
            if (parsed != null) {
                return parsed;
            }
        } catch (Exception ignored) {
            // JSON inválido: cai para texto simples abaixo.
        }
        return Component.text(json, NamedTextColor.RED);
    }
}
