package ru.liko.pjmbasemod.common.role;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public enum CombatRole {
    SQUAD_LEADER("squad_leader", "Командир отделения", 0xD8C34C,
            "leader", "squadleader", "командир", "командир_отделения",
            // Старые id остаются алиасами, чтобы сохранённая роль не превратилась молча
            // в штурмовика после обновления набора классов.
            "special_forces", "sso", "ссо", "spec_ops", "spetsnaz", "спецназ", "special_force"),
    ASSAULT("assault", "Штурмовик", 0xD84C3E,
            "stormtrooper", "shturmovik", "штурмовик",
            "anti_tank", "antitank", "anti-tank", "at", "пт", "противотанкист",
            "air_defense_specialist", "air_defense", "air-defense", "aa", "pvo", "пво", "специалист_пво"),
    RECON("recon", "Разведчик", 0x6FAE6A,
            "reconnaissance", "scout", "разведка", "разведчик",
            "sniper", "снайпер", "marksman", "sharpshooter"),
    SUPPORT("support", "Поддержка", 0xD88B3E,
            "machine_gunner", "machinegunner", "mg", "pulemetchik", "пулеметчик", "пулемётчик",
            "supporter", "поддержка", "саппорт"),
    MEDIC("medic", "Медик", 0x4CD86A,
            "медик", "врач", "санитар", "doc", "corpsman"),
    PILOT("pilot", "Пилот", 0x6E9FE9,
            "пилот", "летчик", "лётчик", "aviator"),
    CREW("crew", "Экипаж", 0xB98B5F,
            "crew", "vehicle_crew", "экипаж", "танкист"),
    ENGINEER("engineer", "Инженер", 0x5BB8D8,
            "инженер", "сапер", "сапёр", "engineer",
            "uav_operator", "drone_operator", "uav", "operator_uav", "оператор_бпла", "оператор_дрона", "бпла",
            "ew_specialist", "ew", "reb", "рэб", "specialist_reb", "electronic_warfare",
            "техник", "механик");

    /** Старый id отдельного пулемётчика, который теперь является классом поддержки. */
    public static final String SUPPORT_LEGACY_ID = "machine_gunner";

    /** Старый id снайперского кита, который теперь принадлежит отдельному Recon. */
    public static final String RECON_LEGACY_ID = "sniper";

    /**
     * Роль по умолчанию: состояния «игрок во фракции без роли» не существует — все, кому
     * роль явно не выдана, считаются штурмовиками (см. {@code RoleService.currentRole}).
     */
    public static final CombatRole DEFAULT = ASSAULT;

    private final String id;
    private final String displayName;
    private final int color;
    private final Set<String> aliases;

    CombatRole(String id, String displayName, int color, String... aliases) {
        this.id = id;
        this.displayName = displayName;
        this.color = color;
        this.aliases = new LinkedHashSet<>();
        this.aliases.add(normalize(id));
        this.aliases.add(normalize(displayName));
        for (String alias : aliases) {
            this.aliases.add(normalize(alias));
        }
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public int color() {
        return color;
    }

    public String translationKey() {
        return "role.pjmbasemod." + id;
    }

    public boolean matches(String raw) {
        return aliases.contains(normalize(raw));
    }

    @Nullable
    public static CombatRole byIdOrAlias(@Nullable String raw) {
        String normalized = normalize(raw);
        if (normalized.isBlank()) return null;
        for (CombatRole role : values()) {
            if (role.aliases.contains(normalized)) return role;
        }
        return null;
    }

    public static List<String> normalizeList(@Nullable List<String> rawRoles) {
        if (rawRoles == null || rawRoles.isEmpty()) return List.of();
        Set<String> ids = new LinkedHashSet<>();
        for (String raw : rawRoles) {
            CombatRole role = byIdOrAlias(raw);
            if (role != null) ids.add(role.id());
        }
        return List.copyOf(ids);
    }

    public static String displayNameFor(@Nullable String roleId) {
        CombatRole role = byIdOrAlias(roleId);
        return role == null ? "" : role.displayName();
    }

    public static String displayNamesFor(List<String> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) return "";
        List<String> names = new ArrayList<>();
        for (String roleId : roleIds) {
            String name = displayNameFor(roleId);
            if (!name.isBlank()) names.add(name);
        }
        return String.join(", ", names);
    }

    public static String normalize(@Nullable String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
    }
}
