package ru.liko.pjmbasemod.common.rank;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.backend.BackendClient;
import ru.liko.pjmbasemod.common.capturepoint.CapturePoint;
import ru.liko.pjmbasemod.common.faction.FactionOrderManager;
import ru.liko.pjmbasemod.common.faction.FactionOrderSavedData;
import ru.liko.pjmbasemod.common.fleet.VehicleFleetManager;
import ru.liko.pjmbasemod.common.match.MatchActionScoreRules;
import ru.liko.pjmbasemod.common.match.MatchManager;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.RankSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.RankXpPacket;
import ru.liko.pjmbasemod.common.squad.SquadCohesionRules;
import ru.liko.pjmbasemod.common.squad.SquadManager;

import java.util.List;

import javax.annotation.Nullable;

public final class RankService {

    private RankService() {
    }

    public static void onServerStarted(MinecraftServer server) {
        RankRegistry.get().reload();
        syncAll(server);
    }

    public static void sync(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        int xp = RankSavedData.get(player.getServer()).xp(player.getUUID());
        PjmNetworking.sendToPlayer(player, RankSyncPacket.from(RankSnapshot.of(xp)));
        refreshTabName(player);
    }

    public static void syncAll(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sync(player);
        }
    }

    public static int xp(ServerPlayer player) {
        if (player == null || player.getServer() == null) return 0;
        return RankSavedData.get(player.getServer()).xp(player.getUUID());
    }

    /**
     * Удовлетворяет ли игрок требованию минимального ранга {@code minRankId} (этот ранг и выше по XP).
     * Пустой/неизвестный id — ограничения нет (доступно всем).
     */
    public static boolean meetsMinRank(ServerPlayer player, @Nullable String minRankId) {
        if (minRankId == null || minRankId.isBlank()) return true;
        // Командир фракции («генерал») игнорирует ограничения по званию — доступ ко всему гаражу.
        if (ru.liko.pjmbasemod.common.faction.FactionCommanderService.isActiveCommander(player)) return true;
        RankDefinition required = RankRegistry.get().byId(minRankId);
        if (required == null) return true;
        RankDefinition playerRank = RankRegistry.get().rankForXp(xp(player));
        return playerRank.minXp() >= required.minXp();
    }

    /** Сообщение «требуется ранг X» для GUI/чата. Для неизвестного id показывает сам id. */
    public static Component requiredRankMessage(@Nullable String minRankId) {
        RankDefinition required = minRankId == null ? null : RankRegistry.get().byId(minRankId);
        String name = required != null ? required.displayName() : (minRankId == null ? "" : minRankId);
        return Component.translatable("gui.pjmbasemod.rank.required", name);
    }

    /** Отображаемое имя ранга по id (или сам id, если ранг неизвестен; пусто — пустая строка). */
    public static String rankDisplayName(@Nullable String minRankId) {
        if (minRankId == null || minRankId.isBlank()) return "";
        RankDefinition required = RankRegistry.get().byId(minRankId);
        return required != null ? required.displayName() : minRankId;
    }

    /** Порог XP ранга по id — ключ сортировки «по званию». Пусто/неизвестно — 0 (доступно всем). */
    public static int rankMinXp(@Nullable String minRankId) {
        if (minRankId == null || minRankId.isBlank()) return 0;
        RankDefinition required = RankRegistry.get().byId(minRankId);
        return required != null ? required.minXp() : 0;
    }

    public static RankSnapshot snapshot(ServerPlayer player) {
        return RankSnapshot.of(xp(player));
    }

    /**
     * XP за действие. В фазе боя дельта уходит в личный счёт раунда, а не в звание:
     * XP выдаётся один раз, в фазе итогов ({@code MatchManager.finishRound}). Вне боя
     * и при выключенных матчах поведение прежнее — начисление сразу.
     *
     * <p>Гейт стоит здесь, потому что здесь сходятся все семь источников XP; ни один
     * вызывающий про матч не знает и знать не должен.</p>
     */
    public static void addXp(ServerPlayer player, int delta, String reason) {
        if (player == null || player.getServer() == null) return;
        if (!rewardsActive(player) || delta == 0) return;

        delta = applyOrderZoneBonus(player, delta, reason);
        delta = applySquadCohesionBonus(player, delta);

        if (Config.isMatchEnabled() && MatchManager.isBattle(player.getServer())) {
            MatchManager.recordScore(player, delta);
            // Обратная связь всё равно нужна: в бою счёт — единственная награда за действие.
            PjmNetworking.sendToPlayer(player, RankXpPacket.score(delta, reason, snapshot(player)));
            return;
        }
        addXpDirect(player, delta, reason);
    }

    /**
     * Считать ли дельты за действия прямо сейчас. При выключенных рангах они всё равно нужны
     * в бою: личный счёт раунда измеряется теми же величинами из {@code ranks.json}, и без
     * этого послабления экран итогов, топ-3 и колонка захватов при {@code ranks.enabled = false}
     * оставались бы пустыми, хотя к званиям отношения не имеют.
     *
     * <p>Записи в сам XP это не касается: {@link #addXpDirect} по-прежнему молчит при
     * выключенных рангах, то есть конвертация счёта в конце раунда ничего не начислит —
     * званий-то нет.</p>
     */
    private static boolean rewardsActive(@Nullable ServerPlayer player) {
        if (RankRegistry.get().config().enabled()) return true;
        return player != null && player.getServer() != null
                && Config.isMatchEnabled() && MatchManager.isBattle(player.getServer());
    }

    /**
     * Прямой путь в XP мимо счёта раунда. Ровно два потребителя: админ-команды
     * {@code /pjm rank addxp} и конвертация счёта в фазе итогов — ни то, ни другое
     * не должно зависеть от фазы матча.
     *
     * <p>Множитель зоны приказа здесь <b>не</b> применяется: он часть веса действия и
     * уже учтён в {@link #addXp}, повторное умножение накладывало бы бонус на бонус.</p>
     */
    public static void addXpDirect(ServerPlayer player, int delta, String reason) {
        if (player == null || player.getServer() == null || delta == 0) return;
        RankConfig config = RankRegistry.get().config();
        if (!config.enabled()) return;

        RankSavedData data = RankSavedData.get(player.getServer());
        int oldXp = data.xp(player.getUUID());
        RankDefinition oldRank = RankRegistry.get().rankForXp(oldXp);
        int newXp = oldXp + delta;
        if (delta < 0 && !config.allowDemotion()) {
            newXp = Math.max(oldRank.minXp(), newXp);
        }
        setXpInternal(player, data, oldXp, Math.max(0, newXp), delta, reason, true);
    }

    /**
     * Начисление XP офлайн-игроку по UUID — нужно конвертации счёта: выход из игры
     * до конца раунда заработанного не сжигает. Пакетов и обновления TAB нет:
     * их некому получать, а {@code RankSavedData} работает по UUID и присутствия
     * игрока не требует.
     */
    public static void addXpOffline(MinecraftServer server, java.util.UUID playerId,
                                    int delta, String reason) {
        if (server == null || playerId == null || delta == 0) return;
        if (!RankRegistry.get().config().enabled()) return;
        RankSavedData data = RankSavedData.get(server);
        int oldXp = data.xp(playerId);
        int newXp = Math.max(0, oldXp + delta);
        data.setXp(playerId, newXp);
        BackendClient.markDirty(playerId);
        Pjmbasemod.LOGGER.debug("Rank XP (offline): {} {} -> {} ({}, delta={})",
                playerId, oldXp, newXp, reason, delta);
    }

    /**
     * Множитель XP за игру в зоне активного боевого приказа своей фракции — главный
     * стимул выполнять приказ. Штрафы (отрицательная дельта) не умножаются: невыполнение
     * приказа не наказывается, оно просто не приносит бонуса.
     *
     * <p>Исключены причины {@code order_complete} (награда за выполнение приказа, иначе бонус
     * наложится сам на себя) и {@code admin} (ручная выдача не должна зависеть от того, где
     * стоит игрок).</p>
     */
    private static int applyOrderZoneBonus(ServerPlayer player, int delta, String reason) {
        double multiplier = Config.getFactionOrderZoneXpMultiplier();
        if (multiplier <= 1.0 || delta <= 0) return delta;
        if ("order_complete".equals(reason) || "admin".equals(reason) || "rally_destroy".equals(reason)) return delta;

        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) return delta;

        FactionOrderSavedData.OrderEntry order =
                FactionOrderManager.activeCombatOrder(player.getServer(), team);
        if (order == null || !FactionOrderManager.inOrderZone(player, order)) return delta;

        return (int) Math.round(delta * multiplier);
    }

    /**
     * Бонус за сплочённость отряда. Применяется в общем гейте наград, поэтому во время
     * боя увеличивает личный счёт, а вне матча — XP. Штрафы не умножаются.
     */
    private static int applySquadCohesionBonus(ServerPlayer player, int delta) {
        double multiplier = Config.getSquadCohesionRewardMultiplier();
        if (delta <= 0 || multiplier <= 1.0
                || !SquadManager.hasNearbyActiveSquadmate(player, Config.getSquadCohesionRadius())) {
            return delta;
        }
        return SquadCohesionRules.applyRewardMultiplier(delta, multiplier);
    }

    public static void setXp(ServerPlayer player, int xp, String reason) {
        if (player == null || player.getServer() == null) return;
        RankSavedData data = RankSavedData.get(player.getServer());
        int oldXp = data.xp(player.getUUID());
        setXpInternal(player, data, oldXp, Math.max(0, xp), Math.max(0, xp) - oldXp, reason, true);
    }

    public static void reset(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        setXp(player, 0, "reset");
    }

    public static void handlePlayerKill(ServerPlayer killer, ServerPlayer victim) {
        RankConfig config = RankRegistry.get().config();
        if (killer == null || victim == null || killer == victim || !rewardsActive(killer)) return;

        String killerTeam = Teams.resolvePlayerTeamId(killer);
        String victimTeam = Teams.resolvePlayerTeamId(victim);
        if (killerTeam == null || victimTeam == null || killerTeam.isBlank() || victimTeam.isBlank()) return;

        if (killerTeam.equals(victimTeam)) {
            addXp(killer, config.teamKillXp(), "teamkill");
        } else {
            addXp(killer, MatchActionScoreRules.enemyKill(
                    config.enemyKillXp(), Config.getMatchEnemyKillScore(),
                    MatchManager.isBattle(killer.getServer())), "kill");
        }
    }

    /**
     * Начисляет XP медику за подъём сокомандника из нока (мод Trauma, хук —
     * {@link ru.liko.pjmbasemod.mixin.TraumaReviveMixin}). Награда только за своих:
     * подъём чужого либо игрока вне фракции не оплачивается.
     */
    public static void handleRevive(ServerPlayer medic, ServerPlayer patient) {
        RankConfig config = RankRegistry.get().config();
        if (config.revivePlayerXp() == 0 || medic == null || patient == null
                || medic == patient || !rewardsActive(medic)) return;

        String medicTeam = Teams.resolvePlayerTeamId(medic);
        if (!Teams.isCombatTeam(medicTeam) || !medicTeam.equals(Teams.resolvePlayerTeamId(patient))) return;

        addXp(medic, config.revivePlayerXp(), "revive");
    }

    /** Начисляет XP за уничтожение техники команды-противника. */
    public static void handleVehicleDestroyed(@Nullable Entity attacker, Entity vehicle) {
        RankConfig config = RankRegistry.get().config();
        if (config.enemyVehicleDestroyXp() == 0 || !(attacker instanceof ServerPlayer player)
                || vehicle == null || player.getServer() == null || !rewardsActive(player)) return;

        String attackerTeam = Teams.resolvePlayerTeamId(player);
        String vehicleTeam = VehicleFleetManager.teamId(player.getServer(), vehicle);
        if (!Teams.isCombatTeam(attackerTeam) || !Teams.isCombatTeam(vehicleTeam)
                || attackerTeam.equals(vehicleTeam)) return;

        addXp(player, config.enemyVehicleDestroyXp(), "vehicle");
    }

    /**
     * Награда XP игрокам команды, находящимся внутри полигона точки захвата.
     * Вызывается из {@link ru.liko.pjmbasemod.common.capturepoint.CapturePointManager}
     * при завершении захвата точки.
     * @return количество награждённых игроков.
     */
    public static int rewardCapturePoint(MinecraftServer server, String pointId, String dimension,
                                         List<CapturePoint.Vertex> vertices, String teamId) {
        RankConfig config = RankRegistry.get().config();
        if (server == null || !Teams.isCombatTeam(teamId)) return 0;

        int rewarded = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.isAlive() || player.isSpectator() || player.isCreative()) continue;
            if (!teamId.equals(Teams.resolvePlayerTeamId(player))) continue;
            if (!dimension.equals(player.serverLevel().dimension().location().toString())) continue;
            if (!CapturePoint.contains(vertices, player.blockPosition().getX(), player.blockPosition().getZ())) continue;
            // Колонка захватов в итогах раунда считается независимо от награды: обнулённый
            // sectorCaptureXp (или выключенные ранги) — решение про XP, а не про статистику.
            MatchManager.recordCapture(player);
            int score = MatchActionScoreRules.capturePoint(
                    config.sectorCaptureXp(), Config.getMatchCapturePointScore(),
                    MatchManager.isBattle(server));
            if (score == 0) continue;
            addXp(player, score, "capture_point");
            rewarded++;
        }
        return rewarded;
    }

    /**
     * Штраф XP всем игрокам команды {@code teamId}, онлайн на сервере, на общую сумму {@code totalXp}
     * (распределяется поровну между участниками). Используется при проигрыше налёта дронов.
     * @return количество оштрафованных игроков.
     */
    public static int penalizeTeam(MinecraftServer server, String teamId, int totalXp, String reason) {
        if (server == null || totalXp <= 0 || !Teams.isCombatTeam(teamId)) return 0;

        java.util.List<ServerPlayer> members = new java.util.ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator()) continue;
            if (teamId.equals(Teams.resolvePlayerTeamId(player))) {
                members.add(player);
            }
        }
        if (members.isEmpty()) return 0;

        int perPlayer = totalXp / members.size();
        if (perPlayer <= 0) return 0;
        for (ServerPlayer player : members) {
            addXp(player, -perPlayer, reason);
        }
        return members.size();
    }

    /** ResourceLocation bitmap-шрифта с иконками рангов ({@code assets/pjmbasemod/font/rank_icons.json}). */
    private static final ResourceLocation CHAT_RANK_FONT =
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "rank_icons");

    /**
     * Глиф админского бейджа (красный фон, белая «A») в том же шрифте: {@code rangs/admin.png}.
     * Публичный: тактический TAB-оверлей опознаёт администрацию по нему же — как командира
     * и звание по маркерам {@code [КМД]} / {@code [сокр]} в присланном сервером display name.
     */
    public static final String ADMIN_GLYPH = "";

    /**
     * Бейдж администрации — иконка перед ником там же, где показывается ранг (чат, TAB).
     * Критерий тот же, что у ваниша и модерации: OP уровня 2. От настроек рангов не зависит —
     * при выключенных рангах бейдж остаётся. {@code null} — игрок не из администрации.
     */
    @Nullable
    public static Component adminBadge(@Nullable ServerPlayer player) {
        if (player == null || !player.hasPermissions(2)) return null;
        net.minecraft.network.chat.MutableComponent badge = Component.empty();
        badge.append(Component.literal(ADMIN_GLYPH)
                .withStyle(style -> style.withFont(CHAT_RANK_FONT).withColor(TextColor.fromRgb(0xFFFFFF))));
        // Пробел отдельным компонентом: в bitmap-шрифте иконок его нет, наследованный стиль дал бы «missing glyph».
        badge.append(Component.literal(" "));
        return badge;
    }

    /**
     * Бейдж ранга для строки чата: иконка (bitmap-шрифт) + {@code [shortName]} цветом ранга + пробел.
     * Возвращает {@code null}, если система рангов выключена или {@code showChatRank == false}.
     */
    @Nullable
    public static Component chatBadge(ServerPlayer sender) {
        if (sender == null || sender.getServer() == null) return null;
        RankConfig config = RankRegistry.get().config();
        if (!config.enabled() || !config.showChatRank()) return null;

        RankDefinition rank = RankRegistry.get().rankForXp(xp(sender));
        int color = rank.accentColorRgb();
        net.minecraft.network.chat.MutableComponent badge = Component.empty();

        String glyph = rank.chatGlyph();
        if (glyph != null && !glyph.isEmpty()) {
            badge.append(Component.literal(glyph)
                    .withStyle(style -> style.withFont(CHAT_RANK_FONT).withColor(TextColor.fromRgb(0xFFFFFF))));
            badge.append(Component.literal(" "));
        }
        badge.append(Component.literal("[" + rank.shortName() + "] ")
                .withStyle(style -> style.withColor(TextColor.fromRgb(color))));
        return badge;
    }

    public static Component tabListName(ServerPlayer player) {
        RankSnapshot snapshot = snapshot(player);
        Component prefix = Component.literal("[" + snapshot.shortName() + "] ")
                .withStyle(style -> style.withColor(TextColor.fromRgb(snapshot.accentColor())));
        return prefix.copy().append(player.getName());
    }

    public static boolean shouldShowTabPrefix() {
        RankConfig config = RankRegistry.get().config();
        return config.enabled() && config.showTabPrefix();
    }

    public static void refreshTabName(ServerPlayer player) {
        if (player != null) player.refreshTabListName();
    }

    private static void setXpInternal(ServerPlayer player, RankSavedData data, int oldXp, int newXp, int delta, String reason, boolean sendDelta) {
        RankRegistry registry = RankRegistry.get();
        RankDefinition oldRank = registry.rankForXp(oldXp);
        data.setXp(player.getUUID(), newXp);
        // Единственная точка изменения XP онлайн-игрока — здесь и помечаем к выгрузке.
        BackendClient.markDirty(player.getUUID());
        RankDefinition newRank = registry.rankForXp(newXp);
        RankDefinition nextRank = registry.nextRankAfter(newRank);
        RankSnapshot snapshot = RankSnapshot.of(newXp, registry.config(), newRank, nextRank);
        boolean rankChanged = !oldRank.id().equals(newRank.id());
        boolean promoted = newRank.minXp() > oldRank.minXp();

        if (sendDelta) {
            PjmNetworking.sendToPlayer(player, RankXpPacket.from(delta, reason, rankChanged, promoted, snapshot));
        } else {
            PjmNetworking.sendToPlayer(player, RankSyncPacket.from(snapshot));
        }
        if (rankChanged || RankRegistry.get().config().showTabPrefix()) {
            refreshTabName(player);
        }

        Pjmbasemod.LOGGER.debug("Rank XP: {} {} -> {} ({}, delta={})",
                player.getGameProfile().getName(), oldXp, newXp, reason, delta);
    }
}
