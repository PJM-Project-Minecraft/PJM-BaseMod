package ru.liko.pjmbasemod.common.kit;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Компактный текстовый код сборки для обмена через чат или буфер обмена. */
public final class WeaponBuildShareCode {

    public static final String PREFIX = "PJM1:";
    private static final int MAX_CODE_LENGTH = 16_384;
    private static final int MAX_ATTACHMENTS = 32;

    private WeaponBuildShareCode() {}

    public record Build(String roleId, String gunId, Map<String, String> attachments) {
        public Build {
            roleId = normalize(roleId);
            gunId = normalize(gunId);
            attachments = normalizeBuild(attachments);
        }
    }

    /** Код детерминирован: одинаковая сборка даёт одинаковую строку независимо от порядка Map. */
    public static String encode(String roleId, String gunId, Map<String, String> attachments) {
        Build build = new Build(roleId, gunId, attachments);
        if (build.roleId().isEmpty() || build.gunId().isEmpty()) return "";
        StringBuilder raw = new StringBuilder(build.roleId()).append('\n').append(build.gunId());
        new TreeMap<>(build.attachments()).forEach((slot, id) -> raw.append('\n')
                .append(slot).append('=').append(id));
        return PREFIX + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Любой чужой текст и повреждённый код безопасно дают {@link Optional#empty()}. */
    public static Optional<Build> decode(String code) {
        if (code == null) return Optional.empty();
        String trimmed = code.trim();
        if (!trimmed.startsWith(PREFIX) || trimmed.length() > MAX_CODE_LENGTH) return Optional.empty();
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(trimmed.substring(PREFIX.length()));
            if (bytes.length > MAX_CODE_LENGTH) return Optional.empty();
            String[] lines = new String(bytes, StandardCharsets.UTF_8).split("\\R", -1);
            if (lines.length < 2 || lines.length > MAX_ATTACHMENTS + 2) return Optional.empty();
            String roleId = normalize(lines[0]);
            String gunId = normalize(lines[1]);
            if (roleId.isEmpty() || gunId.isEmpty()) return Optional.empty();

            Map<String, String> attachments = new LinkedHashMap<>();
            for (int i = 2; i < lines.length; i++) {
                int equals = lines[i].indexOf('=');
                if (equals <= 0 || equals == lines[i].length() - 1) return Optional.empty();
                String slot = normalize(lines[i].substring(0, equals));
                String id = normalize(lines[i].substring(equals + 1));
                if (slot.isEmpty() || id.isEmpty() || attachments.putIfAbsent(slot, id) != null) {
                    return Optional.empty();
                }
            }
            return Optional.of(new Build(roleId, gunId, attachments));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static Map<String, String> normalizeBuild(Map<String, String> source) {
        Map<String, String> result = new LinkedHashMap<>();
        if (source != null) {
            source.forEach((slot, id) -> {
                String normalizedSlot = normalize(slot);
                String normalizedId = normalize(id);
                if (!normalizedSlot.isEmpty() && !normalizedId.isEmpty()
                        && result.size() < MAX_ATTACHMENTS) {
                    result.put(normalizedSlot, normalizedId);
                }
            });
        }
        return Map.copyOf(result);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
