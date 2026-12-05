package net.mineskyproxy.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

public final class StaffText {

    public static final TextColor INFO = TextColor.fromHexString("#38BDF8");
    public static final TextColor OK = TextColor.fromHexString("#4ADE80");
    public static final TextColor WARN = TextColor.fromHexString("#FBBF24");
    public static final TextColor ERR = TextColor.fromHexString("#F87171");
    public static final TextColor MUTED = TextColor.fromHexString("#9CA3AF");
    public static final TextColor WHITE = TextColor.fromHexString("#FFFFFF");

    private StaffText() {
    }

    public static Component text(String value, TextColor color) {
        return Component.text(value == null ? "" : value, color);
    }
}
