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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class VanishFrames {

    public static final String SUB_SYNC = "vanish-sync";
    public static final String SUB_APPLY = "vanish-apply";
    public static final String SUB_QUERY = "vanish-query";
    public static final String SUB_HELLO = "vanish-hello";
    public static final String SUB_SWITCH = "vanish-switch";

    public static final String DEFAULT_SECRET = "minesky-vanish-change-me";
    private static final long MAX_SKEW_MS = 20_000L;
    private static final long NONCE_TTL_MS = 30_000L;

    private final String secret;
    private final ConcurrentHashMap<String, Long> nonces = new ConcurrentHashMap<>();

    public VanishFrames(String secret) {
        this.secret = secret == null ? "" : secret;
    }

    public boolean isActive() {
        return !secret.isBlank();
    }

    public boolean isDefaultSecret() {
        return DEFAULT_SECRET.equals(secret);
    }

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
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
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
            return "epoch inválido";
        }
        long now = System.currentTimeMillis();
        if (Math.abs(now - epoch) > MAX_SKEW_MS) {
            return "expirado";
        }
        String expected = sign(frame.sub, frame.uuid.toString(), frame.vanished, frame.origin, frame.playerName, frame.currentServer, frame.epoch, frame.nonce);
        if (expected.isEmpty() || !constantEquals(expected, frame.hmac)) {
            return "HMAC inválido";
        }
        nonces.entrySet().removeIf(entry -> entry.getValue() < now);
        if (nonces.putIfAbsent(frame.nonce, now + NONCE_TTL_MS) != null) {
            return "nonce repetido";
        }
        return null;
    }

    public String peekSub(byte[] payload) {
        if (payload == null || payload.length == 0) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            return in.readUTF();
        } catch (Exception e) {
            return null;
        }
    }

    public Frame decode(byte[] payload) {
        if (payload == null || payload.length == 0) {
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

    public String describe(byte[] payload) {
        int length = payload == null ? 0 : payload.length;
        String sub = peekSub(payload);
        if (payload == null || payload.length == 0) {
            return (sub == null ? "vazio" : sub) + " (0 bytes, payload vazio)";
        }
        String field = "sub";
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            field = "sub";
            in.readUTF();
            field = "uuid";
            UUID.fromString(in.readUTF());
            field = "vanished";
            in.readBoolean();
            field = "origin";
            in.readUTF();
            field = "playerName";
            in.readUTF();
            field = "currentServer";
            in.readUTF();
            field = "epoch";
            in.readUTF();
            field = "nonce";
            in.readUTF();
            field = "hmac";
            in.readUTF();
            field = "extra";
            return (sub == null ? "?" : sub) + " (" + length + " bytes, campos completos)";
        } catch (Exception e) {
            String type = e.getClass().getSimpleName();
            String message = e.getMessage() == null ? "" : ": " + e.getMessage();
            return (sub == null ? "subcanal ilegível" : sub) + " (" + length + " bytes, " + type + " no campo " + field + message + ")";
        }
    }

    public boolean verify(Frame frame) {
        return rejectFrame(frame) == null;
    }

    public String sign(String sub, String uuid, boolean vanished, String origin, String playerName, String currentServer, String epoch, String nonce) {
        String payload = sub + "\n" + uuid + "\n" + vanished + "\n" + (origin == null ? "" : origin)
                + "\n" + (playerName == null ? "" : playerName)
                + "\n" + (currentServer == null ? "" : currentServer)
                + "\n" + epoch + "\n" + nonce;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(raw);
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean constantEquals(String expected, String provided) {
        byte[] a = expected.getBytes(StandardCharsets.UTF_8);
        byte[] b = provided.getBytes(StandardCharsets.UTF_8);
        return a.length == b.length && MessageDigest.isEqual(a, b);
    }

    public record Frame(String sub, UUID uuid, boolean vanished, String origin, String playerName, String currentServer, String epoch, String nonce, String hmac) {
    }
}
