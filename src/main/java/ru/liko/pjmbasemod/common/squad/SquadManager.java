package ru.liko.pjmbasemod.common.squad;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.faction.FactionCommanderService;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.SquadSyncPacket;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.voice.AdminRadioService;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Сквады фракции: создание, вступление, приглашения, лидерство.
 *
 * <p>Все операции серверные и сами рассылают синк фракции. Оффлайн-игрок остаётся в составе:
 * сквад — не онлайн-структура, в отличие от {@code RadioSpawnManager}.</p>
 */
public final class SquadManager {

    private static final SquadLeaderKitTimer LEADER_KIT_TIMER = new SquadLeaderKitTimer();

    private SquadManager() {}

    // ===== запросы =====

    @Nullable
    public static Squad squadOf(ServerPlayer player) {
        if (player == null || player.getServer() == null || !Config.isSquadEnabled()) return null;
        return SquadSavedData.get(player.getServer()).squadOf(player.getUUID());
    }

    public static boolean isSquadLeader(ServerPlayer player) {
        Squad squad = squadOf(player);
        return squad != null && squad.isLeader(player.getUUID());
    }

    /** Проверка по SavedData нужна при серверном назначении роли офлайн-цели. */
    public static boolean isSquadLeader(MinecraftServer server, UUID playerId) {
        if (server == null || playerId == null || !Config.isSquadEnabled()) return false;
        Squad squad = SquadSavedData.get(server).squadOf(playerId);
        return squad != null && squad.isLeader(playerId);
    }

    /**
     * Есть ли рядом второй активный участник того же отряда.
     *
     * <p>Проверка полностью серверная и выполняется только в момент начисления награды.
     * Оффлайн-участники, другие измерения, мёртвые, наблюдатели и creative не создают бонус.</p>
     */
    public static boolean hasNearbyActiveSquadmate(ServerPlayer player, double radius) {
        if (player == null || player.getServer() == null || radius <= 0.0
                || !player.isAlive() || player.isSpectator() || player.isCreative()) return false;

        Squad squad = squadOf(player);
        if (squad == null || squad.size() < 2) return false;

        double radiusSq = radius * radius;
        for (UUID memberId : squad.members()) {
            if (player.getUUID().equals(memberId)) continue;
            ServerPlayer member = player.getServer().getPlayerList().getPlayer(memberId);
            if (member == null || member.serverLevel() != player.serverLevel()
                    || !member.isAlive() || member.isSpectator() || member.isCreative()) continue;
            if (player.distanceToSqr(member) <= radiusSq) return true;
        }
        return false;
    }

    /**
     * Право вещать в командной сети: командир фракции и лидеры отрядов.
     * При выключенных сквадах остаётся один командир.
     */
    public static boolean canUseCommandChannel(ServerPlayer player) {
        if (player == null || player.getServer() == null) return false;
        String team = AdminRadioService.effectiveTeam(player);
        if (team == null) return false;
        if (AdminRadioService.observes(player, team)) return true;
        if (FactionCommanderService.isActiveCommander(player)) return true;
        return isSquadLeader(player);
    }

    /**
     * Онлайн-слушатели канала (без самого отправителя).
     *
     * <p>{@code FACTION} — вся фракция, {@code COMMAND} — только те, кому командная сеть
     * разрешена ({@link #canUseCommandChannel}).</p>
     */
    public static List<ServerPlayer> listeners(ServerPlayer sender, ru.liko.pjmbasemod.common.voice.RadioChannel channel) {
        List<ServerPlayer> result = new ArrayList<>();
        MinecraftServer server = sender == null ? null : sender.getServer();
        if (server == null) return result;
        String team = AdminRadioService.effectiveTeam(sender);
        if (team == null) return result;

        boolean commandOnly = channel == ru.liko.pjmbasemod.common.voice.RadioChannel.COMMAND;

        // Вызывается из потока войсчата, пока серверный поток меняет список игроков:
        // итерироваться по живому списку нельзя (CME), снимаем снапшот через toArray.
        ServerPlayer[] online = server.getPlayerList().getPlayers().toArray(new ServerPlayer[0]);
        for (ServerPlayer player : online) {
            if (player == null || player.getUUID().equals(sender.getUUID())) continue;
            if (AdminRadioService.observes(player, team)) {
                result.add(player);
                continue;
            }
            if (!team.equalsIgnoreCase(Teams.resolvePlayerTeamId(player))) continue;
            if (commandOnly && !canUseCommandChannel(player)) continue;
            result.add(player);
        }
        return result;
    }

    // ===== действия =====

    public static boolean create(ServerPlayer player) {
        return createInternal(player);
    }

    /**
     * Создаёт отряд и атомарно назначает создателю роль командира отделения.
     * Предварительно иметь эту роль нельзя требовать: сама роль валидна только для уже
     * существующего лидера отряда, иначе получался неразрешимый цикл.
     */
    private static boolean createInternal(ServerPlayer player) {
        if (!ensureEnabled(player)) return false;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null) {
            error(player, "no_team");
            return false;
        }
        SquadSavedData data = SquadSavedData.get(player.getServer());
        if (data.squadOf(player.getUUID()) != null) {
            error(player, "already_in_squad");
            return false;
        }
        if (data.squadsOf(team).size() >= Config.getSquadMaxPerTeam()) {
            error(player, "limit_reached");
            return false;
        }
        String callsign = data.freeCallsign(team);
        if (callsign == null) {
            error(player, "limit_reached");
            return false;
        }
        Squad squad = data.create(team, callsign, player.getUUID(), true);
        RoleService.AssignmentResult roleResult = RoleService.assignRole(
                null, player, CombatRole.SQUAD_LEADER, false);
        if (!roleResult.success()) {
            data.remove(squad);
            player.displayClientMessage(roleResult.message(), true);
            syncTeam(player.getServer(), team);
            return false;
        }
        info(player, "created", squad.displayName());
        syncTeam(player.getServer(), team);
        return true;
    }

    public static void join(ServerPlayer player, int squadId) {
        if (!ensureEnabled(player)) return;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null) {
            error(player, "no_team");
            return;
        }
        SquadSavedData data = SquadSavedData.get(player.getServer());
        if (data.squadOf(player.getUUID()) != null) {
            error(player, "already_in_squad");
            return;
        }
        Squad squad = data.byId(squadId);
        if (squad == null || !squad.teamId().equalsIgnoreCase(team)) {
            error(player, "not_found");
            return;
        }
        if (squad.size() >= Config.getSquadMaxSize()) {
            error(player, "squad_full");
            return;
        }
        if (!squad.isOpen() && !data.hasInvite(player.getUUID(), squadId)) {
            error(player, "closed");
            return;
        }
        squad.add(player.getUUID());
        data.clearInvites(player.getUUID());
        data.setDirty();
        announce(player.getServer(), squad, "joined", player.getName().getString());
        syncTeam(player.getServer(), team);
    }

    public static void leave(ServerPlayer player) {
        if (!ensureEnabled(player)) return;
        MinecraftServer server = player.getServer();
        SquadSavedData data = SquadSavedData.get(server);
        Squad squad = data.squadOf(player.getUUID());
        if (squad == null) {
            error(player, "not_in_squad");
            return;
        }
        String team = squad.teamId();
        data.removeMember(player.getUUID());
        info(player, "left", squad.displayName());
        if (!squad.isEmpty()) announce(server, squad, "member_left", player.getName().getString());
        syncTeam(server, team);
    }

    public static void disband(ServerPlayer player) {
        if (!ensureEnabled(player)) return;
        MinecraftServer server = player.getServer();
        SquadSavedData data = SquadSavedData.get(server);
        Squad squad = data.squadOf(player.getUUID());
        if (squad == null || !squad.isLeader(player.getUUID())) {
            error(player, "not_leader");
            return;
        }
        String team = squad.teamId();
        announce(server, squad, "disbanded", squad.displayName());
        data.remove(squad);
        syncTeam(server, team);
    }

    public static void invite(ServerPlayer leader, @Nullable UUID targetId) {
        if (!ensureEnabled(leader)) return;
        MinecraftServer server = leader.getServer();
        SquadSavedData data = SquadSavedData.get(server);
        Squad squad = data.squadOf(leader.getUUID());
        if (squad == null || !squad.isLeader(leader.getUUID())) {
            error(leader, "not_leader");
            return;
        }
        ServerPlayer target = targetId == null ? null : server.getPlayerList().getPlayer(targetId);
        if (target == null) {
            error(leader, "target_offline");
            return;
        }
        if (!squad.teamId().equalsIgnoreCase(Teams.resolvePlayerTeamId(target))) {
            error(leader, "target_other_team");
            return;
        }
        if (data.squadOf(target.getUUID()) != null) {
            error(leader, "target_in_squad");
            return;
        }
        if (squad.size() >= Config.getSquadMaxSize()) {
            error(leader, "squad_full");
            return;
        }

        int ttl = Config.getSquadInviteTtlMinutes();
        long expires = ttl <= 0 ? 0L : System.currentTimeMillis() + ttl * 60_000L;
        data.invite(target.getUUID(), squad.id(), expires);

        info(leader, "invite_sent", target.getName().getString());
        MutableComponent accept = Component.translatable("message.pjmbasemod.squad.invite_accept")
                .withStyle(style -> style
                        .withColor(ChatFormatting.GREEN)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                "/pjm squad accept " + squad.id())));
        target.sendSystemMessage(Component.translatable("message.pjmbasemod.squad.invited",
                        leader.getName().getString(), squad.displayName())
                .withStyle(ChatFormatting.GOLD)
                .append(Component.literal(" "))
                .append(accept));
        syncTeam(server, squad.teamId());
    }

    public static void kick(ServerPlayer leader, @Nullable UUID targetId) {
        if (!ensureEnabled(leader)) return;
        MinecraftServer server = leader.getServer();
        SquadSavedData data = SquadSavedData.get(server);
        Squad squad = data.squadOf(leader.getUUID());
        if (squad == null || !squad.isLeader(leader.getUUID())) {
            error(leader, "not_leader");
            return;
        }
        if (targetId == null || targetId.equals(leader.getUUID()) || !squad.contains(targetId)) {
            error(leader, "not_in_your_squad");
            return;
        }
        String name = nameOf(server, targetId);
        data.removeMember(targetId);
        ServerPlayer target = server.getPlayerList().getPlayer(targetId);
        if (target != null) info(target, "kicked", squad.displayName());
        if (!squad.isEmpty()) announce(server, squad, "member_left", name);
        syncTeam(server, squad.teamId());
    }

    public static void setOpen(ServerPlayer leader, boolean open) {
        if (!ensureEnabled(leader)) return;
        SquadSavedData data = SquadSavedData.get(leader.getServer());
        Squad squad = data.squadOf(leader.getUUID());
        if (squad == null || !squad.isLeader(leader.getUUID())) {
            error(leader, "not_leader");
            return;
        }
        squad.setOpen(open);
        data.setDirty();
        info(leader, open ? "now_open" : "now_closed", squad.displayName());
        syncTeam(leader.getServer(), squad.teamId());
    }

    /** Переименование отряда лидером. Пустая строка сбрасывает имя обратно на позывной. */
    public static void rename(ServerPlayer leader, String rawName) {
        if (!ensureEnabled(leader)) return;
        SquadSavedData data = SquadSavedData.get(leader.getServer());
        Squad squad = data.squadOf(leader.getUUID());
        if (squad == null || !squad.isLeader(leader.getUUID())) {
            error(leader, "not_leader");
            return;
        }
        squad.setName(rawName);
        data.setDirty();
        announce(leader.getServer(), squad, "renamed", squad.displayName());
        syncTeam(leader.getServer(), squad.teamId());
    }

    public static void transferLeader(ServerPlayer leader, @Nullable UUID targetId) {
        if (!ensureEnabled(leader)) return;
        MinecraftServer server = leader.getServer();
        SquadSavedData data = SquadSavedData.get(server);
        Squad squad = data.squadOf(leader.getUUID());
        if (squad == null || !squad.isLeader(leader.getUUID())) {
            error(leader, "not_leader");
            return;
        }
        if (targetId == null || !squad.setLeader(targetId)) {
            error(leader, "not_in_your_squad");
            return;
        }
        data.setDirty();
        announce(server, squad, "new_leader", nameOf(server, targetId));
        syncTeam(server, squad.teamId());
    }

    // ===== жизненный цикл =====

    public static void onPlayerLogin(ServerPlayer player) {
        // Материализуем SavedData на серверном потоке: listeners() читает её из потока войсчата,
        // и первое computeIfAbsent оттуда гонялось бы с DimensionDataStorage.
        if (player.getServer() == null) return;
        SquadSavedData.get(player.getServer());
        // Синкаем всю фракцию, а не только вошедшего: у лидеров обновится список кандидатов.
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null) {
            sync(player);
        } else {
            syncTeam(player.getServer(), team);
        }
    }

    /** Смена фракции: игрок покидает сквад старой фракции. */
    public static void onTeamChanged(ServerPlayer player) {
        if (player == null || player.getServer() == null || !Config.isSquadEnabled()) return;
        SquadSavedData data = SquadSavedData.get(player.getServer());
        Squad squad = data.squadOf(player.getUUID());
        String team = Teams.resolvePlayerTeamId(player);
        if (squad == null || squad.teamId().equalsIgnoreCase(team)) {
            sync(player);
            return;
        }
        String oldTeam = squad.teamId();
        data.removeMember(player.getUUID());
        data.clearInvites(player.getUUID());
        syncTeam(player.getServer(), oldTeam);
        sync(player);
    }

    /** Игрока исключили из фракции — он покидает сквад (работает и для оффлайн). */
    public static void removeFromSquad(MinecraftServer server, UUID playerId) {
        if (server == null || playerId == null || !Config.isSquadEnabled()) return;
        SquadSavedData data = SquadSavedData.get(server);
        Squad squad = data.squadOf(playerId);
        if (squad == null) return;
        String team = squad.teamId();
        data.removeMember(playerId);
        data.clearInvites(playerId);
        syncTeam(server, team);
    }

    public static void clearAll(MinecraftServer server) {
        SquadSavedData.get(server).clearAll();
        LEADER_KIT_TIMER.clear();
        syncAll(server);
    }

    public static void clearTeam(MinecraftServer server, String teamId) {
        SquadSavedData.get(server).clearTeam(teamId);
        syncAll(server);
    }

    /**
     * Контроль набора Squad Leader. Только живой лидер получает actionbar, поэтому офлайн
     * не расходует отсчёт; при следующем входе ему честно выдаются все две минуты.
     */
    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        if (!Config.isSquadEnabled()) {
            LEADER_KIT_TIMER.clear();
            return;
        }
        long gameTick = server.overworld().getGameTime();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            boolean requiresKit = isSquadLeader(player)
                    && RoleService.currentRole(player) != CombatRole.SQUAD_LEADER;
            SquadLeaderKitTimer.Outcome outcome = LEADER_KIT_TIMER.update(
                    player.getUUID(), requiresKit, gameTick);
            if (!outcome.active()) continue;
            if (outcome.expired()) {
                disbandForMissingSquadLeaderKit(player);
                continue;
            }
            if (gameTick % 20L == 0L) {
                long seconds = (outcome.remainingTicks() + 19L) / 20L;
                player.displayClientMessage(Component.translatable(
                        "message.pjmbasemod.squad.squad_leader_kit_countdown", seconds), true);
            }
        }
    }

    public static void clearLeaderKitTimers() {
        LEADER_KIT_TIMER.clear();
    }

    /** Истёкший таймер не зависит от ручного права: отряд всё ещё принадлежит этому лидеру. */
    private static void disbandForMissingSquadLeaderKit(ServerPlayer leader) {
        MinecraftServer server = leader.getServer();
        if (server == null) return;
        SquadSavedData data = SquadSavedData.get(server);
        Squad squad = data.squadOf(leader.getUUID());
        if (squad == null || !squad.isLeader(leader.getUUID())) return;
        String team = squad.teamId();
        announce(server, squad, "disbanded_missing_squad_leader_kit", squad.displayName());
        data.remove(squad);
        syncTeam(server, team);
    }

    /**
     * Отряды фракции глазами конкретного игрока: флаг {@code invited} персональный, остальное общее.
     *
     * <p>Общий низ для синка своей фракции и для снимка выбора фракции — там игрок в выбранную
     * команду ещё не вступил, поэтому его собственный {@code SquadSyncPacket} этих отрядов не несёт.</p>
     */
    public static List<SquadSyncPacket.Entry> entriesFor(MinecraftServer server, String teamId, UUID viewerId) {
        if (server == null || teamId == null || !Config.isSquadEnabled()) return List.of();
        SquadSavedData data = SquadSavedData.get(server);
        Collection<Squad> squads = data.squadsOf(teamId);
        List<SquadSyncPacket.Entry> entries = new ArrayList<>(squads.size());
        for (Squad squad : squads) {
            entries.add(new SquadSyncPacket.Entry(
                    squad.id(),
                    squad.callsign(),
                    squad.name(),
                    nameOf(server, squad.leader()),
                    squad.size(),
                    squad.isOpen(),
                    data.hasInvite(viewerId, squad.id())));
        }
        return entries;
    }

    // ===== синхронизация =====

    public static void syncAll(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sync(player);
        }
    }

    public static void syncTeam(MinecraftServer server, String teamId) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (teamId.equalsIgnoreCase(Teams.resolvePlayerTeamId(player))) sync(player);
        }
    }

    public static void sync(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        if (!Config.isSquadEnabled()) {
            PjmNetworking.sendToPlayer(player, SquadSyncPacket.disabled());
            return;
        }
        MinecraftServer server = player.getServer();
        int maxSize = Config.getSquadMaxSize();
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null) {
            PjmNetworking.sendToPlayer(player, SquadSyncPacket.noTeam(maxSize));
            return;
        }
        SquadSavedData data = SquadSavedData.get(server);
        List<SquadSyncPacket.Entry> entries = entriesFor(server, team, player.getUUID());

        Squad mine = data.squadOf(player.getUUID());
        List<SquadSyncPacket.Member> members = List.of();
        if (mine != null) {
            members = new ArrayList<>(mine.size());
            for (UUID member : mine.members()) {
                members.add(new SquadSyncPacket.Member(
                        member,
                        nameOf(server, member),
                        server.getPlayerList().getPlayer(member) != null,
                        member.equals(mine.leader())));
            }
        }

        // Кандидаты на приглашение — онлайн-сокомандники без отряда. Нужны только лидеру.
        List<SquadSyncPacket.Member> recruits = List.of();
        if (mine != null && mine.isLeader(player.getUUID())) {
            recruits = new ArrayList<>();
            for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                if (other.getUUID().equals(player.getUUID())) continue;
                if (!team.equalsIgnoreCase(Teams.resolvePlayerTeamId(other))) continue;
                if (data.squadOf(other.getUUID()) != null) continue;
                recruits.add(new SquadSyncPacket.Member(
                        other.getUUID(), other.getName().getString(), true, false));
            }
        }

        PjmNetworking.sendToPlayer(player, new SquadSyncPacket(
                true, maxSize, entries,
                mine == null ? -1 : mine.id(),
                mine != null && mine.isLeader(player.getUUID()),
                members, recruits));
    }

    // ===== вспомогательное =====

    private static boolean ensureEnabled(ServerPlayer player) {
        if (player == null || player.getServer() == null) return false;
        if (!Config.isSquadEnabled()) {
            error(player, "disabled");
            return false;
        }
        return true;
    }

    private static String nameOf(MinecraftServer server, @Nullable UUID playerId) {
        if (playerId == null) return "";
        ServerPlayer online = server.getPlayerList().getPlayer(playerId);
        if (online != null) return online.getName().getString();
        var cache = server.getProfileCache();
        if (cache != null) {
            var profile = cache.get(playerId);
            if (profile.isPresent()) return profile.get().getName();
        }
        return playerId.toString().substring(0, 8);
    }

    private static void announce(MinecraftServer server, Squad squad, String key, Object arg) {
        Component message = Component.translatable("message.pjmbasemod.squad." + key, arg)
                .withStyle(ChatFormatting.GRAY);
        for (UUID member : squad.members()) {
            ServerPlayer online = server.getPlayerList().getPlayer(member);
            if (online != null) online.sendSystemMessage(message);
        }
    }

    private static void info(ServerPlayer player, String key, Object arg) {
        player.displayClientMessage(
                Component.translatable("message.pjmbasemod.squad." + key, arg).withStyle(ChatFormatting.GREEN), false);
    }

    private static void error(ServerPlayer player, String key) {
        player.displayClientMessage(
                Component.translatable("message.pjmbasemod.squad.error." + key).withStyle(ChatFormatting.RED), true);
    }
}
