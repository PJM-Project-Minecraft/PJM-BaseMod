package ru.liko.pjmbasemod.common.role;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class RoleAssignmentRulesTest {

    @Test
    void administratorAssignmentStillValidatesTeamLimit() {
        assertTrue(RoleAssignmentRules.mustValidateTeamLimit(true));
    }
}
