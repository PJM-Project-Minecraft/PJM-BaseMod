package ru.liko.pjmbasemod.common.match;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Состояние текущего раунда: фаза и её дедлайн (реальное время, переживает рестарт),
 * тикеты по фракциям, выбывшие фракции и стартовая расстановка владельцев точек.
 *
 * <p>Стартовая расстановка снимается один раз — при первом старте матча — и служит
 * пресетом для сброса раунда. На этапе 2 её заменит сценарий.</p>
 */
public final class MatchSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_match";
    private static final SavedData.Factory<MatchSavedData> FACTORY = new SavedData.Factory<>(
            MatchSavedData::new,
            MatchSavedData::load
    );

    private MatchPhase phase = MatchPhase.LOBBY;
    private long phaseEndsAtMs;
    private long lastDrainAtMs;
    private final Map<String, Integer> ticketsByTeam = new LinkedHashMap<>();
    private final Set<String> eliminated = new LinkedHashSet<>();
    private final Map<String, String> startingOwners = new LinkedHashMap<>();

    public static MatchSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static MatchSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        MatchSavedData data = new MatchSavedData();
        data.phase = MatchPhase.byName(tag.getString("phase"));
        data.phaseEndsAtMs = tag.getLong("phaseEndsAt");
        data.lastDrainAtMs = tag.getLong("lastDrain");

        CompoundTag tickets = tag.getCompound("tickets");
        for (String team : tickets.getAllKeys()) {
            data.ticketsByTeam.put(team, tickets.getInt(team));
        }
        CompoundTag out = tag.getCompound("eliminated");
        for (String team : out.getAllKeys()) {
            if (out.getBoolean(team)) data.eliminated.add(team);
        }
        CompoundTag owners = tag.getCompound("startingOwners");
        for (String pointId : owners.getAllKeys()) {
            data.startingOwners.put(pointId, owners.getString(pointId));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("phase", phase.name());
        tag.putLong("phaseEndsAt", phaseEndsAtMs);
        tag.putLong("lastDrain", lastDrainAtMs);

        CompoundTag tickets = new CompoundTag();
        ticketsByTeam.forEach(tickets::putInt);
        tag.put("tickets", tickets);

        CompoundTag out = new CompoundTag();
        for (String team : eliminated) out.putBoolean(team, true);
        tag.put("eliminated", out);

        CompoundTag owners = new CompoundTag();
        startingOwners.forEach(owners::putString);
        tag.put("startingOwners", owners);
        return tag;
    }

    // ------------------------------------------------------------------ фаза

    public MatchPhase phase() { return phase; }

    public long phaseEndsAtMs() { return phaseEndsAtMs; }

    /** @param endsAtMs 0 — фаза без дедлайна (лобби ждёт выполнения условий старта). */
    public void setPhase(MatchPhase phase, long endsAtMs) {
        this.phase = phase == null ? MatchPhase.LOBBY : phase;
        this.phaseEndsAtMs = Math.max(0L, endsAtMs);
        setDirty();
    }

    // ---------------------------------------------------------------- тикеты

    public int tickets(String teamId) {
        return ticketsByTeam.getOrDefault(teamId, 0);
    }

    public void setTickets(String teamId, int value) {
        if (teamId == null || teamId.isBlank()) return;
        ticketsByTeam.put(teamId, Math.max(0, value));
        setDirty();
    }

    /** @return остаток после изменения (не опускается ниже нуля). */
    public int addTickets(String teamId, int delta) {
        if (teamId == null || teamId.isBlank()) return 0;
        int updated = Math.max(0, tickets(teamId) + delta);
        ticketsByTeam.put(teamId, updated);
        setDirty();
        return updated;
    }

    public Map<String, Integer> ticketsByTeam() { return Map.copyOf(ticketsByTeam); }

    /** Обнуление пула на границе раунда: в LOBBY HUD и {@code /pjm match status} не должны показывать остатки прошлого. */
    public void clearTickets() {
        if (ticketsByTeam.isEmpty()) return;
        ticketsByTeam.clear();
        setDirty();
    }

    // -------------------------------------------------------------- выбывание

    public boolean isEliminated(String teamId) { return eliminated.contains(teamId); }

    public void eliminate(String teamId) {
        if (teamId == null || teamId.isBlank()) return;
        if (eliminated.add(teamId)) setDirty();
    }

    public Set<String> eliminated() { return Set.copyOf(eliminated); }

    /**
     * Сброс выбывания на границе раунда — вызывается из {@code MatchManager.resetRound}
     * (RESULTS → LOBBY), а не из {@link #beginRound}: между окончанием одного раунда и
     * стартом следующего фракция не должна оставаться заперта гейтом выбора фракции, хотя
     * новый раунд ещё не начался (LOBBY/STAGING — не бой, выбывать там некому).
     * {@link #beginRound} тоже чистит выбывание — защита на случай ручного
     * {@code /pjm match start} в обход {@code resetRound}, что делает этот метод идемпотентным.
     */
    public void clearEliminated() {
        if (eliminated.isEmpty()) return;
        eliminated.clear();
        setDirty();
    }

    // ------------------------------------------------- стартовая расстановка

    public Map<String, String> startingOwners() { return Map.copyOf(startingOwners); }

    public void captureStartingOwners(Map<String, String> owners) {
        startingOwners.clear();
        if (owners != null) startingOwners.putAll(owners);
        setDirty();
    }

    // ---------------------------------------------------------------- дренаж

    public long lastDrainAtMs() { return lastDrainAtMs; }

    public void markDrain(long nowMs) {
        lastDrainAtMs = nowMs;
        setDirty();
    }

    // ------------------------------------------------------------ новый раунд

    /** Новый раунд: тикеты по стартовому пулу, выбывшие очищены, дренаж с нуля. */
    public void beginRound(long nowMs, Map<String, Integer> startTickets) {
        ticketsByTeam.clear();
        if (startTickets != null) ticketsByTeam.putAll(startTickets);
        eliminated.clear();
        lastDrainAtMs = nowMs;
        setDirty();
    }
}
