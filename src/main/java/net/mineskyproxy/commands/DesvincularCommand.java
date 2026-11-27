package net.mineskyproxy.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.config.DiscordSettings;
import net.mineskyproxy.discord.model.DiscordLink;
import net.mineskyproxy.utils.TextUtil;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

public class DesvincularCommand implements SimpleCommand {

    private final MineSkyProxy plugin;

    public DesvincularCommand(MineSkyProxy plugin) {
        this.plugin = plugin;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        if (!(source instanceof Player player)) {
            source.sendMessage(TextUtil.parse("&cApenas jogadores podem executar este comando."));
            return;
        }

        String cached = plugin.getDiscordService().getCache().getCachedStatus(player.getUniqueId());
        if (cached != null && "nv".equalsIgnoreCase(cached)) {
            player.sendMessage(TextUtil.parse("&cVocê não tem conta vinculada."));
            return;
        }

        plugin.getServer().getScheduler().buildTask(plugin, () -> {
            Optional<DiscordLink> link = plugin.getDiscordService().getLinkRepository().findByUuid(player.getUniqueId());
            if (link.isEmpty() || !link.get().isLinked()) {
                player.sendMessage(TextUtil.parse("&cVocê não tem conta vinculada."));
                return;
            }

            DiscordLink current = link.get();
            boolean ok = plugin.getDiscordService().getLinkRepository().unlink(player.getUniqueId(), player.getUsername());
            if (!ok) {
                player.sendMessage(TextUtil.parse("&cErro ao desvincular."));
                return;
            }

            plugin.getDiscordService().getCache().updateCachedStatus(player.getUniqueId(), "nv");
            player.sendMessage(TextUtil.parse("&aSua conta foi desvinculada com sucesso."));

            if (plugin.getDiscordService().getJda() == null) {
                return;
            }

            DiscordSettings settings = plugin.getDiscordService().getDiscordSettings();
            Guild guild = plugin.getDiscordService().getJda().getGuildById(settings.getGuildId());
            if (guild == null) {
                return;
            }

            guild.retrieveMemberById(current.getDiscordId()).queue(member -> {
                Role linkedRole = guild.getRoleById(settings.getLinkedRoleId());
                if (linkedRole != null) {
                    guild.removeRoleFromMember(member, linkedRole).queue();
                    member.modifyNickname(member.getUser().getName()).queue();
                }
                if (plugin.getDiscordService().getVipRolesListener() != null) {
                    plugin.getDiscordService().getVipRolesListener().removeAllVipRoles(guild, member);
                }
            });
        }).schedule();
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        return Collections.emptyList();
    }
}