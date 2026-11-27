package net.mineskyproxy.discord.events;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.luckperms.api.LuckPermsProvider;
import net.mineskyproxy.config.DiscordSettings;
import net.mineskyproxy.discord.DiscordService;
import net.mineskyproxy.discord.link.LinkCodeStore;
import net.mineskyproxy.discord.model.DiscordLink;
import net.mineskyproxy.utils.TextUtil;

import java.awt.Color;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class DiscordCommands extends ListenerAdapter {

    private final DiscordService discordService;

    public DiscordCommands(DiscordService discordService) {
        this.discordService = discordService;
    }

    @Override
    public void onSlashCommandInteraction(SlashCommandInteractionEvent event) {
        String cmd = event.getName().toLowerCase();
        Member member = event.getMember();
        if (member == null) {
            return;
        }

        switch (cmd) {
            case "versao", "ip" -> handleIp(event);
            case "site" -> handleSite(event);
            case "convite" -> handleInvite(event);
            case "loja" -> handleStore(event);
            case "vincular" -> handleLink(event, member);
            case "desvincular" -> handleUnlink(event, member);
            case "nickname" -> handleNickname(event, member);
            case "anunciar" -> handleAnnounce(event, member);
            default -> {
            }
        }
    }

    private void handleIp(SlashCommandInteractionEvent event) {
        event.deferReply().queue();
        EmbedBuilder eb = new EmbedBuilder()
                .setTitle("🔗 **IP do Servidor**")
                .addField(":desktop: Java Edition (Computadores)", "> **IP:** jogar.minesky.com.br\n> **Versão:** 26.1.2", false)
                .addField(":mobile_phone: Bedrock (Celular & Console)", "> **IP:** jogar.minesky.com.br\n> **Porta:** 19132", false)
                .addField("Dúvidas de como entrar?", "Confira nossa seção na wiki [clicando aqui](https://wiki.minesky.com.br/tutorial/guias-rapidos/como-entrar-no-servidor)", false)
                .setThumbnail("https://minesky.com.br/logo-min.png")
                .setColor(new Color(0, 98, 255))
                .setFooter("MineSky Server ©️ 2026", "https://i.imgur.com/FZsSpLK.png");
        event.getHook().sendMessageEmbeds(eb.build()).queue();
    }

    private void handleSite(SlashCommandInteractionEvent event) {
        event.deferReply().queue();
        event.getHook().sendMessageEmbeds(infoEmbed("📰 **Site:**", "Confira o site do servidor aqui:\n> https://minesky.com.br")).queue();
    }

    private void handleInvite(SlashCommandInteractionEvent event) {
        event.deferReply().queue();
        event.getHook().sendMessageEmbeds(infoEmbed("<:minesky:902615387798126622> **Discord**", "> https://minesky.com.br/discord")).queue();
    }

    private void handleStore(SlashCommandInteractionEvent event) {
        event.deferReply().queue();
        event.getHook().sendMessageEmbeds(infoEmbed("🛍 **Loja**", "> https://loja.minesky.com.br/")).queue();
    }

    private MessageEmbed infoEmbed(String title, String description) {
        return new EmbedBuilder()
                .setTitle(title)
                .setDescription(description)
                .setThumbnail("https://minesky.com.br/logo-min.png")
                .setColor(new Color(0, 98, 255))
                .setFooter("MineSky Server ©️ 2026", "https://i.imgur.com/FZsSpLK.png")
                .build();
    }

    private void handleLink(SlashCommandInteractionEvent event, Member member) {
        event.deferReply(true).queue();
        InteractionHook hook = event.getHook();

        Optional<DiscordLink> existing = discordService.getLinkRepository().findByDiscordId(member.getId());
        if (existing.isPresent() && existing.get().isLinked()) {
            hook.sendMessage("Seu discord já está vinculado a uma conta! Utilize /desvincular caso queira desvincular sua conta.")
                    .setEphemeral(true).queue();
            return;
        }

        String existingCode = LinkCodeStore.findCodeForDiscordId(member.getId());
        if (existingCode != null) {
            hook.sendMessage("Você já está vinculando sua conta! Seu código é ``" + existingCode + "``. No jogo digite ``/vincular " + existingCode + "``")
                    .setEphemeral(true).queue();
            return;
        }

        String code = LinkCodeStore.put(member.getId());
        hook.sendMessage("Seu código de vinculação é ``" + code + "``!\n\nNo jogo digite ``/vincular " + code + "``")
                .setEphemeral(true).queue();
    }

    private void handleUnlink(SlashCommandInteractionEvent event, Member member) {
        event.deferReply(true).queue();
        InteractionHook hook = event.getHook();
        DiscordSettings settings = discordService.getDiscordSettings();

        Optional<DiscordLink> linkOptional = discordService.getLinkRepository().findByDiscordId(member.getId());
        if (linkOptional.isEmpty() || !linkOptional.get().isLinked()) {
            hook.sendMessage("Seu discord não está vinculado.").setEphemeral(true).queue();
            return;
        }

        DiscordLink link = linkOptional.get();
        boolean ok = discordService.getLinkRepository().unlink(link.getPlayerUuid(), link.getLatestNickname());
        if (!ok) {
            hook.sendMessage("Um erro ocorreu ao desvincular no banco de dados.").setEphemeral(true).queue();
            return;
        }

        discordService.getCache().updateCachedStatus(link.getPlayerUuid(), "nv");
        discordService.getProxy().getPlayer(link.getPlayerUuid()).ifPresent(player ->
                player.sendMessage(TextUtil.parse("&cSua conta do Minecraft foi desvinculada com sucesso.")));

        Guild guild = discordService.getJda().getGuildById(settings.getGuildId());
        if (guild != null) {
            Role linkedRole = guild.getRoleById(settings.getLinkedRoleId());
            if (linkedRole != null) {
                member.modifyNickname(member.getUser().getName()).queue();
                guild.removeRoleFromMember(member, linkedRole).queue();
            }
            if (discordService.getVipRolesListener() != null) {
                discordService.getVipRolesListener().removeAllVipRoles(guild, member);
            }
        }

        hook.sendMessage("Sua conta foi desvinculada com sucesso da conta de Minecraft: " + link.getLatestNickname())
                .setEphemeral(true).queue();
    }

    private void handleNickname(SlashCommandInteractionEvent event, Member member) {
        event.deferReply().queue();
        InteractionHook hook = event.getHook();

        DiscordSettings settings = discordService.getDiscordSettings();
        Role linkedRole = event.getGuild().getRoleById(settings.getLinkedRoleId());
        if (linkedRole == null || !member.getRoles().contains(linkedRole)) {
            hook.sendMessageEmbeds(new EmbedBuilder()
                    .setTitle("❌️ Apenas jogadores com conta vinculada podem trocar o nickname no Discord!")
                    .setColor(new Color(212, 23, 23))
                    .build()).setEphemeral(true).queue();
            return;
        }

        Optional<DiscordLink> link = discordService.getLinkRepository().findByDiscordId(member.getId());
        if (link.isEmpty() || !link.get().isLinked()) {
            hook.sendMessage("Seu discord não está vinculado.").setEphemeral(true).queue();
            return;
        }

        String mcNick = link.get().getLatestNickname();
        String requested = event.getOption("nickname").getAsString();
        String nickToChange = requested + " [" + mcNick + "]";
        if (nickToChange.length() > 32) {
            hook.sendMessageEmbeds(new EmbedBuilder()
                    .setTitle("❌️ O nickname escolhido é muito grande!")
                    .setColor(new Color(212, 23, 23))
                    .build()).setEphemeral(true).queue();
            return;
        }

        member.modifyNickname(nickToChange).queue(
                success -> hook.sendMessageEmbeds(new EmbedBuilder()
                        .setTitle("✔️ Nickname alterado para ``" + nickToChange + "``")
                        .setColor(new Color(30, 194, 27))
                        .build()).queue(),
                error -> hook.sendMessage("❌ Não foi possível alterar seu apelido.").setEphemeral(true).queue()
        );
    }

    private void handleAnnounce(SlashCommandInteractionEvent event, Member member) {
        event.deferReply(true).queue();
        if (!member.hasPermission(Permission.ADMINISTRATOR)) {
            event.getHook().sendMessage("❌ Você não tem permissão para usar este comando.").queue();
            return;
        }

        Guild guild = event.getGuild();
        if (guild == null) {
            event.getHook().sendMessage("❌ Este comando só pode ser usado em servidores.").queue();
            return;
        }

        String broadcast = event.getOption("broadcast").getAsString();
        event.getHook().sendMessage("⏳ Iniciando envio dos anúncios...").queue();

        guild.loadMembers().onSuccess(members -> {
            List<Member> targets = members.stream().filter(m -> !m.getUser().isBot()).toList();
            for (int i = 0; i < targets.size(); i++) {
                Member target = targets.get(i);
                int delaySeconds = i * 2;
                MessageEmbed embed = new EmbedBuilder()
                        .setTitle("Olá, " + target.getEffectiveName() + "!")
                        .setDescription(broadcast.replace("\\n", "\n"))
                        .setColor(new Color(0, 98, 255))
                        .addField("Jogue agora, de graça!", ":video_game: **IP:** ``jogar.minesky.com.br``", false)
                        .build();

                discordService.getProxy().getScheduler()
                        .buildTask(discordService.getPlugin(), () ->
                                target.getUser().openPrivateChannel().queue(privateChannel ->
                                        privateChannel.sendMessageEmbeds(embed).queue()
                                ))
                        .delay(delaySeconds, TimeUnit.SECONDS)
                        .schedule();
            }
        });
    }
}