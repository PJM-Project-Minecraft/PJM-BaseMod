package ru.liko.pjmbasemod.common.role;

/**
 * Стабильное соответствие донатных ролей permission-нодам без зависимости от Minecraft.
 * Пустой путь означает обычную роль, доступную без отдельного гранта.
 */
public final class RoleUnlockPolicy {

    private RoleUnlockPolicy() {}

    public static String permissionPath(CombatRole role) {
        if (role == null) return "";
        return "";
    }

    public static boolean isRestricted(CombatRole role) {
        return !permissionPath(role).isBlank();
    }
}
