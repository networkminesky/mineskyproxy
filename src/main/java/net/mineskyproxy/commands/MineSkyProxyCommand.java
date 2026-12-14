package net.mineskyproxy.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.addons.Emojis;
import net.mineskyproxy.config.ProxyConfig;
import net.mineskyproxy.custom.CustomCommandService;

import java.util.List;
import java.util.Locale;

/**
 * Comando administrativo do MineSkyProxy: {@code /mineskyproxy reload}.
 */
public final class MineSkyProxyCommand implements SimpleCommand {

    public static final String PERMISSION = "mineskyproxy.admin";

    private final ProxyConfig config;
    private final CustomCommandService customCommandService;

    public MineSkyProxyCommand(ProxyConfig config, CustomCommandService customCommandService) {
        this.config = config;
        this.customCommandService = customCommandService;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        String[] args = invocation.arguments();

        if (!source.hasPermission(PERMISSION)) {
            source.sendMessage(config.getMessage("admin-only"));
            return;
        }

        if (args.length == 0 || !args[0].equalsIgnoreCase("reload")) {
            source.sendMessage(Component.text("Uso: /mineskyproxy reload", NamedTextColor.YELLOW));
            return;
        }

        config.load();
        MineSkyProxy plugin = MineSkyProxy.getInstance();
        if (plugin != null) {
            Emojis.load(plugin.getDataDirectory(), plugin.getLogger());
        }
        if (customCommandService != null) {
            customCommandService.reload();
        }
        source.sendMessage(config.getMessage("reloaded"));
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        String[] args = invocation.arguments();
        if (args.length <= 1) {
            String current = args.length == 1 ? args[0].toLowerCase(Locale.ROOT) : "";
            if ("reload".startsWith(current)) {
                return List.of("reload");
            }
        }
        return List.of();
    }
}
