package net.mineskyproxy.discord.link;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class LinkCodeStore {

    private static final ConcurrentHashMap<String, String> CODES = new ConcurrentHashMap<>();

    private LinkCodeStore() {
    }

    public static String put(String discordUserId) {
        String existing = findCodeForDiscordId(discordUserId);
        if (existing != null) {
            return existing;
        }
        String generated = String.valueOf((int) (Math.random() * 9000.0D) + 1000);
        CODES.put(generated, discordUserId);
        return generated;
    }

    public static String getDiscordId(String code) {
        if (code == null) {
            return null;
        }
        return CODES.get(code.trim());
    }

    public static void remove(String code) {
        if (code != null) {
            CODES.remove(code.trim());
        }
    }

    public static String findCodeForDiscordId(String discordId) {
        if (discordId == null) {
            return null;
        }
        return CODES.entrySet().stream()
                .filter(entry -> discordId.equals(entry.getValue()))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(null);
    }
}