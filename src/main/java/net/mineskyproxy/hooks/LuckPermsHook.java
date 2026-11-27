package net.mineskyproxy.hooks;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.PrefixNode;
import net.luckperms.api.query.QueryOptions;

import java.util.Collection;
import java.util.UUID;

public final class LuckPermsHook {

    private static Boolean available = null;

    private LuckPermsHook() {}

    public static boolean isAvailable() {
        if (available == null) {
            try {
                Class.forName("net.luckperms.api.LuckPermsProvider");
                available = (LuckPermsProvider.get() != null);
            } catch (Throwable t) {
                available = false;
            }
        }
        return available;
    }

    public static String getPrefix(UUID uuid) {
        return getGlobalPrefix(uuid);
    }

    /**
     * Retorna estritamente o prefixo GLOBAL do jogador.
     * Ignora qualquer prefixo que contenha contexto de servidor (server=anarchy ou server=survival).
     */
    public static String getGlobalPrefix(UUID uuid) {
        if (uuid == null) return "";
        try {
            if (!isAvailable()) return "";
            LuckPerms lp = LuckPermsProvider.get();
            User user = lp.getUserManager().getUser(uuid);
            if (user == null) return "";

            // 1. Busca todos os nós de prefixo herdados pelo jogador (usuário + grupos)
            Collection<PrefixNode> prefixNodes = user.resolveInheritedNodes(NodeType.PREFIX, QueryOptions.nonContextual());
            PrefixNode bestGlobalNode = null;

            for (PrefixNode node : prefixNodes) {
                // Se o prefixo tem contexto de servidor específico (server=anarchy, server=survival), IGNORA!
                if (node.getContexts().containsKey("server")) {
                    continue;
                }
                // Pega o prefixo global de maior prioridade/peso
                if (bestGlobalNode == null || node.getPriority() > bestGlobalNode.getPriority()) {
                    bestGlobalNode = node;
                }
            }

            if (bestGlobalNode != null && !bestGlobalNode.getMetaValue().isBlank()) {
                return bestGlobalNode.getMetaValue();
            }

            // 2. Fallback caso a herança do usuário não tenha resolvido: busca no grupo primário
            String primaryGroupName = user.getPrimaryGroup();
            if (primaryGroupName != null) {
                Group group = lp.getGroupManager().getGroup(primaryGroupName);
                if (group != null) {
                    Collection<PrefixNode> groupNodes = group.resolveInheritedNodes(NodeType.PREFIX, QueryOptions.nonContextual());
                    for (PrefixNode node : groupNodes) {
                        if (node.getContexts().containsKey("server")) {
                            continue;
                        }
                        if (bestGlobalNode == null || node.getPriority() > bestGlobalNode.getPriority()) {
                            bestGlobalNode = node;
                        }
                    }
                    if (bestGlobalNode != null && !bestGlobalNode.getMetaValue().isBlank()) {
                        return bestGlobalNode.getMetaValue();
                    }
                }
            }

            // 3. Fallback genérico final (apenas se não houver NENHUM prefixo sem contexto de servidor)
            String fallback = user.getCachedData().getMetaData().getPrefix();
            return fallback != null ? fallback : "";
        } catch (Throwable ignored) {
        }
        return "";
    }
}