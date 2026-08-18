package ru.liko.pjmbasemod.client.match;

import ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Клиентское зеркало матча. Остаток фазы досчитывается локально от момента получения. */
public final class ClientMatchState {

    private static volatile MatchSyncPacket state = MatchSyncPacket.empty();
    private static volatile Map<String, Integer> playerScores = Map.of();
    private static volatile long receivedAtMs;

    private ClientMatchState() {}

    public static void update(MatchSyncPacket packet) {
        state = packet;
        Map<String, Integer> scores = new HashMap<>();
        for (MatchSyncPacket.PlayerScore score : packet.playerScores()) {
            scores.put(score.playerName(), score.score());
        }
        playerScores = Map.copyOf(scores);
        receivedAtMs = System.currentTimeMillis();
    }

    public static void reset() {
        state = MatchSyncPacket.empty();
        playerScores = Map.of();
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

    /** Имя текущего сценария; пусто — сценариев нет. */
    public static String scenarioName() {
        return state.active() ? state.scenarioName() : "";
    }

    /** Роль своей фракции в Invasion: {@code attacker} / {@code defender}; иначе пусто. */
    public static String myRole() {
        return state.active() ? state.myRole() : "";
    }

    /** Личный счёт за текущий раунд — в конце он станет XP. */
    public static int myScore() {
        return state.active() ? state.myScore() : 0;
    }

    /** Счёт игрока из последнего серверного снимка; вне матча и для неизвестного игрока — ноль. */
    public static int playerScore(String playerName) {
        return state.active() ? playerScores.getOrDefault(playerName, 0) : 0;
    }

    public static long secondsRemaining() {
        long elapsed = (System.currentTimeMillis() - receivedAtMs) / 1000L;
        return Math.max(0, state.secondsLeft() - elapsed);
    }
}
