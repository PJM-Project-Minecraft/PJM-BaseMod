package ru.liko.pjmbasemod.common.tutorial;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Прогресс обучения на игрока: индекс текущего шага и битовая маска уже показанных
 * контекстных подсказок.
 *
 * <p><b>Вайпом кампании намеренно не чистится</b> ({@code WipeService.wipeAll} не трогает этот
 * класс): обучение — свойство игрока, а не сезона, иначе ветераны каждую неделю проходили бы его
 * заново. Тот же принцип, по которому вайп не чистит {@code WarehouseSavedData}.</p>
 */
public final class TutorialSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_tutorial";
    private static final SavedData.Factory<TutorialSavedData> FACTORY = new SavedData.Factory<>(
            TutorialSavedData::new,
            TutorialSavedData::load
    );

    private final Map<UUID, Entry> byPlayer = new LinkedHashMap<>();

    public static TutorialSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static TutorialSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        TutorialSavedData data = new TutorialSavedData();
        ListTag list = tag.getList("players", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entryTag = list.getCompound(i);
            try {
                UUID playerId = UUID.fromString(entryTag.getString("uuid"));
                int step = clampStep(entryTag.getInt("step"));
                data.byPlayer.put(playerId, new Entry(step, entryTag.getLong("hints")));
            } catch (IllegalArgumentException ignored) {
                // битый uuid в сейве — запись просто теряется, игрок начнёт обучение заново
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Entry> e : byPlayer.entrySet()) {
            CompoundTag entryTag = new CompoundTag();
            entryTag.putString("uuid", e.getKey().toString());
            entryTag.putInt("step", e.getValue().step());
            entryTag.putLong("hints", e.getValue().hints());
            list.add(entryTag);
        }
        tag.put("players", list);
        return tag;
    }

    public int stepIndex(UUID playerId) {
        Entry entry = playerId == null ? null : byPlayer.get(playerId);
        return entry == null ? 0 : entry.step();
    }

    public void setStepIndex(UUID playerId, int step) {
        if (playerId == null) return;
        int clamped = clampStep(step);
        Entry previous = byPlayer.get(playerId);
        if (previous != null && previous.step() == clamped) return;
        byPlayer.put(playerId, new Entry(clamped, previous == null ? 0L : previous.hints()));
        setDirty();
    }

    public long hintsMask(UUID playerId) {
        Entry entry = playerId == null ? null : byPlayer.get(playerId);
        return entry == null ? 0L : entry.hints();
    }

    /**
     * Отмечает подсказку показанной.
     *
     * @return {@code true}, если подсказка показывается впервые (и её надо отправить)
     */
    public boolean markHint(UUID playerId, int bit) {
        if (playerId == null || bit < 0 || bit >= 64) return false;
        Entry previous = byPlayer.get(playerId);
        long mask = previous == null ? 0L : previous.hints();
        long flag = 1L << bit;
        if ((mask & flag) != 0L) return false;
        byPlayer.put(playerId, new Entry(previous == null ? 0 : previous.step(), mask | flag));
        setDirty();
        return true;
    }

    /** Полный сброс прогресса игрока, включая маску подсказок — для {@code /pjm tutorial restart}. */
    public void clearPlayer(UUID playerId) {
        if (playerId != null && byPlayer.remove(playerId) != null) setDirty();
    }

    private static int clampStep(int step) {
        return Math.min(Math.max(step, 0), TutorialStep.DONE_INDEX);
    }

    private record Entry(int step, long hints) {}
}
