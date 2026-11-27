package net.mineskyproxy.database.mainframe;

import net.minesky.api.database.PlayerDatabase;
import org.bson.Document;

import com.mongodb.client.MongoCollection;

/**
 * Verifica se o plugin Mainframe inicializou a API de jogadores na JVM atual.
 */
public final class MainframeRuntime {

    private MainframeRuntime() {
    }

    public static boolean isPlayerDatabaseReady() {
        try {
            Class<?> mineSkyDb = Class.forName("net.minesky.core.databridge.MineSkyDB");
            Object connected = mineSkyDb.getField("isConnected").get(null);
            if (!Boolean.TRUE.equals(connected)) {
                return false;
            }
            MongoCollection<Document> collection = PlayerDatabase.playersCollection();
            return collection != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static MongoCollection<Document> playersCollection() {
        if (!isPlayerDatabaseReady()) {
            return null;
        }
        try {
            return PlayerDatabase.playersCollection();
        } catch (Throwable ignored) {
            return null;
        }
    }
}