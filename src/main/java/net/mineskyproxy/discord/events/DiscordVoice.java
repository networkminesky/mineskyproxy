package net.mineskyproxy.discord.events;

import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.mineskyproxy.discord.DiscordService;
import net.mineskyproxy.discord.model.DiscordLink;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class DiscordVoice extends ListenerAdapter {

    public static final ConcurrentHashMap<String, String> IN_VOICE = new ConcurrentHashMap<>();

    private final DiscordService discordService;

    public DiscordVoice(DiscordService discordService) {
        this.discordService = discordService;
    }

    @Override
    public void onGuildVoiceUpdate(GuildVoiceUpdateEvent event) {
        Member member = event.getMember();
        discordService.getProxy().getScheduler().buildTask(discordService.getPlugin(), () -> {
            Optional<DiscordLink> link = discordService.getLinkRepository().findByDiscordId(member.getId());
            if (link.isEmpty()) {
                return;
            }
            String uuid = link.get().getPlayerUuid().toString();
            if (event.getChannelJoined() == null) {
                IN_VOICE.remove(uuid);
            } else {
                IN_VOICE.put(uuid, event.getChannelJoined().getName());
            }
        }).schedule();
    }
}