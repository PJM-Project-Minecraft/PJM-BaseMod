package ru.liko.pjmbasemod.common.faction;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class FactionCommanderSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_faction_commanders";
    private static final SavedData.Factory<FactionCommanderSavedData> FACTORY = new SavedData.Factory<>(
            FactionCommanderSavedData::new,
            FactionCommanderSavedData::load
    );

    private final Map<String, CommanderEntry> commandersByTeam = new LinkedHashMap<>();
    /** Снятым голосованием: UUID → до какого момента (мс) нельзя заявляться заново. */
    private final Map<UUID, Long> reapplyUntilMs = new LinkedHashMap<>();

    public static FactionCommanderSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static FactionCommanderSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        FactionCommanderSavedData data = new FactionCommanderSavedData();
        ListTag list = tag.getList("commanders", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entryTag = list.getCompound(i);
            String teamId = normalizeTeam(entryTag.getString("team"));
            if (teamId.isBlank()) continue;
            try {
                UUID playerId = UUID.fromString(entryTag.getString("uuid"));
                String name = entryTag.getString("name");
                data.commandersByTeam.put(teamId, new CommanderEntry(playerId, name));
            } catch (IllegalArgumentException ignored) {
            }
        }
        CompoundTag cooldowns = tag.getCompound("reapply");
        for (String key : cooldowns.getAllKeys()) {
            try {
                data.reapplyUntilMs.put(UUID.fromString(key), cooldowns.getLong(key));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<String, CommanderEntry> entry : commandersByTeam.entrySet()) {
            CompoundTag entryTag = new CompoundTag();
            entryTag.putString("team", entry.getKey());
            entryTag.putString("uuid", entry.getValue().playerId().toString());
            entryTag.putString("name", entry.getValue().lastKnownName());
            list.add(entryTag);
        }
        tag.put("commanders", list);
        CompoundTag cooldowns = new CompoundTag();
        reapplyUntilMs.forEach((id, until) -> cooldowns.putLong(id.toString(), until));
        tag.put("reapply", cooldowns);
        return tag;
    }

    /** Сколько минут снятому голосованием ещё нельзя заявляться; 0 — можно. */
    public int reapplyCooldownMinutes(UUID playerId, long nowMs) {
        long remaining = reapplyUntilMs.getOrDefault(playerId, 0L) - nowMs;
        return remaining <= 0 ? 0 : (int) ((remaining + 59_999L) / 60_000L);
    }

    public void startReapplyCooldown(UUID playerId, int minutes, long nowMs) {
        if (playerId == null || minutes <= 0) return;
        reapplyUntilMs.put(playerId, nowMs + minutes * 60_000L);
        setDirty();
    }

    /** Сброс раунда: новый раунд начинается без чьих-либо кулдаунов переизбрания. */
    public void clearReapplyCooldowns() {
        if (reapplyUntilMs.isEmpty()) return;
        reapplyUntilMs.clear();
        setDirty();
    }

    @Nullable
    public CommanderEntry commander(String teamId) {
        return commandersByTeam.get(normalizeTeam(teamId));
    }

    public Map<String, CommanderEntry> commanders() {
        return Map.copyOf(commandersByTeam);
    }

    @Nullable
    public String teamOf(UUID playerId) {
        if (playerId == null) return null;
        for (Map.Entry<String, CommanderEntry> entry : commandersByTeam.entrySet()) {
            if (playerId.equals(entry.getValue().playerId())) {
                return entry.getKey();
            }
        }
        return null;
    }

    @Nullable
    public CommanderEntry setCommander(String teamId, UUID playerId, String lastKnownName) {
        String team = normalizeTeam(teamId);
        if (team.isBlank() || playerId == null) return null;
        CommanderEntry previous = commandersByTeam.put(team, new CommanderEntry(playerId, safeName(lastKnownName)));
        if (previous == null || !previous.playerId().equals(playerId)
                || !previous.lastKnownName().equals(safeName(lastKnownName))) {
            setDirty();
        }
        return previous;
    }

    @Nullable
    public CommanderEntry clearCommander(String teamId) {
        CommanderEntry removed = commandersByTeam.remove(normalizeTeam(teamId));
        if (removed != null) setDirty();
        return removed;
    }

    /** Снять всех командиров фракций. */
    public void clearAll() {
        if (!commandersByTeam.isEmpty()) {
            commandersByTeam.clear();
            setDirty();
        }
    }

    public Map<String, CommanderEntry> clearPlayer(UUID playerId) {
        Map<String, CommanderEntry> removed = new LinkedHashMap<>();
        if (playerId == null) return removed;
        commandersByTeam.entrySet().removeIf(entry -> {
            if (!playerId.equals(entry.getValue().playerId())) return false;
            removed.put(entry.getKey(), entry.getValue());
            return true;
        });
        if (!removed.isEmpty()) setDirty();
        return removed;
    }

    private static String normalizeTeam(String teamId) {
        return Teams.normalize(teamId);
    }

    private static String safeName(String name) {
        return name == null || name.isBlank() ? "unknown" : name.trim();
    }

    public record CommanderEntry(UUID playerId, String lastKnownName) {
    }
}
