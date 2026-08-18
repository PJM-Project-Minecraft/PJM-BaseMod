package ru.liko.pjmbasemod.common.compat;

import java.util.List;
import java.util.Map;

/** Правила совместимости старых TACZ-id без подмены предметов других модов. */
final class TaczIdCandidates {

    private static final Map<String, String> LEGACY_GUN_ALIASES = Map.of(
            "superbwarfare:ak_47", "tacz:ak47"
    );

    private TaczIdCandidates() {}

    static List<String> forConfigured(String configuredId) {
        String alias = LEGACY_GUN_ALIASES.get(configuredId);
        if (alias != null) return List.of(configuredId, alias);
        if (!configuredId.startsWith("tacz:")) return List.of(configuredId);

        String withoutUnderscores = configuredId.replace("_", "");
        return withoutUnderscores.equals(configuredId)
                ? List.of(configuredId)
                : List.of(configuredId, withoutUnderscores);
    }
}
