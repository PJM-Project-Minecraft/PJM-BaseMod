package ru.liko.pjmbasemod.common.construction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Тип entity выбирает ту же геометрию, что preview и серверная проверка установки. */
class ConstructionEntityGeometryTest {

    @Test
    void standaloneEntityUsesAmmoPalletGeometry() {
        assertEquals(PlacementKind.AMMO_PALLET, ConstructionEntityGeometry.kind(true));
    }

    @Test
    void anchorEntityUsesRallyGeometry() {
        assertEquals(PlacementKind.RALLY, ConstructionEntityGeometry.kind(false));
    }
}
