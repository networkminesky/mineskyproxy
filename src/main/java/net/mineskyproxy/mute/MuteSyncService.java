package net.mineskyproxy.mute;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.mineskyproxy.channel.ProxyChannel;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sincroniza o estado de mute do backend ({@code minesky:mute}) e mantém um
 * cache em memória por UUID.
 */
public final class MuteSyncService {

    private static final long PERMANENT = MuteEntry.PERMANENT;

    private final Map<UUID, MuteEntry> cache = new ConcurrentHashMap<>();
    private final Logger logger;

    public MuteSyncService(Logger logger) {
        this.logger = logger;
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!event.getIdentifier().equals(ProxyChannel.MUTE_IDENTIFIER)) {
            return;
        }

        // Nada nesse canal deve ser encaminhado para o outro lado.
        event.setResult(PluginMessageEvent.ForwardResult.handled());

        // Anti-spoof: apenas servidores backend podem informar o estado de mute.
        if (!(event.getSource() instanceof ServerConnection)) {
            if (event.getSource() instanceof Player player) {
                logger.debug("Bloqueada mensagem não autorizada no canal {} enviada por {}",
                        ProxyChannel.MUTE_CHANNEL_NAME, player.getUsername());
            }
            return;
        }

        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(event.getData()))) {
            long msb = in.readLong();
            long lsb = in.readLong();
            boolean muted = in.readBoolean();
            long expiresAtMillis = in.readLong();
            String reason = in.readUTF();
            String staff = in.readUTF();

            apply(new UUID(msb, lsb), muted, expiresAtMillis, reason, staff);
        } catch (IOException | RuntimeException e) {
            logger.debug("Payload inválido recebido em {}: {}", ProxyChannel.MUTE_CHANNEL_NAME, e.getMessage());
        }
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        cache.remove(event.getPlayer().getUniqueId());
    }

    public void apply(UUID uuid, boolean muted, long expiresAtMillis, String reason, String staff) {
        if (uuid == null) {
            return;
        }
        if (!muted || (expiresAtMillis > 0 && System.currentTimeMillis() >= expiresAtMillis)) {
            cache.remove(uuid);
            return;
        }
        cache.put(uuid, new MuteEntry(true, expiresAtMillis, reason, staff));
    }

    /**
     * Retorna o mute ativo do jogador, removendo a entrada caso tenha expirado.
     */
    public MuteEntry getActiveMute(UUID uuid) {
        if (uuid == null) {
            return null;
        }
        MuteEntry entry = cache.get(uuid);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired(System.currentTimeMillis())) {
            cache.remove(uuid, entry);
            return null;
        }
        return entry;
    }

    public boolean isMuted(UUID uuid) {
        return getActiveMute(uuid) != null;
    }

    public void remove(UUID uuid) {
        if (uuid != null) {
            cache.remove(uuid);
        }
    }

    public static Component formatMuteMessage(MuteEntry entry) {
        Component message = Component.text("Você está silenciado e não pode enviar mensagens privadas.", NamedTextColor.RED);

        if (!entry.reason().isBlank()) {
            message = message.append(Component.newline())
                    .append(Component.text("Motivo: ", NamedTextColor.GRAY))
                    .append(Component.text(entry.reason(), NamedTextColor.WHITE));
        }

        String duration = entry.expiresAtMillis() > 0
                ? formatRemaining(entry.expiresAtMillis() - System.currentTimeMillis())
                : "permanente";

        return message.append(Component.newline())
                .append(Component.text("Tempo restante: ", NamedTextColor.GRAY))
                .append(Component.text(duration, NamedTextColor.WHITE));
    }

    public static String formatRemaining(long remainingMillis) {
        if (remainingMillis <= 0) {
            return "0s";
        }
        long totalSeconds = remainingMillis / 1000L;
        long days = totalSeconds / 86400L;
        long hours = (totalSeconds % 86400L) / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;

        StringBuilder sb = new StringBuilder();
        if (days > 0) sb.append(days).append('d');
        if (hours > 0) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(hours).append('h');
        }
        if (minutes > 0) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(minutes).append('m');
        }
        if (seconds > 0 || sb.length() == 0) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(seconds).append('s');
        }
        return sb.toString();
    }
}
