package ru.liko.pjmbasemod.common.stamina;

/** Чистая машина состояния выносливости; Minecraft-слой только подаёт события и синхронизирует итог. */
public final class StaminaRules {

    private StaminaRules() {}

    public record State(float value, float max, int idleTicks, boolean exhausted) {}

    public record SyncState(int percent, boolean exhausted, boolean blockJump) {}

    public static State full(float max) {
        float safeMax = Math.max(1f, max);
        return new State(safeMax, safeMax, 0, false);
    }

    /** Смена ранга/конфига сохраняет заполненную долю, а не абсолютные единицы старой шкалы. */
    public static State rebaseMax(State state, float newMax) {
        float safeMax = Math.max(1f, newMax);
        if (state == null) return full(safeMax);
        if (Float.compare(state.max(), safeMax) == 0) return clamp(state);
        float ratio = state.max() <= 0f ? 1f : state.value() / state.max();
        return clamp(new State(ratio * safeMax, safeMax, state.idleTicks(), state.exhausted()));
    }

    public static State spend(State state, float amount, float recoverPercent) {
        if (state == null) throw new IllegalArgumentException("state");
        if (amount <= 0f) return clamp(state);
        return flag(new State(state.value() - amount, state.max(), 0, state.exhausted()), recoverPercent);
    }

    /** drain/regen — уже пересчитанные значения за один серверный тик. */
    public static State tick(State state, float drain, float regen, int regenDelayTicks,
                             float recoverPercent) {
        if (state == null) throw new IllegalArgumentException("state");
        if (drain > 0f) return spend(state, drain, recoverPercent);
        int idle = state.idleTicks() + 1;
        float value = state.value();
        if (idle >= Math.max(0, regenDelayTicks)) value += Math.max(0f, regen);
        return flag(new State(value, state.max(), idle, state.exhausted()), recoverPercent);
    }

    public static int percent(float value, float max) {
        if (max <= 0f) return 100;
        return Math.max(0, Math.min(100, Math.round(value / max * 100f)));
    }

    public static boolean needsSync(SyncState sent, SyncState current) {
        return current != null && !current.equals(sent);
    }

    private static State flag(State raw, float recoverPercent) {
        State state = clamp(raw);
        boolean exhausted = state.exhausted();
        if (state.value() <= 0f) exhausted = true;
        else if (exhausted && state.value() >= state.max() * clampPercent(recoverPercent) / 100f) {
            exhausted = false;
        }
        return new State(state.value(), state.max(), state.idleTicks(), exhausted);
    }

    private static State clamp(State state) {
        float max = Math.max(1f, state.max());
        float value = Math.max(0f, Math.min(max, state.value()));
        return new State(value, max, Math.max(0, state.idleTicks()), state.exhausted());
    }

    private static float clampPercent(float percent) {
        return Math.max(0f, Math.min(100f, percent));
    }
}
