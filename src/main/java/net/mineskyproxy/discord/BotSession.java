package net.mineskyproxy.discord;

import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.OnlineStatus;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.utils.MemberCachePolicy;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.config.DiscordSettings;

import org.slf4j.Logger;

import javax.security.auth.login.LoginException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

public final class BotSession {

    private final MineSkyProxy plugin;
    private final ProxyServer proxy;
    private final DiscordService discordService;
    private final DiscordListenerBundle listeners;
    private final Logger logger;
    private final AtomicBoolean building = new AtomicBoolean(false);

    private JDA jda;
    private ScheduledTask activityTask;

    public BotSession(
            MineSkyProxy plugin,
            ProxyServer proxy,
            DiscordService discordService,
            DiscordListenerBundle listeners,
            Logger logger
    ) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.discordService = discordService;
        this.listeners = listeners;
        this.logger = logger;
    }

    public void startAsync(DiscordSettings settings) {
        if (!settings.isEnabled()) {
            logger.info("[Discord] Integracao desabilitada na configuracao.");
            return;
        }
        if (settings.getToken() == null || settings.getToken().isBlank()) {
            logger.warn("[Discord] Token vazio; bot nao sera iniciado.");
            return;
        }
        if (!building.compareAndSet(false, true)) {
            logger.warn("[Discord] Inicializacao do JDA ja em andamento; ignorando chamada duplicada.");
            return;
        }

        proxy.getScheduler().buildTask(plugin, () -> {
            try {
                build(settings);
            } catch (LoginException e) {
                logger.error("[Discord] Falha de login no JDA", e);
            } finally {
                building.set(false);
            }
        }).schedule();
    }

    private void build(DiscordSettings settings) throws LoginException {
        shutdownInternal();

        logger.info("[Discord] Criando instancia do bot no JDA...");
        this.jda = JDABuilder.createDefault(settings.getToken())
                .enableIntents(
                        GatewayIntent.GUILD_MEMBERS,
                        GatewayIntent.GUILD_MESSAGES,
                        GatewayIntent.GUILD_VOICE_STATES,
                        GatewayIntent.DIRECT_MESSAGES,
                        GatewayIntent.GUILD_MODERATION,
                        GatewayIntent.MESSAGE_CONTENT
                )
                .setBulkDeleteSplittingEnabled(false)
                .addEventListeners((Object[]) listeners.asArray())
                .setEnableShutdownHook(false)
                .setStatus(OnlineStatus.ONLINE)
                .setMemberCachePolicy(MemberCachePolicy.ALL)
                .build();

        try {
            jda.awaitReady();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            logger.warn("[Discord] Inicializacao interrompida enquanto aguardava JDA.");
            shutdownInternal();
            return;
        }

        discordService.setJda(jda);
        jda.getPresence().setStatus(OnlineStatus.valueOf(settings.getBotStatus()));
        scheduleActivities(settings);
        logger.info("[Discord] Bot conectado como {}", jda.getSelfUser().getName());
    }

    private void scheduleActivities(DiscordSettings settings) {
        List<Supplier<Activity>> activities = Arrays.asList(
                () -> Activity.competing("https://minesky.com.br/"),
                () -> Activity.listening("https://loja.minesky.com.br/"),
                () -> Activity.playing("https://wiki.minesky.com.br/"),
                () -> Activity.playing("Jogando junto com " + proxy.getPlayerCount() + " outros jogadores!")
        );

        AtomicInteger index = new AtomicInteger(0);
        long intervalSeconds = Math.max(5L, settings.getActivityChangeIntervalSeconds());

        activityTask = proxy.getScheduler()
                .buildTask(plugin, () -> {
                    if (jda == null) {
                        return;
                    }
                    int currentIdx = index.getAndUpdate(val -> (val + 1) % activities.size());
                    Activity activity = activities.get(currentIdx).get();
                    jda.getPresence().setActivity(activity);
                })
                .repeat(intervalSeconds, java.util.concurrent.TimeUnit.SECONDS)
                .schedule();
    }

    public void shutdown() {
        building.set(false);
        shutdownInternal();
    }

    private void shutdownInternal() {
        if (activityTask != null) {
            activityTask.cancel();
            activityTask = null;
        }
        if (jda != null) {
            logger.info("[Discord] Encerrando instancia JDA...");
            try {
                jda.shutdown();
                if (!jda.awaitShutdown(java.time.Duration.ofSeconds(5))) {
                    jda.shutdownNow();
                    jda.awaitShutdown(java.time.Duration.ofSeconds(3));
                }
            } catch (InterruptedException e) {
                jda.shutdownNow();
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                jda.shutdownNow();
            }
            jda = null;
            discordService.setJda(null);
        }
    }

    public JDA getJda() {
        return jda;
    }
}
