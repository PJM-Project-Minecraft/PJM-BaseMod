package ru.liko.pjmbasemod.common.role;

import org.junit.jupiter.api.Test;
import ru.liko.pjmbasemod.common.kit.KitConfig;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CombatRoleTest {

    @Test
    void resolvesNewSpecialistRolesByIdAndRussianAliases() {
        assertEquals(CombatRole.UAV_OPERATOR, CombatRole.byIdOrAlias("Оператор БПЛА"));
        assertEquals(CombatRole.UAV_OPERATOR, CombatRole.byIdOrAlias("drone_operator"));
        assertEquals(CombatRole.EW_SPECIALIST, CombatRole.byIdOrAlias("Специалист РЭБ"));
        assertEquals(CombatRole.EW_SPECIALIST, CombatRole.byIdOrAlias("reb"));
        assertEquals(CombatRole.ANTI_TANK, CombatRole.byIdOrAlias("Противотанковый"));
        assertEquals(CombatRole.AIR_DEFENSE_SPECIALIST, CombatRole.byIdOrAlias("пво"));
    }

    @Test
    void exposesAllRolesInStableOrder() {
        assertEquals(List.of(
                "assault", "machine_gunner", "sniper", "medic",
                "uav_operator", "ew_specialist", "special_forces", "anti_tank",
                "air_defense_specialist", "pilot", "crew"),
                List.of(CombatRole.values()).stream().map(CombatRole::id).toList());
    }

    @Test
    void defaultKitCatalogContainsAllNewRoles() {
        assertEquals("uav_operator",
                KitConfig.defaults().kits().get("uav_operator").roleId());
        assertEquals("ew_specialist",
                KitConfig.defaults().kits().get("ew_specialist").roleId());
        assertEquals("anti_tank",
                KitConfig.defaults().kits().get("anti_tank").roleId());
        assertEquals("air_defense_specialist",
                KitConfig.defaults().kits().get("air_defense_specialist").roleId());
    }

    @Test
    void onlyUavEwAndSpecialForcesRequireDonatePermissions() {
        assertEquals("role.unlock.uav_operator", RoleUnlockPolicy.permissionPath(CombatRole.UAV_OPERATOR));
        assertEquals("role.unlock.ew_specialist", RoleUnlockPolicy.permissionPath(CombatRole.EW_SPECIALIST));
        assertEquals("role.unlock.special_forces", RoleUnlockPolicy.permissionPath(CombatRole.SPECIAL_FORCES));
        assertEquals("", RoleUnlockPolicy.permissionPath(CombatRole.ANTI_TANK));
        assertEquals("", RoleUnlockPolicy.permissionPath(CombatRole.AIR_DEFENSE_SPECIALIST));
    }
}
