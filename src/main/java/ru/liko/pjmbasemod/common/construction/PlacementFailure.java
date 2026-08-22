package ru.liko.pjmbasemod.common.construction;

/** Стабильные сетевые причины отказа размещения. */
public enum PlacementFailure {
    NONE(0, "message.pjmbasemod.construction.ready"),
    NO_SURFACE(1, "message.pjmbasemod.construction.no_surface"),
    TOO_FAR(2, "message.pjmbasemod.construction.too_far"),
    NOT_ON_GROUND(3, "message.pjmbasemod.construction.not_on_ground"),
    NO_PERMISSION(4, "message.pjmbasemod.construction.no_permission"),
    COOLDOWN(5, "message.pjmbasemod.construction.cooldown"),
    BLOCKED(6, "message.pjmbasemod.construction.blocked"),
    FLUID(7, "message.pjmbasemod.construction.fluid"),
    ENTITY_BLOCKED(8, "message.pjmbasemod.construction.entity_blocked"),
    OUTSIDE_WORLD_BORDER(9, "message.pjmbasemod.construction.outside_world_border"),
    OUTSIDE_BUILD_ZONE(10, "message.pjmbasemod.construction.outside_zone"),
    NO_RALLY(11, "message.pjmbasemod.construction.no_rally"),
    NO_LINE_OF_SIGHT(12, "message.pjmbasemod.construction.no_line_of_sight"),
    SERVER_REJECTED(13, "message.pjmbasemod.construction.server_rejected"),
    DISABLED(14, "message.pjmbasemod.construction.disabled");

    private final int id;
    private final String translationKey;

    PlacementFailure(int id, String translationKey) {
        this.id = id;
        this.translationKey = translationKey;
    }

    public int id() {
        return id;
    }

    public String translationKey() {
        return translationKey;
    }

    public static PlacementFailure byId(int id) {
        for (PlacementFailure failure : values()) if (failure.id == id) return failure;
        return SERVER_REJECTED;
    }
}
