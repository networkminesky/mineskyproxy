package net.mineskyproxy.discord;

import com.velocitypowered.api.proxy.Player;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.luckperms.api.LuckPermsProvider;
import net.mineskyproxy.config.DiscordSettings;
import net.mineskyproxy.discord.link.LinkCodeStore;
import net.mineskyproxy.discord.model.DiscordLink;

public final class LinkCompletionService {

    private final DiscordService discordService;

    public LinkCompletionService(DiscordService discordService) {
        this.discordService = discordService;
    }

    public void complete(Player player, String code) {
        String discordId = LinkCodeStore.getDiscordId(code);
        if (discordId == null) {
            player.sendMessage(net.mineskyproxy.utils.TextUtil.parse("&cEste código não existe ou é inválido."));
            return;
        }

        if (discordService.getJda() == null) {
            player.sendMessage(net.mineskyproxy.utils.TextUtil.parse("&cO bot do Discord ainda não está pronto. Tente novamente."));
            return;
        }

        discordService.getJda().retrieveUserById(discordId).queue(discordUser ->
                applyLink(player, code, discordUser)
        );
    }

    private void applyLink(Player player, String code, User discordUser) {
        DiscordLink linked = new DiscordLink(
                player.getUniqueId(),
                player.getUsername().toLowerCase(),
                discordUser.getId(),
                discordUser.getName(),
                "v"
        );

        boolean ok = discordService.getLinkRepository().saveLink(linked);
        if (!ok) {
            player.sendMessage(net.mineskyproxy.utils.TextUtil.parse("&cNão foi possível salvar o vinculo."));
            return;
        }

        discordService.getCache().applyLink(player.getUniqueId(), linked);
        player.sendMessage(net.mineskyproxy.utils.TextUtil.parse("&a✔ Sua conta foi vinculada com sucesso!"));

        discordUser.openPrivateChannel()
                .flatMap(channel -> channel.sendMessage("Sua conta de discord foi vinculada com o jogador: `" + player.getUsername() + "`!"))
                .queue();

        DiscordSettings settings = discordService.getDiscordSettings();
        Guild guild = discordService.getJda().getGuildById(settings.getGuildId());
        if (guild == null) {
            LinkCodeStore.remove(code);
            return;
        }

        guild.retrieveMemberById(discordUser.getId()).queue(member -> {
            Role linkedRole = guild.getRoleById(settings.getLinkedRoleId());
            if (member.isBoosting()) {
                discordService.getProxy().getCommandManager().executeAsync(
                        discordService.getProxy().getConsoleCommandSource(),
                        "lp user " + player.getUniqueId() + " parent add booster"
                );
                player.sendMessage(net.mineskyproxy.utils.TextUtil.parse("&aObrigado por boostar nosso Discord!"));
            }
            if (linkedRole != null) {
                guild.addRoleToMember(member, linkedRole).queue();
            }

            LuckPermsProvider.get().getUserManager().loadUser(player.getUniqueId()).thenAccept(lpUser -> {
                if (lpUser != null && discordService.getVipRolesListener() != null) {
                    discordService.getVipRolesListener().updateMemberVipRoles(lpUser, guild, member);
                }
            });

            String nick = discordUser.getName() + " [" + player.getUsername() + "]";
            if (nick.length() > 32) {
                member.modifyNickname("[" + player.getUsername() + "]").queue();
            } else {
                member.modifyNickname(nick).queue();
            }
        });

        LinkCodeStore.remove(code);
    }
}