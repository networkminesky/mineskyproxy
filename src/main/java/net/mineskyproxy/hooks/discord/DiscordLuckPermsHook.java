package net.mineskyproxy.hooks.discord;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.actionlog.Action;
import net.luckperms.api.event.EventBus;
import net.luckperms.api.event.log.LogBroadcastEvent;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.discord.DiscordService;
import org.slf4j.Logger;

import java.awt.Color;
import java.time.Instant;

public final class DiscordLuckPermsHook {

    private static Object subscriptionToken;

    private DiscordLuckPermsHook() {
    }

    public static boolean isAvailable() {
        try {
            LuckPermsProvider.get();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void setup(MineSkyProxy plugin, DiscordService discordService, Logger logger) {
        LuckPerms luckPerms = LuckPermsProvider.get();
        EventBus eventBus = luckPerms.getEventBus();
        subscriptionToken = eventBus.subscribe(plugin, LogBroadcastEvent.class, event -> {
            if (discordService.getJda() == null) {
                return;
            }

            String logsChannelId = discordService.getDiscordSettings().getLogsChannelId();
            if (logsChannelId == null || logsChannelId.isBlank()) {
                return;
            }

            TextChannel channel = discordService.getJda().getTextChannelById(logsChannelId);
            if (channel == null) {
                return;
            }

            Action entry = event.getEntry();
            EmbedBuilder emb = new EmbedBuilder()
                    .setTitle("\uD83C\uDF40 Novo registro do LuckPerms")
                    .setDescription("Uma nova modificação foi detectada nas permissões da rede.")
                    .addField("👤 Origem", entry.getSource().getName() + " (`" + entry.getSource().getUniqueId() + "`)", false)
                    .addField("🎯 Alvo", entry.getTarget().getType() + " - " + entry.getTarget().getName(), false)
                    .addField("🕰️ Horário", "<t:" + Instant.now().getEpochSecond() + ":f>", false)
                    .addField("📝 Modificação", entry.getDescription(), false)
                    .setColor(new Color(118, 178, 2))
                    .setFooter("Servidor: proxy / rede");
            channel.sendMessageEmbeds(emb.build()).queue();
        });
        logger.info("[Discord] LuckPerms hook registrado (canal de logs unificado).");
    }

    public static void shutdown() {
        subscriptionToken = null;
    }
}