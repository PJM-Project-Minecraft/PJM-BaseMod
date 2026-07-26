package ru.liko.pjmbasemod.client.faction;

import ru.liko.pjmbasemod.common.faction.OrderType;
import ru.liko.pjmbasemod.common.network.packet.FactionOrderSyncPacket;

import javax.annotation.Nullable;

/** Клиентское зеркало текущего приказа фракции. */
public final class ClientFactionOrderState {

    private static volatile boolean active;
    private static volatile State state = State.empty();
    private static volatile long receivedAtMs;

    private ClientFactionOrderState() {
    }

    public static void update(FactionOrderSyncPacket packet) {
        active = packet.active();
        state = new State(packet.orderType(), packet.text(), packet.targetPointId(), packet.targetName(),
                packet.author(), packet.teamColor(), packet.secondsRemaining());
        receivedAtMs = System.currentTimeMillis();
    }

    public static void reset() {
        active = false;
        state = State.empty();
        receivedAtMs = 0L;
    }

    /** Текущий приказ или null, если его нет/истёк локально. */
    @Nullable
    public static State current() {
        if (!active) return null;
        if (state.secondsRemaining() >= 0 && remainingSeconds() <= 0) return null;
        return state;
    }

    /** Остаток в секундах: -1 = бессрочно, 0 = истёк. */
    public static int remainingSeconds() {
        State s = state;
        if (s.secondsRemaining() < 0) return -1;
        long elapsed = (System.currentTimeMillis() - receivedAtMs) / 1000L;
        return (int) Math.max(0, s.secondsRemaining() - elapsed);
    }

    /** id целевой точки боевого приказа — по нему карта подсвечивает цель. */
    @Nullable
    public static String targetPointId() {
        State s = current();
        return s == null || !s.type().isCombat() || s.targetPointId().isBlank() ? null : s.targetPointId();
    }

    public record State(OrderType type, String text, String targetPointId, String targetName,
                        String author, int color, int secondsRemaining) {
        public static State empty() {
            return new State(OrderType.TEXT, "", "", "", "", 0xFFFFFF, 0);
        }

        /** Цвет акцента: у боевых — по типу, у текстового — цвет команды. */
        public int accentColor() {
            int typeColor = type.accentColor();
            return typeColor != 0 ? typeColor : color;
        }

        /** Строка для плашки: текст приказа либо «ЗАХВАТИТЬ: Северная точка». */
        public net.minecraft.network.chat.Component label() {
            if (!type.isCombat()) return net.minecraft.network.chat.Component.literal(text);
            return net.minecraft.network.chat.Component.translatable(type.translationKey())
                    .append(": ").append(net.minecraft.network.chat.Component.literal(targetName));
        }
    }
}
