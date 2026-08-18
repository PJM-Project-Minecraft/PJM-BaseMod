package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KitAmmoRulesTest {

    @Test
    void extendedMagazineControlsLoadedAndSpareAmmoCapacity() {
        int effective = KitAmmoRules.effectiveMagazineSize(30, 45);

        assertEquals(45, effective);
        assertEquals(180, KitAmmoRules.spareRounds(4, effective));
    }

    @Test
    void fallsBackToBaseCapacityWhenAssembledGunCannotReportIt() {
        assertEquals(30, KitAmmoRules.effectiveMagazineSize(30, 0));
    }
}
