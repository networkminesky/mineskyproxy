package net.mineskyproxy.discord.cache;

import net.mineskyproxy.database.DualLinkRepository;
import net.mineskyproxy.discord.model.DiscordLink;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class DiscordCacheManager {

    private final DualLinkRepository repository;
    private final ConcurrentHashMap<UUID, String> statusCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> discordNicknameCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, String> uuidToDiscordId = new ConcurrentHashMap<>();

    public DiscordCacheManager(DualLinkRepository repository) {
        this.repository = repository;
    }

    public void loadPlayerProfile(UUID uuid) {
        repository.findByUuid(uuid).ifPresent(link -> applyLink(uuid, link));
    }

    public String getCachedStatus(UUID uuid) {
        String cached = statusCache.get(uuid);
        if (cached != null) {
            return cached;
        }
        return repository.findByUuid(uuid)
                .map(DiscordLink::getStatus)
                .orElse("nv");
    }

    public String getCachedNicknameByDiscordId(String discordId) {
        String cached = discordNicknameCache.get(discordId);
        if (cached != null) {
            return cached;
        }
        return repository.findByDiscordId(discordId)
                .map(DiscordLink::getLatestNickname)
                .orElse(null);
    }

    public void updateCachedStatus(UUID uuid, String status) {
        statusCache.put(uuid, status);
    }

    public void applyLink(UUID uuid, DiscordLink link) {
        if (link == null) {
            return;
        }
        String status = link.getStatus() == null ? "nv" : link.getStatus();
        statusCache.put(uuid, status);
        if (link.getDiscordId() != null && !link.getDiscordId().isBlank()) {
            uuidToDiscordId.put(uuid, link.getDiscordId());
            if (link.getLatestNickname() != null) {
                discordNicknameCache.put(link.getDiscordId(), link.getLatestNickname());
            }
        }
    }

    public void updateCachedNicknameByDiscordId(String discordId, String nickname) {
        if (discordId != null && nickname != null) {
            discordNicknameCache.put(discordId, nickname);
        }
    }

    public void invalidate(UUID uuid) {
        statusCache.remove(uuid);
        String discordId = uuidToDiscordId.remove(uuid);
        if (discordId != null) {
            discordNicknameCache.remove(discordId);
        }
    }
}