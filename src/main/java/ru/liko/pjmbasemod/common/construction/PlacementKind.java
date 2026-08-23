package ru.liko.pjmbasemod.common.construction;

import javax.annotation.Nullable;

/** Тип объекта общего режима строительства. Значения id являются частью сетевого протокола. */
public enum PlacementKind {
    RALLY(0),
    AMMO_PALLET(1);

    private final int id;

    PlacementKind(int id) {
        this.id = id;
    }

    public int id() {
        return id;
    }

    @Nullable
    public static PlacementKind byId(int id) {
        for (PlacementKind kind : values()) if (kind.id == id) return kind;
        return null;
    }
}
