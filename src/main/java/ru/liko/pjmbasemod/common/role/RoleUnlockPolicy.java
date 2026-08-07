package ru.liko.pjmbasemod.common.role;

/**
 * Стабильное соответствие донатных ролей permission-нодам без зависимости от Minecraft.
 * Пустой путь означает обычную роль, доступную без отдельного гранта.
 */
public final class RoleUnlockPolicy {

    private RoleUnlockPolicy() {}

    public static String permissionPath(CombatRole role) {
        if (role == null) return "";
        return switch (role) {
            case UAV_OPERATOR -> "role.unlock.uav_operator";
            case EW_SPECIALIST -> "role.unlock.ew_specialist";
            case SPECIAL_FORCES -> "role.unlock.special_forces";
            default -> "";
        };
    }

    public static boolean isRestricted(CombatRole role) {
        return !permissionPath(role).isBlank();
    }
}
