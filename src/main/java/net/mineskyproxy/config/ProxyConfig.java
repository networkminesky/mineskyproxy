package net.mineskyproxy.config;

import net.kyori.adventure.text.Component;
import net.mineskyproxy.utils.TextUtil;
import net.mineskyproxy.vanish.VanishFrames;
import org.slf4j.Logger;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.yaml.NodeStyle;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ProxyConfig {

    private final Path dataDirectory;
    private final Logger logger;
    private final Path configFile;

    private String eventServer = "eventos";
    private String survivalServer = "survival";
    private List<String> hubServers = Arrays.asList("hub", "lobby");
    private String fallbackHub = "hub";

    private String staffChatWebhook = "";

    private boolean broadcastOnStart = true;
    private boolean broadcastOnEnd = true;
    private boolean broadcastOnCancel = true;
    private boolean sendTitleOnStart = true;
    private int titleFadeIn = 10;
    private int titleStay = 70;
    private int titleFadeOut = 20;

    private boolean notifyReward = true;
    private boolean logRewards = true;

    private final Map<String, String> messages = new HashMap<>();
    private String prefix = "<gradient:#FF5555:#FFAA00><b>MineSky</b></gradient> <dark_gray>»</dark_gray>";

    private String vanishSharedSecret = VanishFrames.DEFAULT_SECRET;
    private boolean vanishDebug = false;
    private DatabaseSettings databaseSettings = defaultDatabaseSettings();
    private DiscordSettings discordSettings = defaultDiscordSettings();

    public ProxyConfig(Path dataDirectory, Logger logger) {
        this.dataDirectory = dataDirectory;
        this.logger = logger;
        this.configFile = dataDirectory.resolve("config.yml");
    }

    public void load() {
        try {
            if (!Files.exists(dataDirectory)) {
                Files.createDirectories(dataDirectory);
            }

            if (!Files.exists(configFile)) {
                try (InputStream in = getClass().getResourceAsStream("/config.yml")) {
                    if (in != null) {
                        Files.copy(in, configFile);
                    } else {
                        Files.createFile(configFile);
                    }
                }
            }

            YamlConfigurationLoader loader = YamlConfigurationLoader.builder()
                    .path(configFile)
                    .nodeStyle(NodeStyle.BLOCK)
                    .build();

            ConfigurationNode root = loader.load();

            this.eventServer = root.node("event-server").getString("eventos");
            this.survivalServer = root.node("survival-server").getString("survival");
            this.fallbackHub = root.node("fallback-hub").getString("hub");

            List<String> loadedHubs = root.node("hub-servers").getList(String.class);
            if (loadedHubs != null && !loadedHubs.isEmpty()) {
                this.hubServers = loadedHubs;
            }

            this.staffChatWebhook = root.node("webhooks", "staff-chat").getString("");

            ConfigurationNode announcements = root.node("announcements");
            this.broadcastOnStart = announcements.node("broadcast-on-start").getBoolean(true);
            this.broadcastOnEnd = announcements.node("broadcast-on-end").getBoolean(true);
            this.broadcastOnCancel = announcements.node("broadcast-on-cancel").getBoolean(true);
            this.sendTitleOnStart = announcements.node("send-title-on-start").getBoolean(true);
            this.titleFadeIn = announcements.node("title-fade-in").getInt(10);
            this.titleStay = announcements.node("title-stay").getInt(70);
            this.titleFadeOut = announcements.node("title-fade-out").getInt(20);

            ConfigurationNode rewards = root.node("rewards");
            this.notifyReward = rewards.node("notify-player").getBoolean(true);
            this.logRewards = rewards.node("log-rewards").getBoolean(true);

            ConfigurationNode msgNode = root.node("messages");
            this.prefix = msgNode.node("prefix").getString(this.prefix);

            messages.clear();
            for (Map.Entry<Object, ? extends ConfigurationNode> entry : msgNode.childrenMap().entrySet()) {
                String key = String.valueOf(entry.getKey());
                String val = entry.getValue().getString();
                if (val != null) {
                    messages.put(key, val);
                }
            }

            ConfigurationNode vanishNode = root.node("vanish");
            String configuredSecret = vanishNode.node("shared-secret").getString("");
            if (!vanishNode.virtual()) {
                logger.info("[VANISH] seção vanish carregada do config.yml.");
            } else {
                logger.info("[VANISH] seção vanish ausente. Usando fallback.");
            }
            this.vanishDebug = vanishNode.node("debug").getBoolean(false);
            if (configuredSecret == null || configuredSecret.isBlank() || VanishFrames.DEFAULT_SECRET.equals(configuredSecret)) {
                this.vanishSharedSecret = VanishFrames.DEFAULT_SECRET;
                logger.error("==========================================================");
                logger.error("  [VANISH][SEVERE] vanish.shared-secret ESTA NO VALOR PADRAO");
                logger.error("  Qualquer backend com o segredo padrao pode forjar vanish.");
                logger.error("  Troque vanish.shared-secret no config.yml do MineSkyProxy e");
                logger.error("  Network.SharedSecret nos config.yml de AnarchyVanish e MineSkyVanish.");
                logger.error("  A rede continua ATIVA para nao derrubar producao.");
                logger.error("==========================================================");
            } else {
                this.vanishSharedSecret = configuredSecret;
                logger.info("[VANISH] SharedSecret customizado.");
            }
            logger.info("[VANISH] Debug de pacotes: {}.", this.vanishDebug ? "ATIVO" : "desligado");
            loadDatabaseSettings(root.node("database"));
            loadDiscordSettings(root);

            logger.info("Configuracao carregada com sucesso.");
        } catch (IOException e) {
            logger.error("Erro ao carregar config.yml!", e);
        }
    }

    public String getRawMessage(String key, String def) {
        return messages.getOrDefault(key, def);
    }

    public Component getMessage(String key, Map<String, String> placeholders) {
        String raw = messages.getOrDefault(key, "");
        if (raw.isEmpty()) {
            return Component.empty();
        }

        Map<String, String> map = new HashMap<>();
        map.put("prefix", prefix);
        if (placeholders != null) {
            map.putAll(placeholders);
        }

        return TextUtil.parse(raw, map);
    }

    public Component getMessage(String key) {
        return getMessage(key, Collections.emptyMap());
    }

    public String getEventServer() {
        return eventServer;
    }

    public String getSurvivalServer() {
        return survivalServer;
    }

    public List<String> getHubServers() {
        return hubServers;
    }

    public String getFallbackHub() {
        return fallbackHub;
    }

    public String getStaffChatWebhook() {
        return staffChatWebhook;
    }

    public boolean isBroadcastOnStart() {
        return broadcastOnStart;
    }

    public boolean isBroadcastOnEnd() {
        return broadcastOnEnd;
    }

    public boolean isBroadcastOnCancel() {
        return broadcastOnCancel;
    }

    public boolean isSendTitleOnStart() {
        return sendTitleOnStart;
    }

    public int getTitleFadeIn() {
        return titleFadeIn;
    }

    public int getTitleStay() {
        return titleStay;
    }

    public int getTitleFadeOut() {
        return titleFadeOut;
    }

    public boolean isNotifyReward() {
        return notifyReward;
    }

    public boolean isLogRewards() {
        return logRewards;
    }

    public String getPrefix() {
        return prefix;
    }

    public String getVanishSharedSecret() {
        return vanishSharedSecret;
    }

    public boolean isVanishDebug() {
        return vanishDebug;
    }

    public DatabaseSettings getDatabaseSettings() {
        return databaseSettings;
    }

    public DiscordSettings getDiscordSettings() {
        return discordSettings;
    }

    private void loadDatabaseSettings(ConfigurationNode databaseNode) {
        ConfigurationNode maria = databaseNode.node("mariadb");
        ConfigurationNode legacy = databaseNode.node("mainframe-legacy");

        databaseSettings = new DatabaseSettings(
                maria.node("enabled").getBoolean(true),
                maria.node("host").getString("127.0.0.1"),
                maria.node("port").getInt(3306),
                maria.node("database").getString("minesky"),
                maria.node("username").getString("minesky"),
                maria.node("password").getString(""),
                maria.node("pool-size").getInt(10),
                legacy.node("enabled").getBoolean(true)
        );
    }

    private void loadDiscordSettings(ConfigurationNode root) {
        ConfigurationNode discordRoot = root.node("discord");
        ConfigurationNode vip = root.node("vip-roles");

        String logsChannelId = discordRoot.node("logs-channel-id").getString("");
        if (logsChannelId.isBlank()) {
            long legacyLuckPerms = root.node("luckperms", "log-channel").getLong(0L);
            if (legacyLuckPerms > 0L) {
                logsChannelId = String.valueOf(legacyLuckPerms);
            }
        }

        String token = discordRoot.node("token").getString("");
        if (token.isBlank()) {
            token = root.node("token").getString("");
        }

        String botStatus = discordRoot.node("bot-status").getString("");
        if (botStatus.isBlank()) {
            botStatus = root.node("bot-status").getString("ONLINE");
        }

        long activityInterval = discordRoot.node("activity-change-interval").getLong(-1L);
        if (activityInterval < 0) {
            activityInterval = root.node("activity-change-interval").getLong(20L);
        }

        DiscordSettings.VipRoleSettings vipSettings = new DiscordSettings.VipRoleSettings(
                vip.node("guild-id").getString(discordRoot.node("guild-id").getString("672661692395814933")),
                vip.node("role-iron").getString("705951794907447366"),
                vip.node("role-gold").getString("705952419233660998"),
                vip.node("role-diamond").getString("736353716256505877"),
                vip.node("role-netherite").getString("816824166740262923"),
                vip.node("role-rubi").getString("1069740271010599074")
        );

        discordSettings = new DiscordSettings(
                discordRoot.node("enabled").getBoolean(true),
                token,
                botStatus,
                activityInterval,
                discordRoot.node("guild-id").getString(vipSettings.guildId()),
                discordRoot.node("linked-role-id").getString("880921139457708042"),
                discordRoot.node("staff-channel-id").getString("1549229512754077737"),
                logsChannelId,
                vipSettings
        );
    }

    private static DatabaseSettings defaultDatabaseSettings() {
        return new DatabaseSettings(
                true, "127.0.0.1", 3306, "minesky", "minesky", "", 10,
                true
        );
    }

    private static DiscordSettings defaultDiscordSettings() {
        return new DiscordSettings(
                true,
                "",
                "ONLINE",
                20L,
                "672661692395814933",
                "880921139457708042",
                "1549229512754077737",
                "",
                new DiscordSettings.VipRoleSettings(
                        "672661692395814933",
                        "705951794907447366",
                        "705952419233660998",
                        "736353716256505877",
                        "816824166740262923",
                        "1069740271010599074"
                )
        );
    }
}