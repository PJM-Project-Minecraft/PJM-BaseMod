package ru.liko.pjmbasemod.client.match;

import ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket;

import javax.annotation.Nullable;
import java.util.List;

/** Клиентское зеркало матча. Остаток фазы досчитывается локально от момента получения. */
public final class ClientMatchState {

    private static volatile MatchSyncPacket state = MatchSyncPacket.empty();
    private static volatile long receivedAtMs;

    private ClientMatchState() {}

    public static void update(MatchSyncPacket packet) {
        state = packet;
        receivedAtMs = System.currentTimeMillis();
    }

    public static void reset() {
        state = MatchSyncPacket.empty();
        receivedAtMs = 0L;
        ru.liko.pjmbasemod.client.gui.PjmOptionalIcons.clearCache();
    }

    /** Строки счёта или null, если матч выключен. */
    @Nullable
    public static List<MatchSyncPacket.TeamLine> teams() {
        return state.active() ? state.teams() : null;
    }

    public static String phase() {
        return state.phase();
    }

    /** Фракция получателя пакета; пусто у зрителя и у игрока вне фракции. */
    public static String myTeamId() {
        return state.myTeamId();
    }

    public static long secondsRemaining() {
        long elapsed = (System.currentTimeMillis() - receivedAtMs) / 1000L;
        return Math.max(0, state.secondsLeft() - elapsed);
    }
}
