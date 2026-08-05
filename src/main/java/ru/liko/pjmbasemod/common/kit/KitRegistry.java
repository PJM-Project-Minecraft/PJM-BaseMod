package ru.liko.pjmbasemod.common.kit;

import net.neoforged.fml.loading.FMLPaths;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.role.CombatRole;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Каталог китов из {@code config/pjmbasemod/kits/kits.json} и хранилище лоадаутов рядом.
 *
 * <p>Разбор и нормализация живут в {@link KitConfig} (без Minecraft, покрыто тестами);
 * этот класс добавляет пути, логирование и TACZ-фильтрацию — выкидывает записи, чьих
 * стволов нет в ганпаке, чтобы игрок не выбирал несуществующее оружие.</p>
 */
public final class KitRegistry {

    private static final KitRegistry INSTANCE = new KitRegistry();

    private volatile KitConfig config = KitConfig.defaults().normalized();
    private final KitLoadoutStore loadouts = new KitLoadoutStore(loadoutsFile());
    private boolean loaded;

    private KitRegistry() {}

    public static KitRegistry get() {
        if (!INSTANCE.loaded) INSTANCE.reload();
        return INSTANCE;
    }

    private static Path directory() {
        return FMLPaths.CONFIGDIR.get().resolve(Pjmbasemod.MODID).resolve("kits");
    }

    private static Path kitsFile() {
        return directory().resolve("kits.json");
    }

    /**
     * Ключи донат-доступов читаются до загрузки мира, в момент регистрации permission-нод.
     * Ошибка файла не мешает старту: тогда доступными остаются только уже обычные записи.
     */
    static Set<String> permissionKeysFromDisk() {
        Path file = kitsFile();
        if (!Files.isRegularFile(file)) return Set.of();
        try {
            KitConfig source = KitConfig.fromJson(Files.readString(file, StandardCharsets.UTF_8)).normalized();
            Set<String> keys = new LinkedHashSet<>();
            for (KitDefinition kit : source.kits().values()) {
                for (KitWeapon weapon : kit.primary()) addPermission(keys, weapon.permission());
                for (KitWeapon weapon : kit.sidearm()) addPermission(keys, weapon.permission());
                for (List<KitGearItem> pool : kit.gear().values()) {
                    for (KitGearItem gear : pool) addPermission(keys, gear.permission());
                }
            }
            return Set.copyOf(keys);
        } catch (Exception e) {
            Pjmbasemod.LOGGER.error("Киты: не удалось прочитать permission-ключи из {}", file, e);
            return Set.of();
        }
    }

    private static void addPermission(Set<String> keys, String permission) {
        String key = KitPermission.normalize(permission);
        if (!key.isBlank()) keys.add(key);
    }

    private static Path loadoutsFile() {
        return directory().resolve("loadouts.json");
    }

    /** Перечитывает каталог и лоадауты. Возвращает число китов с хотя бы одной записью оружия. */
    public synchronized int reload() {
        Path file = kitsFile();
        try {
            Files.createDirectories(directory());
            if (!Files.isRegularFile(file)) {
                config = KitConfig.defaults().normalized();
                Files.writeString(file, config.toJson(), StandardCharsets.UTF_8);
                Pjmbasemod.LOGGER.info("Киты: создан пустой конфиг {}", file);
            } else {
                String raw = Files.readString(file, StandardCharsets.UTF_8);
                config = filterByTacz(KitConfig.fromJson(raw).normalized());
            }
        } catch (Exception e) {
            // Битый конфиг не роняет сервер: в памяти остаётся предыдущий каталог.
            Pjmbasemod.LOGGER.error("Киты: не удалось загрузить {} — оставлен предыдущий каталог", file, e);
        }

        // Несохранённые правки лоадаутов (put() без последующего saveIfDirty) иначе молча
        // потерялись бы — load() стирает всю карту players в памяти. Если запись не удалась,
        // перечитывать файл нельзя: правки игроков исчезли бы вместе с памятью.
        if (loadouts.saveIfDirty()) {
            loadouts.load();
        } else {
            Pjmbasemod.LOGGER.error("Киты: {} не записался, файл не перечитан —"
                    + " лоадауты в памяти сохранены до следующей удачной записи", loadoutsFile());
        }

        int filled = 0;
        for (KitDefinition kit : config.kits().values()) {
            if (!kit.primary().isEmpty() || !kit.sidearm().isEmpty()) filled++;
        }
        Pjmbasemod.LOGGER.info("Киты: загружено {} настроенных классов", filled);
        // Флаг ставится последним: до этого момента config ещё не заполнен, и параллельный
        // get() отдал бы наполовину загруженный реестр вместо того, чтобы дождаться reload().
        loaded = true;
        return filled;
    }

    /**
     * Выкидывает записи, чьих стволов нет в ганпаке, и сверяет тип ствола со слотом.
     * Без TACZ фильтрация пропускается целиком — иначе на сервере без мода вычистился бы
     * весь конфиг и админ потерял бы настройки.
     */
    private static KitConfig filterByTacz(KitConfig source) {
        if (!TaczCompat.isLoaded()) return source;

        Map<String, KitDefinition> result = new LinkedHashMap<>();
        source.kits().forEach((roleId, kit) -> result.put(roleId, new KitDefinition(
                roleId,
                filterPool(roleId, "primary", kit.primary()),
                filterPool(roleId, "sidearm", kit.sidearm()),
                kit.gear(),
                kit.fixed())));
        return new KitConfig(source.schemaVersion(), result);
    }

    private static List<KitWeapon> filterPool(String roleId, String slot, List<KitWeapon> pool) {
        List<KitWeapon> result = new ArrayList<>();
        for (KitWeapon weapon : pool) {
            if (!TaczCompat.gunExists(weapon.gunId())) {
                Pjmbasemod.LOGGER.warn("Киты: {}/{}/{} — ствол '{}' не найден в ганпаке, запись пропущена",
                        roleId, slot, weapon.id(), weapon.gunId());
                continue;
            }
            warnOnSlotTypeMismatch(roleId, slot, weapon);
            result.add(filterAttachments(roleId, slot, weapon));
        }
        return result;
    }

    /**
     * Если админ положит в слот пистолета ствол, который TACZ считает основным (или наоборот),
     * {@code WeaponLimitService} начнёт пускать лишний ствол. Не запрещаем — предупреждаем.
     */
    private static void warnOnSlotTypeMismatch(String roleId, String slot, KitWeapon weapon) {
        String type = TaczCompat.gunTypeById(weapon.gunId());
        if (type.isBlank()) return;
        boolean secondaryType = ru.liko.pjmbasemod.Config.isSecondaryGunType(type);
        boolean sidearmSlot = "sidearm".equals(slot);
        if (secondaryType != sidearmSlot) {
            Pjmbasemod.LOGGER.warn("Киты: {}/{}/{} — тип ствола '{}' не совпадает со слотом,"
                            + " лимит переноса оружия может пустить лишний ствол",
                    roleId, slot, weapon.id(), type);
        }
    }

    /**
     * Оставляет только обвесы, которые ганпак считает совместимыми с этим стволом
     * <b>и</b> которые ставятся именно в тот слот, под которым записаны: {@code attachmentFits}
     * слота не знает, поэтому правка файла руками могла положить глушитель в {@code scope}
     * и он уходил бы игроку в NBT ствола (редактор такое уже не предлагает).
     */
    private static KitWeapon filterAttachments(String roleId, String slot, KitWeapon weapon) {
        Map<String, List<KitAttachment>> slots = new LinkedHashMap<>();
        weapon.attachments().forEach((attachSlot, list) -> {
            List<KitAttachment> valid = new ArrayList<>();
            for (KitAttachment attachment : list) {
                if (TaczCompat.attachmentFits(weapon.gunId(), attachment.id())
                        && attachSlot.equalsIgnoreCase(TaczCompat.attachmentType(attachment.id()))) {
                    valid.add(attachment);
                } else {
                    Pjmbasemod.LOGGER.warn("Киты: {}/{}/{} — обвес '{}' не подходит к '{}', пропущен",
                            roleId, slot, weapon.id(), attachment.id(), weapon.gunId());
                }
            }
            if (!valid.isEmpty()) slots.put(attachSlot, valid);
        });
        return new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), weapon.minRank(),
                weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), slots, weapon.permission());
    }

    /** Кит роли; пустой кит, если роль не настроена. */
    public KitDefinition kit(@Nullable String roleId) {
        if (roleId == null || roleId.isBlank()) return KitDefinition.empty("");
        KitDefinition kit = config.kits().get(roleId.trim().toLowerCase(Locale.ROOT));
        return kit == null ? KitDefinition.empty(roleId) : kit;
    }

    public KitDefinition kit(@Nullable CombatRole role) {
        return kit(role == null ? null : role.id());
    }

    public KitConfig config() {
        return config;
    }

    public KitLoadoutStore loadouts() {
        return loadouts;
    }

    /** Применяет правку редактора и немедленно пишет файл. */
    public synchronized void applyAndSave(KitConfig updated) {
        if (updated == null) return;
        config = updated.normalized();
        try {
            Files.createDirectories(directory());
            Files.writeString(kitsFile(), config.toJson(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Pjmbasemod.LOGGER.error("Киты: не удалось сохранить {}", kitsFile(), e);
        }
    }
}
