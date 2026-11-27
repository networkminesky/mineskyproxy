package net.mineskyproxy.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.utils.TextUtil;

import java.util.Collections;
import java.util.List;

public class VincularCommand implements SimpleCommand {

    private final MineSkyProxy plugin;

    public VincularCommand(MineSkyProxy plugin) {
        this.plugin = plugin;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        if (!(source instanceof Player player)) {
            source.sendMessage(TextUtil.parse("&cApenas jogadores podem executar este comando."));
            return;
        }

        String status = plugin.getDiscordService().getCache().getCachedStatus(player.getUniqueId());
        if (status == null) {
            player.sendMessage(TextUtil.parse("&cSeus dados ainda estão sendo carregados. Tente novamente."));
            return;
        }
        if ("v".equalsIgnoreCase(status)) {
            player.sendMessage(TextUtil.parse("&cSua conta já está vinculada! Use /desvincular."));
            return;
        }

        String[] args = invocation.arguments();
        if (args.length == 0) {
            player.sendMessage(TextUtil.parse("&cUse /vincular no Discord e informe o código aqui: /vincular <codigo>"));
            return;
        }

        plugin.getServer().getScheduler()
                .buildTask(plugin, () -> plugin.getDiscordService().getLinkCompletionService().complete(player, args[0]))
                .schedule();
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        return Collections.emptyList();
    }
}