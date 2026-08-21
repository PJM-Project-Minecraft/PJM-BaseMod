package ru.liko.pjmbasemod.common.maptrack;

/** Вид игрока на тактической карте; больший командный статус имеет приоритет. */
public enum MapPlayerMarker {
    PLAYER(0),
    SQUAD_LEADER(1),
    FACTION_COMMANDER(2);

    private final int networkId;

    MapPlayerMarker(int networkId) {
        this.networkId = networkId;
    }

    public int networkId() {
        return networkId;
    }

    public static MapPlayerMarker resolve(boolean factionCommander, boolean squadLeader) {
        if (factionCommander) return FACTION_COMMANDER;
        if (squadLeader) return SQUAD_LEADER;
        return PLAYER;
    }

    /** Незнакомое значение от более нового сервера безопасно падает на обычного игрока. */
    public static MapPlayerMarker byNetworkId(int id) {
        for (MapPlayerMarker marker : values()) {
            if (marker.networkId == id) return marker;
        }
        return PLAYER;
    }
}
