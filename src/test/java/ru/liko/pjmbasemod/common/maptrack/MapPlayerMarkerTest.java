package ru.liko.pjmbasemod.common.maptrack;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MapPlayerMarkerTest {

    @Test
    void commanderStarHasPriorityOverSquadLeaderBadge() {
        assertEquals(MapPlayerMarker.FACTION_COMMANDER,
                MapPlayerMarker.resolve(true, true));
    }

    @Test
    void squadLeaderGetsDedicatedBadge() {
        assertEquals(MapPlayerMarker.SQUAD_LEADER,
                MapPlayerMarker.resolve(false, true));
    }

    @Test
    void ordinaryPlayerKeepsDirectionalMarker() {
        assertEquals(MapPlayerMarker.PLAYER,
                MapPlayerMarker.resolve(false, false));
    }

    @Test
    void unknownNetworkValueFallsBackToOrdinaryPlayer() {
        assertEquals(MapPlayerMarker.PLAYER, MapPlayerMarker.byNetworkId(255));
    }
}
