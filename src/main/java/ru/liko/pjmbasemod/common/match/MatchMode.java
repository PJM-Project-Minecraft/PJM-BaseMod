package ru.liko.pjmbasemod.common.match;

import java.util.Locale;

/**
 * Правила раунда, задаваемые сценарием.
 *
 * <p>{@link #AAS} — симметричный бой: все стороны равны, дренаж работает, победа по тикетам
 * или по числу точек на таймауте. {@link #INVASION} — асимметричный штурм: ровно две стороны
 * с ролями, храповик захвата, дренаж выключен, таймаут отдаёт победу обороне.</p>
 */
public enum MatchMode {

    AAS,
    INVASION;

    /** Неизвестное/пустое значение — {@link #AAS}: режим по умолчанию, как и в JSON-сценарии. */
    public static MatchMode byName(String raw) {
        if (raw == null) return AAS;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "invasion" -> INVASION;
            default -> AAS;
        };
    }

    public boolean isInvasion() {
        return this == INVASION;
    }
}
