package net.mineskyproxy.discord.events;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.minesky.api.messaging.Messaging;
import net.minesky.core.messaging.MessageType;
import net.mineskyproxy.channel.ProxyChannel;
import net.mineskyproxy.commands.StaffChatCommand;
import net.mineskyproxy.discord.DiscordService;
import net.mineskyproxy.discord.model.DiscordLink;
import org.bson.Document;

/**
 * Unico handler de mensagens do canal de staff no Discord ({@code staff-channel-id}).
 */
public class DiscordMessage extends ListenerAdapter {

    public static final String PAYLOAD_SOURCE = "mineskyproxy-discord-staff";

    private final DiscordService discordService;

    public DiscordMessage(DiscordService discordService) {
        this.discordService = discordService;
    }

    @Override
    public void onMessageReceived(MessageReceivedEvent event) {
        if (!event.isFromGuild() || event.getAuthor().isBot() || event.isWebhookMessage()) {
            return;
        }

        String staffChannelId = discordService.getDiscordSettings().getStaffChannelId();
        if (staffChannelId == null || staffChannelId.isBlank()) {
            return;
        }

        if (!event.getChannel().getId().equals(staffChannelId)) {
            return;
        }

        String content = event.getMessage().getContentDisplay();
        if (!event.getMessage().getAttachments().isEmpty()) {
            StringBuilder attachments = new StringBuilder();
            for (var attachment : event.getMessage().getAttachments()) {
                attachments.append(" [").append(attachment.getFileName()).append("]");
            }
            content = content.isEmpty() ? attachments.toString().trim() : content + " " + attachments;
        }

        if (content.trim().isEmpty()) {
            return;
        }

        String authorName = getAuthorName(event);
        deliverStaffFromDiscord(authorName, content);
    }

    private void deliverStaffFromDiscord(String authorName, String msg) {
        Component line = buildStaffChatComponent(authorName, msg);

//        if (Messaging.hasObserver()) {
//            String serialized = GsonComponentSerializer.gson().serialize(line);
//            Document payload = new Document("component", serialized)
//                    .append("author", authorName)
//                    .append("source", PAYLOAD_SOURCE);
//            Messaging.publish(ProxyChannel.MAIN_CHANNEL, ProxyChannel.SUB_DISCORD, MessageType.DOCUMENT, payload);
//            return;
//        }

        deliverStaffLocally(discordService.getProxy(), line);
    }

    private static Component buildStaffChatComponent(String authorName, String msg) {
        Component discordTag = Component.text("[Discord] ", NamedTextColor.BLUE)
                .hoverEvent(HoverEvent.showText(Component.text("Mensagem enviada via Discord", NamedTextColor.GRAY)));

        return Component.text("[s] ", NamedTextColor.DARK_RED)
                .append(discordTag)
                .append(Component.text(authorName, NamedTextColor.RED))
                .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                .append(Component.text(msg, TextColor.fromHexString("#ffa8a8")));
    }

    static void deliverStaffLocally(ProxyServer proxy, Component line) {
        if (proxy == null) {
            return;
        }
        proxy.getConsoleCommandSource().sendMessage(line);
        for (Player player : proxy.getAllPlayers()) {
            if (player.hasPermission(StaffChatCommand.PERMISSION)) {
                player.sendMessage(line);
            }
        }
    }

    private String getAuthorName(MessageReceivedEvent event) {
        String discordId = event.getAuthor().getId();
        String fallback = event.getMember() != null ? event.getMember().getEffectiveName() : event.getAuthor().getName();

        String cached = discordService.getCache().getCachedNicknameByDiscordId(discordId);
        if (cached != null && !cached.isBlank()) {
            return cached;
        }

        return discordService.getLinkRepository().findByDiscordId(discordId)
                .map(DiscordLink::getLatestNickname)
                .filter(nick -> nick != null && !nick.isBlank())
                .map(nick -> {
                    discordService.getCache().updateCachedNicknameByDiscordId(discordId, nick);
                    return nick;
                })
                .orElse(fallback);
    }
}