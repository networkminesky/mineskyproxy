package net.mineskyproxy.commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import net.kyori.adventure.text.Component;
import net.mineskyproxy.managers.VanishManager;
import net.mineskyproxy.utils.StaffText;

public class GlobalList {

    public static final String SEE_VANISHED = "mineskyproxy.vanish.see";

    public static BrigadierCommand createBrigadierCommand(final ProxyServer proxy, final VanishManager vanishManager) {
        LiteralCommandNode<CommandSource> staffNode = BrigadierCommand.literalArgumentBuilder("glist")
                .requires(a -> a.hasPermission("mineskyproxy.glist"))
                .executes(context -> {
                    CommandSource source = context.getSource();
                    boolean seeVanished = !(source instanceof Player) || source.hasPermission(SEE_VANISHED);

                    int total = (int) proxy.getAllPlayers().stream()
                            .filter(player -> seeVanished || !vanishManager.isVanished(player.getUniqueId()))
                            .count();
                    Component t = StaffText.text("No total: ", StaffText.MUTED)
                            .append(StaffText.text(total + " jogadores online.", StaffText.WHITE));

                    for (RegisteredServer s : proxy.getAllServers()) {
                        int amount = (int) s.getPlayersConnected().stream()
                                .filter(player -> seeVanished || !vanishManager.isVanished(player.getUniqueId()))
                                .count();
                        int hidden = s.getPlayersConnected().size() - amount;
                        Component line = StaffText.text(s.getServerInfo().getName(), StaffText.INFO)
                                .append(StaffText.text(" (", StaffText.MUTED))
                                .append(StaffText.text(Integer.toString(amount), StaffText.WHITE))
                                .append(StaffText.text(")", StaffText.MUTED));
                        if (seeVanished && hidden > 0) {
                            line = line.append(StaffText.text(" [+" + hidden + "V]", StaffText.WARN));
                        }
                        t = t.appendNewline().append(line);
                    }

                    source.sendMessage(t);

                    return Command.SINGLE_SUCCESS;
                })
                .build();

        return new BrigadierCommand(staffNode);
    }
}