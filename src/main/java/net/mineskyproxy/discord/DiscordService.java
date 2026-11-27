package net.mineskyproxy.discord;

import com.velocitypowered.api.proxy.ProxyServer;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.config.DiscordSettings;
import net.mineskyproxy.config.ProxyConfig;
import net.mineskyproxy.database.DualLinkRepository;
import net.mineskyproxy.discord.cache.DiscordCacheManager;
import net.mineskyproxy.hooks.discord.DiscordLuckPermsHook;
import net.mineskyproxy.hooks.discord.VipDiscordRolesListener;
import org.slf4j.Logger;

import java.util.concurrent.atomic.AtomicBoolean;

public final class DiscordService {

    private final MineSkyProxy plugin;
    private final ProxyServer proxy;
    private final ProxyConfig config;
    private final DualLinkRepository linkRepository;
    private final Logger logger;

    private final DiscordCacheManager cache;
    private final LinkCompletionService linkCompletionService;
    private final AtomicBoolean started = new AtomicBoolean(false);

    private BotSession botSession;
    private DiscordListenerBundle listenerBundle;
    private JDA jda;
    private VipDiscordRolesListener vipRolesListener;

    public DiscordService(
            MineSkyProxy plugin,
            ProxyServer proxy,
            ProxyConfig config,
            DualLinkRepository linkRepository,
            Logger logger
    ) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.config = config;
        this.linkRepository = linkRepository;
        this.logger = logger;
        this.cache = new DiscordCacheManager(linkRepository);
        this.linkCompletionService = new LinkCompletionService(this);
    }

    public void start() {
        if (!started.compareAndSet(false, true)) {
            logger.warn("[Discord] DiscordService.start() ignorado: integracao ja ativa.");
            return;
        }

        DiscordSettings settings = config.getDiscordSettings();
        this.listenerBundle = new DiscordListenerBundle(this);
        this.botSession = new BotSession(plugin, proxy, this, listenerBundle, logger);
        botSession.startAsync(settings);

        if (DiscordLuckPermsHook.isAvailable()) {
            DiscordLuckPermsHook.setup(plugin, this, logger);
        }

        vipRolesListener = new VipDiscordRolesListener(plugin, this, logger);
        vipRolesListener.register();
    }

    public void shutdown() {
        started.set(false);
        if (botSession != null) {
            botSession.shutdown();
            botSession = null;
        }
        listenerBundle = null;
        if (vipRolesListener != null) {
            vipRolesListener.unregister();
        }
        DiscordLuckPermsHook.shutdown();
    }

    public void setJda(JDA jda) {
        this.jda = jda;
    }

    public JDA getJda() {
        return jda;
    }

    public DiscordCacheManager getCache() {
        return cache;
    }

    public DualLinkRepository getLinkRepository() {
        return linkRepository;
    }

    public DiscordSettings getDiscordSettings() {
        return config.getDiscordSettings();
    }

    public LinkCompletionService getLinkCompletionService() {
        return linkCompletionService;
    }

    public ProxyServer getProxy() {
        return proxy;
    }

    public MineSkyProxy getPlugin() {
        return plugin;
    }

    public Logger getLogger() {
        return logger;
    }

    public VipDiscordRolesListener getVipRolesListener() {
        return vipRolesListener;
    }
}