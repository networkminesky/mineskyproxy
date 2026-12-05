package net.mineskyproxy.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import net.kyori.adventure.text.Component;
import net.mineskyproxy.utils.StaffText;
import net.mineskyproxy.vanish.VanishCoordinator;

import java.util.List;
import java.util.Map;

public final class NetworkVanishCommand implements SimpleCommand {

    public static final String PERMISSION = "mineskyproxy.vanish.use";

    private final VanishCoordinator coordinator;

    public NetworkVanishCommand(VanishCoordinator coordinator) {
        this.coordinator = coordinator;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        String[] args = invocation.arguments();
        if (args.length > 0 && args[0].equalsIgnoreCase("list")) {
            sendList(source);
            return;
        }
        if (!(source instanceof Player player)) {
            source.sendMessage(StaffText.text("Apenas jogadores podem alternar o vanish.", StaffText.ERR));
            return;
        }
        if (!player.hasPermission(PERMISSION)) {
            player.sendMessage(StaffText.text("Você não pode usar o vanish da rede.", StaffText.ERR));
            return;
        }
        boolean vanished = coordinator.toggle(player);
        player.sendMessage(vanished
                ? StaffText.text("Vanish de rede ativado.", StaffText.OK)
                : StaffText.text("Vanish de rede desativado.", StaffText.WARN));
    }

    @Override
    public boolean hasPermission(Invocation invocation) {
        if (invocation.arguments().length > 0 && invocation.arguments()[0].equalsIgnoreCase("list")) {
            return !(invocation.source() instanceof Player) || invocation.source().hasPermission(PERMISSION);
        }
        return invocation.source().hasPermission(PERMISSION);
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        if (invocation.arguments().length <= 1) {
            String prefix = invocation.arguments().length == 0 ? "" : invocation.arguments()[0].toLowerCase();
            if ("list".startsWith(prefix)) {
                return List.of("list");
            }
        }
        return List.of();
    }

    private void sendList(CommandSource source) {
        Map<String, List<String>> grouped = coordinator.onlineVanishedByServer();
        if (grouped.isEmpty()) {
            source.sendMessage(StaffText.text("Nenhum jogador em vanish na rede.", StaffText.MUTED));
            return;
        }
        Component message = StaffText.text("Vanish na rede", StaffText.OK);
        for (Map.Entry<String, List<String>> entry : grouped.entrySet()) {
            message = message.append(Component.newline())
                    .append(StaffText.text(entry.getKey() + ": ", StaffText.MUTED))
                    .append(StaffText.text(String.join(", ", entry.getValue()), StaffText.WHITE));
        }
        source.sendMessage(message);
    }
}
