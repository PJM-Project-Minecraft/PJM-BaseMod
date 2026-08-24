package ru.liko.pjmbasemod.common.construction;

import javax.annotation.Nullable;

/** Тип объекта общего режима строительства. Значения id являются частью сетевого протокола. */
public enum PlacementKind {
    RALLY(0),
    AMMO_PALLET(1),
    HIGH_SANDBAG_WALL(2),
    HIGH_SANDBAG_CORNER(3);

    private final int id;

    PlacementKind(int id) {
        this.id = id;
    }

    public int id() {
        return id;
    }

    public boolean isSandbag() {
        return this == HIGH_SANDBAG_WALL || this == HIGH_SANDBAG_CORNER;
    }

    @Nullable
    public static PlacementKind byId(int id) {
        for (PlacementKind kind : values()) if (kind.id == id) return kind;
        return null;
    }
}
