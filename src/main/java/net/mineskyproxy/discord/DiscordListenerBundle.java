package net.mineskyproxy.discord;

import net.mineskyproxy.discord.events.DiscordCommands;
import net.mineskyproxy.discord.events.DiscordMessage;
import net.mineskyproxy.discord.events.DiscordMisc;
import net.mineskyproxy.discord.events.DiscordVoice;
import net.dv8tion.jda.api.hooks.EventListener;

/**
 * Instancia unica dos listeners JDA por ciclo de vida do {@link DiscordService}.
 */
public final class DiscordListenerBundle {

    private final DiscordMisc misc;
    private final DiscordCommands commands;
    private final DiscordVoice voice;
    private final DiscordMessage staffMessages;

    public DiscordListenerBundle(DiscordService discordService) {
        this.misc = new DiscordMisc(discordService);
        this.commands = new DiscordCommands(discordService);
        this.voice = new DiscordVoice(discordService);
        this.staffMessages = new DiscordMessage(discordService);
    }

    public EventListener[] asArray() {
        return new EventListener[]{misc, commands, voice, staffMessages};
    }
}