package net.mineskyproxy.vanish;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Protocolo de vanish de rede.
 *
 * <p>v1 continua aceito para rollback/backends antigos (sync/query/hello/apply/switch/join/presence).
 * v2 (sync2/apply2/hello2/snapshot2) carrega {@code version}, {@code proxyBootId}, {@code seq} e
 * {@code stateTs} por entrada, permitindo ordenacao e snapshot em lote.</p>
 *
 * <p>Regras de seguranca: nenhum frame acima de {@link #MAX_FRAME_BYTES} e decodificado, {@code Mac}
 * e reutilizado via ThreadLocal, e a tabela de nonces do v1 tem cap + limpeza periodica (nunca
 * varredura O(n) por frame).</p>
 */
public final class VanishFrames {

    public static final String CHANNEL = "minesky:network";

    // v1: estado e controle
    public static final String SUB_SYNC = "vanish-sync";
    public static final String SUB_APPLY = "vanish-apply";
    public static final String SUB_QUERY = "vanish-query";
    public static final String SUB_HELLO = "vanish-hello";
    public static final String SUB_SWITCH = "vanish-switch";
    /** Proxy -> backend no ServerPreConnect: estado a aplicar quando o jogador entrar. */
    public static final String SUB_JOIN = "vanish-join";
    /** Proxy -> backends no DisconnectEvent: remove a presenca remota sem alterar o estado. */
    public static final String SUB_PRESENCE = "vanish-presence";

    // v2: estado ordenado + snapshot
    public static final String SUB_SYNC2 = "vanish-sync2";
    public static final String SUB_APPLY2 = "vanish-apply2";
    public static final String SUB_HELLO2 = "vanish-hello2";
    public static final String SUB_SNAPSHOT2 = "vanish-snapshot2";

    public static final int VERSION2 = 2;

    public static final String DEFAULT_SECRET = "minesky-vanish-change-me";

    /** Limite duro de qualquer frame aceito (validado antes de qualquer readUTF/alocacao). */
    public static final int MAX_FRAME_BYTES = 8192;
    /** Maximo de entradas por frame v2 (snapshot e paginado pelo proxy). */
    public static final int MAX_V2_ENTRIES = 128;

    private static final int NONCE_CAP = 8192;
    private static final int NONCE_CLEANUP_EVERY = 256;
    private static final long MAX_SKEW_MS = 20_000L;
    private static final long NONCE_TTL_MS = 30_000L;

    private final String secret;
    private final byte[] secretBytes;
    private final ThreadLocal<Mac> macHolder;
    private final ConcurrentHashMap<String, Long> nonces = new ConcurrentHashMap<>();
    private final AtomicInteger nonceFrames = new AtomicInteger();
    private volatile long nonceCleanupAt;

    public VanishFrames(String secret) {
        this.secret = secret == null ? "" : secret;
        this.secretBytes = this.secret.getBytes(StandardCharsets.UTF_8);
        this.macHolder = ThreadLocal.withInitial(() -> {
            try {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
                return mac;
            } catch (Exception e) {
                return null;
            }
        });
    }

    public boolean isActive() {
        return !secret.isBlank();
    }

    public boolean isDefaultSecret() {
        return DEFAULT_SECRET.equals(secret);
    }

    public static boolean isV2Sub(String sub) {
        return SUB_SYNC2.equals(sub)
                || SUB_APPLY2.equals(sub)
                || SUB_HELLO2.equals(sub)
                || SUB_SNAPSHOT2.equals(sub);
    }

    // ------------------------------------------------------------------ v1

    public byte[] encode(String sub, UUID uuid, boolean vanished, String origin) {
        return encode(sub, uuid, vanished, origin, "", "");
    }

    public byte[] encode(String sub, UUID uuid, boolean vanished, String origin, String playerName, String currentServer) {
        if (!isActive() || uuid == null) {
            return null;
        }
        String name = playerName == null ? "" : playerName;
        String server = currentServer == null ? "" : currentServer;
        String epoch = Long.toString(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString();
        String mac = sign(sub, uuid.toString(), vanished, origin, name, server, epoch, nonce);
        if (mac.isEmpty()) {
            return null;
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(256);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF(sub);
            out.writeUTF(uuid.toString());
            out.writeBoolean(vanished);
            out.writeUTF(origin == null ? "" : origin);
            out.writeUTF(name);
            out.writeUTF(server);
            out.writeUTF(epoch);
            out.writeUTF(nonce);
            out.writeUTF(mac);
            out.flush();
            if (bytes.size() > MAX_FRAME_BYTES) {
                return null;
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    public Frame decodeVerified(byte[] payload) {
        Frame frame = decode(payload);
        if (frame == null || rejectFrame(frame) != null) {
            return null;
        }
        return frame;
    }

    public String rejectFrame(Frame frame) {
        if (frame == null) {
            return "malformado";
        }
        if (!isActive()) {
            return "shared-secret vazio";
        }
        if (frame.hmac == null || frame.hmac.isBlank()) {
            return "HMAC ausente";
        }
        long epoch;
        try {
            epoch = Long.parseLong(frame.epoch);
        } catch (NumberFormatException e) {
            return "epoch invalido";
        }
        long now = System.currentTimeMillis();
        if (Math.abs(now - epoch) > MAX_SKEW_MS) {
            return "expirado";
        }
        String expected = sign(frame.sub, frame.uuid.toString(), frame.vanished, frame.origin,
                frame.playerName, frame.currentServer, frame.epoch, frame.nonce);
        if (expected.isEmpty() || !constantEquals(expected, frame.hmac)) {
            return "HMAC invalido";
        }
        if (!registerNonce(frame.nonce, now)) {
            return "nonce repetido";
        }
        return null;
    }

    public String sign(String sub, String uuid, boolean vanished, String origin, String playerName,
                       String currentServer, String epoch, String nonce) {
        String payload = sub + "\n" + uuid + "\n" + vanished + "\n" + (origin == null ? "" : origin)
                + "\n" + (playerName == null ? "" : playerName)
                + "\n" + (currentServer == null ? "" : currentServer)
                + "\n" + epoch + "\n" + nonce;
        return signPayload(payload);
    }

    public String peekSub(byte[] payload) {
        if (payload == null || payload.length < 2 || payload.length > MAX_FRAME_BYTES) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            return in.readUTF();
        } catch (Exception e) {
            return null;
        }
    }

    public Frame decode(byte[] payload) {
        if (payload == null || payload.length == 0 || payload.length > MAX_FRAME_BYTES) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            String sub = in.readUTF();
            UUID uuid = UUID.fromString(in.readUTF());
            boolean vanished = in.readBoolean();
            String origin = in.readUTF();
            String playerName = in.readUTF();
            String currentServer = in.readUTF();
            String epoch = in.readUTF();
            String nonce = in.readUTF();
            String hmac = in.readUTF();
            return new Frame(sub, uuid, vanished, origin, playerName, currentServer, epoch, nonce, hmac);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Diagnostico barato: sem segundo parse dos 9 campos, sem alocacao de UUID/Strings grandes.
     */
    public String describe(byte[] payload) {
        int length = payload == null ? 0 : payload.length;
        if (payload == null || length == 0) {
            return "vazio (0 bytes)";
        }
        if (length > MAX_FRAME_BYTES) {
            return "frame acima do limite (" + length + " bytes, " + MAX_FRAME_BYTES + " max)";
        }
        String sub = peekSub(payload);
        if (sub == null) {
            return "subcanal ilegivel (" + length + " bytes)";
        }
        if (!isV2Sub(sub)) {
            return sub + " (" + length + " bytes)";
        }
        int version = -1;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            in.readUTF();
            version = in.readByte();
        } catch (Exception ignored) {
            // mantem -1
        }
        return sub + " (" + length + " bytes, v" + version + ")";
    }

    // ------------------------------------------------------------------ v2

    public byte[] encodeV2(String sub, long proxyBootId, String targetServer, List<Entry> entries) {
        if (!isActive() || sub == null) {
            return null;
        }
        List<Entry> safe = entries == null ? List.of() : entries;
        if (safe.size() > MAX_V2_ENTRIES) {
            return null;
        }
        for (Entry entry : safe) {
            if (entry == null || entry.uuid() == null) {
                return null;
            }
        }
        String hmac = signV2(sub, proxyBootId, targetServer, safe);
        if (hmac.isEmpty()) {
            return null;
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(160 + safe.size() * 96);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF(sub);
            out.writeByte(VERSION2);
            out.writeLong(proxyBootId);
            out.writeUTF(targetServer == null ? "" : targetServer);
            out.writeInt(safe.size());
            for (Entry entry : safe) {
                out.writeUTF(entry.uuid().toString());
                out.writeBoolean(entry.vanished());
                out.writeLong(entry.seq());
                out.writeLong(entry.stateTs());
                out.writeUTF(entry.playerName() == null ? "" : entry.playerName());
                out.writeUTF(entry.originServer() == null ? "" : entry.originServer());
            }
            out.writeUTF(hmac);
            out.flush();
            if (bytes.size() > MAX_FRAME_BYTES) {
                return null;
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    public V2Frame decodeV2(byte[] payload) {
        if (payload == null || payload.length == 0 || payload.length > MAX_FRAME_BYTES) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            String sub = in.readUTF();
            if (!isV2Sub(sub)) {
                return null;
            }
            int version = in.readByte();
            if (version != VERSION2) {
                return null;
            }
            long proxyBootId = in.readLong();
            String targetServer = in.readUTF();
            int count = in.readInt();
            if (count < 0 || count > MAX_V2_ENTRIES) {
                return null;
            }
            List<Entry> entries = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                UUID uuid = UUID.fromString(in.readUTF());
                boolean vanished = in.readBoolean();
                long seq = in.readLong();
                long stateTs = in.readLong();
                String playerName = in.readUTF();
                String originServer = in.readUTF();
                entries.add(new Entry(uuid, vanished, seq, stateTs, playerName, originServer));
            }
            String hmac = in.readUTF();
            if (in.available() != 0) {
                return null;
            }
            return new V2Frame(sub, version, proxyBootId, targetServer, List.copyOf(entries), hmac);
        } catch (Exception e) {
            return null;
        }
    }

    public String rejectV2(V2Frame frame) {
        if (frame == null) {
            return "malformado";
        }
        if (!isActive()) {
            return "shared-secret vazio";
        }
        if (frame.version() != VERSION2) {
            return "versao nao suportada";
        }
        if (frame.hmac() == null || frame.hmac().isBlank()) {
            return "HMAC ausente";
        }
        if (frame.entries().size() > MAX_V2_ENTRIES) {
            return "entradas demais";
        }
        String expected = signV2(frame.sub(), frame.proxyBootId(), frame.targetServer(), frame.entries());
        if (expected.isEmpty() || !constantEquals(expected, frame.hmac())) {
            return "HMAC invalido";
        }
        long now = System.currentTimeMillis();
        for (Entry entry : frame.entries()) {
            if (entry.uuid() == null) {
                return "uuid ausente";
            }
            if (Math.abs(now - entry.stateTs()) > MAX_SKEW_MS) {
                return "stateTs expirado";
            }
        }
        return null;
    }

    public boolean verify(Frame frame) {
        return rejectFrame(frame) == null;
    }

    public String signV2(String sub, long proxyBootId, String targetServer, List<Entry> entries) {
        List<Entry> safe = entries == null ? List.of() : entries;
        StringBuilder payload = new StringBuilder(192 + safe.size() * 80);
        payload.append(sub).append('\n')
                .append(VERSION2).append('\n')
                .append(proxyBootId).append('\n')
                .append(targetServer == null ? "" : targetServer).append('\n')
                .append(safe.size()).append('\n');
        for (Entry entry : safe) {
            payload.append(entry.uuid()).append('\n')
                    .append(entry.vanished()).append('\n')
                    .append(entry.seq()).append('\n')
                    .append(entry.stateTs()).append('\n')
                    .append(entry.playerName() == null ? "" : entry.playerName()).append('\n')
                    .append(entry.originServer() == null ? "" : entry.originServer()).append('\n');
        }
        return signPayload(payload.toString());
    }

    // ------------------------------------------------------------------ internos

    private String signPayload(String payload) {
        Mac mac = macHolder.get();
        if (mac == null) {
            return "";
        }
        try {
            mac.reset();
            byte[] raw = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(raw);
        } catch (Exception e) {
            return "";
        }
    }

    private boolean registerNonce(String nonce, long now) {
        if (nonce == null || nonce.isBlank()) {
            return false;
        }
        if (nonces.size() >= NONCE_CAP) {
            cleanupNonces(now);
            if (nonces.size() >= NONCE_CAP) {
                return false;
            }
        }
        if (nonces.putIfAbsent(nonce, now + NONCE_TTL_MS) != null) {
            return false;
        }
        maybeCleanupNonces(now);
        return true;
    }

    private void maybeCleanupNonces(long now) {
        int frames = nonceFrames.incrementAndGet();
        if (frames < NONCE_CLEANUP_EVERY) {
            return;
        }
        nonceFrames.set(0);
        long last = nonceCleanupAt;
        if (now - last < 1000L) {
            return;
        }
        nonceCleanupAt = now;
        cleanupNonces(now);
    }

    private void cleanupNonces(long now) {
        nonces.entrySet().removeIf(entry -> entry.getValue() < now);
    }

    private static boolean constantEquals(String expected, String provided) {
        byte[] a = expected.getBytes(StandardCharsets.UTF_8);
        byte[] b = provided.getBytes(StandardCharsets.UTF_8);
        return a.length == b.length && MessageDigest.isEqual(a, b);
    }

    public record Frame(String sub, UUID uuid, boolean vanished, String origin, String playerName,
                        String currentServer, String epoch, String nonce, String hmac) {
    }

    public record Entry(UUID uuid, boolean vanished, long seq, long stateTs, String playerName,
                        String originServer) {
    }

    public record V2Frame(String sub, int version, long proxyBootId, String targetServer,
                          List<Entry> entries, String hmac) {
    }
}
