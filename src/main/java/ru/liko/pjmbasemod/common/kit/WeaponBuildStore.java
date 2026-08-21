package ru.liko.pjmbasemod.common.kit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.liko.pjmbasemod.common.role.CombatRole;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * JSON-хранилище индивидуальных сборок оружия:
 * игрок → боевой класс → {@code gunId} → слот обвеса.
 *
 * <p>Класс не знает про Minecraft и не решает, где физически лежит файл. Клиент передаёт
 * путь из своего config-каталога, поэтому реализация остаётся тестируемой на временной
 * директории и не создаёт клиентских зависимостей в common source set.</p>
 *
 * <p>Пустая карта — полноценная запись: она означает, что игрок осознанно снял все обвесы.
 * Отсутствие записи отличается через {@link Optional#empty()}.</p>
 */
public final class WeaponBuildStore {

    private static final Logger LOGGER = LoggerFactory.getLogger(WeaponBuildStore.class);
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting().disableHtmlEscaping().create();

    private static final class FileModel {
        int schemaVersion = 1;
        Map<String, PlayerEntry> players = new LinkedHashMap<>();
    }

    private static final class PlayerEntry {
        /** Только для читаемости JSON; ключом всегда остаётся UUID. */
        String nick = "";
        Map<String, Map<String, Map<String, String>>> classes = new LinkedHashMap<>();
    }

    private final Path file;
    private final Map<UUID, PlayerEntry> players = new LinkedHashMap<>();
    private boolean dirty;

    public WeaponBuildStore(Path file) {
        this.file = file;
    }

    /** Читает файл; отсутствующий или битый файл даёт пустое хранилище без исключения. */
    public synchronized void load() {
        players.clear();
        dirty = false;
        if (file == null || !Files.isRegularFile(file)) return;

        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            FileModel model = GSON.fromJson(reader, FileModel.class);
            if (model == null || model.players == null) return;
            model.players.forEach((rawId, source) -> {
                if (rawId == null || source == null) return;
                UUID playerId;
                try {
                    playerId = UUID.fromString(rawId.trim());
                } catch (IllegalArgumentException e) {
                    return;
                }
                PlayerEntry target = new PlayerEntry();
                target.nick = source.nick == null ? "" : source.nick;
                if (source.classes != null) {
                    source.classes.forEach((roleId, weapons) -> {
                        String normalizedRole = normalize(roleId);
                        if (normalizedRole.isEmpty() || weapons == null) return;
                        Map<String, Map<String, String>> targetWeapons = new LinkedHashMap<>();
                        weapons.forEach((gunId, build) -> {
                            String normalizedGun = normalize(gunId);
                            if (!normalizedGun.isEmpty() && build != null) {
                                targetWeapons.put(normalizedGun, copyBuild(build));
                            }
                        });
                        target.classes.put(normalizedRole, targetWeapons);
                    });
                }
                players.put(playerId, target);
            });
        } catch (Exception e) {
            LOGGER.error("Киты: не удалось прочитать клиентские сборки оружия из {}", file, e);
            players.clear();
        }
    }

    /**
     * Атомарно пишет файл, если состояние менялось. При ошибке флаг dirty сохраняется —
     * следующий выбор обвеса повторит запись, не теряя данные в памяти.
     */
    public synchronized boolean saveIfDirty() {
        if (!dirty || file == null) return true;
        FileModel model = new FileModel();
        players.forEach((id, entry) -> model.players.put(id.toString(), entry));

        Path temporary = null;
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            temporary = Files.createTempFile(parent, file.getFileName().toString(), ".tmp");
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                GSON.toJson(model, writer);
            }
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
            return true;
        } catch (Exception e) {
            LOGGER.error("Киты: не удалось сохранить клиентские сборки оружия в {}", file, e);
            return false;
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (Exception ignored) {
                    // Основной файл уже записан либо исходная ошибка залогирована выше.
                }
            }
        }
    }

    /** Запись существует даже при пустой карте, если игрок осознанно снял все обвесы. */
    public synchronized Optional<Map<String, String>> find(UUID playerId, String roleId, String gunId) {
        if (playerId == null) return Optional.empty();
        String roleKey = normalize(roleId);
        String gunKey = normalize(gunId);
        if (roleKey.isEmpty() || gunKey.isEmpty()) return Optional.empty();
        PlayerEntry player = players.get(playerId);
        if (player == null) return Optional.empty();
        Map<String, Map<String, String>> weapons = player.classes.get(roleKey);
        if (weapons == null && CombatRole.SUPPORT.id().equals(roleKey)) {
            weapons = player.classes.get(CombatRole.SUPPORT_LEGACY_ID);
        }
        if (weapons == null && CombatRole.RECON.id().equals(roleKey)) {
            weapons = player.classes.get(CombatRole.RECON_LEGACY_ID);
        }
        if (weapons == null || !weapons.containsKey(gunKey)) return Optional.empty();
        return Optional.of(Map.copyOf(weapons.get(gunKey)));
    }

    /** Сохраняет полную сборку конкретного ствола конкретного игрока. */
    public synchronized void put(UUID playerId, String nick, String roleId,
                                 String gunId, Map<String, String> build) {
        if (playerId == null || build == null) return;
        String roleKey = normalize(roleId);
        String gunKey = normalize(gunId);
        if (roleKey.isEmpty() || gunKey.isEmpty()) return;
        PlayerEntry player = players.computeIfAbsent(playerId, ignored -> new PlayerEntry());
        String normalizedNick = nick == null ? "" : nick.trim();
        if (!normalizedNick.isEmpty() && !normalizedNick.equals(player.nick)) {
            player.nick = normalizedNick;
            dirty = true;
        }
        Map<String, String> normalizedBuild = copyBuild(build);
        Map<String, Map<String, String>> weapons = player.classes.computeIfAbsent(
                roleKey, ignored -> new LinkedHashMap<>());
        if (!normalizedBuild.equals(weapons.get(gunKey)) || !weapons.containsKey(gunKey)) {
            weapons.put(gunKey, normalizedBuild);
            dirty = true;
        }
    }

    private static Map<String, String> copyBuild(Map<String, String> source) {
        Map<String, String> result = new LinkedHashMap<>();
        source.forEach((slot, attachment) -> {
            String normalizedSlot = normalize(slot);
            String normalizedAttachment = normalize(attachment);
            if (!normalizedSlot.isEmpty() && !normalizedAttachment.isEmpty()) {
                result.put(normalizedSlot, normalizedAttachment);
            }
        });
        return Map.copyOf(result);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
