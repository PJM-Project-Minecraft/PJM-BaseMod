package ru.liko.pjmbasemod.common.allowlist;

/** Проверяемые действия операторских команд; Brigadier остаётся тонким адаптером. */
public final class PlayerAllowlistCommandActions {

    public static final String ROOT_LITERAL = "whitelist";

    private PlayerAllowlistCommandActions() {
    }

    public static Result execute(PlayerAllowlistState state, Action action) {
        if (state == null || action == null) return new Result(false, false);
        boolean changed = switch (action) {
            case ON -> state.setEnabled(true);
            case OFF -> state.setEnabled(false);
            case STATUS -> false;
        };
        return new Result(state.enabled(), changed);
    }

    public enum Action {
        ON,
        OFF,
        STATUS
    }

    public record Result(boolean enabled, boolean changed) {
    }
}
