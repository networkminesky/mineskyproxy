package net.mineskyproxy.hooks.discord;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.event.EventBus;
import net.luckperms.api.event.node.NodeAddEvent;
import net.luckperms.api.event.node.NodeRemoveEvent;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.config.DiscordSettings;
import net.mineskyproxy.discord.DiscordService;
import net.mineskyproxy.discord.model.DiscordLink;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class VipDiscordRolesListener {

    private final MineSkyProxy plugin;
    private final DiscordService discordService;
    private final Logger logger;

    private String guildId;
    private String roleIronId;
    private String roleGoldId;
    private String roleDiamondId;
    private String roleNetheriteId;
    private String roleRubiId;

    public VipDiscordRolesListener(MineSkyProxy plugin, DiscordService discordService, Logger logger) {
        this.plugin = plugin;
        this.discordService = discordService;
        this.logger = logger;
    }

    public void register() {
        if (!DiscordLuckPermsHook.isAvailable()) {
            logger.warn("[VIP-Sync] LuckPerms indisponivel.");
            return;
        }

        DiscordSettings.VipRoleSettings vip = discordService.getDiscordSettings().getVipRoles();
        this.guildId = vip.guildId();
        this.roleIronId = vip.roleIron();
        this.roleGoldId = vip.roleGold();
        this.roleDiamondId = vip.roleDiamond();
        this.roleNetheriteId = vip.roleNetherite();
        this.roleRubiId = vip.roleRubi();

        LuckPerms luckPerms = LuckPermsProvider.get();
        EventBus eventBus = luckPerms.getEventBus();
        eventBus.subscribe(plugin, NodeAddEvent.class, this::onNodeAdd);
        eventBus.subscribe(plugin, NodeRemoveEvent.class, this::onNodeRemove);
    }

    public void unregister() {
    }

    private void onNodeAdd(NodeAddEvent event) {
        if (!event.isUser()) {
            return;
        }
        UUID uuid = ((net.luckperms.api.model.user.User) event.getTarget()).getUniqueId();
        handleNodeEvent(event.getNode().getKey(), uuid);
    }

    private void onNodeRemove(NodeRemoveEvent event) {
        if (!event.isUser()) {
            return;
        }
        UUID uuid = ((net.luckperms.api.model.user.User) event.getTarget()).getUniqueId();
        handleNodeEvent(event.getNode().getKey(), uuid);
    }

    private void handleNodeEvent(String nodeKey, UUID uuid) {
        if (!isVipRelatedNode(nodeKey)) {
            return;
        }
        discordService.getProxy().getScheduler()
                .buildTask(plugin, () -> syncDiscordRoles(uuid))
                .delay(1L, TimeUnit.SECONDS)
                .schedule();
    }

    public void syncDiscordRoles(UUID uuid) {
        Optional<DiscordLink> link = discordService.getLinkRepository().findByUuid(uuid);
        if (link.isEmpty() || !link.get().isLinked()) {
            return;
        }

        String discordId = link.get().getDiscordId();
        JDA jda = discordService.getJda();
        if (jda == null) {
            return;
        }

        Guild guild = jda.getGuildById(guildId);
        if (guild == null) {
            return;
        }

        LuckPermsProvider.get().getUserManager().loadUser(uuid).thenAccept(lpUser -> {
            if (lpUser == null) {
                return;
            }
            guild.retrieveMemberById(discordId).queue(member -> updateMemberVipRoles(lpUser, guild, member));
        });
    }

    public void updateMemberVipRoles(net.luckperms.api.model.user.User lpUser, Guild guild, Member member) {
        boolean hasRubi = hasDirectVip(lpUser, "rubi");
        boolean hasNetherite = !hasRubi && hasDirectVip(lpUser, "netherite");
        boolean hasDiamond = !hasRubi && !hasNetherite && hasDirectVip(lpUser, "diamante");
        boolean hasGold = !hasRubi && !hasNetherite && !hasDiamond && hasDirectVip(lpUser, "ouro");
        boolean hasIron = !hasRubi && !hasNetherite && !hasDiamond && !hasGold && hasDirectVip(lpUser, "ferro");

        updateRoleState(guild, member, roleRubiId, hasRubi);
        updateRoleState(guild, member, roleNetheriteId, hasNetherite);
        updateRoleState(guild, member, roleDiamondId, hasDiamond);
        updateRoleState(guild, member, roleGoldId, hasGold);
        updateRoleState(guild, member, roleIronId, hasIron);
    }

    private boolean hasDirectVip(net.luckperms.api.model.user.User lpUser, String groupName) {
        return lpUser.getNodes().stream().anyMatch(node -> {
            String key = node.getKey().toLowerCase();
            if (key.startsWith("group.")) {
                String name = key.substring("group.".length());
                return name.equals(groupName) || name.startsWith("vip");
            }
            return key.equals("minesky.vip." + groupName);
        });
    }

    private void updateRoleState(Guild guild, Member member, String roleId, boolean shouldHave) {
        if (roleId == null || roleId.isBlank()) {
            return;
        }
        Role role = guild.getRoleById(roleId);
        if (role == null) {
            return;
        }
        boolean currentlyHas = member.getRoles().contains(role);
        if (shouldHave && !currentlyHas) {
            guild.addRoleToMember(member, role).queue();
        } else if (!shouldHave && currentlyHas) {
            guild.removeRoleFromMember(member, role).queue();
        }
    }

    public void removeAllVipRoles(Guild guild, Member member) {
        removeSingleRole(guild, member, roleRubiId);
        removeSingleRole(guild, member, roleNetheriteId);
        removeSingleRole(guild, member, roleDiamondId);
        removeSingleRole(guild, member, roleGoldId);
        removeSingleRole(guild, member, roleIronId);
    }

    private void removeSingleRole(Guild guild, Member member, String roleId) {
        if (roleId == null || roleId.isBlank()) {
            return;
        }
        Role role = guild.getRoleById(roleId);
        if (role != null && member.getRoles().contains(role)) {
            guild.removeRoleFromMember(member, role).queue();
        }
    }

    private boolean isVipRelatedNode(String key) {
        key = key.toLowerCase();
        if (key.equals("minesky.vip.ferro")
                || key.equals("minesky.vip.ouro")
                || key.equals("minesky.vip.diamante")
                || key.equals("minesky.vip.netherite")
                || key.equals("minesky.vip.rubi")) {
            return true;
        }
        if (key.startsWith("group.")) {
            String groupName = key.substring("group.".length());
            return groupName.equals("ferro") || groupName.equals("ouro") || groupName.equals("diamante")
                    || groupName.equals("netherite") || groupName.equals("rubi") || groupName.startsWith("vip");
        }
        return false;
    }
}