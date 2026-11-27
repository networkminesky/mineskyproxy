package net.mineskyproxy.config;

public final class DiscordSettings {

    private final boolean enabled;
    private final String token;
    private final String botStatus;
    private final long activityChangeIntervalSeconds;
    private final String guildId;
    private final String linkedRoleId;
    private final String staffChannelId;
    private final String logsChannelId;
    private final VipRoleSettings vipRoles;

    public DiscordSettings(
            boolean enabled,
            String token,
            String botStatus,
            long activityChangeIntervalSeconds,
            String guildId,
            String linkedRoleId,
            String staffChannelId,
            String logsChannelId,
            VipRoleSettings vipRoles
    ) {
        this.enabled = enabled;
        this.token = token;
        this.botStatus = botStatus;
        this.activityChangeIntervalSeconds = activityChangeIntervalSeconds;
        this.guildId = guildId;
        this.linkedRoleId = linkedRoleId;
        this.staffChannelId = staffChannelId;
        this.logsChannelId = logsChannelId;
        this.vipRoles = vipRoles;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String getToken() {
        return token;
    }

    public String getBotStatus() {
        return botStatus;
    }

    public long getActivityChangeIntervalSeconds() {
        return activityChangeIntervalSeconds;
    }

    public String getGuildId() {
        return guildId;
    }

    public String getLinkedRoleId() {
        return linkedRoleId;
    }

    public String getStaffChannelId() {
        return staffChannelId;
    }

    public String getLogsChannelId() {
        return logsChannelId;
    }

    public VipRoleSettings getVipRoles() {
        return vipRoles;
    }

    public record VipRoleSettings(
            String guildId,
            String roleIron,
            String roleGold,
            String roleDiamond,
            String roleNetherite,
            String roleRubi
    ) {
    }
}