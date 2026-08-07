package ru.liko.pjmbasemod.common.deploy;

/**
 * Источник возрождения. Числовой {@code id} ходит по сети — менять значения нельзя,
 * только дописывать новые в конец.
 */
public enum DeploymentKind {

    BASE(0),
    RADIO(1),
    RALLY(2);

    private final int id;

    DeploymentKind(int id) {
        this.id = id;
    }

    public int id() {
        return id;
    }

    /** Неизвестный id из сети трактуем как базу: она доступна всегда. */
    public static DeploymentKind byId(int id) {
        for (DeploymentKind kind : values()) {
            if (kind.id == id) return kind;
        }
        return BASE;
    }
}
