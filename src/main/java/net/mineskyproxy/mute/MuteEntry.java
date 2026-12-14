package net.mineskyproxy.mute;

/**
 * Estado de mute de um jogador sincronizado pelo backend.
 *
 * @param muted          se o jogador está mutado
 * @param expiresAtMillis timestamp em millis da expiração; {@code -1L} = permanente
 * @param reason         motivo do mute
 * @param staff          autor do mute
 */
public record MuteEntry(boolean muted, long expiresAtMillis, String reason, String staff) {

    public static final long PERMANENT = -1L;

    public MuteEntry {
        reason = reason == null ? "" : reason;
        staff = staff == null ? "" : staff;
    }

    public boolean isExpired(long nowMillis) {
        return expiresAtMillis > 0 && nowMillis >= expiresAtMillis;
    }

    public boolean isPermanent() {
        return expiresAtMillis < 0;
    }
}
