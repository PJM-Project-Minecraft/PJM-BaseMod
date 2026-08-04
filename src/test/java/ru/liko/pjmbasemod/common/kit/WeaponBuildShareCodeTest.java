package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeaponBuildShareCodeTest {

    @Test
    void roundTripsClassGunAndAttachments() {
        String code = WeaponBuildShareCode.encode("Assault", "TACZ:AK47",
                Map.of("Scope", "TACZ:OKP7", "Muzzle", "TACZ:Silencer"));

        WeaponBuildShareCode.Build build = WeaponBuildShareCode.decode(code).orElseThrow();

        assertTrue(code.startsWith("PJM1:"));
        assertEquals("assault", build.roleId());
        assertEquals("tacz:ak47", build.gunId());
        assertEquals(Map.of("scope", "tacz:okp7", "muzzle", "tacz:silencer"),
                build.attachments());
    }

    @Test
    void emptyBuildCanBeShared() {
        String code = WeaponBuildShareCode.encode("medic", "tacz:ak47", Map.of());

        assertTrue(WeaponBuildShareCode.decode(code).orElseThrow().attachments().isEmpty());
    }

    @Test
    void rejectsMalformedOrForeignText() {
        assertTrue(WeaponBuildShareCode.decode("").isEmpty());
        assertTrue(WeaponBuildShareCode.decode("не сборка").isEmpty());
        assertTrue(WeaponBuildShareCode.decode("PJM1:сломанный-base64").isEmpty());
    }
}
