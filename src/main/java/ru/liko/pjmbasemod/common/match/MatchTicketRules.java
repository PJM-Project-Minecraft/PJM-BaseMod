package ru.liko.pjmbasemod.common.match;

/**
 * Первый seam переработки матча: вся политика изменения тикетов без Minecraft и SavedData.
 * Источники потерь не знают о фазах и выбывании — они подают дельту, а правило возвращает
 * новый баланс и необходимость единственного перехода фракции в выбывшее состояние.
 */
public final class MatchTicketRules {

    private MatchTicketRules() {}

    public record Change(boolean changed, int balance, boolean eliminate) {
        private static Change unchanged(int balance) {
            return new Change(false, Math.max(0, balance), false);
        }
    }

    public static boolean live(MatchPhase phase) {
        return phase == MatchPhase.STAGING || phase == MatchPhase.BATTLE;
    }

    public static Change spend(MatchPhase phase, int balance, int amount, boolean eliminated) {
        int current = Math.max(0, balance);
        if (!live(phase) || eliminated || amount <= 0) return Change.unchanged(current);
        int next = Math.max(0, current - amount);
        return new Change(true, next, next == 0 && phase == MatchPhase.BATTLE);
    }

    public static Change refund(MatchPhase phase, int balance, int amount, boolean eliminated) {
        int current = Math.max(0, balance);
        if (!live(phase) || eliminated || amount <= 0) return Change.unchanged(current);
        long next = (long) current + amount;
        return new Change(true, next > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) next, false);
    }

    /** Ноль в STAGING допустим для расчётов гаража, но на входе в BATTLE уже означает выбывание. */
    public static boolean eliminateOnBattleStart(int balance, boolean eliminated) {
        return !eliminated && balance <= 0;
    }
}
