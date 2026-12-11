package net.mineskyproxy.discord.events;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.events.guild.member.update.GuildMemberUpdateBoostTimeEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.requests.restaction.CommandListUpdateAction;
import net.mineskyproxy.config.DiscordSettings;
import net.mineskyproxy.discord.DiscordService;
import net.mineskyproxy.discord.model.DiscordLink;
import net.mineskyproxy.discord.registering.CommandRegistering;
import net.mineskyproxy.utils.SimpleCommand;
import net.kyori.adventure.text.Component;

import java.util.Optional;
import java.util.UUID;

public class DiscordMisc extends ListenerAdapter {

    private final DiscordService discordService;

    public DiscordMisc(DiscordService discordService) {
        this.discordService = discordService;
    }

    @Override
    public void onReady(ReadyEvent e) {
        discordService.getLogger().info("[Discord] Modulo inicializado com sucesso (response {}).", e.getResponseNumber());

        DiscordSettings settings = discordService.getDiscordSettings();
        Guild guild = e.getJDA().getGuildById(settings.getGuildId());
        if (guild == null) {
            discordService.getLogger().warn("[Discord] Guild {} nao encontrada para registro de slash commands.", settings.getGuildId());
            return;
        }

        CommandListUpdateAction updateAction = guild.updateCommands();
        for (SimpleCommand command : CommandRegistering.DISCORD_COMMANDS) {
            updateAction.addCommands(Commands.slash(command.getName(), command.getDescription()));
            discordService.getLogger().info("[Discord] Registrando comando: {}", command.getName());
        }

        updateAction.addCommands(
                Commands.slash("nickname", "Altera seu apelido no discord")
                        .addOption(OptionType.STRING, "nickname", "Insira seu novo Nickname", true),
                Commands.slash("anunciar", "Broadcast de mensagem")
                        .addOption(OptionType.STRING, "broadcast", "Mensagem", true)
                        .addOption(OptionType.STRING, "imagem", "URL da imagem (opcional)", false)
                        .addOption(OptionType.BOOLEAN, "field", "Exibir campo com IP do servidor (padrão: sim)", false)
                        .setDefaultPermissions(DefaultMemberPermissions.enabledFor(Permission.ADMINISTRATOR))
        );

        updateAction.queue();
    }

    @Override
    public void onGuildMemberUpdateBoostTime(GuildMemberUpdateBoostTimeEvent e) {
        Guild guild = e.getGuild();
        DiscordSettings settings = discordService.getDiscordSettings();
        if (!guild.getId().equals(settings.getGuildId())) {
            return;
        }

        Member member = e.getMember();
        Optional<DiscordLink> link = discordService.getLinkRepository().findByDiscordId(member.getId());
        if (link.isEmpty() || !link.get().isLinked()) {
            return;
        }

        UUID uuid = link.get().getPlayerUuid();
        String uuidStr = uuid.toString();
        boolean boosting = member.isBoosting();
        String lpCommand = boosting
                ? "lp user " + uuidStr + " parent add booster"
                : "lp user " + uuidStr + " parent remove booster";

        discordService.getProxy().getCommandManager()
                .executeAsync(discordService.getProxy().getConsoleCommandSource(), lpCommand);

        discordService.getProxy().getPlayer(uuid).ifPresent(player -> {
            if (boosting) {
                player.sendMessage(Component.text(
                        "Obrigado por boostar nosso Discord! Sua tag foi recebida e permanecera enquanto o boost estiver ativo."));
            }
        });
    }
}
