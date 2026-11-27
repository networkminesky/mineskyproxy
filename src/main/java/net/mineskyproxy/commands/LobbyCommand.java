package net.mineskyproxy.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

public class LobbyCommand implements SimpleCommand {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final String LOBBY_SERVER = "lobby";

    private final ProxyServer server;

    public LobbyCommand(ProxyServer server) {
        this.server = server;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        if (!(source instanceof Player player)) {
            source.sendMessage(MINI_MESSAGE.deserialize("<red>Apenas jogadores podem usar este comando.</red>"));
            return;
        }

        boolean alreadyInLobby = player.getCurrentServer()
                .map(conn -> conn.getServerInfo().getName().equalsIgnoreCase(LOBBY_SERVER))
                .orElse(false);

        if (alreadyInLobby) {
            player.sendMessage(MINI_MESSAGE.deserialize("<yellow>Você já está no lobby!</yellow>"));
            return;
        }

        Optional<RegisteredServer> lobbyOpt = server.getServer(LOBBY_SERVER);
        if (lobbyOpt.isEmpty()) {
            player.sendMessage(MINI_MESSAGE.deserialize("<red>O servidor lobby está indisponível no momento.</red>"));
            return;
        }

        player.sendMessage(MINI_MESSAGE.deserialize("<#b3ffae><bold>MineSky</bold></#b3ffae> <dark_gray>|</dark_gray> <gray>Conectando ao lobby...</gray>"));

        player.createConnectionRequest(lobbyOpt.get()).connect().thenAccept(result -> {
            if (!result.isSuccessful()) {
                Component reason = result.getReasonComponent()
                        .orElse(MINI_MESSAGE.deserialize("<red>Não foi possível conectar ao lobby.</red>"));
                player.sendMessage(reason);
            }
        });
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        return Collections.emptyList();
    }
}