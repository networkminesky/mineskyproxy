package net.mineskyproxy.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.text.Component;
import net.mineskyproxy.managers.VanishManager;
import net.mineskyproxy.utils.StaffText;

import java.util.List;

public final class FindCommand implements SimpleCommand {

    public static final String PERMISSION = "mineskyproxy.find";
    public static final String SEE_VANISHED = "mineskyproxy.vanish.see";

    private final ProxyServer proxy;
    private final VanishManager vanishManager;

    public FindCommand(ProxyServer proxy, VanishManager vanishManager) {
        this.proxy = proxy;
        this.vanishManager = vanishManager;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        if (!source.hasPermission(PERMISSION)) {
            source.sendMessage(StaffText.text("Você não pode usar /find.", StaffText.ERR));
            return;
        }
        String[] args = invocation.arguments();
        if (args.length < 1) {
            source.sendMessage(StaffText.text("Use ", StaffText.WARN)
                    .append(StaffText.text("/find jogador", StaffText.WHITE))
                    .append(StaffText.text(".", StaffText.WARN)));
            return;
        }
        Player target = proxy.getPlayer(args[0]).orElse(null);
        boolean seeVanished = canSeeVanished(source);
        if (target == null || (vanishManager.isVanished(target.getUniqueId()) && !seeVanished)) {
            source.sendMessage(StaffText.text("Jogador não encontrado.", StaffText.ERR));
            return;
        }
        String server = target.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse("?");
        boolean vanished = vanishManager.isVanished(target.getUniqueId());
        Component message = StaffText.text(target.getUsername(), StaffText.WHITE)
                .append(StaffText.text(" está em ", StaffText.MUTED))
                .append(StaffText.text(server, StaffText.INFO));
        if (vanished) {
            message = message.append(StaffText.text(" [V]", StaffText.WARN));
        }
        source.sendMessage(message);
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        if (invocation.arguments().length > 1) {
            return List.of();
        }
        String prefix = invocation.arguments().length == 0 ? "" : invocation.arguments()[0].toLowerCase();
        boolean seeVanished = canSeeVanished(invocation.source());
        return proxy.getAllPlayers().stream()
                .filter(player -> seeVanished || !vanishManager.isVanished(player.getUniqueId()))
                .map(Player::getUsername)
                .filter(name -> name.toLowerCase().startsWith(prefix))
                .toList();
    }

    @Override
    public boolean hasPermission(Invocation invocation) {
        return invocation.source().hasPermission(PERMISSION);
    }

    private static boolean canSeeVanished(CommandSource source) {
        return !(source instanceof Player) || source.hasPermission(SEE_VANISHED);
    }
}
