package net.mineskyproxy.messaging;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.mineskyproxy.addons.Emojis;
import net.mineskyproxy.managers.TellManager;
import net.mineskyproxy.managers.VanishManager;
import net.mineskyproxy.mute.MuteEntry;
import net.mineskyproxy.mute.MuteSyncService;

import java.util.Optional;
import java.util.UUID;

public final class PrivateMessageService {

    public static final String PERMISSION_SEND_TO_VANISHED = "mineskyproxy.tell.sendtovanished";
    public static final String PERMISSION_SOCIAL_SPY = "minesky.spy";

    private final ProxyServer server;
    private final TellManager tellManager;
    private final VanishManager vanishManager;
    private final MuteSyncService muteSyncService;

    public PrivateMessageService(ProxyServer server, TellManager tellManager, VanishManager vanishManager,
                                 MuteSyncService muteSyncService) {
        this.server = server;
        this.tellManager = tellManager;
        this.vanishManager = vanishManager;
        this.muteSyncService = muteSyncService;
    }

    public void sendTell(Player sender, String targetName, String rawMessage) {
        Optional<Player> targetOpt = resolveVisiblePlayer(sender, targetName);
        if (targetOpt.isEmpty()) {
            sender.sendMessage(Component.text("Jogador ", NamedTextColor.RED)
                    .append(Component.text(targetName, NamedTextColor.WHITE))
                    .append(Component.text(" não encontrado ou offline.", NamedTextColor.RED)));
            return;
        }
        sendTell(sender, targetOpt.get(), rawMessage);
    }

    public void sendReply(Player sender, String rawMessage) {
        UUID partnerId = tellManager.getLastTell(sender.getUniqueId());
        Player target = partnerId != null ? server.getPlayer(partnerId).orElse(null) : null;

        if (target == null || !isVisibleTo(sender, target)) {
            sender.sendMessage(Component.text("Você não tem ninguém para responder ou o jogador saiu.", NamedTextColor.RED));
            return;
        }
        sendTell(sender, target, rawMessage);
    }

    public void promptQuickTell(Player sender, String targetName) {
        Optional<Player> targetOpt = resolveVisiblePlayer(sender, targetName);
        if (targetOpt.isEmpty()) {
            sender.sendMessage(Component.text("Jogador ", NamedTextColor.RED)
                    .append(Component.text(targetName, NamedTextColor.WHITE))
                    .append(Component.text(" não encontrado ou offline.", NamedTextColor.RED)));
            return;
        }
        Player target = targetOpt.get();
        if (sender.equals(target)) {
            sender.sendMessage(Component.text("Você não pode enviar mensagem privada para si mesmo.", NamedTextColor.RED));
            return;
        }

        sender.sendMessage(
                Component.text("Clique aqui para escrever uma mensagem para ", NamedTextColor.GRAY)
                        .append(Component.text(target.getUsername(), NamedTextColor.WHITE))
                        .hoverEvent(HoverEvent.showText(Component.text("Abrir comando /tell " + target.getUsername(), NamedTextColor.YELLOW)))
                        .clickEvent(ClickEvent.suggestCommand("/tell " + target.getUsername() + " "))
        );
    }

    public void sendTell(Player sender, Player target, String rawMessage) {
        if (rawMessage == null || rawMessage.isBlank()) {
            return;
        }
        if (isMuted(sender)) {
            return;
        }
        if (sender.equals(target)) {
            sender.sendMessage(Component.text("Você não pode enviar mensagem privada para si mesmo.", NamedTextColor.RED));
            return;
        }
        if (!isVisibleTo(sender, target)) {
            sender.sendMessage(Component.text("Esse jogador não existe ou não está online.", NamedTextColor.RED));
            return;
        }

        String cleanMessage = rawMessage.trim();
        String senderServer = currentServerName(sender);
        String targetServer = currentServerName(target);

        TellTheme senderTheme = TellTheme.fromServer(senderServer);
        TellTheme targetTheme = TellTheme.fromServer(targetServer);

        Component senderMsg = Emojis.formatToComponent(cleanMessage, senderTheme.emojiBaseFormat(), sender);
        Component targetMsg = Emojis.formatToComponent(cleanMessage, targetTheme.emojiBaseFormat(), sender);

        sender.sendMessage(senderTheme.formatOutgoing(target.getUsername(), targetServer, senderMsg));
        target.sendMessage(targetTheme.formatIncoming(sender.getUsername(), senderServer, targetMsg));

        try {
            target.playSound(targetTheme.notificationSound(), Sound.Emitter.self());
        } catch (Exception ignored) {
        }

        tellManager.setLastTell(sender.getUniqueId(), target.getUniqueId());
        tellManager.setLastTell(target.getUniqueId(), sender.getUniqueId());

        broadcastSpy(sender, senderServer, target, targetServer, cleanMessage);
    }

    private boolean isMuted(Player sender) {
        if (muteSyncService == null) {
            return false;
        }
        MuteEntry mute = muteSyncService.getActiveMute(sender.getUniqueId());
        if (mute == null) {
            return false;
        }
        sender.sendMessage(MuteSyncService.formatMuteMessage(mute));
        return true;
    }

    public void toggleSpy(Player staff) {
        boolean enabled = tellManager.toggleSpy(staff.getUniqueId());
        if (enabled) {
            staff.sendMessage(Component.text("SocialSpy ativado!", NamedTextColor.GREEN));
        } else {
            staff.sendMessage(Component.text("SocialSpy desativado!", NamedTextColor.RED));
        }
    }

    public boolean isVisibleTo(CommandSource viewer, Player target) {
        return !vanishManager.isVanished(target.getUniqueId())
                || viewer.hasPermission(PERMISSION_SEND_TO_VANISHED);
    }

    private Optional<Player> resolveVisiblePlayer(Player viewer, String name) {
        return server.getPlayer(name).filter(target -> isVisibleTo(viewer, target));
    }

    private void broadcastSpy(Player sender, String senderServer, Player target, String targetServer, String cleanMessage) {
        Component spyBody = Emojis.formatToComponent(cleanMessage, "<#e6e6e6>", sender);
        Component spyLine = TellTheme.formatSpy(sender.getUsername(), senderServer, target.getUsername(), targetServer, spyBody);

        server.getAllPlayers().stream()
                .filter(p -> p.hasPermission(PERMISSION_SOCIAL_SPY))
                .filter(p -> tellManager.hasSpy(p.getUniqueId()))
                .filter(p -> !p.equals(sender) && !p.equals(target))
                .forEach(p -> p.sendMessage(spyLine));

        server.getConsoleCommandSource().sendMessage(spyLine);
    }

    private static String currentServerName(Player player) {
        return player.getCurrentServer()
                .map(conn -> conn.getServerInfo().getName())
                .orElse(null);
    }
}
