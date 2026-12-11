package net.mineskyproxy.discord.announce;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class AnnouncePreviewStore {

    public record Draft(String creatorId, String guildId, String broadcast, String imageUrl, boolean showField) {}

    private static final ConcurrentHashMap<String, Draft> DRAFTS = new ConcurrentHashMap<>();

    private AnnouncePreviewStore() {
    }

    public static String put(Draft draft) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        DRAFTS.put(id, draft);
        return id;
    }

    public static Draft peek(String id) {
        if (id == null) {
            return null;
        }
        return DRAFTS.get(id);
    }

    public static Draft take(String id) {
        if (id == null) {
            return null;
        }
        return DRAFTS.remove(id);
    }
}