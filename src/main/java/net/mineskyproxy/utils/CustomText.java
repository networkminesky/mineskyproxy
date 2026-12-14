package net.mineskyproxy.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser de texto para comandos customizados: suporta legado (&), hex
 * (&#RRGGBB), MiniMessage e transforma URLs em texto legado em links clicáveis.
 */
public final class CustomText {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY_SERIALIZER = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private static final Pattern MINI_TAG = Pattern.compile(
            "<(?:/?[a-zA-Z][a-zA-Z0-9_:-]*(?::[^<>]*)?|#[0-9a-fA-F]{6})>");
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s<>\"']+");

    private CustomText() {}

    public static Component parse(String input, Map<String, String> placeholders) {
        if (input == null || input.isEmpty()) {
            return Component.empty();
        }

        String formatted = input;
        if (placeholders != null) {
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                String value = entry.getValue() != null ? entry.getValue() : "";
                formatted = formatted.replace("{" + entry.getKey() + "}", value);
                formatted = formatted.replace("<" + entry.getKey() + ">", value);
                formatted = formatted.replace("%" + entry.getKey() + "%", value);
            }
        }

        if (formatted.isEmpty()) {
            return Component.empty();
        }

        if (MINI_TAG.matcher(formatted).find()) {
            try {
                return MINI_MESSAGE.deserialize(formatted);
            } catch (Exception ignored) {
                // Cai para o parser legado se a linha tiver tags inválidas.
            }
        }

        Component legacy = LEGACY_SERIALIZER.deserialize(formatted.replace('§', '&'));
        return linkify(legacy);
    }

    private static Component linkify(Component component) {
        List<Component> originalChildren = component.children();
        List<Component> newChildren = new ArrayList<>(originalChildren.size());
        for (Component child : originalChildren) {
            newChildren.add(linkify(child));
        }

        if (component instanceof TextComponent text) {
            String content = text.content();
            Matcher matcher = URL_PATTERN.matcher(content);
            if (matcher.find()) {
                Component rebuilt = Component.empty().style(text.style());
                int last = 0;
                matcher.reset();
                while (matcher.find()) {
                    if (matcher.start() > last) {
                        rebuilt = rebuilt.append(Component.text(content.substring(last, matcher.start())));
                    }
                    String url = matcher.group();
                    rebuilt = rebuilt.append(Component.text(url)
                            .clickEvent(ClickEvent.openUrl(url))
                            .hoverEvent(HoverEvent.showText(
                                    Component.text("Clique para abrir: " + url, NamedTextColor.GRAY))));
                    last = matcher.end();
                }
                if (last < content.length()) {
                    rebuilt = rebuilt.append(Component.text(content.substring(last)));
                }
                for (Component child : newChildren) {
                    rebuilt = rebuilt.append(child);
                }
                return rebuilt;
            }
            return newChildren.equals(originalChildren) ? component : text.children(newChildren);
        }

        return newChildren.equals(originalChildren) ? component : component.children(newChildren);
    }
}
