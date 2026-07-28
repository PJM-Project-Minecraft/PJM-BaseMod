package ru.liko.pjmbasemod.common.faction;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Персистентное состояние гауптвахты: камера на фракцию и активные приговоры.
 *
 * <p>Время — эпоха в мс, как в {@code ModerationSavedData}: срок идёт и когда игрок оффлайн.
 * Кулдаун переживает освобождение, поэтому хранится отдельной картой и не чистится вместе
 * с приговором.</p>
 */
public final class BrigSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_brig";

    private static final SavedData.Factory<BrigSavedData> FACTORY = new SavedData.Factory<>(
            BrigSavedData::new, BrigSavedData::load);

    /** Камера фракции: точка и радиус удержания. Постройку делает билдер, код блоки не ставит. */
    public record Cell(String dimension, int x, int y, int z, int radius) {}

    /** Активный приговор. */
    public record Sentence(String teamId, long releaseAtMs, String reason, String author) {}

    private final Map<String, Cell> cells = new LinkedHashMap<>();
    private final Map<UUID, Sentence> sentences = new LinkedHashMap<>();
    private final Map<UUID, Long> cooldowns = new LinkedHashMap<>();

    public static BrigSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static BrigSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        BrigSavedData data = new BrigSavedData();

        ListTag cellList = tag.getList("Cells", Tag.TAG_COMPOUND);
        for (int i = 0; i < cellList.size(); i++) {
            CompoundTag e = cellList.getCompound(i);
            data.cells.put(e.getString("Team"), new Cell(e.getString("Dim"),
                    e.getInt("X"), e.getInt("Y"), e.getInt("Z"), e.getInt("Radius")));
        }

        ListTag sentenceList = tag.getList("Sentences", Tag.TAG_COMPOUND);
        for (int i = 0; i < sentenceList.size(); i++) {
            CompoundTag e = sentenceList.getCompound(i);
            if (!e.hasUUID("Id")) continue;
            data.sentences.put(e.getUUID("Id"), new Sentence(e.getString("Team"),
                    e.getLong("ReleaseAt"), e.getString("Reason"), e.getString("Author")));
        }

        ListTag cooldownList = tag.getList("Cooldowns", Tag.TAG_COMPOUND);
        long now = System.currentTimeMillis();
        for (int i = 0; i < cooldownList.size(); i++) {
            CompoundTag e = cooldownList.getCompound(i);
            if (!e.hasUUID("Id")) continue;
            long until = e.getLong("Until");
            // Давно истёкшие кулдауны не переносим: иначе следующий release() в тике
            // отсчитал бы новый кулдаун от момента загрузки мира, а не от истечения срока.
            if (until <= now) continue;
            data.cooldowns.put(e.getUUID("Id"), until);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag cellList = new ListTag();
        for (Map.Entry<String, Cell> entry : cells.entrySet()) {
            CompoundTag e = new CompoundTag();
            e.putString("Team", entry.getKey());
            e.putString("Dim", entry.getValue().dimension());
            e.putInt("X", entry.getValue().x());
            e.putInt("Y", entry.getValue().y());
            e.putInt("Z", entry.getValue().z());
            e.putInt("Radius", entry.getValue().radius());
            cellList.add(e);
        }
        tag.put("Cells", cellList);

        ListTag sentenceList = new ListTag();
        for (Map.Entry<UUID, Sentence> entry : sentences.entrySet()) {
            CompoundTag e = new CompoundTag();
            e.putUUID("Id", entry.getKey());
            e.putString("Team", entry.getValue().teamId());
            e.putLong("ReleaseAt", entry.getValue().releaseAtMs());
            e.putString("Reason", entry.getValue().reason());
            e.putString("Author", entry.getValue().author());
            sentenceList.add(e);
        }
        tag.put("Sentences", sentenceList);

        ListTag cooldownList = new ListTag();
        for (Map.Entry<UUID, Long> entry : cooldowns.entrySet()) {
            CompoundTag e = new CompoundTag();
            e.putUUID("Id", entry.getKey());
            e.putLong("Until", entry.getValue());
            cooldownList.add(e);
        }
        tag.put("Cooldowns", cooldownList);
        return tag;
    }

    @Nullable
    public Cell cell(String teamId) {
        return teamId == null ? null : cells.get(teamId);
    }

    public void setCell(String teamId, Cell cell) {
        if (teamId == null || cell == null) return;
        cells.put(teamId, cell);
        setDirty();
    }

    @Nullable
    public Sentence sentence(UUID playerId) {
        return playerId == null ? null : sentences.get(playerId);
    }

    public Map<UUID, Sentence> active() {
        return Map.copyOf(sentences);
    }

    public void put(UUID playerId, Sentence sentence) {
        if (playerId == null || sentence == null) return;
        sentences.put(playerId, sentence);
        setDirty();
    }

    /** Снимает приговор и ставит кулдаун на повторную посадку. */
    public boolean release(UUID playerId, long cooldownUntilMs) {
        if (playerId == null || sentences.remove(playerId) == null) return false;
        if (cooldownUntilMs > 0) cooldowns.put(playerId, cooldownUntilMs);
        setDirty();
        return true;
    }

    public long cooldownUntil(UUID playerId) {
        Long until = playerId == null ? null : cooldowns.get(playerId);
        return until == null ? 0L : until;
    }

    /** Камеры не чистятся: постройка переживает вайп сезона, чистятся только приговоры и кулдауны. */
    public void clearAll() {
        sentences.clear();
        cooldowns.clear();
        setDirty();
    }
}
