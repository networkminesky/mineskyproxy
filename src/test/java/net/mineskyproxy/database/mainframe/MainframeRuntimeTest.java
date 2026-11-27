package net.mineskyproxy.database.mainframe;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MainframeRuntimeTest {

    @Test
    void isPlayerDatabaseReadyReturnsFalseWithoutMainframePlugin() {
        assertFalse(MainframeRuntime.isPlayerDatabaseReady());
        assertNull(MainframeRuntime.playersCollection());
    }
}