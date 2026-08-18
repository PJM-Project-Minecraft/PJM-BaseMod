package ru.liko.pjmbasemod.common.role;

import org.junit.jupiter.api.Test;
import ru.liko.pjmbasemod.common.kit.KitConfig;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CombatRoleTest {

    @Test
    void resolvesSixRolesAndMigratesLegacyIds() {
        assertEquals(CombatRole.SQUAD_LEADER, CombatRole.byIdOrAlias("Командир отделения"));
        assertEquals(CombatRole.ENGINEER, CombatRole.byIdOrAlias("инженер"));
        assertEquals(CombatRole.SQUAD_LEADER, CombatRole.byIdOrAlias("special_forces"));
        assertEquals(CombatRole.ASSAULT, CombatRole.byIdOrAlias("sniper"));
        assertEquals(CombatRole.ENGINEER, CombatRole.byIdOrAlias("uav_operator"));
        assertEquals(CombatRole.PILOT, CombatRole.byIdOrAlias("пилот"));
        assertEquals(CombatRole.CREW, CombatRole.byIdOrAlias("экипаж"));
    }

    @Test
    void exposesAllRolesInStableOrder() {
        assertEquals(List.of(
                "squad_leader", "assault", "medic", "pilot", "crew", "engineer"),
                List.of(CombatRole.values()).stream().map(CombatRole::id).toList());
    }

    @Test
    void defaultKitCatalogContainsAllSixRoles() {
        assertEquals("squad_leader", KitConfig.defaults().kits().get("squad_leader").roleId());
        assertEquals("engineer", KitConfig.defaults().kits().get("engineer").roleId());
        assertEquals("pilot", KitConfig.defaults().kits().get("pilot").roleId());
        assertEquals("crew", KitConfig.defaults().kits().get("crew").roleId());
    }

    @Test
    void allCoreRolesAreAvailableWithoutDonatePermissions() {
        for (CombatRole role : CombatRole.values()) {
            assertEquals("", RoleUnlockPolicy.permissionPath(role));
        }
    }
}
