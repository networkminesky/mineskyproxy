package net.mineskyproxy.custom;

import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.text.Component;
import net.mineskyproxy.config.ProxyConfig;
import net.mineskyproxy.utils.CustomText;
import org.slf4j.Logger;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.yaml.NodeStyle;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Carrega comandos customizados de {@code custom-commands.yml}, registra-os
 * dinamicamente no Velocity e permite recarregá-los em runtime.
 */
public final class CustomCommandService {

    private static final String FILE_NAME = "custom-commands.yml";

    private static final String DEFAULT_NO_PERMISSION =
            "<prefix> <red>Você não tem permissão para usar este comando.</red>";
    private static final String DEFAULT_COOLDOWN =
            "<prefix> <yellow>Aguarde <white><seconds>s</white> para usar este comando novamente.</yellow>";

    private final Object plugin;
    private final ProxyServer proxy;
    private final ProxyConfig config;
    private final Path dataDirectory;
    private final Logger logger;
    private final Path commandsFile;

    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private final List<CommandMeta> registeredMetas = new ArrayList<>();
    private final List<String> registeredNames = new ArrayList<>();

    public CustomCommandService(Object plugin, ProxyServer proxy, ProxyConfig config,
                                Path dataDirectory, Logger logger) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.config = config;
        this.dataDirectory = dataDirectory;
        this.logger = logger;
        this.commandsFile = dataDirectory.resolve(FILE_NAME);
    }

    /**
     * Recarrega o arquivo e registra novamente todos os comandos ativos.
     */
    public synchronized int reload() {
        unregisterAll();

        try {
            ensureFile();
            List<CustomCommandDefinition> definitions = loadDefinitions();
            int registered = 0;
            for (CustomCommandDefinition def : definitions) {
                if (!def.enabled()) {
                    continue;
                }
                if (registerCommand(def)) {
                    registered++;
                }
            }
            logger.info("Comandos customizados carregados de {}: {} comando(s) ativo(s).",
                    FILE_NAME, registered);
            return registered;
        } catch (Exception e) {
            logger.error("Erro ao carregar {}: {}", FILE_NAME, e.getMessage(), e);
            return 0;
        }
    }

    public synchronized void shutdown() {
        unregisterAll();
        cooldowns.clear();
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        cooldowns.remove(event.getPlayer().getUniqueId());
    }

    private void ensureFile() throws IOException {
        if (!Files.exists(dataDirectory)) {
            Files.createDirectories(dataDirectory);
        }
        if (Files.exists(commandsFile)) {
            return;
        }
        try (InputStream in = getClass().getResourceAsStream("/" + FILE_NAME)) {
            if (in != null) {
                Files.copy(in, commandsFile);
            } else {
                Files.writeString(commandsFile, "commands: {}\n", StandardCharsets.UTF_8);
            }
        }
    }

    private List<CustomCommandDefinition> loadDefinitions() throws IOException {
        YamlConfigurationLoader loader = YamlConfigurationLoader.builder()
                .source(() -> Files.newBufferedReader(commandsFile, StandardCharsets.UTF_8))
                .nodeStyle(NodeStyle.BLOCK)
                .build();

        ConfigurationNode root = loader.load();
        ConfigurationNode commandsNode = root.node("commands");

        List<CustomCommandDefinition> defs = new ArrayList<>();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : commandsNode.childrenMap().entrySet()) {
            String name = String.valueOf(entry.getKey()).trim().toLowerCase(Locale.ROOT);
            if (name.isEmpty()) {
                continue;
            }
            ConfigurationNode node = entry.getValue();

            boolean enabled = node.node("enabled").getBoolean(true);
            List<String> aliases = node.node("aliases").getList(String.class);
            String permission = node.node("permission").getString("");
            int cooldown = Math.max(0, node.node("cooldown-seconds").getInt(0));
            List<String> lines = node.node("lines").getList(String.class);

            defs.add(new CustomCommandDefinition(name, enabled, aliases, permission, cooldown, lines));
        }
        return defs;
    }

    private boolean registerCommand(CustomCommandDefinition def) {
        CommandManager commandManager = proxy.getCommandManager();

        if (def.name().isBlank() || commandManager.hasCommand(def.name())) {
            logger.warn("Comando customizado '{}' ignorado: nome vazio ou já registrado no proxy.", def.name());
            return false;
        }

        Set<String> aliasSet = new HashSet<>();
        List<String> validAliases = new ArrayList<>();
        for (String rawAlias : def.aliases()) {
            if (rawAlias == null) {
                continue;
            }
            String alias = rawAlias.trim().toLowerCase(Locale.ROOT);
            if (alias.isEmpty() || alias.equals(def.name()) || !aliasSet.add(alias)) {
                continue;
            }
            if (commandManager.hasCommand(alias)) {
                logger.warn("Alias '{}' do comando customizado '{}' ignorado: já registrado.",
                        alias, def.name());
                continue;
            }
            validAliases.add(alias);
        }

        try {
            CommandMeta meta = commandManager.metaBuilder(def.name())
                    .aliases(validAliases.toArray(String[]::new))
                    .plugin(plugin)
                    .build();
            commandManager.register(meta, new DynamicCommand(def));
            registeredMetas.add(meta);
            registeredNames.add(def.name());
            registeredNames.addAll(validAliases);
            logger.info("Comando customizado /{} registrado (aliases: {}).",
                    def.name(), validAliases.isEmpty() ? "nenhum" : String.join(", ", validAliases));
            return true;
        } catch (IllegalArgumentException e) {
            logger.warn("Não foi possível registrar o comando customizado '/{}': {}",
                    def.name(), e.getMessage());
            return false;
        }
    }

    private void unregisterAll() {
        CommandManager commandManager = proxy.getCommandManager();

        for (CommandMeta meta : registeredMetas) {
            try {
                commandManager.unregister(meta);
            } catch (Throwable ignored) {
            }
        }
        for (String name : registeredNames) {
            try {
                commandManager.unregister(name);
            } catch (Throwable ignored) {
            }
        }
        registeredMetas.clear();
        registeredNames.clear();
    }

    private Component message(String key, String defaultValue, Map<String, String> placeholders) {
        String raw = config != null ? config.getRawMessage(key, defaultValue) : defaultValue;
        Map<String, String> map = new HashMap<>();
        map.put("prefix", config != null ? config.getPrefix() : "");
        if (placeholders != null) {
            map.putAll(placeholders);
        }
        return CustomText.parse(raw, map);
    }

    private final class DynamicCommand implements SimpleCommand {

        private final CustomCommandDefinition definition;

        private DynamicCommand(CustomCommandDefinition definition) {
            this.definition = definition;
        }

        @Override
        public void execute(Invocation invocation) {
            CommandSource source = invocation.source();

            if (!definition.permission().isEmpty() && !source.hasPermission(definition.permission())) {
                source.sendMessage(message("custom-command-no-permission", DEFAULT_NO_PERMISSION, null));
                return;
            }

            if (definition.cooldownSeconds() > 0 && source instanceof Player player) {
                UUID uuid = player.getUniqueId();
                long now = System.currentTimeMillis();
                Long until = cooldowns.get(uuid);
                if (until != null && until > now) {
                    long remainingSeconds = (until - now + 999L) / 1000L;
                    source.sendMessage(message("custom-command-cooldown", DEFAULT_COOLDOWN,
                            Map.of("seconds", String.valueOf(remainingSeconds))));
                    return;
                }
                cooldowns.put(uuid, now + definition.cooldownSeconds() * 1000L);
            }

            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("player", source instanceof Player player ? player.getUsername() : "Console");
            placeholders.put("server", source instanceof Player player
                    ? player.getCurrentServer()
                            .map(connection -> connection.getServerInfo().getName())
                            .orElse("")
                    : "");
            placeholders.put("online", String.valueOf(proxy.getPlayerCount()));

            for (String line : definition.lines()) {
                source.sendMessage(CustomText.parse(line, placeholders));
            }
        }
    }
}
