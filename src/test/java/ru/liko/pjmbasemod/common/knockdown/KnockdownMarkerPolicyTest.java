package ru.liko.pjmbasemod.common.knockdown;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnockdownMarkerPolicyTest {

    @Test
    void живойМедикТойЖеФракцииВидитМаркер() {
        assertTrue(KnockdownRules.canSeeMarker(context("blue", 7, true,
                "blue", 3, true, 120.0D)));
    }

    @Test
    void живойУчастникТогоЖеОтрядаВидитМаркер() {
        assertTrue(KnockdownRules.canSeeMarker(context("blue", 7, false,
                "blue", 7, true, 120.0D)));
    }

    @Test
    void союзникВнеОтрядаБезРолиМедикаНеВидитМаркер() {
        assertFalse(KnockdownRules.canSeeMarker(context("blue", 5, false,
                "blue", 7, true, 20.0D)));
    }

    @Test
    void врагДругаяDimensionМёртвыйИИгрокЗаГраницейНеВидятМаркер() {
        assertFalse(KnockdownRules.canSeeMarker(context("red", 7, true,
                "blue", 7, true, 20.0D)));
        assertFalse(KnockdownRules.canSeeMarker(context("blue", 7, true,
                "blue", 7, false, 20.0D)));
        assertFalse(KnockdownRules.canSeeMarker(new KnockdownRules.MarkerContext(
                "blue", 7, true, false, "blue", 7, true, 20.0D, 120.0D)));
        assertFalse(KnockdownRules.canSeeMarker(context("blue", 7, true,
                "blue", 7, true, 120.01D)));
    }

    private static KnockdownRules.MarkerContext context(String viewerTeam, int viewerSquad,
                                                          boolean medic, String patientTeam,
                                                          int patientSquad, boolean sameDimension,
                                                          double distance) {
        return new KnockdownRules.MarkerContext(viewerTeam, viewerSquad, medic, true,
                patientTeam, patientSquad, sameDimension, distance, 120.0D);
    }
}
