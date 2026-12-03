package net.mineskyproxy.messaging;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.util.Set;

public enum TellTheme {

    SURVIVAL("<#ffd4de>", Sound.sound(
            Key.key("minecraft:block.note_block.bell"),
            Sound.Source.MASTER, 0.5f, 1.2f
    )),
    CLEAN("<#e6e6e6>", Sound.sound(
            Key.key("minecraft:entity.experience_orb.pickup"),
            Sound.Source.MASTER, 0.3f, 1.5f
    ));

    private static final TextColor SURVIVAL_PINK = TextColor.fromHexString("#ff7396");
    private static final TextColor SURVIVAL_PASTEL = TextColor.fromHexString("#ffd4de");
    private static final TextColor MUTED_GRAY = TextColor.fromHexString("#aaaaaa");
    private static final TextColor SEPARATOR_GRAY = TextColor.fromHexString("#555555");

    // Servidores que usam o tema Survival. Todos os outros (lobby, anarquia, etc.) usam CLEAN.
    private static final Set<String> SURVIVAL_SERVERS = Set.of("survival");

    private final String emojiBaseFormat;
    private final Sound notificationSound;

    TellTheme(String emojiBaseFormat, Sound notificationSound) {
        this.emojiBaseFormat = emojiBaseFormat;
        this.notificationSound = notificationSound;
    }

    public static TellTheme fromServer(String serverName) {
        if (serverName != null && SURVIVAL_SERVERS.contains(serverName.toLowerCase())) {
            return SURVIVAL;
        }
        return CLEAN;
    }

    public String emojiBaseFormat() {
        return emojiBaseFormat;
    }

    public Sound notificationSound() {
        return notificationSound;
    }

    public Component formatIncoming(String senderName, String senderServer, Component message) {
        Component base = switch (this) {
            case SURVIVAL -> Component.text("[t] ", SURVIVAL_PINK)
                    .append(Component.text(senderName, SURVIVAL_PINK, TextDecoration.BOLD))
                    .append(Component.text(" → ", SEPARATOR_GRAY))
                    .append(Component.text("você", SURVIVAL_PASTEL, TextDecoration.ITALIC))
                    .append(Component.text(": ", SEPARATOR_GRAY))
                    .append(message);

            case CLEAN -> Component.text(senderName, NamedTextColor.WHITE)
                    .append(Component.text(" sussurrou para você: ", MUTED_GRAY, TextDecoration.ITALIC))
                    .append(message);
        };

        String serverTag = senderServer != null ? " • " + senderServer : "";
        return base
                .hoverEvent(HoverEvent.showText(
                        Component.text("Clique para responder para " + senderName, NamedTextColor.YELLOW)
                                .append(Component.text(serverTag, NamedTextColor.GRAY))
                ))
                .clickEvent(ClickEvent.suggestCommand("/tell " + senderName + " "));
    }

    public Component formatOutgoing(String targetName, String targetServer, Component message) {
        Component base = switch (this) {
            case SURVIVAL -> Component.text("[t] ", SURVIVAL_PINK)
                    .append(Component.text("você", SURVIVAL_PASTEL, TextDecoration.ITALIC))
                    .append(Component.text(" → ", SEPARATOR_GRAY))
                    .append(Component.text(targetName, SURVIVAL_PINK, TextDecoration.BOLD))
                    .append(Component.text(": ", SEPARATOR_GRAY))
                    .append(message);

            case CLEAN -> Component.text("Você sussurrou para ", MUTED_GRAY, TextDecoration.ITALIC)
                    .append(Component.text(targetName, NamedTextColor.WHITE))
                    .append(Component.text(": ", MUTED_GRAY, TextDecoration.ITALIC))
                    .append(message);
        };

        if (targetServer == null) {
            return base;
        }
        return base
                .hoverEvent(HoverEvent.showText(Component.text("Para " + targetName + " (" + targetServer + ")", NamedTextColor.GRAY)))
                .clickEvent(ClickEvent.suggestCommand("/tell " + targetName + " "));
    }

    public static Component formatSpy(String senderName, String senderServer, String targetName, String targetServer, Component message) {
        return Component.text("(Spy) ", NamedTextColor.DARK_GRAY, TextDecoration.ITALIC)
                .append(Component.text(senderName, SURVIVAL_PASTEL))
                .append(Component.text(" → ", NamedTextColor.DARK_GRAY))
                .append(Component.text(targetName, SURVIVAL_PINK))
                .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                .append(message);
    }
}
