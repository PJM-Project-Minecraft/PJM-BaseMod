package ru.liko.pjmbasemod.common.rally;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Точки сбора отрядов: id → {@link Rally}. Чистится сбросом раунда. */
public final class RallySavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_rallies";
    private static final SavedData.Factory<RallySavedData> FACTORY = new SavedData.Factory<>(
            RallySavedData::new,
            RallySavedData::load
    );

    private final Map<UUID, Rally> rallies = new LinkedHashMap<>();

    public static RallySavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static RallySavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        RallySavedData data = new RallySavedData();
        ListTag list = tag.getList("rallies", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            Rally rally = Rally.load(list.getCompound(i));
            if (rally != null) data.rallies.put(rally.id(), rally);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Rally rally : rallies.values()) list.add(rally.save());
        tag.put("rallies", list);
        return tag;
    }

    public Collection<Rally> all() {
        return rallies.values();
    }

    public List<Rally> ofTeam(String teamId) {
        String team = Teams.normalize(teamId);
        List<Rally> result = new ArrayList<>();
        for (Rally rally : rallies.values()) {
            if (rally.teamId().equals(team)) result.add(rally);
        }
        return result;
    }

    @Nullable
    public Rally byId(UUID id) {
        return rallies.get(id);
    }

    /** Ралли отряда, если оно есть: их не бывает больше одного. */
    @Nullable
    public Rally ofSquad(String teamId, int squadId) {
        String team = Teams.normalize(teamId);
        for (Rally rally : rallies.values()) {
            if (rally.squadId() == squadId && rally.teamId().equals(team)) return rally;
        }
        return null;
    }

    public void put(Rally rally) {
        rallies.put(rally.id(), rally);
        setDirty();
    }

    public boolean remove(UUID id) {
        if (rallies.remove(id) == null) return false;
        setDirty();
        return true;
    }

    public void clearAll() {
        if (rallies.isEmpty()) return;
        rallies.clear();
        setDirty();
    }

    /** Мутаторы полей записи не проходят через этот класс — помечать грязным приходится извне. */
    public void markDirty() {
        setDirty();
    }
}
