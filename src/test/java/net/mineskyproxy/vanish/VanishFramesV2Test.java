package net.mineskyproxy.vanish;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VanishFramesV2Test {

    private static final String SECRET = "unit-test-secret-0123456789";
    private static final long BOOT_ID = 424242L;

    private static VanishFrames frames() {
        return new VanishFrames(SECRET);
    }

    @Test
    void v2RoundTripPreservesFields() {
        VanishFrames frames = frames();
        UUID uuid = UUID.randomUUID();
        VanishFrames.Entry entry = new VanishFrames.Entry(uuid, true, 7L,
                System.currentTimeMillis(), "Steve", "lobby");

        byte[] payload = frames.encodeV2(VanishFrames.SUB_APPLY2, BOOT_ID, "anarquia", List.of(entry));
        assertNotNull(payload);
        assertTrue(payload.length <= VanishFrames.MAX_FRAME_BYTES);

        VanishFrames.V2Frame frame = frames.decodeV2(payload);
        assertNotNull(frame);
        assertNull(frames.rejectV2(frame));
        assertEquals(VanishFrames.SUB_APPLY2, frame.sub());
        assertEquals(VanishFrames.VERSION2, frame.version());
        assertEquals(BOOT_ID, frame.proxyBootId());
        assertEquals("anarquia", frame.targetServer());
        assertEquals(1, frame.entries().size());
        assertEquals(uuid, frame.entries().get(0).uuid());
        assertEquals(7L, frame.entries().get(0).seq());
    }

    @Test
    void v2TamperedHmacIsRejected() {
        VanishFrames frames = frames();
        VanishFrames.Entry entry = new VanishFrames.Entry(UUID.randomUUID(), false, 1L,
                System.currentTimeMillis(), "Alex", "anarquia");
        byte[] payload = frames.encodeV2(VanishFrames.SUB_APPLY2, BOOT_ID, "anarquia", List.of(entry));
        assertNotNull(payload);
        payload[payload.length - 1] ^= 0x01;

        VanishFrames.V2Frame frame = frames.decodeV2(payload);
        assertNotNull(frame);
        assertEquals("HMAC invalido", frames.rejectV2(frame));
    }

    @Test
    void framesAboveHardLimitAreRejectedBeforeParse() {
        VanishFrames frames = frames();
        byte[] oversized = new byte[VanishFrames.MAX_FRAME_BYTES + 1];
        assertNull(frames.decodeV2(oversized));
        assertNull(frames.decode(oversized));
        assertNull(frames.peekSub(oversized));
        assertTrue(frames.describe(oversized).contains("acima do limite"));
    }

    @Test
    void v2ExpiredStateTimestampIsRejected() {
        VanishFrames frames = frames();
        VanishFrames.Entry stale = new VanishFrames.Entry(UUID.randomUUID(), true, 3L,
                System.currentTimeMillis() - 60_000L, "Herobrine", "lobby");
        byte[] payload = frames.encodeV2(VanishFrames.SUB_APPLY2, BOOT_ID, "lobby", List.of(stale));
        assertNotNull(payload);
        VanishFrames.V2Frame frame = frames.decodeV2(payload);
        assertNotNull(frame);
        assertEquals("stateTs expirado", frames.rejectV2(frame));
    }

    @Test
    void v1ReplayIsRejectedByNonce() {
        VanishFrames frames = frames();
        byte[] payload = frames.encode(VanishFrames.SUB_APPLY, UUID.randomUUID(), true, "lobby", "Steve", "lobby");
        assertNotNull(payload);

        assertNull(frames.rejectFrame(frames.decode(payload)));
        assertEquals("nonce repetido", frames.rejectFrame(frames.decode(payload)));
    }

    @Test
    void v2SnapshotChunkOf32FitsBelowHardLimit() {
        VanishFrames frames = frames();
        List<VanishFrames.Entry> entries = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 32; i++) {
            entries.add(new VanishFrames.Entry(UUID.randomUUID(), true, i,
                    now, "N".repeat(16), "S".repeat(32)));
        }
        byte[] payload = frames.encodeV2(VanishFrames.SUB_SNAPSHOT2, BOOT_ID, "anarquia", entries);
        assertNotNull(payload);
        assertTrue(payload.length <= VanishFrames.MAX_FRAME_BYTES,
                "chunk de 32 entradas estourou o limite: " + payload.length);
        VanishFrames.V2Frame frame = frames.decodeV2(payload);
        assertNotNull(frame);
        assertEquals(32, frame.entries().size());
        assertNull(frames.rejectV2(frame));
    }

    @Test
    void v2RejectsMoreThanMaxEntries() {
        VanishFrames frames = frames();
        List<VanishFrames.Entry> entries = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < VanishFrames.MAX_V2_ENTRIES + 1; i++) {
            entries.add(new VanishFrames.Entry(UUID.randomUUID(), true, i, now, "A", "B"));
        }
        assertNull(frames.encodeV2(VanishFrames.SUB_SNAPSHOT2, BOOT_ID, "x", entries));
    }
}