package net.mineskyproxy.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.mineskyproxy.addons.Emojis;
import net.mineskyproxy.messaging.PrivateMessageService;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class TellCommand implements SimpleCommand {

    private final ProxyServer server;
    private final PrivateMessageService pmService;

    public TellCommand(ProxyServer server, PrivateMessageService pmService) {
        this.server = server;
        this.pmService = pmService;
    }

    @Override
    public void execute(Invocation invocation) {
        if (!(invocation.source() instanceof Player sender)) {
            invocation.source().sendMessage(Component.text("Apenas jogadores podem usar este comando.", NamedTextColor.RED));
            return;
        }

        String alias = invocation.alias().toLowerCase(Locale.ROOT);
        String[] args = invocation.arguments();

        if (alias.equals("socialspy") || alias.equals("spy")) {
            if (!sender.hasPermission(PrivateMessageService.PERMISSION_SOCIAL_SPY)) {
                sender.sendMessage(Component.text("Você não tem permissão para usar esse comando.", NamedTextColor.RED));
                return;
            }
            pmService.toggleSpy(sender);
            return;
        }

        if (alias.equals("r") || alias.equals("reply")) {
            if (args.length == 0) {
                sender.sendMessage(Component.text("Uso: /r <mensagem>", NamedTextColor.RED));
                return;
            }
            pmService.sendReply(sender, String.join(" ", args));
            return;
        }

        if (args.length == 0) {
            sender.sendMessage(Component.text("Uso: /tell <jogador> [mensagem]", NamedTextColor.RED));
            return;
        }

        if (args.length == 1) {
            pmService.promptQuickTell(sender, args[0]);
            return;
        }

        String message = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        pmService.sendTell(sender, args[0], message);
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        String alias = invocation.alias().toLowerCase(Locale.ROOT);
        String[] args = invocation.arguments();

        if (alias.equals("socialspy") || alias.equals("spy")) {
            return List.of();
        }

        if ((alias.equals("r") || alias.equals("reply")) || args.length > 1) {
            String lastArg = args.length > 0 ? args[args.length - 1] : "";
            return suggestEmojis(invocation.source(), lastArg);
        }

        String prefix = args.length == 1 ? args[0].toLowerCase(Locale.ROOT) : "";
        return server.getAllPlayers().stream()
                .filter(p -> pmService.isVisibleTo(invocation.source(), p))
                .map(Player::getUsername)
                .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                .sorted()
                .toList();
    }

    private List<String> suggestEmojis(CommandSource source, String current) {
        if (!current.startsWith(":")) {
            return List.of();
        }
        String lower = current.toLowerCase(Locale.ROOT);
        return Emojis.getKeys().stream()
                .filter(k -> Emojis.hasEmojiPermission(source, k))
                .map(k -> ":" + k + ":")
                .filter(tag -> tag.toLowerCase(Locale.ROOT).startsWith(lower))
                .toList();
    }
}
