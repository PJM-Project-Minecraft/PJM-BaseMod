package ru.liko.pjmbasemod.common.kit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.liko.pjmbasemod.common.role.CombatRole;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Лоадауты игроков в {@code config/pjmbasemod/kits/loadouts.json}.
 *
 * <p>Хранилище именно JSON, а не {@code SavedData}: файл должен читаться и правиться глазами.
 * Запись идёт по флагу «грязно» — лоадаут меняется только при нажатии «Экипировать»,
 * поэтому сохранений мало и батчинг не нужен.</p>
 *
 * <p>Класс не знает про Minecraft: путь к файлу приходит параметром, что делает его
 * тестируемым на временном каталоге.</p>
 */
public final class KitLoadoutStore {

    private static final Logger LOGGER = LoggerFactory.getLogger(KitLoadoutStore.class);
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting().disableHtmlEscaping().create();

    /**
     * Gson-модель файла. Поля публичные — их читает и пишет только Gson.
     */
    private static final class FileModel {
        int schemaVersion = 1;
        Map<String, PlayerEntry> players = new LinkedHashMap<>();
    }

    /**
     * Запись игрока в файле.
     */
    private static final class PlayerEntry {
        /**
         * Ник в файле кодом не читается — он для того, чтобы файл можно было править глазами.
         */
        String nick = "";
        Map<String, Loadout> roles = new LinkedHashMap<>();
    }

    private final Path file;
    private final Map<UUID, PlayerEntry> players = new LinkedHashMap<>();
    private boolean dirty;

    public KitLoadoutStore(Path file) {
        this.file = file;
    }

    /**
     * Читает файл. Битый или отсутствующий — пустое хранилище, без исключения.
     */
    public synchronized void load() {
        players.clear();
        dirty = false;
        if (file == null || !Files.isRegularFile(file)) return;

        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            FileModel model = GSON.fromJson(reader, FileModel.class);
            if (model == null || model.players == null) return;
            model.players.forEach((rawId, entry) -> {
                if (rawId == null || entry == null) return;
                UUID id;
                try {
                    id = UUID.fromString(rawId.trim());
                } catch (IllegalArgumentException e) {
                    return;
                }
                PlayerEntry copy = new PlayerEntry();
                copy.nick = entry.nick == null ? "" : entry.nick;
                if (entry.roles != null) {
                    entry.roles.forEach((roleId, loadout) -> {
                        if (roleId == null || roleId.isBlank() || loadout == null) return;
                        copy.roles.put(roleId.trim().toLowerCase(Locale.ROOT), loadout);
                    });
                }
                players.put(id, copy);
            });
        } catch (Exception e) {
            // Битый файл не должен ронять сервер: игроки просто получат дефолтные лоадауты.
            LOGGER.error("Киты: не удалось прочитать {}, лоадауты игроков сброшены на дефолтные", file, e);
            players.clear();
        }
    }

    /**
     * Пишет файл, если с последней записи что-то менялось.
     *
     * @return {@code true} — писать было нечего либо запись удалась; {@code false} — запись
     * не удалась и в памяти остались несохранённые правки. Вызывающий обязан на {@code false}
     * <b>не</b> перечитывать файл: {@link #load()} стёр бы эти правки насовсем.
     */
    public synchronized boolean saveIfDirty() {
        if (!dirty || file == null) return true;
        FileModel model = new FileModel();
        players.forEach((id, entry) -> model.players.put(id.toString(), entry));
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(model, writer);
            }
            dirty = false;
            return true;
        } catch (Exception e) {
            // Оставляем dirty — попробуем записать на следующем сохранении.
            LOGGER.error("Киты: не удалось сохранить {}, попробуем при следующем сохранении", file, e);
            return false;
        }
    }

    /**
     * Сохранённый лоадаут; {@link Loadout#empty()}, если записи нет.
     */
    public synchronized Loadout get(UUID playerId, String roleId) {
        if (playerId == null || roleId == null || roleId.isBlank()) return Loadout.empty();
        PlayerEntry entry = players.get(playerId);
        if (entry == null) return Loadout.empty();
        String roleKey = roleId.trim().toLowerCase(Locale.ROOT);
        Loadout loadout = entry.roles.get(roleKey);
        if (loadout == null && CombatRole.SUPPORT.id().equals(roleKey)) {
            loadout = entry.roles.get(CombatRole.SUPPORT_LEGACY_ID);
        }
        if (loadout == null && CombatRole.RECON.id().equals(roleKey)) {
            loadout = entry.roles.get(CombatRole.RECON_LEGACY_ID);
        }
        return loadout == null ? Loadout.empty() : loadout;
    }

    /**
     * Сохраняет лоадаут игрока.
     */
    public synchronized void put(UUID playerId, String nick, String roleId, Loadout loadout) {
        if (playerId == null || roleId == null || roleId.isBlank() || loadout == null) return;
        PlayerEntry entry = players.computeIfAbsent(playerId, id -> new PlayerEntry());
        if (nick != null && !nick.isBlank()) entry.nick = nick;
        entry.roles.put(roleId.trim().toLowerCase(Locale.ROOT), loadout);
        dirty = true;
    }

    /**
     * Количество игроков в хранилище.
     */
    public synchronized int playerCount() {
        return players.size();
    }
}
