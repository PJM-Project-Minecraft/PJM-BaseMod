package ru.liko.pjmbasemod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;

import javax.annotation.Nullable;

import java.io.Writer;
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
 * Конфиг мода в формате JSON: {@code config/pjmbasemod/config.json}.
 *
 * <p>Раньше использовался NeoForge {@link net.neoforged.fml.config.ModConfig ModConfigSpec} (TOML
 * в корне {@code config/}), который при каждой нормализации значений перезаписывал файл и лежал
 * отдельно от остальных JSON-реестров мода. Теперь конфиг — обычный Gson-JSON рядом с прочими
 * (ranks.json, roles/, vehicles.json …), перезагружается через {@code /pjm config reload}.</p>
 *
 * <p><b>Миграция при обновлении мода.</b> При загрузке уже существующего файла новые поля/секции
 * (добавленные в новой версии мода) домёрдживаются в файл с дефолтными значениями, а всё, что
 * администратор уже вписал, сохраняется — Gson оставляет отсутствующие ключи дефолтными, после
 * чего модель пишется обратно. Файл переписывается только если состав/значения реально изменились
 * (иначе диск не трогается). Незнакомые (удалённые из модели) ключи при этом отбрасываются.</p>
 *
 * <p>Публичный API (статические геттеры) сохранён один-в-один — места вызова не меняются.</p>
 */
public final class Config {

    private Config() {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static volatile ConfigData data;

    // ---------------------------------------------------------------- загрузка / перезагрузка

    private static synchronized ConfigData data() {
        if (data == null) reload();
        return data;
    }

    /** Перезагружает конфиг из {@code config/pjmbasemod/config.json}. Создаёт файл с дефолтами, если его нет. */
    public static synchronized boolean reload() {
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            if (Files.notExists(file)) {
                data = new ConfigData();
                data.normalize();
                write(file, data);
                Pjmbasemod.LOGGER.info("Config: создан конфиг по умолчанию {}", file);
                return true;
            }
            String original = Files.readString(file, StandardCharsets.UTF_8);
            ConfigData loaded = GSON.fromJson(original, ConfigData.class);
            data = loaded == null ? new ConfigData() : loaded;
            data.normalize();
            // Домёрдживаем новые поля/секции, не теряя внесённых значений: сериализуем актуальную
            // модель (загруженные значения + дефолты для отсутствовавших ключей) и переписываем файл,
            // только если результат отличается от того, что на диске.
            String merged = GSON.toJson(data);
            if (!merged.strip().equals(original.strip())) {
                write(file, data);
                Pjmbasemod.LOGGER.info("Config: обновлён (домёрджены новые поля) {}", file);
            } else {
                Pjmbasemod.LOGGER.info("Config: загружен {}", file);
            }
            return true;
        } catch (Exception e) {
            data = new ConfigData();
            data.normalize();
            Pjmbasemod.LOGGER.error("Config: не удалось загрузить {}, используются значения по умолчанию.", file, e);
            return false;
        }
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(Pjmbasemod.MODID).resolve("config.json");
    }

    private static void write(Path file, ConfigData data) throws Exception {
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            GSON.toJson(data, writer);
        }
    }

    // ---------------------------------------------------------------- геттеры (публичный API)

    public static boolean isSquadHud()                { return data().hud.squadHud; }
    public static boolean isDebug()                   { return data().general.debug; }
    public static boolean isWelcomeGuideEnabled()     { return data().general.welcomeGuideEnabled; }
    public static boolean isGrassClickThroughEnabled(){ return data().general.grassClickThrough; }
    public static double  getDayCycleRealHours()      { return data().general.dayCycleRealHours; }
    public static boolean isDisableHunger()           { return data().hud.disableHunger; }
    public static boolean isDisableArmor()            { return data().hud.hideArmorBar; }
    public static long    getItemSwitchDisplayTime()  { return data().hud.itemSwitchDisplayMs; }
    public static List<? extends String> getStartupCommands() { return data().commands.startup; }
    public static boolean isGarageEnabled() { return data().garage.enabled; }
    public static boolean isDeathKeepEnabled() { return data().deathKeep.enabled; }
    public static List<? extends String> getDeathKeepItems() { return data().deathKeep.items; }
    public static int getGarageAssemblySlots() { return Math.max(1, Math.min(8, data().garage.assemblySlots)); }
    public static int getGarageRepairSecondsPerFullHealth() { return Math.max(0, data().garage.repairSecondsPerFullHealth); }
    public static boolean isFleetEnabled()                 { return data().fleet.enabled; }
    public static int getFleetMaxActivePerTeam()           { return data().fleet.maxActivePerTeam; }
    public static int getFleetMaxActivePerPlayer()         { return data().fleet.maxActivePerPlayer; }
    public static int getFleetAviationMaxActivePerTeam()   { return data().fleet.aviationMaxActivePerTeam; }
    public static int getFleetAviationMaxActivePerPlayer() { return data().fleet.aviationMaxActivePerPlayer; }
    public static int getFleetSpawnCooldownSeconds()       { return data().fleet.spawnCooldownSeconds; }
    public static int getFleetAbandonTimeoutSeconds()      { return data().fleet.abandonTimeoutSeconds; }
    public static int getFleetAbandonWarningSeconds()      { return data().fleet.abandonWarningSeconds; }
    public static int getFactionOrderMaxLength()         { return data().faction.orderMaxLength; }
    public static int getFactionOrderDefaultTtlMinutes() { return data().faction.orderDefaultTtlMinutes; }
    public static int getFactionOrderMaxTtlMinutes()     { return data().faction.orderMaxTtlMinutes; }
    public static int getFactionInviteTtlMinutes()       { return data().faction.inviteTtlMinutes; }
    public static int getRoleChangeCooldownMinutes()     { return data().faction.roleChangeCooldownMinutes; }
    public static int getFactionOrderZoneRadius()        { return data().faction.orderZoneRadius; }
    public static int getFactionOrderCompleteXp()        { return data().faction.orderCompleteXp; }
    public static double getFactionOrderZoneXpMultiplier()  { return data().faction.orderZoneXpMultiplier; }

    /** Ник в {@code faction.missileDeniedPlayers}: ракетные удары запрещены, даже с опкой. */
    public static boolean isMissileLaunchDenied(String playerName) {
        if (playerName == null || playerName.isBlank()) return false;
        for (String name : data().faction.missileDeniedPlayers) {
            if (name != null && name.trim().equalsIgnoreCase(playerName.trim())) return true;
        }
        return false;
    }
    public static int getCommanderVoteSeconds()            { return data().commander.voteSeconds; }
    public static int getCommanderReapplyCooldownMinutes() { return data().commander.reapplyCooldownMinutes; }
    public static int getCommanderStrikeCooldownMinutes()  { return data().commander.strikeCooldownMinutes; }

    public static boolean isSquadEnabled()               { return data().squad.enabled; }
    public static int getSquadMaxSize()                  { return data().squad.maxSize; }
    public static int getSquadMaxPerTeam()               { return data().squad.maxSquadsPerTeam; }
    public static int getSquadInviteTtlMinutes()         { return data().squad.inviteTtlMinutes; }
    public static boolean isAntiGriefEnabled()           { return data().antigrief.enabled; }
    public static boolean isAntiGriefExemptCreative()    { return data().antigrief.exemptCreative; }
    public static int getAntiGriefBypassPermissionLevel(){ return data().antigrief.bypassPermissionLevel; }
    public static List<? extends String> getAntiGriefAllowedBreakBlocks()    { return data().antigrief.allowedBreakBlocks; }
    public static List<? extends String> getAntiGriefAllowedInteractBlocks() { return data().antigrief.allowedInteractBlocks; }
    public static List<? extends String> getAntiGriefAllowedPlaceBlocks()    { return data().antigrief.allowedPlaceBlocks; }
    public static boolean isBaseZoneEnabled()          { return data().baseZone.enabled; }
    public static int     getBaseZoneCountdownSeconds() { return data().baseZone.countdownSeconds; }
    public static boolean isBaseZoneBlockExplosions()   { return data().baseZone.blockExplosions; }

    /** Запрещён ли предмет внутри зоны базы (см. {@link BaseZone#blockedItems}). */
    public static boolean isBaseZoneBlockedItem(@Nullable ResourceLocation itemId) {
        if (itemId == null) return false;
        List<String> blocked = data().baseZone.blockedItems;
        return blocked.contains(itemId.toString()) || blocked.contains(itemId.getNamespace());
    }

    public static boolean isRemkaEnabled()              { return data().remka.enabled; }
    public static double  getRemkaRadius()              { return data().remka.radius; }
    public static int     getRemkaIntervalTicks()       { return data().remka.intervalTicks; }
    public static double  getRemkaHullPercentPerCycle() { return data().remka.hullPercentPerCycle; }
    public static double  getRemkaPartPercentPerCycle() { return data().remka.partPercentPerCycle; }

    public static boolean isStaminaEnabled()                  { return data().stamina.enabled; }
    public static double  getStaminaMax()                     { return data().stamina.max; }
    public static double  getStaminaSprintDrainPerSecond()    { return data().stamina.sprintDrainPerSecond; }
    public static double  getStaminaSwimDrainPerSecond()      { return data().stamina.swimDrainPerSecond; }
    public static double  getStaminaJumpCost()                { return data().stamina.jumpCost; }
    public static double  getStaminaAttackCost()              { return data().stamina.attackCost; }
    public static double  getStaminaRegenPerSecond()          { return data().stamina.regenPerSecond; }
    public static double  getStaminaRegenDelaySeconds()       { return data().stamina.regenDelaySeconds; }
    public static double  getStaminaExhaustedRecoverPercent() { return data().stamina.exhaustedRecoverPercent; }
    public static int     getStaminaExhaustedSlowness()       { return data().stamina.exhaustedSlowness; }
    public static boolean isStaminaBlockJumpWhenExhausted()   { return data().stamina.blockJumpWhenExhausted; }

    public static boolean isNightDarknessEnabled()      { return data().nightDarkness.enabled; }
    public static double  getNightDarknessIntensity()   { return data().nightDarkness.intensity; }

    public static boolean isEventsEnabled()                 { return data().events.enabled; }
    public static int     getEventsMinIntervalMinutes()     { return data().events.minIntervalMinutes; }
    public static int     getEventsMaxIntervalMinutes()     { return data().events.maxIntervalMinutes; }
    public static boolean isEventsRequireCaptureInactive()  { return data().events.requireCaptureInactive; }
    public static int     getEventsStartDelaySeconds()      { return data().events.startDelaySeconds; }
    public static double  getEventsSpawnChance()            { return data().events.spawnChance; }

    /** Веса типов событий для случайного выбора. Пустая карта = все типы равновероятны. */
    public static Map<String, Double> getEventTypeWeights() {
        Map<String, Double> weights = data().events.typeWeights;
        return weights == null ? Map.of() : weights;
    }

    public static int getWeaponsMaxPrimary()        { return data().weapons.maxPrimary; }
    public static int getWeaponsMaxSecondary()      { return data().weapons.maxSecondary; }
    public static int getWeaponsMaxSuperbWarfare()  { return data().weapons.maxSuperbWarfare; }

    /** Является ли тип ствола TACZ вторичным (см. {@link Weapons#secondaryGunTypes}). */
    public static boolean isSecondaryGunType(String gunType) {
        if (gunType == null || gunType.isBlank()) return false;
        return data().weapons.secondaryGunTypes.contains(gunType.trim().toLowerCase(Locale.ROOT));
    }

    public static boolean isCapturePointsEnabled()          { return data().capturePoints.enabled; }
    public static int     getCapturePointCaptureTimeSeconds() { return data().capturePoints.captureTimeSeconds; }
    public static int     getCapturePointDecayTimeSeconds()    { return data().capturePoints.decayTimeSeconds; }
    public static int     getCapturePointTickIntervalTicks()   { return data().capturePoints.tickIntervalTicks; }
    public static int     getCapturePointMinAdvantage()        { return data().capturePoints.minAdvantage; }
    public static boolean isCapturePointContestedFreeze()      { return data().capturePoints.contestedFreeze; }
    public static boolean isCapturePointSequential()           { return data().capturePoints.sequential; }
    public static boolean isCapturePointJourneyMapEnabled()    { return data().capturePoints.journeymapEnabled; }
    public static int     getCapturePointJourneyMapFillAlpha()   { return data().capturePoints.journeymapFillAlpha; }
    public static int     getCapturePointJourneyMapBorderAlpha() { return data().capturePoints.journeymapBorderAlpha; }
    public static int     getCapturePointJourneyMapNeutralColorRgb() { return data().capturePoints.journeymapNeutralColorRgb; }

    public static boolean isMatchEnabled()                 { return data().match.enabled; }
    public static int     getMatchLobbySeconds()           { return data().match.lobbySeconds; }
    public static int     getMatchMinPlayers()             { return data().match.minPlayers; }
    public static int     getMatchStagingSeconds()         { return data().match.stagingSeconds; }
    public static int     getMatchBattleMinutes()          { return data().match.battleMinutes; }
    public static int     getMatchResultsSeconds()         { return data().match.resultsSeconds; }
    public static int     getMatchStartTickets()           { return data().match.startTickets; }
    public static int     getMatchTicketsPerDeath()        { return data().match.ticketsPerDeath; }
    public static int     getMatchTicketsPerCombatLogout() { return data().match.ticketsPerCombatLogout; }
    public static int     getMatchTicketsPerPointLoss()    { return data().match.ticketsPerPointLoss; }
    public static int     getMatchAbandonGraceSeconds()    { return data().match.abandonGraceSeconds; }
    public static double  getMatchVehicleTicketMultiplier() { return data().match.vehicleTicketMultiplier; }
    public static int     getMatchDrainIntervalSeconds()   { return data().match.drainIntervalSeconds; }
    public static int     getMatchDrainPerPointBehind()    { return data().match.drainPerPointBehind; }
    public static int     getMatchRespawnDelaySecondsBase()  { return data().match.respawnDelaySecondsBase; }
    public static int     getMatchRespawnDelaySecondsRadio() { return data().match.respawnDelaySecondsRadio; }
    public static int     getMatchWinnerXpBonus()          { return data().match.winnerXpBonus; }
    public static double  getMatchScoreToXpMultiplier()    { return data().match.scoreToXpMultiplier; }
    public static boolean isMatchClearEntitiesOnReset()    { return data().match.clearEntitiesOnReset; }
    public static boolean isMapRestoreEnabled()            { return data().mapRestore.enabled; }
    public static String  getMapRestoreDimension()         { return data().mapRestore.dimension; }
    public static int     getMapRestoreBlocksPerTick()     { return data().mapRestore.restoreBlocksPerTick; }
    public static java.util.List<String> getMatchScheduleWindows() {
        java.util.List<String> windows = data().match.scheduleWindows;
        return windows == null ? java.util.List.of() : java.util.List.copyOf(windows);
    }
    public static java.util.List<String> getMatchRotation() {
        java.util.List<String> rotation = data().match.rotation;
        return rotation == null ? java.util.List.of() : java.util.List.copyOf(rotation);
    }

    public static boolean isRallyEnabled()                 { return data().rally.enabled; }
    public static int     getRallySpawns()                 { return data().rally.spawns; }
    public static int     getRallyCooldownSeconds()        { return data().rally.cooldownSeconds; }
    public static double  getRallyEnemyBlockRadius()       { return data().rally.enemyBlockRadius; }
    public static int     getRallyEnemyDestroySeconds()    { return data().rally.enemyDestroySeconds; }
    public static int     getRallyMinDistance()            { return data().rally.minDistance; }

    public static int     getRadioSpawnMaxActive()         { return data().radioSpawn.maxActive; }
    public static int     getRadioSpawnCooldownSeconds()   { return data().radioSpawn.cooldownSeconds; }
    public static double  getRadioSpawnEnemyBlockRadius()  { return data().radioSpawn.enemyBlockRadius; }

    public static synchronized void setMatchEnabled(boolean enabled) {
        data().match.enabled = enabled;
        persist();
    }

    // Сеттеры пишут файл сразу: правки приходят из команд/веб-панели, а не из редактирования JSON

    public static synchronized void setCapturePointsEnabled(boolean enabled) {
        data().capturePoints.enabled = enabled;
        persist();
    }

    private static void persist() {
        try {
            write(file(), data);
        } catch (Exception e) {
            Pjmbasemod.LOGGER.error("Config: не удалось сохранить {}", file(), e);
        }
    }

    public static boolean isModerationOverrideVanilla()      { return data().moderation.overrideVanillaCommands; }
    public static int  getModerationDefaultTempBanMinutes()  { return data().moderation.defaultTempBanMinutes; }
    public static int  getModerationDefaultMuteMinutes()     { return data().moderation.defaultMuteMinutes; }
    public static boolean isModerationBroadcast()            { return data().moderation.broadcastPunishments; }
    public static int  getModerationWarnDecayDays()          { return data().moderation.warnDecayDays; }
    public static List<? extends String> getModerationWarnEscalationRaw() { return data().moderation.warnEscalation; }
    public static List<String> getModerationPresetReasons()  { return data().moderation.presetReasons; }

    public static boolean isLoggingEnabled()       { return data().logging.enabled; }

    public static boolean isWebEnabled()           { return data().web.enabled; }
    public static int     getWebPort()             { return data().web.port; }
    public static String  getWebBindAddress()      { return data().web.bindAddress; }
    public static int     getWebSessionTtlMinutes(){ return data().web.sessionTtlMinutes; }
    public static int     getWebHistoryMinutes()   { return data().web.historyMinutes; }
    public static boolean isWebProfilerAllowed()   { return data().web.profilerEnabled; }
    public static String  getWebPublicUrl()        { return data().web.publicUrl; }

    public static boolean isBackendEnabled()      { return data().backend.enabled; }
    public static String  getBackendUrl()         { return data().backend.url.replaceAll("/+$", ""); }
    public static String  getBackendSecret()      { return data().backend.secret; }
    public static int     getBackendPushSeconds() { return data().backend.pushSeconds; }
    public static int     getBackendPollSeconds() { return data().backend.pollSeconds; }

    public static List<ConfiguredTeam> getTeams() {
        return parseTeams(data().teams.definitions);
    }

    /** Игрок в whitelist закрытой фракции ({@code teams.whitelist}): вступает без приглашения. */
    public static boolean isTeamWhitelisted(String teamId, String playerName) {
        if (teamId == null || teamId.isBlank() || playerName == null || playerName.isBlank()) return false;
        List<String> names = data().teams.whitelist.get(teamId.trim().toLowerCase(Locale.ROOT));
        if (names == null) return false;
        for (String name : names) {
            if (name != null && name.trim().equalsIgnoreCase(playerName.trim())) return true;
        }
        return false;
    }

    /** Фракция «по приглашению»: вступить может только приглашённый игрок. */
    public static boolean isTeamInviteOnly(String teamId) {
        if (teamId == null || teamId.isBlank()) return false;
        for (String raw : data().teams.inviteOnly) {
            if (raw != null && sanitizeId(raw).equalsIgnoreCase(teamId.trim())) return true;
        }
        return false;
    }

    public static boolean isTeamBalancerEnabled()      { return data().teams.balancer.enabled; }
    public static int     getTeamBalancerMaxShare()    { return data().teams.balancer.maxSharePercent; }
    public static int     getTeamBalancerMinPlayers()  { return data().teams.balancer.minPlayers; }

    private static List<ConfiguredTeam> parseTeams(List<? extends String> rawTeams) {
        List<ConfiguredTeam> teams = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (rawTeams != null) {
            for (String raw : rawTeams) {
                String id = parseTeamId(raw);
                if (!id.isBlank() && seen.add(id)) teams.add(new ConfiguredTeam(id));
            }
        }
        if (teams.isEmpty()) {
            teams.add(new ConfiguredTeam("team1"));
            teams.add(new ConfiguredTeam("team2"));
            teams.add(new ConfiguredTeam("team3"));
        }
        return List.copyOf(teams);
    }

    /**
     * Команды, выполняемые при выборе указанной фракции, в порядке объявления в конфиге.
     * teamId сравнивается без учёта регистра. Возвращает пустой список, если ничего не настроено.
     */
    public static List<String> getTeamJoinCommands(String teamId) {
        if (teamId == null || teamId.isBlank()) return List.of();
        String target = teamId.trim().toLowerCase(Locale.ROOT);
        List<String> commands = new ArrayList<>();
        for (String raw : data().teams.joinCommands) {
            if (raw == null) continue;
            String line = raw.trim();
            if (line.isBlank()) continue;
            int split = indexOfWhitespace(line);
            if (split <= 0) continue;
            String id = line.substring(0, split).trim().toLowerCase(Locale.ROOT);
            String command = line.substring(split + 1).trim();
            if (command.isBlank() || !id.equals(target)) continue;
            commands.add(command);
        }
        return List.copyOf(commands);
    }

    private static int indexOfWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) return i;
        }
        return -1;
    }

    public static String getTeam1Name() { return getTeams().getFirst().id(); }
    public static String getTeam2Name() {
        List<ConfiguredTeam> teams = getTeams();
        return teams.size() > 1 ? teams.get(1).id() : "team2";
    }

    private static String parseTeamId(String raw) {
        if (raw == null) return "";
        String id = raw.trim();
        int legacySeparator = id.indexOf('|');
        if (legacySeparator >= 0) id = id.substring(0, legacySeparator).trim();
        return sanitizeId(id);
    }

    private static String sanitizeId(String raw) {
        String id = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (id.isBlank()) return "";
        return id.replaceAll("[^a-z0-9_\\-]", "_");
    }

    public record ConfiguredTeam(String id) {}

    // ---------------------------------------------------------------- модель данных (Gson)

    private static int clamp(int value, int min, int max) {
        return value < min ? min : Math.min(value, max);
    }

    private static long clamp(long value, long min, long max) {
        return value < min ? min : Math.min(value, max);
    }

    /**
     * Структура JSON-конфига. Значения по умолчанию заданы инициализаторами полей —
     * отсутствующие в файле ключи остаются дефолтными (Gson их не трогает).
     */
    static final class ConfigData {
        General general = new General();
        Hud hud = new Hud();
        Teams teams = new Teams();
        Garage garage = new Garage();
        Fleet fleet = new Fleet();
        Faction faction = new Faction();
        Commander commander = new Commander();
        SquadCfg squad = new SquadCfg();
        AntiGrief antigrief = new AntiGrief();
        Moderation moderation = new Moderation();
        Web web = new Web();
        Logging logging = new Logging();
        BaseZone baseZone = new BaseZone();
        Remka remka = new Remka();
        NightDarkness nightDarkness = new NightDarkness();
        Commands commands = new Commands();
        DeathKeep deathKeep = new DeathKeep();
        Stamina stamina = new Stamina();
        Events events = new Events();
        CapturePoints capturePoints = new CapturePoints();
        Match match = new Match();
        MapRestore mapRestore = new MapRestore();
        Weapons weapons = new Weapons();
        Rally rally = new Rally();
        RadioSpawn radioSpawn = new RadioSpawn();
        Backend backend = new Backend();

        /** Заменяет null-секции дефолтами и зажимает числовые значения в допустимые диапазоны. */
        void normalize() {
            if (general == null) general = new General();
            if (hud == null) hud = new Hud();
            if (teams == null) teams = new Teams();
            if (garage == null) garage = new Garage();
            if (fleet == null) fleet = new Fleet();
            fleet.maxActivePerTeam = fleet.maxActivePerTeam < 0 ? -1 : clamp(fleet.maxActivePerTeam, 0, 4096);
            fleet.maxActivePerPlayer = fleet.maxActivePerPlayer < 0 ? -1 : clamp(fleet.maxActivePerPlayer, 0, 4096);
            fleet.aviationMaxActivePerTeam = fleet.aviationMaxActivePerTeam < 0 ? -1 : clamp(fleet.aviationMaxActivePerTeam, 0, 4096);
            fleet.aviationMaxActivePerPlayer = fleet.aviationMaxActivePerPlayer < 0 ? -1 : clamp(fleet.aviationMaxActivePerPlayer, 0, 4096);
            fleet.spawnCooldownSeconds = clamp(fleet.spawnCooldownSeconds, 0, 86_400);
            fleet.abandonTimeoutSeconds = clamp(fleet.abandonTimeoutSeconds, 5, 86_400);
            fleet.abandonWarningSeconds = clamp(fleet.abandonWarningSeconds, 0, 3_600);
            if (faction == null) faction = new Faction();
            faction.orderMaxLength = clamp(faction.orderMaxLength, 1, 256);
            faction.orderMaxTtlMinutes = clamp(faction.orderMaxTtlMinutes, 0, 10_080);
            faction.orderDefaultTtlMinutes = clamp(faction.orderDefaultTtlMinutes, 0, faction.orderMaxTtlMinutes);
            faction.inviteTtlMinutes = clamp(faction.inviteTtlMinutes, 0, 43_200);
            faction.roleChangeCooldownMinutes = clamp(faction.roleChangeCooldownMinutes, 0, 43_200);
            faction.orderZoneRadius = clamp(faction.orderZoneRadius, 0, 512);
            faction.orderCompleteXp = clamp(faction.orderCompleteXp, 0, 100_000);
            faction.orderZoneXpMultiplier = Math.max(1.0, Math.min(10.0, faction.orderZoneXpMultiplier));
            if (faction.missileDeniedPlayers == null) faction.missileDeniedPlayers = new ArrayList<>();
            if (commander == null) commander = new Commander();
            commander.voteSeconds = clamp(commander.voteSeconds, 10, 600);
            commander.reapplyCooldownMinutes = clamp(commander.reapplyCooldownMinutes, 0, 1440);
            commander.strikeCooldownMinutes = clamp(commander.strikeCooldownMinutes, 0, 1440);
            if (squad == null) squad = new SquadCfg();
            squad.maxSize = clamp(squad.maxSize, 1, 64);
            squad.maxSquadsPerTeam = clamp(squad.maxSquadsPerTeam, 1,
                    ru.liko.pjmbasemod.common.squad.Squad.CALLSIGNS.length);
            squad.inviteTtlMinutes = clamp(squad.inviteTtlMinutes, 0, 43_200);
            if (antigrief == null) antigrief = new AntiGrief();
            antigrief.bypassPermissionLevel = clamp(antigrief.bypassPermissionLevel, 0, 4);
            if (antigrief.allowedBreakBlocks == null) antigrief.allowedBreakBlocks = new ArrayList<>();
            if (antigrief.allowedInteractBlocks == null) antigrief.allowedInteractBlocks = new ArrayList<>();
            if (antigrief.allowedPlaceBlocks == null) antigrief.allowedPlaceBlocks = new ArrayList<>();
            if (moderation == null) moderation = new Moderation();
            moderation.defaultTempBanMinutes = clamp(moderation.defaultTempBanMinutes, 1, 5_256_000);
            moderation.defaultMuteMinutes = clamp(moderation.defaultMuteMinutes, 1, 5_256_000);
            moderation.warnDecayDays = clamp(moderation.warnDecayDays, 0, 3650);
            if (moderation.warnEscalation == null) moderation.warnEscalation = new ArrayList<>();
            if (moderation.presetReasons == null) moderation.presetReasons = new ArrayList<>();
            if (web == null) web = new Web();
            web.port = clamp(web.port, 1, 65_535);
            web.sessionTtlMinutes = clamp(web.sessionTtlMinutes, 5, 43_200);
            web.historyMinutes = clamp(web.historyMinutes, 5, 1_440);
            if (web.bindAddress == null || web.bindAddress.isBlank()) web.bindAddress = "0.0.0.0";
            if (web.publicUrl == null) web.publicUrl = "";
            if (logging == null) logging = new Logging();
            if (baseZone == null) baseZone = new BaseZone();
            baseZone.countdownSeconds = clamp(baseZone.countdownSeconds, 1, 60);
            baseZone.normalize();
            if (remka == null) remka = new Remka();
            remka.radius = Math.min(Math.max(remka.radius, 1.0), 64.0);
            remka.intervalTicks = clamp(remka.intervalTicks, 1, 12_000);
            remka.hullPercentPerCycle = Math.min(Math.max(remka.hullPercentPerCycle, 0.0), 1.0);
            remka.partPercentPerCycle = Math.min(Math.max(remka.partPercentPerCycle, 0.0), 1.0);
            if (nightDarkness == null) nightDarkness = new NightDarkness();
            nightDarkness.intensity = nightDarkness.intensity < 0.0 ? 0.0 : Math.min(nightDarkness.intensity, 2.0);
            if (commands == null) commands = new Commands();
            if (deathKeep == null) deathKeep = new DeathKeep();
            if (deathKeep.items == null) deathKeep.items = new ArrayList<>();
            if (stamina == null) stamina = new Stamina();
            stamina.max = Math.min(Math.max(stamina.max, 1.0), 10_000.0);
            stamina.sprintDrainPerSecond = Math.max(0.0, stamina.sprintDrainPerSecond);
            stamina.swimDrainPerSecond = Math.max(0.0, stamina.swimDrainPerSecond);
            stamina.jumpCost = Math.max(0.0, stamina.jumpCost);
            stamina.attackCost = Math.max(0.0, stamina.attackCost);
            stamina.regenPerSecond = Math.max(0.0, stamina.regenPerSecond);
            stamina.regenDelaySeconds = Math.min(Math.max(stamina.regenDelaySeconds, 0.0), 60.0);
            stamina.exhaustedRecoverPercent = Math.min(Math.max(stamina.exhaustedRecoverPercent, 0.0), 100.0);
            stamina.exhaustedSlowness = clamp(stamina.exhaustedSlowness, -1, 9);
            if (events == null) events = new Events();
            events.minIntervalMinutes = clamp(events.minIntervalMinutes, 1, 10_080);
            events.maxIntervalMinutes = clamp(events.maxIntervalMinutes, events.minIntervalMinutes, 10_080);
            events.startDelaySeconds = clamp(events.startDelaySeconds, 0, 3600);
            events.spawnChance = events.spawnChance < 0.0 ? 0.0 : Math.min(events.spawnChance, 1.0);
            if (events.typeWeights == null) events.typeWeights = new LinkedHashMap<>();

            if (capturePoints == null) capturePoints = new CapturePoints();
            capturePoints.normalize();

            if (match == null) match = new Match();
            match.normalize();

            if (mapRestore == null) mapRestore = new MapRestore();
            mapRestore.normalize();

            if (weapons == null) weapons = new Weapons();
            weapons.normalize();

            if (rally == null) rally = new Rally();
            rally.normalize();

            if (radioSpawn == null) radioSpawn = new RadioSpawn();
            radioSpawn.normalize();

            if (teams.definitions == null) teams.definitions = new ArrayList<>();
            if (teams.joinCommands == null) teams.joinCommands = new ArrayList<>();
            if (teams.inviteOnly == null) teams.inviteOnly = new ArrayList<>();
            // Ключи whitelist приводим к нижнему регистру — id команд в коде всегда нормализованы.
            Map<String, List<String>> whitelist = new LinkedHashMap<>();
            if (teams.whitelist != null) {
                teams.whitelist.forEach((team, names) -> {
                    if (team == null || team.isBlank() || names == null) return;
                    whitelist.put(team.trim().toLowerCase(Locale.ROOT), names);
                });
            }
            teams.whitelist = whitelist;
            if (teams.balancer == null) teams.balancer = new Balancer();
            // Нижняя граница — чуть выше паритета трёх фракций (33%), иначе балансер
            // блокировал бы вступление даже при равном распределении игроков.
            teams.balancer.maxSharePercent = clamp(teams.balancer.maxSharePercent, 34, 100);
            teams.balancer.minPlayers = clamp(teams.balancer.minPlayers, 0, 256);
            if (commands.startup == null) commands.startup = new ArrayList<>();

            hud.itemSwitchDisplayMs = clamp(hud.itemSwitchDisplayMs, 0L, 60_000L);
            if (!(general.dayCycleRealHours >= 0.0D)) general.dayCycleRealHours = 0.0D; // NaN/мусор → выключено
            if (general.dayCycleRealHours > 720.0D) general.dayCycleRealHours = 720.0D;

            if (backend == null) backend = new Backend();
            backend.pushSeconds = clamp(backend.pushSeconds, 5, 3_600);
            backend.pollSeconds = clamp(backend.pollSeconds, 5, 3_600);
            if (backend.url == null) backend.url = "";
            if (backend.secret == null) backend.secret = "";
        }
    }

    static final class General {
        boolean debug = false;
        /** Показывать анимированное руководство по серверу при входе игрока (клиентский экран). */
        boolean welcomeGuideEnabled = true;
        /** Трава (short_grass/fern/tall_grass/large_fern) не таргетится в выживании: клики проходят сквозь неё. */
        boolean grassClickThrough = true;
        /** Длина полных игровых суток в реальных часах (0 — не трогать ванильный цикл). */
        double dayCycleRealHours = 6.0D;
    }

    static final class Hud {
        boolean squadHud = true;
        long itemSwitchDisplayMs = 1500L;
        boolean hideArmorBar = false;
        boolean disableHunger = false;
    }

    static final class Teams {
        List<String> definitions = new ArrayList<>(List.of("team1", "team2", "team3"));
        /** id фракций, вступление в которые возможно только по приглашению. */
        List<String> inviteOnly = new ArrayList<>();
        /** Whitelist закрытых фракций: id фракции → ники, вступающие без приглашения. */
        Map<String, List<String>> whitelist = new LinkedHashMap<>();
        List<String> joinCommands = new ArrayList<>();
        Balancer balancer = new Balancer();
    }

    /** Автобалансер команд: мягкий блок вступления в перегруженную команду при выборе фракции. */
    static final class Balancer {
        boolean enabled = true;
        /**
         * Команда не может превышать этот % от всех боевых игроков онлайн.
         * При трёх фракциях паритет — 33%, поэтому порог 60 (рассчитанный на две команды)
         * почти ничего не ограничивал. Правило подстройки: 100 / N + 12.
         */
        int maxSharePercent = 45;
        /** Порог не действует, пока боевых игроков онлайн меньше этого числа (защита от тупика). */
        int minPlayers = 4;
    }

    static final class Garage {
        boolean enabled = true;
        /** Параллельных сборок на один тип гаража (1..8). */
        int assemblySlots = 1;
        /** Секунд ремонта за полное здоровье (0→100%); 0 — сданная техника чинится мгновенно. */
        int repairSecondsPerFullHealth = 300;
    }

    /**
     * Лимиты и очистка активной техники гаража. {@code -1} в любом лимите = без ограничения.
     * Тайминги в секундах; брошенная (пустая) техника удаляется через
     * {@code abandonTimeoutSeconds + abandonWarningSeconds} после того, как её покинул водитель.
     */
    static final class Fleet {
        boolean enabled = true;
        int maxActivePerTeam = 8;
        int maxActivePerPlayer = 1;
        int spawnCooldownSeconds = 120;
        int abandonTimeoutSeconds = 180;
        int abandonWarningSeconds = 30;
        int aviationMaxActivePerTeam = 3;
        int aviationMaxActivePerPlayer = 1;
    }

    static final class Faction {
        int orderMaxLength = 120;
        int orderDefaultTtlMinutes = 30;
        int orderMaxTtlMinutes = 240;
        /** Срок жизни приглашения в закрытую фракцию, минуты; 0 = бессрочно. */
        int inviteTtlMinutes = 1440;
        /** Как часто игроку можно менять боевую роль, минуты; 0 = без ограничения. OP обходит. */
        int roleChangeCooldownMinutes = 120;
        /** Блоков вокруг bounding box целевой точки: кто внутри — получает XP за выполнение. */
        int orderZoneRadius = 32;
        /** XP каждому исполнителю в зоне за выполнение боевого приказа; 0 = выключено. */
        int orderCompleteXp = 100;
        /** Множитель XP, пока игрок в зоне активного боевого приказа своей фракции; 1.0 = выключено. */
        double orderZoneXpMultiplier = 1.5;
        /**
         * Ники игроков, которым запрещены ракетные удары, даже если у них есть опка
         * или роль командира фракции. Регистр не важен.
         */
        List<String> missileDeniedPlayers = new ArrayList<>();
    }

    /**
     * Выборы командира фракции: пост занимают лидеры отрядов через голосование
     * (см. {@code common/faction/CommanderElection}).
     */
    static final class Commander {
        /** Окно приёма заявок и голосования, секунды. */
        int voteSeconds = 60;
        /** Снятому голосованием нельзя заявляться столько минут; 0 = сразу можно. */
        int reapplyCooldownMinutes = 10;
        /** Общий на фракцию кулдаун ракетного удара, минуты; 0 = выключено. OP не связан. */
        int strikeCooldownMinutes = 10;
    }

    /**
     * Сквады: отряды внутри фракции. {@code enabled=false} убирает пункты из радиального меню,
     * а командный канал рации остаётся только у командира и замов.
     */
    static final class SquadCfg {
        boolean enabled = true;
        int maxSize = 9;
        int maxSquadsPerTeam = 8;
        /** Срок жизни приглашения в закрытый сквад, минуты; 0 = бессрочно. */
        int inviteTtlMinutes = 10;
    }

    /**
     * Анти-гриф: ломание/установка/взаимодействие с блоками запрещены всем,
     * кроме позиций из whitelist-ов. Записи — id блока ({@code minecraft:lever})
     * или тег с решёткой ({@code #minecraft:doors}).
     * {@code bypassPermissionLevel} — permission level, с которого защита не действует
     * (0 = обход по правам выключен). Креатив обходит защиту при {@code exemptCreative}.
     */
    static final class AntiGrief {
        boolean enabled = false;
        boolean exemptCreative = true;
        int bypassPermissionLevel = 2;
        List<String> allowedBreakBlocks = new ArrayList<>();
        List<String> allowedInteractBlocks = new ArrayList<>(List.of(
                "#minecraft:doors", "#minecraft:trapdoors", "#minecraft:buttons", "minecraft:lever"));
        List<String> allowedPlaceBlocks = new ArrayList<>();
    }

    /**
     * Система модерации: варны с автоэскалацией, баны (замена ванильных), муты войса/текста.
     * {@code warnEscalation} — правила автонаказания при накоплении варнов, формат строки
     * {@code "<count> <action> <duration>"}: action ∈ {mute_voice, mute_text, tempban, ban, kick},
     * duration в формате DurationParser ({@code 30m}, {@code 1d}, {@code permanent}). Пример:
     * {@code "3 mute_voice 30m"}, {@code "5 tempban 1d"}, {@code "7 ban permanent"}.
     * Строки интерпретируются в {@code ModerationService.parsedThresholds()}.
     * {@code warnDecayDays} — через сколько дней варн перестаёт учитываться (0 = не сгорают).
     */
    static final class Moderation {
        boolean overrideVanillaCommands = true;
        int defaultTempBanMinutes = 1440;
        int defaultMuteMinutes = 30;
        boolean broadcastPunishments = true;
        int warnDecayDays = 0;
        List<String> warnEscalation = new ArrayList<>(List.of(
                "3 mute_voice 30m", "5 tempban 1d", "7 ban permanent"));
        /** Пресеты причин для автодополнения аргумента reason в командах модерации. */
        List<String> presetReasons = new ArrayList<>(List.of(
                "Читы", "Использование стороннего ПО", "Оскорбления", "Токсичность",
                "Гриферство", "Реклама", "Спам", "Читерский клиент", "Нарушение правил"));
    }

    /**
     * Веб-панель админа (common/web/): встроенный Javalin-сервер с графиками
     * TPS/нагрузки, списками игроков/entity и действиями модерации.
     * Вход — {@code /pjm web login}. Панель доступна напрямую по порту; TLS не встроен —
     * при желании ставится за reverse proxy (см. docs/WEBPANEL.md).
     * {@code publicUrl} — базовый URL для кликабельной ссылки входа
     * ({@code https://panel.example.com}); пустой → ссылка строится из IP сервера и порта.
     */
    static final class Web {
        boolean enabled = false;
        int port = 33005;
        String bindAddress = "0.0.0.0";
        int sessionTtlMinutes = 720;
        int historyMinutes = 120;
        boolean profilerEnabled = true;
        String publicUrl = "";
    }

    /**
     * Синхронизация прогресса игроков с бэкендом инфраструктуры (Launcher).
     * Мод пушит XP/ранг батчем и поллит очередь админских правок; сетевой сбой
     * игру не задевает — данные копятся и уходят следующей попыткой.
     * Выключено по умолчанию: без бэкенда подсистема не должна ходить в сеть.
     */
    static final class Backend {
        boolean enabled = false;
        /** Базовый URL без завершающего слэша: {@code https://launcher.example.com}. */
        String url = "";
        /** Общий секрет, заголовок {@code X-Game-Secret}. На бэкенде — {@code GAME_API_SECRET}. */
        String secret = "";
        /** Как часто выгружать накопленные изменения XP. */
        int pushSeconds = 30;
        /** Как часто спрашивать бэкенд о правках, сделанных из дашборда/бота. */
        int pollSeconds = 10;
    }

    /**
     * Логирование действий игроков в читаемые файлы {@code <game>/pjmlogs/YYYY-MM-DD.log}:
     * убийства (PvP), уничтожение техники SuperbWarfare, вход/выход, действия подсистем.
     * {@code enabled} — единый выключатель всей записи (см. {@code common/logging/PjmActionLogger}).
     */
    static final class Logging {
        boolean enabled = true;
    }

    static final class BaseZone {
        boolean enabled = true;
        int countdownSeconds = 5;
        /** Отключать урон от взрывов (SBW) и гранат (WarBorn) внутри зоны базы. */
        boolean blockExplosions = true;
        /**
         * Что нельзя применять внутри зоны базы — развёртывание (миномёт, дрон, мины, турели)
         * и метательная взрывчатка. Зона неуязвима, поэтому без этого запрета из неё безнаказанно
         * обстреливают карту; действует на всех, включая владельцев зоны.
         *
         * <p>Запись — либо id предмета ({@code superbwarfare:mortar_deployer}), либо один
         * namespace ({@code warbornexplosives}) — тогда блокируется весь мод. Контейнер техники
         * ({@code superbwarfare:container}) намеренно не в списке: гаражи стоят на базе.</p>
         */
        List<String> blockedItems = new ArrayList<>(List.of(
                // развёртывание
                "superbwarfare:mortar_deployer",
                "superbwarfare:drone",
                "superbwarfare:swarm_drone",
                "superbwarfare:dps_generator_deployer",
                "superbwarfare:target_deployer",
                // мины и закладки
                "superbwarfare:c4_bomb",
                "superbwarfare:claymore_mine",
                "superbwarfare:tm_62",
                "superbwarfare:ptkm_1r",
                "superbwarfare:blu_43_mine",
                "superbwarfare:lunge_mine",
                "superbwarfare:edd",
                // метательная взрывчатка
                "superbwarfare:hand_grenade",
                "superbwarfare:rgo_grenade",
                "superbwarfare:m18_smoke_grenade",
                "warbornexplosives"));

        void normalize() {
            if (blockedItems == null) blockedItems = new ArrayList<>();
            blockedItems.replaceAll(id -> id == null ? "" : id.trim().toLowerCase(Locale.ROOT));
            blockedItems.removeIf(String::isBlank);
        }
    }

    /**
     * Ремонтная станция «Ремка». Работает в паре с отключённой саморегенерацией техники
     * в SuperbWarfare ({@code vehicle.repair.repair_cooldown = -1}).
     */
    static final class Remka {
        boolean enabled = true;
        /** Радиус ремонта в блоках. */
        double radius = 8.0;
        /** Период между тактами ремонта, в тиках (20 тиков = 1 секунда). */
        int intervalTicks = 20;
        /** Доля максимального HP корпуса, восстанавливаемая за такт. */
        double hullPercentPerCycle = 0.02;
        /** Доля максимального HP частей (башня, гусеницы, двигатели), восстанавливаемая за такт. */
        double partPercentPerCycle = 0.02;
    }

    /**
     * «True Darkness»: ночью небесный свет не освещает мир (см. {@code mixin/LightTextureMixin}).
     * {@code intensity} — глубина затемнения в глухую ночь: 0.0 = ваниль, 0.5 = вдвое темнее
     * ванили, 1.0 = только блочный свет. Выше 1.0 дожимается ambient-пол ванили, из-за
     * которого тень остаётся серой: 1.5 = тень вдвое глубже, 2.0 = вне досягаемости факела
     * кромешная тьма. Сами факелы светят на любом значении. Потолок — 2.0.
     */
    static final class NightDarkness {
        boolean enabled = true;
        double intensity = 1.0;
    }

    static final class Commands {
        List<String> startup = new ArrayList<>();
    }

    static final class DeathKeep {
        /** Общий выключатель подсистемы. */
        boolean enabled = true;
        /**
         * Записи пула: registry-id предмета (namespace:path) — точное совпадение,
         * либо тег предметов с префиксом '#' (#namespace:path) — совпадение по тегу.
         */
        List<String> items = new ArrayList<>();
    }

    /** Выносливость: трата на бег/прыжки/плавание/удары и восстановление после паузы. */
    static final class Stamina {
        boolean enabled = true;
        /** Полная шкала (условные единицы). */
        double max = 100.0;
        /** Трата за секунду бега. */
        double sprintDrainPerSecond = 6.0;
        /** Трата за секунду плавания. */
        double swimDrainPerSecond = 4.0;
        /** Разовая трата на прыжок. */
        double jumpCost = 6.0;
        /** Разовая трата на удар в ближнем бою. 0 — не тратить. */
        double attackCost = 2.0;
        /** Восстановление за секунду. */
        double regenPerSecond = 10.0;
        /** Пауза без трат, после которой начинается восстановление. */
        double regenDelaySeconds = 1.5;
        /** До какого процента шкалы надо восстановиться, чтобы снять истощение. */
        double exhaustedRecoverPercent = 30.0;
        /** Амплитуда Slowness при истощении (0 = Замедление I). -1 — не вешать эффект. */
        int exhaustedSlowness = 1;
        /** Блокировать прыжок при истощении (спринт блокируется всегда). */
        boolean blockJumpWhenExhausted = true;
    }

    static final class Weapons {
        /**
         * Типы TACZ, считающиеся вторичным оружием — их можно носить вдобавок к основному.
         * Тип берётся из индекса ганпака ({@code CommonGunIndex.getType()}): pistol, smg, rifle,
         * sniper, shotgun, rpg, mg. Всё, чего нет в этом списке, — основное оружие.
         */
        List<String> secondaryGunTypes = new ArrayList<>(List.of("pistol", "smg"));
        /** Сколько основных стволов TACZ можно нести. */
        int maxPrimary = 1;
        /** Сколько вторичных стволов TACZ можно нести. */
        int maxSecondary = 1;
        /** Сколько стволов SuperbWarfare можно нести (у SBW типов нет — общий лимит). */
        int maxSuperbWarfare = 1;

        void normalize() {
            if (secondaryGunTypes == null) secondaryGunTypes = new ArrayList<>();
            secondaryGunTypes.replaceAll(type -> type == null ? "" : type.trim().toLowerCase(Locale.ROOT));
            secondaryGunTypes.removeIf(String::isBlank);
            maxPrimary = clamp(maxPrimary, 0, 64);
            maxSecondary = clamp(maxSecondary, 0, 64);
            maxSuperbWarfare = clamp(maxSuperbWarfare, 0, 64);
        }
    }

    static final class Events {
        boolean enabled = false;
        /** Случайный интервал автозапуска события, минуты. */
        int minIntervalMinutes = 60;
        int maxIntervalMinutes = 180;
        /** Автозапуск только когда захват фронтлайна неактивен. */
        boolean requireCaptureInactive = true;
        /** Задержка между анонсом события и его фактическим стартом. */
        int startDelaySeconds = 300;
        /** Вероятность того, что подошедший по таймеру запуск действительно состоится. */
        double spawnChance = 1.0;
        /** Веса типов событий при случайном выборе: id типа → вес. */
        Map<String, Double> typeWeights = new LinkedHashMap<>(Map.of("drone_raid", 1.0, "signal_hunt", 1.0));
    }

    static final class CapturePoints {
        boolean enabled = true;
        int captureTimeSeconds = 300;
        int decayTimeSeconds = 30;
        int tickIntervalTicks = 20;
        int minAdvantage = 1;
        boolean contestedFreeze = true;
        /** Точки захватываются строго по цепочке, а не в произвольном порядке. */
        boolean sequential = true;
        boolean journeymapEnabled = true;
        int journeymapFillAlpha = 96;
        int journeymapBorderAlpha = 220;
        int journeymapNeutralColorRgb = 0x9B9B9B;

        void normalize() {
            captureTimeSeconds = clamp(captureTimeSeconds, 5, 3600);
            decayTimeSeconds = clamp(decayTimeSeconds, 1, 3600);
            tickIntervalTicks = clamp(tickIntervalTicks, 1, 200);
            minAdvantage = clamp(minAdvantage, 1, 64);
            journeymapFillAlpha = clamp(journeymapFillAlpha, 0, 255);
            journeymapBorderAlpha = clamp(journeymapBorderAlpha, 0, 255);
            journeymapNeutralColorRgb = clamp(journeymapNeutralColorRgb, 0, 0xFFFFFF);
        }
    }

    /**
     * Раундовые матчи: LOBBY → STAGING → BATTLE → RESULTS. Тикеты — ресурс респавнов
     * фракции; на нуле фракция выбывает.
     */
    static final class Match {
        boolean enabled = false;
        int lobbySeconds = 120;
        /**
         * Сколько игроков должно определиться с фракцией, чтобы отсчёт лобби вообще пошёл.
         * {@code 0} — гейта нет, раунд стартует по таймеру (поведение до появления поля).
         */
        int minPlayers = 2;
        int stagingSeconds = 180;
        /** Длительность боя; сценарии этапа 2 смогут переопределять её на раунд. */
        int battleMinutes = 60;
        int resultsSeconds = 20;
        /** Стартовый пул тикетов стороны. */
        int startTickets = 300;
        int ticketsPerDeath = 1;
        /**
         * Списание за выход из игры в бою — цена комбат-логаута. Дефолт равен смерти:
         * иначе выйти под огнём выгоднее, чем умереть. {@code 0} — не наказывать.
         */
        int ticketsPerCombatLogout = 1;
        int ticketsPerPointLoss = 20;
        /**
         * Через сколько секунд без единого игрока онлайн фракция считается бросившей раунд
         * и выбывает. {@code 0} — не выбывать (фракция будет держать раунд до таймаута).
         * Отсчёт всегда начинается заново после рестарта сервера — иначе первый же тик с
         * ещё не собравшимся онлайном вычеркнул бы всех.
         */
        int abandonGraceSeconds = 180;
        /** Множитель к supplyCost техники при её уничтожении. */
        double vehicleTicketMultiplier = 1.0;
        int drainIntervalSeconds = 60;
        /**
         * Списание за каждую точку отставания от лидера. При трёх фракциях выключать
         * нельзя: только дренаж завершает патовый треугольник.
         */
        int drainPerPointBehind = 2;
        int respawnDelaySecondsBase = 10;
        int respawnDelaySecondsRadio = 20;
        /** XP каждому члену победившей фракции; складывается с накопленным (ранги персистентны). */
        int winnerXpBonus = 500;
        /**
         * Множитель личного счёта раунда при конвертации в XP. При 1.0 суммарный XP за
         * раунд ровно такой же, как давала мгновенная модель — меняется только момент выдачи.
         */
        double scoreToXpMultiplier = 1.0;
        /** Удалять технику и лежащие предметы при сбросе раунда. */
        boolean clearEntitiesOnReset = true;
        /**
         * Порядок сценариев в ротации (id файлов из {@code config/pjmbasemod/scenarios/}).
         * Пусто — все сценарии папки по алфавиту.
         */
        java.util.List<String> rotation = new java.util.ArrayList<>();
        /**
         * Окна, в которые раунд вообще может стартовать: {@code ["19:00-23:30"]} по локальному
         * времени сервера. Пусто — ограничения нет. Окно через полночь писать одной строкой.
         */
        java.util.List<String> scheduleWindows = new java.util.ArrayList<>();

        void normalize() {
            if (rotation == null) rotation = new java.util.ArrayList<>();
            if (scheduleWindows == null) scheduleWindows = new java.util.ArrayList<>();
            lobbySeconds = clamp(lobbySeconds, 0, 3600);
            minPlayers = clamp(minPlayers, 0, 500);
            stagingSeconds = clamp(stagingSeconds, 0, 3600);
            battleMinutes = clamp(battleMinutes, 1, 1440);
            resultsSeconds = clamp(resultsSeconds, 1, 300);
            startTickets = clamp(startTickets, 1, 100_000);
            ticketsPerDeath = clamp(ticketsPerDeath, 0, 10_000);
            ticketsPerCombatLogout = clamp(ticketsPerCombatLogout, 0, 10_000);
            ticketsPerPointLoss = clamp(ticketsPerPointLoss, 0, 10_000);
            abandonGraceSeconds = clamp(abandonGraceSeconds, 0, 3600);
            vehicleTicketMultiplier = vehicleTicketMultiplier < 0.0
                    ? 0.0 : Math.min(vehicleTicketMultiplier, 100.0);
            drainIntervalSeconds = clamp(drainIntervalSeconds, 1, 3600);
            drainPerPointBehind = clamp(drainPerPointBehind, 0, 10_000);
            respawnDelaySecondsBase = clamp(respawnDelaySecondsBase, 0, 300);
            respawnDelaySecondsRadio = clamp(respawnDelaySecondsRadio, 0, 300);
            winnerXpBonus = clamp(winnerXpBonus, 0, 1_000_000);
            scoreToXpMultiplier = scoreToXpMultiplier < 0.0
                    ? 0.0 : Math.min(scoreToXpMultiplier, 100.0);
        }
    }

    /**
     * Восстановление изменённой в бою карты. Журнал не делает снимок всего бесконечного мира:
     * он сохраняет исходный BlockState только в момент первого изменения конкретной позиции.
     */
    static final class MapRestore {
        boolean enabled = true;
        String dimension = "minecraft:overworld";
        /** Сколько блоков возвращать за server tick, чтобы не подвесить сервер на большой карте. */
        int restoreBlocksPerTick = 4096;

        void normalize() {
            if (dimension == null || ResourceLocation.tryParse(dimension.trim()) == null) {
                dimension = "minecraft:overworld";
            } else {
                dimension = dimension.trim().toLowerCase(Locale.ROOT);
            }
            restoreBlocksPerTick = clamp(restoreBlocksPerTick, 1, 65_536);
        }
    }

    /**
     * Точки сбора отрядов. {@code enabled=false} отбивает постановку, перестаёт тикать точки
     * и убирает уже стоящие из вариантов развёртывания — возрождать они перестают сразу.
     *
     * <p>Чего флаг НЕ делает: не сносит уже поставленные точки (сущности остаются в мире
     * до сброса раунда) и не прячет пункт радиального меню — клиент про флаг не знает,
     * нажатие просто получит отказ с сервера. Полный откат подсистемы — это
     * {@code RallyManager.clearAll}, который проводится сбросом раунда.</p>
     */
    static final class Rally {
        boolean enabled = true;
        /** Возрождений на одну точку; исчерпалась — исчезает. */
        int spawns = 9;
        /** Кулдаун между возрождениями на одной точке, секунды. */
        int cooldownSeconds = 20;
        /** Радиус, в котором живой противник блокирует возрождение и постановку. */
        double enemyBlockRadius = 15.0;
        /** Сколько секунд НЕПРЕРЫВНО противник должен простоять рядом, чтобы снести точку; 0 — не сносится. */
        int enemyDestroySeconds = 30;
        /** Минимум между двумя точками одной фракции, блоки. */
        int minDistance = 100;

        void normalize() {
            spawns = clamp(spawns, 1, 1000);
            cooldownSeconds = clamp(cooldownSeconds, 0, 3600);
            enemyBlockRadius = Math.min(Math.max(enemyBlockRadius, 0.0), 512.0);
            enemyDestroySeconds = clamp(enemyDestroySeconds, 0, 3600);
            minDistance = clamp(minDistance, 0, 10_000);
        }
    }

    /**
     * Спавн на радио-рюкзаках. Значения раньше были константами в {@code RadioSpawnManager};
     * рядом с настраиваемым ралли хардкод выглядел бы произволом.
     */
    static final class RadioSpawn {
        /** Максимум активных раций на фракцию. */
        int maxActive = 3;
        /** Перезарядка рации после возрождения на ней, секунды. */
        int cooldownSeconds = 20;
        /** Радиус, в котором противник блокирует возрождение на рации. */
        double enemyBlockRadius = 15.0;

        void normalize() {
            maxActive = clamp(maxActive, 0, 64);
            cooldownSeconds = clamp(cooldownSeconds, 0, 3600);
            enemyBlockRadius = Math.min(Math.max(enemyBlockRadius, 0.0), 512.0);
        }
    }
}
