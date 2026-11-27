package net.mineskyproxy.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.database.DualLinkRepository;
import net.mineskyproxy.utils.TextUtil;

import java.util.Collections;
import java.util.List;

public class LinkMigrateCommand implements SimpleCommand {

    public static final String PERMISSION = "mineskyproxy.link.migrate";

    private final MineSkyProxy plugin;

    public LinkMigrateCommand(MineSkyProxy plugin) {
        this.plugin = plugin;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        if (!source.hasPermission(PERMISSION)) {
            source.sendMessage(TextUtil.parse("&cSem permissão."));
            return;
        }

        DualLinkRepository repository = plugin.getDualLinkRepository();
        if (repository.isMigrationRunning()) {
            source.sendMessage(TextUtil.parse("&eMigração já está em execução."));
            return;
        }

        source.sendMessage(TextUtil.parse("&aIniciando migração de vínculos Mainframe -> MariaDB em segundo plano..."));
        repository.migrateAllFromLegacy().whenComplete((result, error) -> {
            if (error != null) {
                source.sendMessage(TextUtil.parse("&cMigração falhou: " + error.getMessage()));
                return;
            }
            source.sendMessage(TextUtil.parse("&aMigração concluída. Sucesso: &f" + result.success() + " &a| Falhas: &f" + result.failed()));
        });
    }

    @Override
    public boolean hasPermission(Invocation invocation) {
        return invocation.source().hasPermission(PERMISSION);
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        return Collections.emptyList();
    }
}