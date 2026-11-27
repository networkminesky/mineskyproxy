package net.mineskyproxy.discord.model;

import java.util.Objects;
import java.util.UUID;

public final class DiscordLink {

    private final UUID playerUuid;
    private final String latestNickname;
    private final String discordId;
    private final String discordTag;
    private final String status;

    public DiscordLink(UUID playerUuid, String latestNickname, String discordId, String discordTag, String status) {
        this.playerUuid = playerUuid;
        this.latestNickname = latestNickname;
        this.discordId = discordId;
        this.discordTag = discordTag;
        this.status = status;
    }

    public UUID getPlayerUuid() {
        return playerUuid;
    }

    public String getLatestNickname() {
        return latestNickname;
    }

    public String getDiscordId() {
        return discordId;
    }

    public String getDiscordTag() {
        return discordTag;
    }

    public String getStatus() {
        return status;
    }

    public boolean isLinked() {
        return status != null && status.equalsIgnoreCase("v")
                && discordId != null && !discordId.isBlank();
    }

    public static DiscordLink unlinked(UUID uuid, String nickname) {
        return new DiscordLink(uuid, nickname, "", "", "nv");
    }

    public DiscordLink withLink(String discordId, String discordTag) {
        return new DiscordLink(playerUuid, latestNickname, discordId, discordTag, "v");
    }

    public DiscordLink unlinkedCopy() {
        return new DiscordLink(playerUuid, latestNickname, "", "", "nv");
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DiscordLink that)) return false;
        return Objects.equals(playerUuid, that.playerUuid);
    }

    @Override
    public int hashCode() {
        return Objects.hash(playerUuid);
    }
}