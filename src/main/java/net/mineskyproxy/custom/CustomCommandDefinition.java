package net.mineskyproxy.custom;

import java.util.List;

public record CustomCommandDefinition(
        String name,
        boolean enabled,
        List<String> aliases,
        String permission,
        int cooldownSeconds,
        List<String> lines
) {
    public CustomCommandDefinition {
        aliases = aliases == null ? List.of() : List.copyOf(aliases);
        permission = permission == null ? "" : permission.trim();
        lines = lines == null ? List.of() : List.copyOf(lines);
    }
}
