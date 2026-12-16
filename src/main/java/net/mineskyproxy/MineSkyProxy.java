package net.mineskyproxy;

import com.google.inject.Inject;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import net.minesky.api.messaging.Messaging;
import net.mineskyproxy.addons.Emojis;
import net.mineskyproxy.bedrock.BedrockPingService;
import net.mineskyproxy.channel.PluginMessageListener;
import net.mineskyproxy.channel.ProxyChannel;
import net.mineskyproxy.channel.ProxyNetworkListener;
import net.mineskyproxy.commands.*;
import net.mineskyproxy.events.PlayerEvents;
import net.mineskyproxy.managers.EventProxyManager;
import net.mineskyproxy.managers.RewardManager;
import net.mineskyproxy.managers.TellManager;
import net.mineskyproxy.managers.VanishManager;
import net.mineskyproxy.messaging.PrivateMessageService;
import net.mineskyproxy.kick.KickSyncService;
import net.mineskyproxy.mute.MuteSyncService;
import net.mineskyproxy.vanish.VanishConnectListener;
import net.mineskyproxy.vanish.VanishCoordinator;
import net.mineskyproxy.custom.CustomCommandService;
import net.mineskyproxy.database.DualLinkRepository;
import net.mineskyproxy.database.MainframeLinkRepository;
import net.mineskyproxy.database.MariaDbLinkRepository;
import net.mineskyproxy.config.ProxyConfig;
import net.mineskyproxy.discord.DiscordService;
import net.mineskyproxy.discord.registering.CommandRegistering;
import net.mineskyproxy.utils.SimpleCommand;
import org.slf4j.Logger;

import java.nio.file.Path;

@Plugin(
        id = "mineskyproxy",
        name = "MineSkyProxy",
        version = "1.0.0-RELEASE",
        description = "Plugin para funções gerais de Proxy e integração com MineSkyEvents",
        authors = {"Bruno C.", "Drawn"}
)
public class MineSkyProxy {

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;

    private ProxyConfig config;
    private RewardManager rewardManager;
    private EventProxyManager eventProxyManager;
    private VanishManager vanishManager;
    private VanishCoordinator vanishCoordinator;
    private TellManager tellManager;
    private ProxyNetworkListener networkListener;
    private MariaDbLinkRepository mariaDbLinkRepository;
    private MainframeLinkRepository mainframeLinkRepository;
    private DualLinkRepository dualLinkRepository;
    private DiscordService discordService;
    private PrivateMessageService privateMessageService;
    private BedrockPingService bedrockPingService;
    private MuteSyncService muteSyncService;
    private CustomCommandService customCommandService;
    private KickSyncService kickSyncService;

    private static MineSkyProxy instance;

    @Inject
    public MineSkyProxy(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialization(ProxyInitializeEvent event) {
        instance = this;
        logger.info("================================================");
        logger.info("   MineSkyProxy - Inicializando Plugin Proxy    ");
        logger.info("================================================");

        this.config = new ProxyConfig(dataDirectory, logger);
        this.config.load();

        Emojis.load(dataDirectory, logger);

        this.rewardManager = new RewardManager(proxy, config, logger);
        this.eventProxyManager = new EventProxyManager(proxy, config, logger, rewardManager);

        this.mariaDbLinkRepository = new MariaDbLinkRepository(logger);
        this.mainframeLinkRepository = new MainframeLinkRepository(logger);
        this.dualLinkRepository = new DualLinkRepository(mariaDbLinkRepository, mainframeLinkRepository, proxy, this, logger);
        this.dualLinkRepository.connect(config.getDatabaseSettings());

        this.vanishManager = new VanishManager(dataDirectory, mariaDbLinkRepository, logger);
        this.vanishManager.load();
        this.vanishCoordinator = new VanishCoordinator(proxy, vanishManager, config.getVanishSharedSecret(), config.isVanishDebug(), logger);
        this.tellManager = new TellManager();
        this.muteSyncService = new MuteSyncService(logger);
        this.kickSyncService = new KickSyncService(proxy, logger);
        this.customCommandService = new CustomCommandService(this, proxy, config, dataDirectory, logger);
        this.privateMessageService = new PrivateMessageService(proxy, tellManager, vanishManager, muteSyncService);

        registerDiscordSlashCommandCatalog();
        this.discordService = new DiscordService(this, proxy, config, dualLinkRepository, logger);
        this.discordService.start();

        if (Messaging.hasObserver()) {
            this.networkListener = new ProxyNetworkListener(proxy, eventProxyManager, rewardManager, vanishManager, vanishCoordinator, logger);
            Messaging.registerListener("MineSkyProxy", this.networkListener);
            logger.info("Mainframe Messaging registrado com sucesso no canal '{}'.", ProxyChannel.MAIN_CHANNEL);
        } else {
            logger.warn("Mainframe Messaging desabilitado ou sem conexao ativa com o MongoDB!");
        }

        proxy.getEventManager().register(this, new PlayerEvents());
        proxy.getEventManager().register(this, new VanishConnectListener(vanishCoordinator));
        proxy.getChannelRegistrar().register(ProxyChannel.IDENTIFIER);
        proxy.getChannelRegistrar().register(ProxyChannel.BEDROCK_PING_IDENTIFIER);
        proxy.getChannelRegistrar().register(ProxyChannel.MUTE_IDENTIFIER);
        proxy.getChannelRegistrar().register(ProxyChannel.KICK_IDENTIFIER);
        proxy.getEventManager().register(this, muteSyncService);
        proxy.getEventManager().register(this, kickSyncService);
        proxy.getEventManager().register(this, new PluginMessageListener(proxy, vanishManager, vanishCoordinator, logger));
        logger.info("Listeners do Velocity e canal '{}' registrados com sucesso.", ProxyChannel.IDENTIFIER.getId());

        this.bedrockPingService = new BedrockPingService(this, proxy, logger);
        proxy.getEventManager().register(this, bedrockPingService);
        this.bedrockPingService.start();
        logger.info("Canal '{}' registrado e envio de ping Bedrock iniciado.", ProxyChannel.BEDROCK_PING_CHANNEL_NAME);

        CommandManager commandManager = proxy.getCommandManager();

        CommandMeta eventoMeta = commandManager.metaBuilder("evento")
                .aliases("eventos")
                .plugin(this)
                .build();
        commandManager.register(eventoMeta, new EventoCommand(proxy, config, eventProxyManager, customCommandService));
        logger.info("Comando /evento (/eventos) registrado.");

        CommandMeta staffChatMeta = commandManager.metaBuilder("staffchat")
                .aliases("s")
                .plugin(this)
                .build();
        commandManager.register(staffChatMeta, new StaffChatCommand(proxy, config, vanishManager, discordService, logger));
        logger.info("Comando /staffchat (/s) registrado.");

        TellCommand tellCommand = new TellCommand(proxy, privateMessageService);
        CommandMeta tellMeta = commandManager.metaBuilder("tell")
                .aliases("t", "w", "msg", "whisper", "pm", "dm", "m")
                .plugin(this)
                .build();
        commandManager.register(tellMeta, tellCommand);

        CommandMeta replyMeta = commandManager.metaBuilder("r")
                .aliases("reply")
                .plugin(this)
                .build();
        commandManager.register(replyMeta, tellCommand);

        CommandMeta spyMeta = commandManager.metaBuilder("socialspy")
                .aliases("spy")
                .plugin(this)
                .build();
        commandManager.register(spyMeta, tellCommand);
        logger.info("Comandos de Tell (/tell, /r, /socialspy) registrados.");

        CommandMeta lobbyMeta = commandManager.metaBuilder("lobby")
                .aliases("hub")
                .plugin(this)
                .build();
        commandManager.register(lobbyMeta, new LobbyCommand(proxy));
        logger.info("Comando /lobby (/hub) registrado.");

        CommandMeta pingMeta = commandManager.metaBuilder("ping")
                .aliases("latency")
                .plugin(this)
                .build();
        commandManager.register(pingMeta, new PingCommand(proxy));
        logger.info("Comando /ping registrado.");

        CommandMeta anunciarMeta = commandManager.metaBuilder("anunciar")
                .aliases("aviso")
                .plugin(this)
                .build();
        commandManager.register(anunciarMeta, new AnunciarCommand(proxy));
        logger.info("Comando /anunciar registrado.");

        final BrigadierCommand gList = GlobalList.createBrigadierCommand(proxy, vanishManager);
        commandManager.register(commandManager.metaBuilder(gList)
                .aliases("globallist")
                .build(), gList);
        logger.info("Comando /globallist registrado.");

        CommandMeta networkVanishMeta = commandManager.metaBuilder("networkvanish")
                .aliases("gvanish", "pv")
                .plugin(this)
                .build();
        commandManager.register(networkVanishMeta, new NetworkVanishCommand(vanishCoordinator));
        CommandMeta findMeta = commandManager.metaBuilder("find")
                .plugin(this)
                .build();
        commandManager.register(findMeta, new FindCommand(proxy, vanishManager));
        logger.info("Comandos de vanish de rede (/networkvanish, /gvanish, /pv, /find) registrados.");

        CommandMeta vincularMeta = commandManager.metaBuilder("vincular").plugin(this).build();
        commandManager.register(vincularMeta, new VincularCommand(this));
        CommandMeta desvincularMeta = commandManager.metaBuilder("desvincular").plugin(this).build();
        commandManager.register(desvincularMeta, new DesvincularCommand(this));
        CommandMeta linkMigrateMeta = commandManager.metaBuilder("linkmigrate").aliases("proxylinkmigrate").plugin(this).build();
        commandManager.register(linkMigrateMeta, new LinkMigrateCommand(this));
        logger.info("Comandos de vinculo Discord (/vincular, /desvincular, /linkmigrate) registrados.");

        CommandMeta mineskyProxyMeta = commandManager.metaBuilder("mineskyproxy")
                .aliases("msp")
                .plugin(this)
                .build();
        commandManager.register(mineskyProxyMeta, new MineSkyProxyCommand(config, customCommandService));
        logger.info("Comando /mineskyproxy (/msp) registrado.");

        proxy.getEventManager().register(this, customCommandService);
        customCommandService.reload();

        logger.info("MineSkyProxy inicializado e pronto para operacao!");
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        // O vanish persiste no proxy. A presença (servidor atual) é limpa para as listas dos backends.
        if (vanishCoordinator != null) {
            vanishCoordinator.onDisconnect(event.getPlayer());
        }
        if (tellManager != null) {
            tellManager.removePlayer(event.getPlayer().getUniqueId());
        }
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        logger.info("MineSkyProxy sendo desativado...");

        if (bedrockPingService != null) {
            bedrockPingService.shutdown();
        }

        if (customCommandService != null) {
            customCommandService.shutdown();
        }

        if (networkListener != null) {
            Messaging.unregisterListener(networkListener);
        }

        if (vanishManager != null) {
            vanishManager.flush();
        }

        if (discordService != null) {
            discordService.shutdown();
        }
        if (dualLinkRepository != null) {
            dualLinkRepository.shutdown();
        }

        logger.info("MineSkyProxy desativado.");
    }

    public static final boolean GEYSER_AVAILABLE = isGeyserAvailable();
    private static boolean isGeyserAvailable() {
        try {
            Class.forName("org.geysermc.geyser.api.GeyserApi");
            return true;
        } catch (ClassNotFoundException notFoundException) {
            return false;
        }
    }

    public ProxyServer getServer() {
        return proxy;
    }

    public Logger getLogger() {
        return logger;
    }

    public Path getDataDirectory() {
        return dataDirectory;
    }

    public ProxyConfig getConfig() {
        return config;
    }

    public RewardManager getRewardManager() {
        return rewardManager;
    }

    public EventProxyManager getEventProxyManager() {
        return eventProxyManager;
    }

    public VanishManager getVanishManager() {
        return vanishManager;
    }

    public TellManager getTellManager() {
        return tellManager;
    }

    public static MineSkyProxy getInstance() {
        return instance;
    }

    public DualLinkRepository getDualLinkRepository() {
        return dualLinkRepository;
    }

    public DiscordService getDiscordService() {
        return discordService;
    }

    public PrivateMessageService getPrivateMessageService() {
        return privateMessageService;
    }

    public MuteSyncService getMuteSyncService() {
        return muteSyncService;
    }

    public CustomCommandService getCustomCommandService() {
        return customCommandService;
    }

    private void registerDiscordSlashCommandCatalog() {
        CommandRegistering.DISCORD_COMMANDS.clear();
        CommandRegistering.DISCORD_COMMANDS.add(new SimpleCommand("ip", "Visualizar IP do servidor"));
        CommandRegistering.DISCORD_COMMANDS.add(new SimpleCommand("versao", "Visualizar a versão atual do servidor"));
        CommandRegistering.DISCORD_COMMANDS.add(new SimpleCommand("site", "Visualizar o site oficial do servidor"));
        CommandRegistering.DISCORD_COMMANDS.add(new SimpleCommand("convite", "Obter o link de convite do discord do servidor"));
        CommandRegistering.DISCORD_COMMANDS.add(new SimpleCommand("loja", "Obter o link da loja do servidor"));
        CommandRegistering.DISCORD_COMMANDS.add(new SimpleCommand("desvincular", "Desvincular sua conta do Minecraft"));
        CommandRegistering.DISCORD_COMMANDS.add(new SimpleCommand("vincular", "Vincular sua conta com a do Minecraft"));
    }
}
