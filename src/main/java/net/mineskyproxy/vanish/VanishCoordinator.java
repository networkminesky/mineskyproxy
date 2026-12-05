package net.mineskyproxy.vanish;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.ChannelMessageSink;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import net.mineskyproxy.channel.ProxyChannel;
import net.mineskyproxy.managers.VanishManager;
import org.bson.Document;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

public final class VanishCoordinator {

    private final ProxyServer proxy;
    private final VanishManager vanishManager;
    private final VanishFrames frames;
    private final Logger logger;

    public VanishCoordinator(ProxyServer proxy, VanishManager vanishManager, String secret, Logger logger) {
        this.proxy = proxy;
        this.vanishManager = vanishManager;
        this.frames = new VanishFrames(secret);
        this.logger = logger;
        if (!frames.isActive() || frames.isDefaultSecret()) {
            logger.warn("[VANISH][WARN] shared-secret ausente ou igual a \"minesky-vanish-change-me\". Altere vanish.shared-secret no config.yml do MineSkyProxy e Network.SharedSecret no AnarchyVanish e no MineSkyVanish.");
        }
        logger.info("[VANISH] Segredo {}.", frames.isDefaultSecret() || !frames.isActive() ? "padrão/fallback" : "customizado");
    }

    public VanishManager manager() {
        return vanishManager;
    }

    public boolean accepts(byte[] payload, ServerConnection source) {
        if (source == null) {
            return false;
        }
        VanishFrames.Frame frame = frames.decode(payload);
        if (frame == null) {
            String sub = frames.peekSub(payload);
            if (sub != null && sub.startsWith("vanish-")) {
                logger.warn("[VANISH][WARN] {} rejeitou frame: malformado. {}.",
                        source.getServerInfo().getName(), frames.describe(payload));
            }
            return true;
        }
        if (frame.sub() == null || !frame.sub().startsWith("vanish-")) {
            return true;
        }
        String reason = frames.rejectFrame(frame);
        if (reason != null) {
            logger.warn("[VANISH][WARN] {} rejeitou {}: {}.", source.getServerInfo().getName(), frame.sub(), reason);
            return true;
        }
        String connected = source.getServerInfo().getName();
        if (frame.currentServer() != null && !frame.currentServer().isBlank()
                && !frame.currentServer().equalsIgnoreCase(connected)) {
            logger.info("[VANISH] ServerName do payload '{}' difere da conexão '{}'. A conexão do Velocity prevalece.",
                    frame.currentServer(), connected);
        }
        return switch (frame.sub()) {
            case VanishFrames.SUB_SYNC -> handleSync(frame, source);
            case VanishFrames.SUB_QUERY -> handleQuery(frame, source);
            case VanishFrames.SUB_HELLO -> handleHello(frame, source);
            default -> true;
        };
    }

    public void acceptMainframe(Document doc) {
        if (doc == null || !frames.isActive()) {
            return;
        }
        try {
            VanishFrames.Frame frame = new VanishFrames.Frame(
                    VanishFrames.SUB_SYNC,
                    UUID.fromString(doc.getString("uuid")),
                    doc.getBoolean("vanished", false),
                    doc.getString("origin"),
                    stringField(doc, "playerName"),
                    stringField(doc, "currentServer"),
                    stringField(doc, "epoch"),
                    doc.getString("nonce"),
                    doc.getString("hmac")
            );
            String reason = frames.rejectFrame(frame);
            if (reason != null) {
                logger.warn("[VANISH][WARN] Mainframe vanish-sync rejeitado: {}.", reason);
                return;
            }
            Optional<Player> player = proxy.getPlayer(frame.uuid());
            if (player.isEmpty()) {
                return;
            }
            Optional<ServerConnection> current = player.get().getCurrentServer();
            if (current.isEmpty()) {
                return;
            }
            applyFromBackend(frame.uuid(), frame.vanished(), current.get().getServerInfo().getName());
        } catch (Exception e) {
            logger.warn("[VANISH] Mainframe vanish-update inválido: {}", e.getMessage());
        }
    }

    public void onPreConnect(Player player, RegisteredServer destination) {
        if (player == null || destination == null || !frames.isActive()) {
            return;
        }
        if (destination.getPlayersConnected().isEmpty()) {
            logger.info("[VANISH] {} entra em {} vazio. vanish-apply espera o canal minesky:network (vanish-hello).",
                    player.getUsername(), destination.getServerInfo().getName());
            return;
        }
        deliverApply(destination, player.getUniqueId(), vanishManager.isVanished(player.getUniqueId()));
    }

    public void onConnected(Player player, RegisteredServer server) {
        if (player == null || server == null || !frames.isActive()) {
            return;
        }
        logger.info("[VANISH] ServerConnectedEvent de {} em {} não envia vanish-apply. O canal ainda não está registrado; o envio fica no ServerPostConnectEvent.",
                player.getUsername(), server.getServerInfo().getName());
    }

    public void onPostConnect(Player player, ServerConnection connection) {
        if (player == null || connection == null || !frames.isActive()) {
            return;
        }
        boolean vanished = vanishManager.isVanished(player.getUniqueId());
        deliverApply(connection, player.getUniqueId(), vanished);
        if (!vanished) {
            return;
        }
        deliver(connection, VanishFrames.SUB_SWITCH, player.getUniqueId(), true);
        connection.getPreviousServer().ifPresent(previous -> {
            if (!previous.getServerInfo().getName().equalsIgnoreCase(connection.getServerInfo().getName())) {
                deliver(previous, VanishFrames.SUB_SWITCH, player.getUniqueId(), true);
            }
        });
    }

    public void onDisconnect(Player player) {
        if (player == null || !frames.isActive() || !vanishManager.isVanished(player.getUniqueId())) {
            return;
        }
        for (RegisteredServer server : proxy.getAllServers()) {
            deliverApply(server, player.getUniqueId(), true);
        }
    }

    public Map<String, List<String>> onlineVanishedByServer() {
        Map<String, List<String>> grouped = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (UUID uuid : vanishManager.snapshot()) {
            Optional<Player> online = proxy.getPlayer(uuid);
            if (online.isEmpty()) {
                continue;
            }
            String server = online.get().getCurrentServer()
                    .map(connection -> connection.getServerInfo().getName())
                    .orElse("");
            if (server.isEmpty()) {
                continue;
            }
            grouped.computeIfAbsent(server, key -> new ArrayList<>()).add(online.get().getUsername());
        }
        for (List<String> names : grouped.values()) {
            names.sort(String.CASE_INSENSITIVE_ORDER);
        }
        return grouped;
    }

    public boolean toggle(Player player) {
        if (player == null || !frames.isActive()) {
            return false;
        }
        boolean vanished = !vanishManager.isVanished(player.getUniqueId());
        vanishManager.setVanished(player.getUniqueId(), vanished);
        String except = player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null);
        broadcast(player.getUniqueId(), vanished, null);
        if (except != null) {
            logger.info("[VANISH] {} {} via proxy no servidor {}.", player.getUsername(), vanished ? "entrou em vanish" : "saiu do vanish", except);
        }
        return vanished;
    }

    private boolean handleSync(VanishFrames.Frame frame, ServerConnection source) {
        if (!subjectIsOnSource(frame.uuid(), source)) {
            logger.warn("[VANISH] {} tentou alterar vanish de {} sem o jogador estar nesse servidor.",
                    source.getServerInfo().getName(), frame.uuid());
            return true;
        }
        applyFromBackend(frame.uuid(), frame.vanished(), source.getServerInfo().getName());
        return true;
    }

    private boolean handleQuery(VanishFrames.Frame frame, ServerConnection source) {
        if (!canRead(frame.uuid(), source)) {
            return true;
        }
        deliverApply(source, frame.uuid(), vanishManager.isVanished(frame.uuid()));
        return true;
    }

    private boolean handleHello(VanishFrames.Frame frame, ServerConnection source) {
        Set<UUID> sent = new HashSet<>();
        sendState(source, frame.uuid(), sent);
        for (UUID uuid : vanishManager.snapshot()) {
            sendState(source, uuid, sent);
        }
        for (Player online : source.getServer().getPlayersConnected()) {
            sendState(source, online.getUniqueId(), sent);
        }
        return true;
    }

    private void sendState(ServerConnection source, UUID uuid, Set<UUID> sent) {
        if (uuid == null || !sent.add(uuid)) {
            return;
        }
        deliverApply(source, uuid, vanishManager.isVanished(uuid));
    }

    private boolean canRead(UUID uuid, ServerConnection source) {
        if (source.getPlayer() != null && source.getPlayer().getUniqueId().equals(uuid)) {
            return true;
        }
        return subjectIsOnSource(uuid, source);
    }

    private void applyFromBackend(UUID uuid, boolean vanished, String originServer) {
        if (vanishManager.isVanished(uuid) == vanished) {
            return;
        }
        vanishManager.setVanished(uuid, vanished);
        logger.info("[VANISH] {} agora está {} (origem: {}).", uuid, vanished ? "invisível" : "visível", originServer);
        broadcast(uuid, vanished, originServer);
    }

    private void broadcast(UUID uuid, boolean vanished, String exceptServer) {
        for (RegisteredServer server : proxy.getAllServers()) {
            if (exceptServer != null && server.getServerInfo().getName().equalsIgnoreCase(exceptServer)) {
                continue;
            }
            deliverApply(server, uuid, vanished);
        }
    }

    private boolean subjectIsOnSource(UUID uuid, ServerConnection source) {
        Optional<Player> player = proxy.getPlayer(uuid);
        if (player.isEmpty()) {
            return false;
        }
        Optional<ServerConnection> current = player.get().getCurrentServer();
        return current.isPresent()
                && current.get().getServerInfo().getName().equalsIgnoreCase(source.getServerInfo().getName());
    }

    private void deliverApply(ChannelMessageSink target, UUID uuid, boolean vanished) {
        deliver(target, VanishFrames.SUB_APPLY, uuid, vanished);
    }

    private void deliver(ChannelMessageSink target, String sub, UUID uuid, boolean vanished) {
        if (target == null || uuid == null || !frames.isActive()) {
            return;
        }
        Presence presence = presence(uuid);
        String server = presence.server();
        if (server.isBlank() && target instanceof ServerConnection connection) {
            server = connection.getServerInfo().getName();
        }
        byte[] payload = frames.encode(sub, uuid, vanished, "proxy", presence.name(), server);
        if (payload == null) {
            logger.warn("[VANISH][WARN] {} não gerado para {} (segredo inativo).", sub, uuid);
            return;
        }
        boolean sent = target.sendPluginMessage(ProxyChannel.IDENTIFIER, payload);
        if (!sent) {
            logger.warn("[VANISH][WARN] {} não entregue ({} bytes, vanished={}). Nenhum jogador com o canal aberto nesse servidor.",
                    sub, payload.length, vanished);
        }
    }

    private Presence presence(UUID uuid) {
        Optional<Player> player = proxy.getPlayer(uuid);
        if (player.isEmpty()) {
            return new Presence("", "");
        }
        String server = player.get().getCurrentServer()
                .map(connection -> connection.getServerInfo().getName())
                .orElse("");
        return new Presence(player.get().getUsername(), server);
    }

    private record Presence(String name, String server) {
    }

    private static String stringField(Document doc, String key) {
        Object value = doc.get(key);
        return value == null ? "" : String.valueOf(value);
    }
}
