package ru.liko.pjmbasemod.common.faction;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.FactionCommanderSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.rank.RankSnapshot;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.squad.SquadManager;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class FactionCommanderService {

    public static final String ROLE_SHORT_NAME = "КМД";
    public static final String ROLE_DISPLAY_NAME = "КОМАНДИР ФРАКЦИИ";
    public static final int ROLE_COLOR = 0xF0B43A;

    private FactionCommanderService() {
    }

    public static AssignmentResult setCommander(MinecraftServer server, String teamId, ServerPlayer target) {
        FactionCommanderSavedData data = FactionCommanderSavedData.get(server);
        String team = Teams.normalize(teamId);
        Map<String, FactionCommanderSavedData.CommanderEntry> removedForTarget = data.clearPlayer(target.getUUID());
        FactionCommanderSavedData.CommanderEntry previous = data.setCommander(team, target.getUUID(), target.getName().getString());

        Set<UUID> affected = new LinkedHashSet<>();
        for (FactionCommanderSavedData.CommanderEntry removed : removedForTarget.values()) {
            affected.add(removed.playerId());
        }
        if (previous != null) affected.add(previous.playerId());
        affected.add(target.getUUID());
        syncAndRefresh(server, affected);
        return new AssignmentResult(team, previous, removedForTarget);
    }

    @Nullable
    public static FactionCommanderSavedData.CommanderEntry clearCommander(MinecraftServer server, String teamId) {
        FactionCommanderSavedData.CommanderEntry removed = FactionCommanderSavedData.get(server).clearCommander(teamId);
        if (removed != null) {
            syncAndRefresh(server, Set.of(removed.playerId()));
        }
        return removed;
    }

    public static void onPlayerLogin(ServerPlayer player) {
        cleanupInvalidFor(player);
        sync(player);
        refreshTabName(player);
    }

    public static void onPlayerTick(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        if (player.serverLevel().getGameTime() % 40L != 0L) return;
        if (cleanupInvalidFor(player)) {
            sync(player);
            refreshTabName(player);
        }
    }

    public static void validateOnlineAssignments(MinecraftServer server) {
        if (server == null) return;
        Set<UUID> affected = new LinkedHashSet<>();
        FactionCommanderSavedData data = FactionCommanderSavedData.get(server);
        for (Map.Entry<String, FactionCommanderSavedData.CommanderEntry> entry : data.commanders().entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getValue().playerId());
            if (player == null) continue;
            if (!entry.getKey().equals(Teams.resolvePlayerTeamId(player))) {
                data.clearCommander(entry.getKey());
                affected.add(player.getUUID());
            }
        }
        syncAndRefresh(server, affected);
    }

    public static boolean isActiveCommander(ServerPlayer player) {
        return activeCommanderTeam(player) != null;
    }

    @Nullable
    public static String activeCommanderTeam(ServerPlayer player) {
        if (player == null || player.getServer() == null) return null;
        FactionCommanderSavedData data = FactionCommanderSavedData.get(player.getServer());
        String assignedTeam = data.teamOf(player.getUUID());
        if (assignedTeam == null) return null;
        String currentTeam = Teams.resolvePlayerTeamId(player);
        return assignedTeam.equals(currentTeam) ? assignedTeam : null;
    }

    @Nullable
    public static Component tabListName(ServerPlayer player) {
        String commanderTeam = activeCommanderTeam(player);
        boolean commander = commanderTeam != null;
        boolean rank = RankService.shouldShowTabPrefix();
        if (!commander && !rank) return null;

        MutableComponent name = Component.empty();
        if (commander) {
            int color = Teams.color(player.getServer(), commanderTeam);
            name.append(Component.literal("[" + ROLE_SHORT_NAME + "] ")
                    .withStyle(style -> style.withColor(TextColor.fromRgb(color))));
        }
        if (rank) {
            RankSnapshot snapshot = RankService.snapshot(player);
            name.append(Component.literal("[" + snapshot.shortName() + "] ")
                    .withStyle(style -> style.withColor(TextColor.fromRgb(snapshot.accentColor()))));
        }
        return name.append(player.getName());
    }

    public static void sync(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        String team = activeCommanderTeam(player);
        // Командовать (приказ на карте) вправе командир своей фракции и админ.
        boolean canCommand = FactionMenuService.managedTeam(player) != null;

        // Состояние выборов своей фракции: радиалка по нему решает, что показать в «Командовании».
        String ownTeam = Teams.resolvePlayerTeamId(player);
        String commanderName = "";
        List<String> candidates = List.of();
        int secondsLeft = 0;
        // Кулдаун переизбрания нужен экрану отрядов: кнопка «Заявиться» гасится с остатком.
        int cooldown = FactionCommanderSavedData.get(player.getServer())
                .reapplyCooldownMinutes(player.getUUID(), System.currentTimeMillis());
        if (ownTeam != null) {
            FactionCommanderSavedData.CommanderEntry entry =
                    FactionCommanderSavedData.get(player.getServer()).commander(ownTeam);
            if (entry != null) commanderName = entry.lastKnownName();
            CommanderElection election = CommanderElection.active(ownTeam);
            if (election != null) {
                candidates = election.candidateNames();
                secondsLeft = election.secondsLeft(System.currentTimeMillis());
            }
        }
        PjmNetworking.sendToPlayer(player, FactionCommanderSyncPacket.from(
                player, team, canCommand, commanderName, candidates, secondsLeft, cooldown));
    }

    /** Синк всей фракции — состояние выборов общее, а не персональное. */
    public static void syncTeam(MinecraftServer server, String teamId) {
        if (server == null || teamId == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (teamId.equals(Teams.resolvePlayerTeamId(player))) sync(player);
        }
    }

    public static void syncAll(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sync(player);
            refreshTabName(player);
        }
    }

    public static void refreshTabName(ServerPlayer player) {
        if (player != null) player.refreshTabListName();
    }

    // ================================================================= выборы командира

    /**
     * Заявка на пост. Заявиться вправе только лидер отряда: командир обязан вести людей,
     * иначе пост не удержится и секунды (см. {@link #onServerTick}).
     *
     * <p>Первая заявка открывает окно {@code commander.voteSeconds}; пока оно идёт,
     * заявиться могут и другие лидеры, а голосуют все лидеры фракции. Если лидер онлайн
     * ровно один, конкурентов взяться неоткуда и пост достаётся сразу.</p>
     */
    public static void apply(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) return;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null) {
            error(player, "no_team");
            return;
        }
        if (!Config.isSquadEnabled() || !SquadManager.isSquadLeader(player)) {
            error(player, "not_leader");
            return;
        }

        long now = System.currentTimeMillis();
        FactionCommanderSavedData data = FactionCommanderSavedData.get(server);
        int cooldown = data.reapplyCooldownMinutes(player.getUUID(), now);
        if (cooldown > 0) {
            error(player, "cooldown", cooldown);
            return;
        }

        FactionCommanderSavedData.CommanderEntry current = data.commander(team);
        if (current != null) {
            if (current.playerId().equals(player.getUUID())) {
                error(player, "already_commander");
            } else {
                error(player, "has_commander", current.lastKnownName());
            }
            return;
        }

        String name = player.getName().getString();
        CommanderElection election = CommanderElection.active(team);
        if (election == null) {
            if (squadLeaders(server, team).size() <= 1) {
                elect(server, team, player, "elected");
                return;
            }
            election = CommanderElection.open(team, now + Config.getCommanderVoteSeconds() * 1000L);
            election.addCandidate(player.getUUID(), name);
            announce(server, team, "election.started.title", "election.started.subtitle",
                    name, Config.getCommanderVoteSeconds());
            hintLeaders(server, team, "vote_hint");
        } else if (!election.addCandidate(player.getUUID(), name)) {
            error(player, "already_applied");
            return;
        } else {
            announce(server, team, "election.applied.title", "election.applied.subtitle",
                    name, election.secondsLeft(now));
        }
        chat(player, "applied");
        syncTeam(server, team);
    }

    /** Голос лидера отряда за кандидата. Переголосовать можно до закрытия окна. */
    public static void vote(ServerPlayer player, String candidateName) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) return;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null) {
            error(player, "no_team");
            return;
        }
        if (!Config.isSquadEnabled() || !SquadManager.isSquadLeader(player)) {
            error(player, "not_leader");
            return;
        }
        CommanderElection election = CommanderElection.active(team);
        if (election == null) {
            error(player, "no_election");
            return;
        }
        UUID candidate = election.candidateByName(candidateName);
        if (candidate == null) {
            error(player, "not_candidate", candidateName);
            return;
        }
        election.vote(player.getUUID(), candidate);
        chat(player, "voted", election.nameOf(candidate));
        syncTeam(server, team);
    }

    /** Добровольный отказ от поста. Кулдаун переизбрания при этом не начисляется. */
    public static void resign(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) return;
        String team = activeCommanderTeam(player);
        if (team == null) {
            error(player, "not_commander");
            return;
        }
        clearCommander(server, team);
        CommanderElection.clearRecall(team);
        announce(server, team, "resigned.title", "resigned.subtitle", player.getName().getString());
        syncTeam(server, team);
    }

    /**
     * Голос за снятие действующего командира. Снимает при строгом большинстве от числа
     * лидеров отрядов онлайн, **кроме самого командира** — он не входит в электорат
     * и не может проголосовать за собственное снятие; снятый уходит на
     * {@code commander.reapplyCooldownMinutes}.
     */
    public static void voteOut(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) return;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null) {
            error(player, "no_team");
            return;
        }
        if (!Config.isSquadEnabled() || !SquadManager.isSquadLeader(player)) {
            error(player, "not_leader");
            return;
        }
        FactionCommanderSavedData data = FactionCommanderSavedData.get(server);
        FactionCommanderSavedData.CommanderEntry entry = data.commander(team);
        if (entry == null) {
            error(player, "no_commander");
            return;
        }
        if (entry.playerId().equals(player.getUUID())) {
            error(player, "recall_self");
            return;
        }

        Set<UUID> recall = CommanderElection.recallVotes(team);
        if (!recall.add(player.getUUID())) {
            error(player, "already_voted_out");
            return;
        }
        List<UUID> leaderIds = squadLeaders(server, team).stream().map(ServerPlayer::getUUID).toList();
        if (CommanderVote.recallPasses(recall, leaderIds, entry.playerId())) {
            clearCommander(server, team);
            CommanderElection.clearRecall(team);
            data.startReapplyCooldown(entry.playerId(),
                    Config.getCommanderReapplyCooldownMinutes(), System.currentTimeMillis());
            announce(server, team, "recalled.title", "recalled.subtitle", entry.lastKnownName());
        } else {
            int electorate = CommanderVote.recallElectorate(leaderIds, entry.playerId());
            announce(server, team, "recall.progress.title", "recall.progress.subtitle",
                    recall.size(), CommanderVote.votesNeeded(electorate));
        }
        syncTeam(server, team);
    }

    /** Сводка по посту и выборам в чат — для игрока и для отладки. */
    public static void status(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) return;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null) {
            error(player, "no_team");
            return;
        }
        FactionCommanderSavedData data = FactionCommanderSavedData.get(server);
        FactionCommanderSavedData.CommanderEntry entry = data.commander(team);
        chat(player, entry == null ? "status.vacant" : "status.commander",
                entry == null ? "" : entry.lastKnownName());

        CommanderElection election = CommanderElection.active(team);
        if (election != null) {
            chat(player, "status.election", String.join(", ", election.candidateNames()),
                    election.secondsLeft(System.currentTimeMillis()));
        }
        chat(player, "status.leaders", squadLeaders(server, team).size());
        int cooldown = data.reapplyCooldownMinutes(player.getUUID(), System.currentTimeMillis());
        if (cooldown > 0) chat(player, "status.cooldown", cooldown);
    }

    /**
     * Раз в секунду: снимает пост с того, кто перестал быть лидером отряда (распустил отряд,
     * вышел из него, передал лидерство, вышел с сервера) и закрывает истёкшие окна голосования.
     *
     * <p>При выключенных сквадах не делает ничего: лидеров не бывает вовсе, и снятие
     * лишило бы смысла админское {@code /pjm faction commander set}.</p>
     */
    public static void onServerTick(MinecraftServer server) {
        if (server == null || !Config.isSquadEnabled()) return;
        if (++electionTickCounter < 20) return;
        electionTickCounter = 0;
        long now = System.currentTimeMillis();

        FactionCommanderSavedData data = FactionCommanderSavedData.get(server);
        for (Map.Entry<String, FactionCommanderSavedData.CommanderEntry> commander : data.commanders().entrySet()) {
            String team = commander.getKey();
            ServerPlayer online = server.getPlayerList().getPlayer(commander.getValue().playerId());
            if (online != null && team.equals(Teams.resolvePlayerTeamId(online))
                    && SquadManager.isSquadLeader(online)) continue;
            clearCommander(server, team);
            CommanderElection.clearRecall(team);
            announce(server, team, "lost.title", "lost.subtitle", commander.getValue().lastKnownName());
            syncTeam(server, team);
        }

        for (CommanderElection election : CommanderElection.all()) {
            if (election.expired(now)) resolve(server, election);
        }
    }

    private static int electionTickCounter;

    /** Закрытие окна: выбывшие кандидаты отсеиваются, победитель занимает пост. */
    private static void resolve(MinecraftServer server, CommanderElection election) {
        String team = election.teamId();
        // Кандидат, переставший быть лидером отряда, выбывает: иначе пост достался бы тому,
        // с кого следующий тик снимет его через секунду.
        for (UUID candidate : election.candidates()) {
            ServerPlayer online = server.getPlayerList().getPlayer(candidate);
            if (online == null || !team.equals(Teams.resolvePlayerTeamId(online))
                    || !SquadManager.isSquadLeader(online)) {
                election.removeCandidate(candidate);
            }
        }
        UUID winnerId = election.winner();
        CommanderElection.close(team);
        ServerPlayer winner = winnerId == null ? null : server.getPlayerList().getPlayer(winnerId);
        if (winner == null) {
            announce(server, team, "election.empty.title", "election.empty.subtitle");
            syncTeam(server, team);
            return;
        }
        elect(server, team, winner, "elected");
    }

    /** Общий низ занятия поста: назначение, сброс голосов за снятие, уведомление фракции. */
    private static void elect(MinecraftServer server, String team, ServerPlayer player, String key) {
        setCommander(server, team, player);
        CommanderElection.clearRecall(team);
        announce(server, team, key + ".title", key + ".subtitle", player.getName().getString());
        ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                ru.liko.pjmbasemod.common.logging.LogCategory.FACTION,
                String.format("%s избран командиром фракции %s", player.getName().getString(), team));
        syncTeam(server, team);
    }

    /** Лидеры отрядов фракции онлайн — и электорат выборов, и весь список тех, кто может заявиться. */
    public static List<ServerPlayer> squadLeaders(MinecraftServer server, String teamId) {
        List<ServerPlayer> result = new ArrayList<>();
        if (server == null || teamId == null || !Config.isSquadEnabled()) return result;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!teamId.equals(Teams.resolvePlayerTeamId(player))) continue;
            if (SquadManager.isSquadLeader(player)) result.add(player);
        }
        return result;
    }

    private static void announce(MinecraftServer server, String teamId, String titleKey, String subtitleKey,
                                 Object... args) {
        PjmNetworking.sendToTeam(server, teamId, new NotificationPacket(
                Component.translatable("message.pjmbasemod.commander." + titleKey),
                Component.translatable("message.pjmbasemod.commander." + subtitleKey, args),
                ROLE_COLOR, 6000L));
    }

    /** Подсказка только лидерам отрядов: голосовать могут лишь они. */
    private static void hintLeaders(MinecraftServer server, String teamId, String key) {
        for (ServerPlayer leader : squadLeaders(server, teamId)) {
            chat(leader, key);
        }
    }

    private static void chat(ServerPlayer player, String key, Object... args) {
        player.sendSystemMessage(Component.translatable("message.pjmbasemod.commander." + key, args)
                .withStyle(ChatFormatting.GOLD));
    }

    private static void error(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable("message.pjmbasemod.commander.error." + key, args)
                .withStyle(ChatFormatting.RED), true);
    }

    private static boolean cleanupInvalidFor(ServerPlayer player) {
        if (player == null || player.getServer() == null) return false;
        FactionCommanderSavedData data = FactionCommanderSavedData.get(player.getServer());
        String assignedTeam = data.teamOf(player.getUUID());
        if (assignedTeam == null) return false;
        String currentTeam = Teams.resolvePlayerTeamId(player);
        if (assignedTeam.equals(currentTeam)) return false;
        data.clearCommander(assignedTeam);
        return true;
    }

    private static void syncAndRefresh(MinecraftServer server, Set<UUID> playerIds) {
        if (server == null || playerIds.isEmpty()) return;
        for (UUID playerId : playerIds) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player == null) continue;
            sync(player);
            RoleService.sync(player);
            refreshTabName(player);
        }
    }

    public record AssignmentResult(
            String teamId,
            @Nullable FactionCommanderSavedData.CommanderEntry previous,
            Map<String, FactionCommanderSavedData.CommanderEntry> removedForTarget
    ) {
    }
}
