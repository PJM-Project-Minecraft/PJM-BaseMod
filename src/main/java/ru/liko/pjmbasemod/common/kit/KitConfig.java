package ru.liko.pjmbasemod.common.kit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import ru.liko.pjmbasemod.common.role.CombatRole;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Gson-модель файла {@code config/pjmbasemod/kits/kits.json}.
 *
 * <p>Класс намеренно не знает про Minecraft: он покрыт юнит-тестами, а всё, что требует
 * загруженного мода (проверка существования ствола в ганпаке), делает {@code KitRegistry}.</p>
 */
public final class KitConfig {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting().disableHtmlEscaping().create();

    private int schemaVersion = 1;
    private Map<String, KitDefinition> kits = new LinkedHashMap<>();

    public KitConfig() {}

    public KitConfig(int schemaVersion, Map<String, KitDefinition> kits) {
        this.schemaVersion = schemaVersion;
        this.kits = kits == null ? new LinkedHashMap<>() : new LinkedHashMap<>(kits);
    }

    public int schemaVersion() { return schemaVersion; }

    public Map<String, KitDefinition> kits() { return Map.copyOf(kits); }

    /**
     * Кит по каноническому id роли. Для переименованных ролей читает прежнюю
     * секцию, если администратор ещё не перенёс конфиг: иначе обновление молча
     * обнулило бы снаряжение класса.
     */
    public KitDefinition kit(String roleId) {
        if (roleId == null || roleId.isBlank()) return KitDefinition.empty("");
        String key = roleId.trim().toLowerCase(Locale.ROOT);
        KitDefinition direct = kits.get(key);
        if (direct != null) return direct;
        if (CombatRole.SUPPORT.id().equals(key)) {
            KitDefinition legacy = kits.get(CombatRole.SUPPORT_LEGACY_ID);
            if (legacy != null) return legacy;
        }
        if (CombatRole.RECON.id().equals(key)) {
            KitDefinition legacy = kits.get(CombatRole.RECON_LEGACY_ID);
            if (legacy != null) return legacy;
        }
        return KitDefinition.empty(key);
    }

    /**
     * Возвращает нормализованную копию: ключи ролей в нижнем регистре, {@code roleId} каждого
     * кита проставлен по ключу, невалидные записи и дубликаты id выброшены, null-коллекции
     * заменены пустыми. Сами record'ы нормализуются в своих компактных конструкторах.
     */
    public KitConfig normalized() {
        Map<String, KitDefinition> result = new LinkedHashMap<>();
        if (kits != null) {
            // Явная новая секция всегда важнее legacy. Если её нет, старый пул пулемётчика
            // становится support прямо в памяти и при следующем сохранении пишется уже новым id.
            boolean hasCanonicalSupport = kits.keySet().stream().anyMatch(roleId -> roleId != null
                    && CombatRole.SUPPORT.id().equals(roleId.trim().toLowerCase(Locale.ROOT)));
            boolean hasCanonicalRecon = kits.keySet().stream().anyMatch(roleId -> roleId != null
                    && CombatRole.RECON.id().equals(roleId.trim().toLowerCase(Locale.ROOT)));
            kits.forEach((roleId, definition) -> {
                if (roleId == null || roleId.isBlank()) return;
                String key = roleId.trim().toLowerCase(Locale.ROOT);
                if (CombatRole.SUPPORT_LEGACY_ID.equals(key)) {
                    if (hasCanonicalSupport) return;
                    key = CombatRole.SUPPORT.id();
                }
                if (CombatRole.RECON_LEGACY_ID.equals(key)) {
                    if (hasCanonicalRecon) return;
                    key = CombatRole.RECON.id();
                }
                KitDefinition source = definition == null ? KitDefinition.empty(key) : definition;
                // roleId в файле не пишется — он и есть ключ карты; проставляем его здесь.
                result.put(key, new KitDefinition(key, source.primary(), source.sidearm(),
                        source.gear(), source.fixed()));
            });
        }
        return new KitConfig(Math.max(1, schemaVersion), result);
    }

    /**
     * Пустой кит на каждую боевую роль — чтобы файл сразу показывал структуру.
     * Список ролей берётся у {@link CombatRole}, а не дублируется здесь: новая роль иначе
     * молча не попала бы в дефолтный файл. {@code CombatRole} сам от Minecraft не зависит,
     * так что MC-free этого класса не нарушается.
     */
    public static KitConfig defaults() {
        Map<String, KitDefinition> kits = new LinkedHashMap<>();
        for (CombatRole role : CombatRole.values()) {
            kits.put(role.id(), KitDefinition.empty(role.id()));
        }
        return new KitConfig(1, kits);
    }

    /** Разбор JSON. Битый файл — пустой конфиг, а не исключение: реестр решит, что делать. */
    public static KitConfig fromJson(String json) {
        if (json == null || json.isBlank()) return new KitConfig();
        try {
            KitConfig parsed = GSON.fromJson(json, KitConfig.class);
            return parsed == null ? new KitConfig() : parsed;
        } catch (Exception e) {
            return new KitConfig();
        }
    }

    public String toJson() {
        return GSON.toJson(normalized());
    }
}
