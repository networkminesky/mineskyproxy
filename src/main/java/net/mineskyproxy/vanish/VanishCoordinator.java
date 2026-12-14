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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class VanishCoordinator {

    private static final long LOG_WINDOW_MS = 30_000L;
    /** Entradas por chunk de secret-snapshot; 32 * ~110 bytes fica bem abaixo de 8 KiB. */
    private static final int SNAPSHOT_CHUNK = 32;

    private final ProxyServer proxy;
    private final VanishManager vanishManager;
    private final VanishFrames frames;
    private final boolean debug;
    private final Logger logger;
    private final long proxyBootId;
    private final AtomicLong seq = new AtomicLong();
    /** serverName -> true se o backend fala v2 (default: assume v2 ate um hello v1 provar o contrario). */
    private final ConcurrentHashMap<String, Boolean> protocolV2 = new ConcurrentHashMap<>();
    /** "server|uuid" -> ultimo stateTs aceito vindo do backend (rejeita sync2 atrasado). */
    private final ConcurrentHashMap<String, Long> ingressStateTs = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, RateLimit> rateLimits = new ConcurrentHashMap<>();

    public VanishCoordinator(ProxyServer proxy, VanishManager vanishManager, String secret, boolean debug, Logger logger) {
        this.proxy = proxy;
        this.vanishManager = vanishManager;
        this.frames = new VanishFrames(secret);
        this.debug = debug;
        this.logger = logger;
        this.proxyBootId = newBootId();
        if (!frames.isActive() || frames.isDefaultSecret()) {
            logger.error("==========================================================");
            logger.error("  [VANISH][SEVERE] shared-secret ausente no config.yml da proxy");
            logger.error("  ou definido como o valor padrao \"{}\".", VanishFrames.DEFAULT_SECRET);
            logger.error("  Troque vanish.shared-secret aqui e Network.SharedSecret em");
            logger.error("  AnarchyVanish e MineSkyVanish. A rede continua ATIVA.");
            logger.error("==========================================================");
        }
        logger.info("[VANISH] Segredo {}; protocolo v2 (bootId={}); debug de pacotes {}. ",
                frames.isDefaultSecret() || !frames.isActive() ? "padrao/fallback" : "customizado",
                proxyBootId, debug ? "ATIVO" : "desligado");
    }

    private static long newBootId() {
        long id = UUID.randomUUID().getMostSignificantBits();
        return id == 0L ? System.nanoTime() : id;
    }

    public VanishManager manager() {
        return vanishManager;
    }

    public boolean accepts(byte[] payload, ServerConnection source) {
        if (source == null) {
            return false;
        }
        if (payload == null || payload.length == 0) {
            return true;
        }
        String sourceName = source.getServerInfo().getName();
        if (payload.length > VanishFrames.MAX_FRAME_BYTES) {
            warnLimited("oversize", "[VANISH][WARN] " + sourceName + " enviou frame de " + payload.length
                    + " bytes (limite " + VanishFrames.MAX_FRAME_BYTES + "). Descartado antes do parse.");
            return true;
        }
        String peeked = frames.peekSub(payload);
        if (peeked != null && VanishFrames.isV2Sub(peeked)) {
            VanishFrames.V2Frame frame = frames.decodeV2(payload);
            if (frame == null) {
                warnLimited("malformed2", "[VANISH][WARN] " + sourceName + " enviou frame v2 malformado. "
                        + frames.describe(payload) + ".");
                return true;
            }
            String reason = frames.rejectV2(frame);
            if (reason != null) {
                warnLimited("reject2:" + reason, "[VANISH][WARN] " + sourceName + " rejeitou "
                        + frame.sub() + ": " + reason + ".");
                return true;
            }
            return switch (frame.sub()) {
                case VanishFrames.SUB_SYNC2 -> handleSync2(frame, source);
                case VanishFrames.SUB_HELLO2 -> handleHello2(frame, source);
                default -> true;
            };
        }

        VanishFrames.Frame frame = frames.decode(payload);
        if (frame == null) {
            String sub = frames.peekSub(payload);
            if (sub != null && sub.startsWith("vanish-")) {
                warnLimited("malformed", "[VANISH][WARN] " + sourceName + " enviou frame malformado. "
                        + frames.describe(payload) + ".");
            }
            return true;
        }
        if (frame.sub() == null || !frame.sub().startsWith("vanish-")) {
            return true;
        }
        String reason = frames.rejectFrame(frame);
        if (reason != null) {
            warnLimited("reject:" + reason, "[VANISH][WARN] " + sourceName
                    + " rejeitou " + frame.sub() + ": " + reason + ".");
            return true;
        }
        String connected = source.getServerInfo().getName();
        if (frame.currentServer() != null && !frame.currentServer().isBlank()
                && !frame.currentServer().equalsIgnoreCase(connected)) {
            logDebug("[VANISH] '{}' reportou currentServer='{}' mas a conexao e '{}'.",
                    frame.playerName(), frame.currentServer(), connected);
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
                warnLimited("mainframe:" + reason, "[VANISH][WARN] Mainframe vanish-sync rejeitado: " + reason + ".");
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
            warnLimited("mainframe:invalid", "[VANISH][WARN] Mainframe vanish-sync invalido: " + e.getMessage());
        }
    }

    public void onPreConnect(Player player, RegisteredServer destination) {
        if (player == null || destination == null || !frames.isActive()) {
            return;
        }
        String destinationName = destination.getServerInfo().getName();
        if (destination.getPlayersConnected().isEmpty()) {
            logDebug("[VANISH] {} entra em {} vazio: sem carrier para o canal; o ServerPostConnect envia direto na conexao do jogador.",
                    player.getUsername(), destinationName);
            return;
        }
        UUID uuid = player.getUniqueId();
        boolean vanished = vanishManager.isVanished(uuid);
        if (speaksV2(destination)) {
            String presenceServer = presence(uuid).server();
            String origin = presenceServer.isBlank() ? destinationName : presenceServer;
            VanishFrames.Entry entry = entry(uuid, vanished, player.getUsername(), origin);
            deliverState(VanishFrames.SUB_APPLY2, destination, List.of(entry), destinationName);
        } else {
            deliver(VanishFrames.SUB_JOIN, destination, uuid, vanished, destinationName);
        }
    }

    public void onConnected(Player player, RegisteredServer server) {
        if (player == null || server == null || !frames.isActive()) {
            return;
        }
        logDebug("[VANISH] ServerConnectedEvent de {} em {}. O canal pode ainda nao estar registrado; o estado vai no ServerPostConnect.",
                player.getUsername(), server.getServerInfo().getName());
    }

    public void onPostConnect(Player player, ServerConnection connection) {
        if (player == null || connection == null || !frames.isActive()) {
            return;
        }
        UUID uuid = player.getUniqueId();
        boolean vanished = vanishManager.isVanished(uuid);
        String serverName = connection.getServerInfo().getName();
        if (speaksV2(connection)) {
            deliverState(VanishFrames.SUB_APPLY2, connection,
                    List.of(entry(uuid, vanished, player.getUsername(), serverName)), serverName);
        } else {
            deliver(VanishFrames.SUB_APPLY, connection, uuid, vanished, serverName);
        }
        if (!vanished) {
            return;
        }
        deliver(VanishFrames.SUB_SWITCH, connection, uuid, true, serverName);
        connection.getPreviousServer().ifPresent(previous -> {
            if (!previous.getServerInfo().getName().equalsIgnoreCase(serverName)) {
                deliver(VanishFrames.SUB_SWITCH, previous, uuid, true, previous.getServerInfo().getName());
            }
        });
    }

    /**
     * Nao envia estado de vanish: apenas remove a presenca remota das listas dos backends.
     * O estado permanece no proxy e sera reenviado no proximo apply2/snapshot2.
     */
    public void onDisconnect(Player player) {
        if (player == null || !frames.isActive()) {
            return;
        }
        UUID uuid = player.getUniqueId();
        ingressStateTs.keySet().removeIf(key -> key.endsWith("|" + uuid));
        for (RegisteredServer server : proxy.getAllServers()) {
            deliver(VanishFrames.SUB_PRESENCE, server, uuid, false, server.getServerInfo().getName());
        }
        logDebug("[VANISH] Presenca de {} removida dos backends; estado vanished={} preservado no proxy.",
                player.getUsername(), vanishManager.isVanished(uuid));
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
        String server = player.getCurrentServer()
                .map(connection -> connection.getServerInfo().getName())
                .orElse("");
        if (server.isBlank()) {
            warnLimited("toggle:noserver", "[VANISH][WARN] " + player.getUsername()
                    + " alternou vanish sem servidor atual; estado salvo no proxy, sem broadcast.");
        } else {
            publishState(player.getUniqueId(), vanished, server);
        }
        logger.info("[VANISH] {} {} via proxy no servidor {}.",
                player.getUsername(), vanished ? "entrou em vanish" : "saiu do vanish",
                server.isBlank() ? "desconhecido" : server);
        return vanished;
    }

    private boolean handleSync2(VanishFrames.V2Frame frame, ServerConnection source) {
        String server = source.getServerInfo().getName();
        protocolV2.put(server, Boolean.TRUE);
        for (VanishFrames.Entry entry : frame.entries()) {
            if (!subjectIsOnSource(entry.uuid(), source)) {
                warnLimited("sync2:" + server, "[VANISH] " + server + " tentou alterar vanish de "
                        + entry.uuid() + " sem o jogador estar nesse servidor.");
                continue;
            }
            if (isStaleIngress(server, entry)) {
                logDebug("[VANISH] sync2 de {} para {} descartado (stateTs antigo: {}).",
                        server, entry.uuid(), entry.stateTs());
                continue;
            }
            applyFromBackend(entry.uuid(), entry.vanished(), server);
        }
        return true;
    }

    /**
     * Hello v2: responde com snapshot2 paginado contendo SOMENTE jogadores vanished que estao
     * realmente conectados neste servidor.
     */
    private boolean handleHello2(VanishFrames.V2Frame frame, ServerConnection source) {
        String server = source.getServerInfo().getName();
        protocolV2.put(server, Boolean.TRUE);
        long now = System.currentTimeMillis();
        List<VanishFrames.Entry> entries = new ArrayList<>();
        Set<UUID> added = new HashSet<>();
        for (Player online : source.getServer().getPlayersConnected()) {
            UUID uuid = online.getUniqueId();
            if (!vanishManager.isVanished(uuid) || !added.add(uuid)) {
                continue;
            }
            entries.add(new VanishFrames.Entry(uuid, true, seq.incrementAndGet(), now, online.getUsername(), server));
        }
        UUID carrier = source.getPlayer() == null ? null : source.getPlayer().getUniqueId();
        if (carrier != null && vanishManager.isVanished(carrier) && isCarrierOfSource(carrier, source)
                && added.add(carrier)) {
            Player carrierPlayer = proxy.getPlayer(carrier).orElse(null);
            entries.add(new VanishFrames.Entry(carrier, true, seq.incrementAndGet(), now,
                    carrierPlayer == null ? "" : carrierPlayer.getUsername(), server));
        }
        sendSnapshot(source, entries);
        logDebug("[VANISH] hello2 de {} em {} respondido com {} entrada(s) em snapshot2.",
                frame.targetServer(), server, entries.size());
        return true;
    }

    private void sendSnapshot(ChannelMessageSink target, List<VanishFrames.Entry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        String server = describeTarget(target);
        int from = 0;
        while (from < entries.size()) {
            int to = Math.min(entries.size(), from + SNAPSHOT_CHUNK);
            List<VanishFrames.Entry> chunk = new ArrayList<>(entries.subList(from, to));
            byte[] payload = frames.encodeV2(VanishFrames.SUB_SNAPSHOT2, proxyBootId, server, chunk);
            while (payload == null && chunk.size() > 1) {
                chunk = new ArrayList<>(chunk.subList(0, chunk.size() / 2));
                payload = frames.encodeV2(VanishFrames.SUB_SNAPSHOT2, proxyBootId, server, chunk);
            }
            if (payload == null) {
                warnLimited("snapshot2:encode", "[VANISH][WARN] snapshot2 nao gerado para " + server
                        + " (frame acima de " + VanishFrames.MAX_FRAME_BYTES + " bytes).");
                return;
            }
            if (!target.sendPluginMessage(ProxyChannel.IDENTIFIER, payload)) {
                warnLimited("snapshot2:" + server, "[VANISH][WARN] snapshot2 nao entregue em " + server
                        + " (nenhum jogador com o canal aberto).");
                return;
            }
            logDebug("[VANISH] snapshot2 -> {} ({} entrada(s), {} bytes).",
                    server, chunk.size(), payload.length);
            from += chunk.size();
        }
    }

    private boolean handleSync(VanishFrames.Frame frame, ServerConnection source) {
        if (!subjectIsOnSource(frame.uuid(), source)) {
            warnLimited("sync:" + source.getServerInfo().getName(),
                    "[VANISH] " + source.getServerInfo().getName()
                            + " tentou alterar vanish de " + frame.uuid() + " sem o jogador estar nesse servidor.");
            return true;
        }
        applyFromBackend(frame.uuid(), frame.vanished(), source.getServerInfo().getName());
        return true;
    }

    private boolean handleQuery(VanishFrames.Frame frame, ServerConnection source) {
        if (!canRead(frame.uuid(), source)) {
            return true;
        }
        deliver(VanishFrames.SUB_APPLY, source, frame.uuid(),
                vanishManager.isVanished(frame.uuid()), source.getServerInfo().getName());
        return true;
    }

    /**
     * Hello v1 (backend antigo): rebaixa o servidor para v1 e responde com applies individuais.
     */
    private boolean handleHello(VanishFrames.Frame frame, ServerConnection source) {
        String server = source.getServerInfo().getName();
        protocolV2.put(server, Boolean.FALSE);
        Set<UUID> sent = new HashSet<>();
        for (Player online : source.getServer().getPlayersConnected()) {
            UUID uuid = online.getUniqueId();
            if (!vanishManager.isVanished(uuid)) {
                continue;
            }
            sendState(source, uuid, sent);
        }
        UUID carrier = frame.uuid();
        if (carrier != null && vanishManager.isVanished(carrier) && isCarrierOfSource(carrier, source)) {
            sendState(source, carrier, sent);
        }
        logDebug("[VANISH] hello v1 de {} em {} respondido com {} jogador(es) vanished.",
                frame.playerName(), server, sent.size());
        return true;
    }

    private void sendState(ServerConnection source, UUID uuid, Set<UUID> sent) {
        if (uuid == null || !sent.add(uuid)) {
            return;
        }
        deliver(VanishFrames.SUB_APPLY, source, uuid, vanishManager.isVanished(uuid),
                source.getServerInfo().getName());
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
        logger.info("[VANISH] {} agora esta {} (origem: {}).",
                uuid, vanished ? "invisivel" : "visivel", originServer);
        if (originServer == null || originServer.isBlank()) {
            warnLimited("publish:noserver", "[VANISH][WARN] estado de " + uuid
                    + " sem servidor de origem; nao foi publicado aos backends.");
            return;
        }
        publishState(uuid, vanished, originServer);
    }

    private void publishState(UUID uuid, boolean vanished, String authoritativeServer) {
        VanishFrames.Entry entry = entry(uuid, vanished, presence(uuid).name(), authoritativeServer);
        for (RegisteredServer server : proxy.getAllServers()) {
            if (speaksV2(server)) {
                deliverState(VanishFrames.SUB_APPLY2, server, List.of(entry), authoritativeServer);
            } else {
                deliver(VanishFrames.SUB_APPLY, server, uuid, vanished, authoritativeServer);
            }
        }
    }

    private VanishFrames.Entry entry(UUID uuid, boolean vanished, String playerName, String originServer) {
        return new VanishFrames.Entry(uuid, vanished, seq.incrementAndGet(),
                System.currentTimeMillis(), playerName, originServer);
    }

    private boolean isStaleIngress(String server, VanishFrames.Entry entry) {
        String key = server + '|' + entry.uuid();
        final boolean[] stale = {false};
        ingressStateTs.compute(key, (ignored, previous) -> {
            if (previous != null && entry.stateTs() < previous) {
                stale[0] = true;
                return previous;
            }
            return entry.stateTs();
        });
        return stale[0];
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

    private boolean isCarrierOfSource(UUID carrier, ServerConnection source) {
        Player connectionPlayer = source.getPlayer();
        if (connectionPlayer != null && carrier.equals(connectionPlayer.getUniqueId())) {
            return true;
        }
        return subjectIsOnSource(carrier, source);
    }

    private boolean speaksV2(ChannelMessageSink target) {
        return protocolV2.getOrDefault(describeTarget(target), Boolean.TRUE);
    }

    private boolean deliverState(String sub, ChannelMessageSink target, List<VanishFrames.Entry> entries, String targetServer) {
        if (target == null || entries == null || entries.isEmpty() || !frames.isActive()) {
            return false;
        }
        byte[] payload = frames.encodeV2(sub, proxyBootId, targetServer, entries);
        if (payload == null) {
            warnLimited("encode2:" + sub, "[VANISH][WARN] " + sub + " nao gerado para "
                    + describeTarget(target) + " (segredo inativo ou frame acima do limite).");
            return false;
        }
        if (!target.sendPluginMessage(ProxyChannel.IDENTIFIER, payload)) {
            warnLimited("deliver2:" + sub + ":" + describeTarget(target),
                    "[VANISH][WARN] " + sub + " nao entregue em " + describeTarget(target)
                            + " (nenhum jogador com o canal aberto nesse servidor).");
            return false;
        }
        logDebug("[VANISH] {} -> {} ({} entrada(s), target={}, {} bytes).",
                sub, describeTarget(target), entries.size(), targetServer, payload.length);
        return true;
    }

    private void deliver(String sub, ChannelMessageSink target, UUID uuid, boolean vanished, String forcedServer) {
        if (target == null || uuid == null || !frames.isActive()) {
            return;
        }
        Presence presence = presence(uuid);
        String server = forcedServer != null && !forcedServer.isBlank() ? forcedServer : presence.server();
        if (server.isBlank() && target instanceof ServerConnection connection) {
            server = connection.getServerInfo().getName();
        }
        byte[] payload = frames.encode(sub, uuid, vanished, "proxy", presence.name(), server);
        if (payload == null) {
            warnLimited("encode", "[VANISH][WARN] " + sub + " nao gerado para " + uuid + " (segredo inativo).");
            return;
        }
        if (!target.sendPluginMessage(ProxyChannel.IDENTIFIER, payload)) {
            if (VanishFrames.SUB_PRESENCE.equals(sub)) {
                logDebug("[VANISH] {} nao entregue em {} (servidor sem jogadores com o canal aberto).",
                        sub, describeTarget(target));
            } else {
                warnLimited("deliver:" + sub + ":" + describeTarget(target),
                        "[VANISH][WARN] " + sub + " nao entregue em " + describeTarget(target)
                                + " (nenhum jogador com o canal aberto nesse servidor).");
            }
            return;
        }
        logDebug("[VANISH] {} -> {} (uuid={}, vanished={}, {} bytes).",
                sub, describeTarget(target), uuid, vanished, payload.length);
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

    private void logDebug(String format, Object... args) {
        if (debug) {
            logger.info(format, args);
        }
    }

    private void warnLimited(String key, String message) {
        RateLimit limit = rateLimits.computeIfAbsent(key, ignored -> new RateLimit(LOG_WINDOW_MS));
        if (!limit.tryAcquire(System.currentTimeMillis())) {
            return;
        }
        long suppressed = limit.takeSuppressed();
        String suffix = suppressed > 0
                ? " (mais " + suppressed + " repeticao(oes) suprimida(s) nos ultimos " + (LOG_WINDOW_MS / 1000L) + "s)"
                : "";
        logger.warn(message + suffix);
    }

    private static String describeTarget(ChannelMessageSink target) {
        if (target instanceof ServerConnection connection) {
            return connection.getServerInfo().getName();
        }
        if (target instanceof RegisteredServer server) {
            return server.getServerInfo().getName();
        }
        return String.valueOf(target);
    }

    private record Presence(String name, String server) {
    }

    private static final class RateLimit {
        private final long windowMs;
        private long nextAt;
        private long suppressed;

        private RateLimit(long windowMs) {
            this.windowMs = windowMs;
        }

        private synchronized boolean tryAcquire(long now) {
            if (now < nextAt) {
                suppressed++;
                return false;
            }
            nextAt = now + windowMs;
            return true;
        }

        private synchronized long takeSuppressed() {
            long value = suppressed;
            suppressed = 0;
            return value;
        }
    }

    private static String stringField(Document doc, String key) {
        Object value = doc.get(key);
        return value == null ? "" : String.valueOf(value);
    }
}