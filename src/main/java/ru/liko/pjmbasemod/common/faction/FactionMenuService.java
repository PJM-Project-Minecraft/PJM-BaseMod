package ru.liko.pjmbasemod.common.faction;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.GameProfileCache;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.dimension.LobbyService;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.OpenFactionInvitePacket;
import ru.liko.pjmbasemod.common.network.packet.OpenFactionSelectionPacket;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RoleLimitRegistry;
import ru.liko.pjmbasemod.common.role.RolePermissions;
import ru.liko.pjmbasemod.common.role.RoleSavedData;
import ru.liko.pjmbasemod.common.role.RoleService;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class FactionMenuService {

    private static final int REOPEN_INTERVAL_TICKS = 80;

    private FactionMenuService() {
    }

    public static void onPlayerLogin(ServerPlayer player) {
        if (needsFirstJoinSelection(player)) {
            openSelection(player);
            return;
        }
        // Приглашение могли выдать, пока игрок был оффлайн — предлагаем его на входе.
        promptPendingInvite(player);
    }

    public static void onPlayerTick(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        if (!needsFirstJoinSelection(player)) return;
        if (player.serverLevel().getGameTime() % REOPEN_INTERVAL_TICKS == 20L) {
            openSelection(player);
        }
    }

    /**
     * Нужен ли игроку обязательный экран первого выбора. Смотрит на scoreboard: команда там —
     * источник истины (см. {@code Teams}), а запись прошлого выбора может устареть после
     * сброса или ручного исключения. В команду игрок попадает и мимо этого экрана — по
     * whitelist, приглашением, join-командой, рукой админа.
     *
     * <p>Без проверки scoreboard такой игрок каждый тик уезжал в лобби (см.
     * {@code LobbyService.onPlayerTick}) при живой фракции, а в фазе боя оставался там
     * заперт: сменить сторону в бою запрещает {@code MatchManager.canJoinTeam}.</p>
     */
    public static boolean needsFirstJoinSelection(ServerPlayer player) {
        if (player == null || player.getServer() == null) return false;
        String team = Teams.resolvePlayerTeamId(player);
        return FactionSelectionRules.needsFirstJoinSelection(team != null && Teams.isCombatTeam(team));
    }

    public static void openSelection(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        PjmNetworking.sendToPlayer(player, new OpenFactionSelectionPacket(selectionSnapshot(player, true)));
    }

    /** Debug: принудительно открыть экран выбора фракции у цели (закрываемый, required=false). */
    public static void debugOpenSelection(ServerPlayer target) {
        if (target == null || target.getServer() == null) return;
        PjmNetworking.sendToPlayer(target, new OpenFactionSelectionPacket(selectionSnapshot(target, false)));
    }

    /**
     * Итог мастера выбора. Отряд зачисляется последним и только после успешного вступления
     * во фракцию с ролью: любая проверка выше возвращает игрока на экран, и попасть в отряд
     * фракции, членом которой он так и не стал, он не должен.
     *
     * @param squadId     id отряда или отрицательное значение, если шаг пропущен
     * @param createSquad игрок выбрал «создать свой отряд»
     */
    public static void handleSelection(ServerPlayer player, String rawTeamId, String rawRoleId,
                                       int squadId, boolean createSquad) {
        if (player == null || player.getServer() == null) return;
        MinecraftServer server = player.getServer();

        String team = Teams.resolveAlias(rawTeamId);
        if (team == null || !Teams.isCombatTeam(team)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.selection.invalid_team"), true);
            openSelection(player);
            return;
        }

        if (lockedFor(player, team)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.selection.invite_required",
                    Teams.displayName(server, team)), true);
            openSelection(player);
            return;
        }

        if (ru.liko.pjmbasemod.common.match.MatchManager.isTeamEliminated(server, team)
                || !ru.liko.pjmbasemod.common.match.MatchManager.isTeamPlaying(server, team)) {
            player.displayClientMessage(Component.translatable(
                    "gui.pjmbasemod.match.faction_eliminated",
                    Teams.displayName(server, team)), true);
            openSelection(player);
            return;
        }

        // Смена стороны посреди боя закрыта (первый выбор в раунде — нет): иначе перебежчик к
        // лидеру за секунду до конца раунда забирал бы match.winnerXpBonus ни за что.
        if (!ru.liko.pjmbasemod.common.match.MatchManager.canJoinTeam(player, team)) {
            player.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.match.switch_locked"), true);
            return;
        }

        TeamBalanceService.Decision balance = TeamBalanceService.check(server, player, team);
        if (!balance.allowed()) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.balance.blocked",
                    Teams.displayName(server, balance.suggestedTeamId())), true);
            openSelection(player);
            return;
        }

        CombatRole role = CombatRole.byIdOrAlias(rawRoleId);
        if (role == null) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.selection.invalid_role"), true);
            openSelection(player);
            return;
        }
        if (createSquad && role != CombatRole.SQUAD_LEADER) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.role.squad_leader_required"), true);
            openSelection(player);
            return;
        }
        // В одном отряде один лидер. Выбранный командиром игрок может только
        // создать свой отряд, но не присоединиться к уже существующему через
        // поддельный клиентский пакет.
        if (!createSquad && role == CombatRole.SQUAD_LEADER && squadId >= 0) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.role.squad_leader_required"), true);
            openSelection(player);
            return;
        }

        if (!RolePermissions.hasRoleAccess(player, role)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.role.not_unlocked",
                    Component.translatable(role.translationKey())), true);
            openSelection(player);
            return;
        }

        RoleService.AssignmentResult capResult = RoleService.validateRoleCap(server, player.getUUID(), team, role);
        if (!capResult.success()) {
            player.displayClientMessage(capResult.message(), true);
            openSelection(player);
            return;
        }

        // Звание проверяем ДО вступления в команду: assignRole ниже проверит его повторно, но
        // там отказ уже застал бы игрока в scoreboard-команде и без роли.
        RoleService.AssignmentResult rankResult = RoleService.validateRank(player, role);
        if (!rankResult.success()) {
            player.displayClientMessage(rankResult.message(), true);
            openSelection(player);
            return;
        }

        ensureScoreboardTeam(server, team);
        ru.liko.pjmbasemod.common.mapmarker.MapMarkerManager.removeByOwner(server, player.getScoreboardName());
        server.getScoreboard().addPlayerToTeam(player.getScoreboardName(), server.getScoreboard().getPlayerTeam(team));
        ru.liko.pjmbasemod.common.squad.SquadManager.onTeamChanged(player);

        // Роль командира требует уже созданное отделение. На первом выборе это
        // единственная разрешённая транзакция: создаём отделение, затем выдаём роль.
        boolean createdSquad = createSquad;
        if (createdSquad && !ru.liko.pjmbasemod.common.squad.SquadManager.createForFactionSelection(player)) {
            openSelection(player);
            return;
        }

        RoleService.AssignmentResult roleResult = RoleService.assignRole(null, player, role, false);
        if (!roleResult.success()) {
            if (createdSquad) ru.liko.pjmbasemod.common.squad.SquadManager.disband(player);
            player.displayClientMessage(roleResult.message(), true);
            openSelection(player);
            return;
        }

        FactionInviteSavedData.get(server).consume(team, player.getScoreboardName());
        ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                ru.liko.pjmbasemod.common.logging.LogCategory.FACTION,
                String.format("%s вступил во фракцию %s (роль %s)",
                        player.getName().getString(), team, role.id()));
        FactionSelectionSavedData.get(server).markComplete(player.getUUID(), player.getName().getString(), team, role);

        // Отряд — последним шагом: SquadManager сам перепроверит фракцию, лимиты и замок,
        // а свои отказы объявит игроку. Пропущенный шаг = ничего не делаем.
        if (!createdSquad && squadId >= 0) {
            ru.liko.pjmbasemod.common.squad.SquadManager.join(player, squadId);
        }

        FactionCommanderService.sync(player);
        FactionCommanderService.refreshTabName(player);
        player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.selection.complete",
                Teams.displayName(server, team), Component.translatable(role.translationKey())), true);

        // В фазе LOBBY игрок остаётся на платформе до старта раунда: карта ещё не расставлена,
        // а выпущенный на базу успевал бы занять точки и разобрать технику до начала боя.
        // Из лобби на базы разводит MatchManager.startRound, он же запускает join-команды.
        if (ru.liko.pjmbasemod.common.match.MatchManager.holdsInLobby(server)) {
            player.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.match.lobby_hold"), false);
            return;
        }
        LobbyService.returnToOverworld(player);
        FactionJoinActions.run(player, team);
    }

    /**
     * Фракция, которой игрок вправе командовать: своя команда, если он её командир или админ.
     * Иначе {@code null}. Единственная проверка прав фракции — заместителей больше нет.
     */
    @Nullable
    public static String managedTeam(ServerPlayer actor) {
        if (actor == null || actor.getServer() == null) return null;
        String team = Teams.resolvePlayerTeamId(actor);
        if (team == null || team.isBlank()) return null;
        if (RolePermissions.can(actor, RolePermissions.ADMIN)) return team;
        return team.equals(FactionCommanderService.activeCommanderTeam(actor)) ? team : null;
    }

    private static FactionSelectionSnapshot selectionSnapshot(ServerPlayer player, boolean required) {
        String currentTeam = Teams.resolvePlayerTeamId(player);
        return new FactionSelectionSnapshot(teamEntries(player),
                currentTeam == null ? "" : currentTeam,
                RoleService.currentRoleId(player),
                required);
    }

    /** Фракция закрыта для игрока: «по приглашению», игрок не её член, не в whitelist и приглашения нет. */
    private static boolean lockedFor(ServerPlayer player, String teamId) {
        if (!Config.isTeamInviteOnly(teamId)) return false;
        if (teamId.equals(Teams.resolvePlayerTeamId(player))) return false;
        if (RolePermissions.can(player, RolePermissions.ADMIN)) return false;
        if (Config.isTeamWhitelisted(teamId, player.getScoreboardName())) return false;
        return !FactionInviteSavedData.get(player.getServer()).isInvited(teamId, player.getScoreboardName());
    }

    /** Общий низ выдачи приглашения — используется и GUI, и командой (в т.ч. админской с явной фракцией). */
    public static void applyInvite(ServerPlayer actor, String teamId, String playerName, boolean invite) {
        MinecraftServer server = actor.getServer();
        if (!Config.isTeamInviteOnly(teamId)) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.invite.not_invite_only",
                    Teams.displayName(server, teamId)), false);
            return;
        }
        FactionInviteSavedData data = FactionInviteSavedData.get(server);
        if (invite) {
            data.invite(teamId, playerName, Config.getFactionInviteTtlMinutes(), actor.getName().getString());
            ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                    ru.liko.pjmbasemod.common.logging.LogCategory.FACTION,
                    String.format("%s пригласил %s во фракцию %s",
                            actor.getName().getString(), playerName, teamId));
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.invite.sent",
                    playerName, Teams.displayName(server, teamId)), false);
            ServerPlayer target = server.getPlayerList().getPlayerByName(playerName);
            if (target != null) {
                target.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.invite.received",
                        Teams.displayName(server, teamId)), false);
                sendInvitePrompt(target, teamId, actor.getName().getString());
            }
        } else {
            if (data.revoke(teamId, playerName)) {
                actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.invite.revoked",
                        playerName), false);
            }
        }
    }

    // ---------------------------------------------------------------- кик из фракции

    /**
     * Исключает игрока (в т.ч. оффлайн) из фракции по имени — для команды {@code /pjm faction kick}.
     * Право проверяет вызывающий ({@link #managedTeam}).
     * Возвращает {@code true}, если кто-то реально исключён.
     */
    public static boolean kickByName(ServerPlayer actor, String team, String playerName) {
        MinecraftServer server = actor.getServer();
        ServerPlayer online = server.getPlayerList().getPlayerByName(playerName);
        UUID id = online != null ? online.getUUID() : profileId(server, playerName);
        if (id == null) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.kick.not_found", playerName), false);
            return false;
        }
        String memberTeam = online != null ? Teams.resolvePlayerTeamId(online)
                : Teams.resolveTeamIdByName(server, playerName);
        if (!team.equals(memberTeam)) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.kick.not_member", playerName), false);
            return false;
        }
        return kickCore(actor, team, id, online != null ? online.getName().getString() : playerName, online);
    }

    /**
     * Общее ядро кика: снимает игрока со scoreboard-команды фракции, чистит роль,
     * запись выбора (чтобы закрытая фракция снова заперлась) и гасит его приглашение туда же.
     * Командира и самого себя исключить нельзя.
     */
    private static boolean kickCore(ServerPlayer actor, String team, UUID targetId,
                                    String targetName, @Nullable ServerPlayer targetOnline) {
        MinecraftServer server = actor.getServer();

        FactionCommanderSavedData.CommanderEntry commander = FactionCommanderSavedData.get(server).commander(team);
        if (commander != null && commander.playerId().equals(targetId)) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.kick.cant_commander"), true);
            return false;
        }
        if (targetId.equals(actor.getUUID())) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.kick.cant_self"), true);
            return false;
        }

        Scoreboard scoreboard = server.getScoreboard();
        PlayerTeam pt = scoreboard.getPlayersTeam(targetName);
        if (pt != null) scoreboard.removePlayerFromTeam(targetName, pt);
        ru.liko.pjmbasemod.common.mapmarker.MapMarkerManager.removeByOwner(server, targetName);
        RoleSavedData.get(server).clearRole(targetId);
        ru.liko.pjmbasemod.common.squad.SquadManager.removeFromSquad(server, targetId);
        FactionSelectionSavedData.get(server).clear(targetId);
        ru.liko.pjmbasemod.common.session.PlayerReconnectService.forget(targetId);
        FactionInviteSavedData.get(server).revoke(team, targetName);

        if (targetOnline != null) {
            RoleService.sync(targetOnline);
            FactionCommanderService.sync(targetOnline);
            FactionCommanderService.refreshTabName(targetOnline);
            server.getCommands().sendCommands(targetOnline);
            targetOnline.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.kick.kicked",
                    Teams.displayName(server, team)), false);
        }

        ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                ru.liko.pjmbasemod.common.logging.LogCategory.FACTION,
                String.format("%s исключил %s из фракции %s", actor.getName().getString(), targetName, team));
        actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.kick.done", targetName), true);
        return true;
    }

    // ---------------------------------------------------------------- приглашение как «контракт»

    /**
     * Открывает приглашённому экран «принять / отказать». Работает независимо от текущей
     * фракции игрока — в отличие от экрана выбора, который показывается только новичкам.
     * Молча выходит, если приглашение уже неактуально.
     */
    public static void sendInvitePrompt(ServerPlayer target, String teamId, String inviterName) {
        if (target == null || target.getServer() == null) return;
        MinecraftServer server = target.getServer();
        String team = Teams.normalize(teamId);
        // Новичку контракт не показываем: у него и так открыт обязательный экран выбора, где
        // приглашённая фракция уже без замка, а join-команды отработают штатно в handleSelection.
        if (needsFirstJoinSelection(target)) return;
        FactionInviteSavedData data = FactionInviteSavedData.get(server);
        if (!data.isInvited(team, target.getScoreboardName())) return;

        FactionInviteSavedData.Invite stored = data.inviteOf(team, target.getScoreboardName());
        if (stored == null) return;
        int secondsLeft = stored.expiresAt() <= 0L ? 0
                : (int) Math.max(1L, (stored.expiresAt() - System.currentTimeMillis()) / 1000L);
        // Явно переданный автор важнее сохранённого: при выдаче он точнее, при доставке на
        // логине его нет и берётся записанный в приглашении.
        String author = inviterName == null || inviterName.isBlank() ? stored.inviter() : inviterName;

        String currentTeam = Teams.resolvePlayerTeamId(target);
        String currentName = currentTeam == null || currentTeam.isBlank()
                ? "" : Teams.displayName(server, currentTeam);

        PjmNetworking.sendToPlayer(target, new OpenFactionInvitePacket(team,
                Teams.displayName(server, team), Teams.color(server, team),
                author, secondsLeft, currentName));
    }

    /**
     * Предлагает первое актуальное приглашение игроку, который уже состоит во фракции.
     * Новичку приглашение не показывается: ему и так открывается экран выбора, где
     * приглашённая фракция уже без замка.
     */
    public static void promptPendingInvite(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        String currentTeam = Teams.resolvePlayerTeamId(player);
        for (String team : FactionInviteSavedData.get(player.getServer())
                .teamsInviting(player.getScoreboardName())) {
            if (team.equals(currentTeam)) continue;
            sendInvitePrompt(player, team, "");
            return;
        }
    }

    /**
     * Сообщает выдавшему приглашение о решении приглашённого. Тихо пропускает, если автор
     * не записан (приглашение из старого сохранения) или сейчас оффлайн.
     */
    private static void notifyInviter(MinecraftServer server, @Nullable FactionInviteSavedData.Invite invite,
                                      String playerName, String teamName, boolean accepted) {
        if (invite == null || invite.inviter().isBlank()) return;
        ServerPlayer inviter = server.getPlayerList().getPlayerByName(invite.inviter());
        if (inviter == null) return;
        inviter.displayClientMessage(Component.translatable(accepted
                        ? "gui.pjmbasemod.faction.invite.notify_accepted"
                        : "gui.pjmbasemod.faction.invite.notify_declined",
                playerName, teamName), false);
    }

    /**
     * Обработчик {@code FactionInviteResponsePacket}. Приглашение перепроверяется на сервере:
     * клиент сообщает только решение.
     */
    public static void handleInviteResponse(ServerPlayer player, String teamId, boolean accept) {
        if (player == null || player.getServer() == null) return;
        MinecraftServer server = player.getServer();
        String team = Teams.resolveAlias(teamId);
        if (team == null || !Teams.isCombatTeam(team)) return;

        FactionInviteSavedData invites = FactionInviteSavedData.get(server);
        String name = player.getScoreboardName();
        if (!invites.isInvited(team, name)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.invite.expired"), false);
            return;
        }

        if (!accept) {
            notifyInviter(server, invites.inviteOf(team, name), player.getName().getString(),
                    Teams.displayName(server, team), false);
            invites.revoke(team, name);
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.invite.declined",
                    Teams.displayName(server, team)), false);
            ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                    ru.liko.pjmbasemod.common.logging.LogCategory.FACTION,
                    String.format("%s отклонил приглашение во фракцию %s", name, team));
            return;
        }

        String previousTeam = Teams.resolvePlayerTeamId(player);
        if (team.equals(previousTeam)) {
            invites.consume(team, name);
            return;
        }

        // Та же проверка, что и в handleSelection: командир/зам выбывшей фракции сохраняет
        // право INVITE (eliminateTeam со scoreboard-команды не снимает), иначе приглашением
        // можно было бы усилить мёртвую фракцию посреди боя. Приглашение НЕ гасится —
        // примут, когда фракция снова станет живой в новом раунде.
        if (ru.liko.pjmbasemod.common.match.MatchManager.isTeamEliminated(server, team)) {
            player.displayClientMessage(Component.translatable(
                    "gui.pjmbasemod.match.faction_eliminated",
                    Teams.displayName(server, team)), false);
            return;
        }

        // Тот же замок, что и в handleSelection: приглашением нельзя обойти запрет на смену
        // стороны посреди боя. Приглашение НЕ гасится — примут в следующем раунде.
        if (!ru.liko.pjmbasemod.common.match.MatchManager.canJoinTeam(player, team)) {
            player.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.match.switch_locked"), false);
            return;
        }

        // Автобаланс проверяем и здесь: иначе приглашениями можно было бы обойти ограничение
        // на перекос составов. Приглашение при отказе НЕ гасится — примут, когда баланс позволит.
        TeamBalanceService.Decision balance = TeamBalanceService.check(server, player, team);
        if (!balance.allowed()) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.balance.blocked",
                    Teams.displayName(server, balance.suggestedTeamId())), false);
            return;
        }

        // Роль хранится вместе с командой и при переходе всё равно слетит (RoleService.cleanupInvalidFor),
        // поэтому переносим её сразу — если лимит новой фракции это позволяет.
        CombatRole role = RoleService.currentRole(player);
        boolean roleCarried = role != null
                && RoleService.validateRoleCap(server, player.getUUID(), team, role).success();

        notifyInviter(server, invites.inviteOf(team, name), player.getName().getString(),
                Teams.displayName(server, team), true);

        Scoreboard scoreboard = server.getScoreboard();
        PlayerTeam previous = scoreboard.getPlayersTeam(name);
        if (previous != null) scoreboard.removePlayerFromTeam(name, previous);
        ru.liko.pjmbasemod.common.mapmarker.MapMarkerManager.removeByOwner(server, name);
        ensureScoreboardTeam(server, team);
        scoreboard.addPlayerToTeam(name, scoreboard.getPlayerTeam(team));
        ru.liko.pjmbasemod.common.squad.SquadManager.onTeamChanged(player);
        invites.consume(team, name);

        if (roleCarried) {
            RoleSavedData.get(server).setRole(player.getUUID(), player.getName().getString(), team, role);
            FactionSelectionSavedData.get(server)
                    .markComplete(player.getUUID(), player.getName().getString(), team, role);
        } else {
            // Роль не переносится — снимаем её и сбрасываем запись выбора: игроку откроется
            // штатный экран, где он доберёт роль. Фракция уже его, замка на ней нет.
            RoleSavedData.get(server).clearRole(player.getUUID());
            FactionSelectionSavedData.get(server).clear(player.getUUID());
        }
        RoleService.sync(player);
        FactionCommanderService.sync(player);
        FactionCommanderService.refreshTabName(player);

        ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                ru.liko.pjmbasemod.common.logging.LogCategory.FACTION,
                String.format("%s принял приглашение и перешёл во фракцию %s (роль %s)",
                        name, team, roleCarried ? role.id() : "не перенесена"));

        player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.invite.accepted",
                Teams.displayName(server, team)), false);

        if (roleCarried) {
            // Переход завершён здесь — запускаем join-команды фракции (teams.joinCommands: телепорт
            // на базу, выдача комплекта и т.п.).
            FactionJoinActions.run(player, team);
        } else {
            // Роль добирается на экране выбора, и join-команды запустит handleSelection после него.
            // Вызвать их здесь — значит выполнить дважды (двойной телепорт, двойная выдача).
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.invite.pick_role"), false);
            openSelection(player);
        }
    }

    @Nullable
    private static UUID profileId(MinecraftServer server, String name) {
        GameProfileCache cache = server.getProfileCache();
        return cache == null ? null : cache.get(name).map(GameProfile::getId).orElse(null);
    }

    private static List<FactionSelectionSnapshot.TeamEntry> teamEntries(ServerPlayer viewer) {
        MinecraftServer server = viewer.getServer();
        List<FactionSelectionSnapshot.TeamEntry> teams = new ArrayList<>();
        for (var team : Teams.all()) {
            // Фракция вне сценария в этом раунде не играет — её не показываем вовсе, иначе
            // игрок выберет сторону, которая на поле боя не появится.
            if (!ru.liko.pjmbasemod.common.match.MatchManager.isTeamPlaying(server, team.id())) continue;
            teams.add(new FactionSelectionSnapshot.TeamEntry(team.id(),
                    Teams.displayName(server, team.id()),
                    Teams.color(server, team.id()),
                    lockedFor(viewer, team.id()),
                    ru.liko.pjmbasemod.common.match.MatchManager.isTeamEliminated(server, team.id()),
                    roleEntries(server, team.id(), viewer),
                    ru.liko.pjmbasemod.common.squad.SquadManager.entriesFor(server, team.id(), viewer.getUUID())));
        }
        return List.copyOf(teams);
    }

    private static List<FactionSelectionSnapshot.RoleEntry> roleEntries(MinecraftServer server, String teamId,
                                                                         @Nullable ServerPlayer accessPlayer) {
        List<FactionSelectionSnapshot.RoleEntry> roles = new ArrayList<>();
        for (CombatRole role : CombatRole.values()) {
            roles.add(new FactionSelectionSnapshot.RoleEntry(role.id(), role.displayName(), role.color(),
                    RoleLimitRegistry.get().limitFor(teamId, role),
                    RoleService.roleCount(server, teamId, role),
                    accessPlayer != null && !RolePermissions.hasRoleAccess(accessPlayer, role),
                    accessPlayer != null && !RoleService.meetsRoleRank(accessPlayer, role),
                    ru.liko.pjmbasemod.common.rank.RankService.rankDisplayName(
                            RoleLimitRegistry.get().minRankFor(role))));
        }
        return List.copyOf(roles);
    }

    private static void ensureScoreboardTeam(MinecraftServer server, String teamId) {
        Scoreboard scoreboard = server.getScoreboard();
        PlayerTeam team = scoreboard.getPlayerTeam(teamId);
        if (team == null) {
            team = scoreboard.addPlayerTeam(teamId);
            team.setDisplayName(Component.literal(teamId));
        }
    }
}
