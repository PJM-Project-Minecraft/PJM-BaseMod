package ru.liko.pjmbasemod.common.role;

/** Чистые правила, одинаковые для самовыбора, командира и администратора. */
final class RoleAssignmentRules {

    private RoleAssignmentRules() {
    }

    static boolean mustValidateTeamLimit(boolean bypassRankRequirement) {
        return true;
    }
}
