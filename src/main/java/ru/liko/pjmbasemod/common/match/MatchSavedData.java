package ru.liko.pjmbasemod.common.match;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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
    private long lastTickAtMs;
    private final Map<String, Integer> ticketsByTeam = new LinkedHashMap<>();
    private final Map<String, Integer> startTicketsByTeam = new LinkedHashMap<>();
    private final Map<String, Integer> heldSecondsByTeam = new LinkedHashMap<>();
    private final Set<String> eliminated = new LinkedHashSet<>();
    private final Map<String, String> startingOwners = new LinkedHashMap<>();
    private final Map<UUID, RoundStat> stats = new LinkedHashMap<>();
    private String scenarioId = "";
    private int rotationIndex;
    private final Set<String> lockedPoints = new LinkedHashSet<>();

    /**
     * Личный итог игрока за раунд. Мутабельный намеренно: значения накапливаются
     * десятками обращений за бой, и пересоздавать record на каждое убийство незачем.
     *
     * <p>{@code name} и {@code teamId} хранятся рядом со счётом, потому что итоговая
     * таблица показывает и офлайн-игроков: в фазе итогов ник вышедшего взять уже неоткуда.</p>
     */
    public static final class RoundStat {
        public String name = "";
        public String teamId = "";
        public int score;
        public int kills;
        public int deaths;
        public int captures;
    }

    public static MatchSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static MatchSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        MatchSavedData data = new MatchSavedData();
        data.phase = MatchPhase.byName(tag.getString("phase"));
        data.phaseEndsAtMs = tag.getLong("phaseEndsAt");
        data.lastDrainAtMs = tag.getLong("lastDrain");
        data.lastTickAtMs = tag.getLong("lastTick");

        CompoundTag tickets = tag.getCompound("tickets");
        for (String team : tickets.getAllKeys()) {
            data.ticketsByTeam.put(team, tickets.getInt(team));
        }
        CompoundTag startTickets = tag.getCompound("startTickets");
        for (String team : startTickets.getAllKeys()) {
            data.startTicketsByTeam.put(team, startTickets.getInt(team));
        }
        CompoundTag held = tag.getCompound("heldSeconds");
        for (String team : held.getAllKeys()) {
            data.heldSecondsByTeam.put(team, held.getInt(team));
        }
        CompoundTag out = tag.getCompound("eliminated");
        for (String team : out.getAllKeys()) {
            if (out.getBoolean(team)) data.eliminated.add(team);
        }
        CompoundTag owners = tag.getCompound("startingOwners");
        for (String pointId : owners.getAllKeys()) {
            data.startingOwners.put(pointId, owners.getString(pointId));
        }

        data.scenarioId = tag.getString("scenario");
        data.rotationIndex = tag.getInt("rotationIndex");
        CompoundTag locked = tag.getCompound("lockedPoints");
        for (String pointId : locked.getAllKeys()) {
            if (locked.getBoolean(pointId)) data.lockedPoints.add(pointId);
        }

        CompoundTag stats = tag.getCompound("stats");
        for (String key : stats.getAllKeys()) {
            UUID playerId;
            try {
                playerId = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue; // мусорный ключ из чужой правки файла не должен ронять загрузку мира
            }
            CompoundTag entry = stats.getCompound(key);
            RoundStat stat = new RoundStat();
            stat.name = entry.getString("name");
            stat.teamId = entry.getString("team");
            stat.score = entry.getInt("score");
            stat.kills = entry.getInt("kills");
            stat.deaths = entry.getInt("deaths");
            stat.captures = entry.getInt("captures");
            data.stats.put(playerId, stat);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("phase", phase.name());
        tag.putLong("phaseEndsAt", phaseEndsAtMs);
        tag.putLong("lastDrain", lastDrainAtMs);
        tag.putLong("lastTick", lastTickAtMs);

        CompoundTag tickets = new CompoundTag();
        ticketsByTeam.forEach(tickets::putInt);
        tag.put("tickets", tickets);

        CompoundTag startTickets = new CompoundTag();
        startTicketsByTeam.forEach(startTickets::putInt);
        tag.put("startTickets", startTickets);

        CompoundTag held = new CompoundTag();
        heldSecondsByTeam.forEach(held::putInt);
        tag.put("heldSeconds", held);

        CompoundTag out = new CompoundTag();
        for (String team : eliminated) out.putBoolean(team, true);
        tag.put("eliminated", out);

        CompoundTag owners = new CompoundTag();
        startingOwners.forEach(owners::putString);
        tag.put("startingOwners", owners);

        tag.putString("scenario", scenarioId);
        tag.putInt("rotationIndex", rotationIndex);
        CompoundTag locked = new CompoundTag();
        for (String pointId : lockedPoints) locked.putBoolean(pointId, true);
        tag.put("lockedPoints", locked);

        CompoundTag statsTag = new CompoundTag();
        stats.forEach((playerId, stat) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("name", stat.name);
            entry.putString("team", stat.teamId);
            entry.putInt("score", stat.score);
            entry.putInt("kills", stat.kills);
            entry.putInt("deaths", stat.deaths);
            entry.putInt("captures", stat.captures);
            statsTag.put(playerId.toString(), entry);
        });
        tag.put("stats", statsTag);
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

    /**
     * Стартовый пул фракции в этом раунде — знаменатель полосы тикетов в HUD. Хранится
     * отдельно от {@code match.startTickets}: сценарий задаёт пул каждой стороне свой
     * ({@code sides.tickets}), и общая настройка в асимметричном раунде рисует полосы,
     * не имеющие отношения к тому, сколько у фракции было.
     *
     * @return пул на старте раунда; {@code 0} — раунд не начинался (вызывающий подставит конфиг)
     */
    public int startTickets(String teamId) {
        return startTicketsByTeam.getOrDefault(teamId, 0);
    }

    /** Обнуление пула на границе раунда: в LOBBY HUD и {@code /pjm match status} не должны показывать остатки прошлого. */
    public void clearTickets() {
        if (ticketsByTeam.isEmpty() && startTicketsByTeam.isEmpty()) return;
        ticketsByTeam.clear();
        startTicketsByTeam.clear();
        setDirty();
    }

    // -------------------------------------------------- накопленное владение

    /**
     * Точко-секунды владения за раунд: раз в секунду боя каждой невыбывшей фракции
     * прибавляется число удерживаемых ею точек. Тайбрейк по ходу боя, а не по срезу —
     * см. {@code MatchRules.timeoutWinner}.
     */
    public void addHeldSeconds(String teamId, int points) {
        if (teamId == null || teamId.isBlank() || points <= 0) return;
        heldSecondsByTeam.merge(teamId, points, Integer::sum);
        setDirty();
    }

    public Map<String, Integer> heldSecondsByTeam() { return Map.copyOf(heldSecondsByTeam); }

    // ------------------------------------------------------------ ход времени

    /**
     * Момент последнего отработанного тика матча. Нужен только чтобы отличить нормальный
     * ход времени от простоя сервера: дедлайны фаз абсолютные, и час даунтайма посреди боя
     * иначе заканчивал бы раунд в первый же тик после запуска.
     */
    public long lastTickAtMs() { return lastTickAtMs; }

    public void markTick(long nowMs) {
        lastTickAtMs = nowMs;
        setDirty();
    }

    /** Сдвиг дедлайнов фазы и дренажа на длину простоя. */
    public void shiftDeadlines(long deltaMs) {
        if (deltaMs <= 0) return;
        if (phaseEndsAtMs > 0) phaseEndsAtMs += deltaMs;
        if (lastDrainAtMs > 0) lastDrainAtMs += deltaMs;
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

    // -------------------------------------------------------- сценарий и ротация

    public String scenarioId() { return scenarioId; }

    public void setScenarioId(String id) {
        this.scenarioId = id == null ? "" : id;
        setDirty();
    }

    public int rotationIndex() { return rotationIndex; }

    public void setRotationIndex(int index) {
        this.rotationIndex = index;
        setDirty();
    }

    // -------------------------------------------------------- храповик Invasion

    public boolean isPointLocked(String pointId) { return lockedPoints.contains(pointId); }

    public void lockPoint(String pointId) {
        if (pointId == null || pointId.isBlank()) return;
        if (lockedPoints.add(pointId)) setDirty();
    }

    public void clearLockedPoints() {
        if (lockedPoints.isEmpty()) return;
        lockedPoints.clear();
        setDirty();
    }

    public Set<String> lockedPoints() { return Set.copyOf(lockedPoints); }

    // ---------------------------------------------------------------- дренаж

    public long lastDrainAtMs() { return lastDrainAtMs; }

    public void markDrain(long nowMs) {
        lastDrainAtMs = nowMs;
        setDirty();
    }

    // ------------------------------------------------------- статистика раунда

    /**
     * Запись игрока, создавая её при первом обращении. Ник и фракция перезаписываются
     * при каждом обновлении: игрок может сменить сторону в середине раунда, а таблица
     * должна показать ту, за которую он закончил.
     */
    private RoundStat stat(UUID playerId, String name, String teamId) {
        RoundStat stat = stats.computeIfAbsent(playerId, id -> new RoundStat());
        if (name != null && !name.isBlank()) stat.name = name;
        if (teamId != null && !teamId.isBlank()) stat.teamId = teamId;
        return stat;
    }

    public void addScore(UUID playerId, String name, String teamId, int delta) {
        if (playerId == null || delta == 0) return;
        stat(playerId, name, teamId).score += delta;
        setDirty();
    }

    public void addKill(UUID playerId, String name, String teamId) {
        if (playerId == null) return;
        stat(playerId, name, teamId).kills++;
        setDirty();
    }

    public void addDeath(UUID playerId, String name, String teamId) {
        if (playerId == null) return;
        stat(playerId, name, teamId).deaths++;
        setDirty();
    }

    public void addCapture(UUID playerId, String name, String teamId) {
        if (playerId == null) return;
        stat(playerId, name, teamId).captures++;
        setDirty();
    }

    /**
     * Снимок статистики. Сама карта неизменяема, но {@link RoundStat} мутабелен —
     * единственный потребитель, {@code MatchManager.awardAndAnnounceResults}, только читает.
     */
    public Map<UUID, RoundStat> stats() {
        return Map.copyOf(stats);
    }

    /**
     * Личный счёт одного игрока. Отдельно от {@link #stats()}: тот копирует всю карту, а синк
     * матча спрашивает счёт на каждого игрока раз в секунду — копия на запрос была бы
     * квадратом по числу онлайна.
     */
    public int score(UUID playerId) {
        RoundStat stat = stats.get(playerId);
        return stat == null ? 0 : stat.score;
    }

    public void clearStats() {
        if (stats.isEmpty()) return;
        stats.clear();
        setDirty();
    }

    // ------------------------------------------------------------ новый раунд

    /** Новый раунд: тикеты по стартовому пулу, выбывшие очищены, дренаж и статистика с нуля. */
    public void beginRound(long nowMs, Map<String, Integer> startTickets) {
        ticketsByTeam.clear();
        startTicketsByTeam.clear();
        if (startTickets != null) {
            ticketsByTeam.putAll(startTickets);
            startTicketsByTeam.putAll(startTickets);
        }
        eliminated.clear();
        stats.clear();
        lockedPoints.clear();
        heldSecondsByTeam.clear();
        lastDrainAtMs = nowMs;
        lastTickAtMs = nowMs;
        setDirty();
    }
}
