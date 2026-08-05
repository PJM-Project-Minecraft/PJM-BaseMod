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
import ru.liko.pjmbasemod.common.network.packet.FactionManagementSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenFactionInvitePacket;
import ru.liko.pjmbasemod.common.network.packet.OpenFactionManagementPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenFactionSelectionPacket;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RoleLimitRegistry;
import ru.liko.pjmbasemod.common.role.RolePermissions;
import ru.liko.pjmbasemod.common.role.RoleSavedData;
import ru.liko.pjmbasemod.common.role.RoleService;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class FactionMenuService {

    private static final int REOPEN_INTERVAL_TICKS = 80;

    /**
     * До этого момента (epoch ms) авто-открытие выбора фракции подавлено.
     * Нужно после вайпа сезона: вайп снимает всех со scoreboard-команд, экран выбора
     * открылся бы в тот же тик и мгновенно погасил бы итоги кампании —
     * {@code NotificationOverlay} не рисуется, пока открыт любой {@code Screen}.
     */
    private static volatile long selectionSuppressedUntilMs;

    private FactionMenuService() {
    }

    /** Подавляет авто-открытие экрана выбора фракции на указанное время. */
    public static void suppressSelectionFor(long millis) {
        selectionSuppressedUntilMs = System.currentTimeMillis() + Math.max(0L, millis);
    }

    private static boolean selectionSuppressed() {
        return System.currentTimeMillis() < selectionSuppressedUntilMs;
    }

    public static void onPlayerLogin(ServerPlayer player) {
        if (selectionSuppressed()) return;
        if (needsFirstJoinSelection(player)) {
            openSelection(player);
            return;
        }
        // Приглашение могли выдать, пока игрок был оффлайн — предлагаем его на входе.
        promptPendingInvite(player);
    }

    public static void onPlayerTick(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        if (player.serverLevel().getGameTime() % 40L == 0L) {
            FactionDeputySavedData data = FactionDeputySavedData.get(player.getServer());
            String deputyTeam = data.deputyTeamOf(player.getUUID());
            if (deputyTeam != null && !deputyTeam.equals(Teams.resolvePlayerTeamId(player))) {
                data.removeDeputy(deputyTeam, player.getUUID());
            }
        }
        if (selectionSuppressed()) return;
        if (!needsFirstJoinSelection(player)) return;
        if (player.serverLevel().getGameTime() % REOPEN_INTERVAL_TICKS == 20L) {
            openSelection(player);
        }
    }

    public static boolean needsFirstJoinSelection(ServerPlayer player) {
        if (player == null || player.getServer() == null) return false;
        return !FactionSelectionSavedData.get(player.getServer()).isComplete(player.getUUID());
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
     * Debug: открыть экран управления фракцией у цели, минуя проверку прав.
     * Команда резолвится напрямую по scoreboard цели.
     *
     * @return {@code false}, если у цели нет боевой команды.
     */
    public static boolean debugOpenManagement(ServerPlayer target) {
        if (target == null || target.getServer() == null) return false;
        String team = Teams.resolvePlayerTeamId(target);
        if (team == null || team.isBlank()) return false;
        // Debug всегда открывает с полными правами, минуя проверки прав.
        Authority full = new Authority(team, true, true, true, true, true, true, true, true);
        PjmNetworking.sendToPlayer(target, new OpenFactionManagementPacket(managementSnapshot(target, full)));
        return true;
    }

    public static void handleSelection(ServerPlayer player, String rawTeamId, String rawRoleId) {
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

        if (ru.liko.pjmbasemod.common.match.MatchManager.isTeamEliminated(server, team)) {
            player.displayClientMessage(Component.translatable(
                    "gui.pjmbasemod.match.faction_eliminated",
                    Teams.displayName(server, team)), true);
            openSelection(player);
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

        ensureScoreboardTeam(server, team);
        ru.liko.pjmbasemod.common.mapmarker.MapMarkerManager.removeByOwner(server, player.getScoreboardName());
        server.getScoreboard().addPlayerToTeam(player.getScoreboardName(), server.getScoreboard().getPlayerTeam(team));
        ru.liko.pjmbasemod.common.squad.SquadManager.onTeamChanged(player);

        RoleService.AssignmentResult roleResult = RoleService.assignRole(null, player, role, false);
        if (!roleResult.success()) {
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
        BrigService.onTeamChanged(server, player.getUUID(), team);
        FactionCommanderService.sync(player);
        FactionCommanderService.refreshTabName(player);
        player.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.selection.complete",
                Teams.displayName(server, team), Component.translatable(role.translationKey())), true);
        LobbyService.returnToOverworld(player);
        FactionJoinActions.run(player, team);
    }

    public static boolean openManagement(ServerPlayer actor) {
        if (actor == null || actor.getServer() == null) return false;
        Authority authority = authority(actor);
        if (!authority.valid() || !authority.canOpen()) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
            return false;
        }
        PjmNetworking.sendToPlayer(actor, new OpenFactionManagementPacket(managementSnapshot(actor, authority)));
        return true;
    }

    public static void handleManageRole(ServerPlayer actor, UUID targetId, String roleId) {
        if (actor == null || actor.getServer() == null || targetId == null) return;
        Authority authority = authority(actor);
        if (!authority.valid() || !authority.canAssignRoles()) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
            return;
        }
        String team = authority.teamId();

        ManagedTarget target = resolveTarget(actor.getServer(), targetId);
        if (target == null) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.role.target_missing"), true);
            resync(actor);
            return;
        }

        if (!team.equals(target.teamId())) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.role.target_wrong_faction"), true);
            resync(actor);
            return;
        }

        CombatRole role = roleId == null || roleId.isBlank() ? null : CombatRole.byIdOrAlias(roleId);
        if (role == null && roleId != null && !roleId.isBlank()) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.role.unknown", roleId), true);
            resync(actor);
            return;
        }

        RoleService.AssignmentResult result = RoleService.assignRoleTo(actor, actor.getServer(),
                target.id(), target.name(), target.teamId(), role);
        actor.displayClientMessage(result.message(), true);
        resync(actor);
    }

    public static void handleManageDeputy(ServerPlayer actor, UUID targetId, boolean deputy, int perms) {
        if (actor == null || actor.getServer() == null || targetId == null) return;
        Authority authority = authority(actor);
        if (!authority.valid() || !authority.canManageDeputies()) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
            return;
        }
        String team = authority.teamId();
        MinecraftServer server = actor.getServer();

        ManagedTarget target = resolveTarget(server, targetId);
        if (target == null) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.role.target_missing"), true);
            resync(actor);
            return;
        }
        if (!team.equals(target.teamId())) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.role.target_wrong_faction"), true);
            resync(actor);
            return;
        }

        FactionDeputySavedData data = FactionDeputySavedData.get(server);
        if (deputy) {
            boolean already = data.isDeputy(team, targetId);
            if (!already && data.deputyCount(team) >= Config.getFactionMaxDeputies()) {
                actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.manage.deputy.limit_reached"), true);
                resync(actor);
                return;
            }
            data.setDeputy(team, targetId, DeputyPermission.sanitize(perms));
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.manage.deputy.added",
                    target.name()), true);
        } else {
            data.removeDeputy(team, targetId);
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.manage.deputy.removed",
                    target.name()), true);
        }
        // Оффлайн-цели рассылать нечего: статус зама лежит в SavedData, а тег в TAB, право на
        // радиалку и дерево команд она получит при входе (FactionCommanderService.onPlayerLogin).
        if (target.online() != null) {
            FactionCommanderService.refreshTabName(target.online());
            // Синхронизируем цели её право открыть управление (кнопка радиалки) и обновляем
            // дерево команд, чтобы /pjm faction manage стал доступен/недоступен без релога.
            FactionCommanderService.sync(target.online());
            server.getCommands().sendCommands(target.online());
        }
        resync(actor);
    }

    public static void resync(ServerPlayer actor) {
        if (actor == null || actor.getServer() == null) return;
        Authority authority = authority(actor);
        if (!authority.valid() || !authority.canOpen()) return;
        PjmNetworking.sendToPlayer(actor, new FactionManagementSyncPacket(managementSnapshot(actor, authority)));
    }

    /** Что текущий игрок вправе делать в управлении своей фракцией. */
    public static Authority authority(ServerPlayer actor) {
        if (actor == null || actor.getServer() == null) return Authority.NONE;
        String team = Teams.resolvePlayerTeamId(actor);
        if (team == null || team.isBlank()) return Authority.NONE;

        boolean admin = RolePermissions.can(actor, RolePermissions.ADMIN);
        boolean commander = team.equals(FactionCommanderService.activeCommanderTeam(actor));
        boolean full = admin || commander;
        int perms = FactionDeputySavedData.get(actor.getServer()).permissions(team, actor.getUUID());

        boolean open = full || DeputyPermission.has(perms, DeputyPermission.OPEN_GUI);
        boolean roles = full || DeputyPermission.has(perms, DeputyPermission.ASSIGN_ROLES);
        boolean order = full || DeputyPermission.has(perms, DeputyPermission.SET_ORDER);
        boolean invite = full || DeputyPermission.has(perms, DeputyPermission.INVITE);
        boolean kick = full || DeputyPermission.has(perms, DeputyPermission.KICK);
        boolean approveSupply = full || DeputyPermission.has(perms, DeputyPermission.APPROVE_SUPPLY);
        boolean brig = full || DeputyPermission.has(perms, DeputyPermission.BRIG);
        return new Authority(team, open, roles, order, full, invite, kick, approveSupply, brig);
    }

    public record Authority(String teamId, boolean canOpen, boolean canAssignRoles,
                            boolean canSetOrder, boolean canManageDeputies, boolean canInvite,
                            boolean canKick, boolean canApproveSupply, boolean canBrig) {
        public static final Authority NONE =
                new Authority("", false, false, false, false, false, false, false, false);

        public boolean valid() {
            return teamId != null && !teamId.isBlank();
        }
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

    private static FactionManagementSnapshot managementSnapshot(ServerPlayer actor, Authority authority) {
        MinecraftServer server = actor.getServer();
        String team = authority.teamId();
        FactionDeputySavedData deputies = FactionDeputySavedData.get(server);

        List<FactionManagementSnapshot.MemberEntry> members = memberEntries(server, team, deputies);

        FactionOrderSavedData.OrderEntry order = FactionOrderSavedData.get(server).order(team);
        long now = server.overworld().getGameTime();
        String orderText = "";
        String orderAuthor = "";
        int orderSeconds = 0;
        if (order != null && !(order.expiresAtGameTime() >= 0 && now >= order.expiresAtGameTime())) {
            orderText = order.text();
            orderAuthor = order.author();
            orderSeconds = order.expiresAtGameTime() < 0 ? -1
                    : (int) Math.max(1, (order.expiresAtGameTime() - now) / 20);
        }

        boolean inviteOnly = Config.isTeamInviteOnly(team);
        List<FactionManagementSnapshot.InviteEntry> invites = new ArrayList<>();
        if (inviteOnly && authority.canInvite()) {
            long nowMs = System.currentTimeMillis();
            for (Map.Entry<String, FactionInviteSavedData.Invite> invite
                    : FactionInviteSavedData.get(server).invites(team).entrySet()) {
                long expiresAt = invite.getValue().expiresAt();
                int minutes = expiresAt == 0L ? -1
                        : (int) Math.max(1, (expiresAt - nowMs) / 60_000L);
                invites.add(new FactionManagementSnapshot.InviteEntry(invite.getKey(), minutes));
            }
            invites.sort(Comparator.comparing(FactionManagementSnapshot.InviteEntry::name));
        }

        List<FactionManagementSnapshot.RequestEntry> requests = new ArrayList<>();
        if (authority.canApproveSupply()) {
            long approvalNowMs = System.currentTimeMillis();
            long ttlMs = (long) Config.getFactionApprovalTtlMinutes() * 60_000L;
            for (SupplyApprovalManager.Request request : SupplyApprovalManager.forTeam(authority.teamId())) {
                int left = (int) Math.max(0, (ttlMs - (approvalNowMs - request.createdMs())) / 1000L);
                requests.add(new FactionManagementSnapshot.RequestEntry(request.id(),
                        request.playerName(), request.displayName(), request.cost(), left));
            }
        }

        List<FactionManagementSnapshot.BrigEntry> jailed = new ArrayList<>();
        if (authority.canBrig()) {
            long nowMs = System.currentTimeMillis();
            for (Map.Entry<UUID, BrigSavedData.Sentence> entry :
                    BrigSavedData.get(actor.getServer()).active().entrySet()) {
                BrigSavedData.Sentence sentence = entry.getValue();
                if (!authority.teamId().equals(sentence.teamId())) continue;
                // Истёкший приговор оффлайн-арестанта: BrigService.onServerTick закрывает его
                // сам, но раз в секунду возможен зазор — не рисуем "00:00" в списке.
                if (sentence.releaseAtMs() <= nowMs) continue;
                int left = (int) Math.max(0, (sentence.releaseAtMs() - nowMs) / 1000L);
                String name = resolveName(actor.getServer(), entry.getKey());
                jailed.add(new FactionManagementSnapshot.BrigEntry(
                        entry.getKey(), name, left, sentence.reason()));
            }
        }

        return new FactionManagementSnapshot(team,
                Teams.displayName(server, team),
                Teams.color(server, team),
                true,
                List.copyOf(members),
                roleEntries(server, team, null),
                authority.canAssignRoles(),
                authority.canManageDeputies(),
                authority.canSetOrder(),
                Config.getFactionMaxDeputies(),
                deputies.deputyCount(team),
                orderText, orderAuthor, orderSeconds,
                inviteOnly, authority.canInvite(), List.copyOf(invites), authority.canKick(),
                List.copyOf(requests), authority.canApproveSupply(),
                List.copyOf(jailed), authority.canBrig(), Config.getFactionBrigMaxMinutes());
    }

    /** Выдать/отозвать приглашение в закрытую фракцию. Доступно командиру, заму с правом INVITE и админу. */
    public static void handleManageInvite(ServerPlayer actor, String playerName, boolean invite) {
        if (actor == null || actor.getServer() == null) return;
        String name = playerName == null ? "" : playerName.trim();
        if (name.isBlank() || name.length() > 16) return;
        Authority authority = authority(actor);
        if (!authority.valid() || !authority.canInvite()) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
            return;
        }
        applyInvite(actor, authority.teamId(), name, invite);
        resync(actor);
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

    /** Обработчик {@code ManageFactionKickPacket}: кик из GUI по праву {@code KICK} (командир/зам/админ). */
    public static void handleManageKick(ServerPlayer actor, UUID targetId) {
        if (actor == null || actor.getServer() == null || targetId == null) return;
        Authority authority = authority(actor);
        if (!authority.valid() || !authority.canKick()) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
            return;
        }
        ManagedTarget target = resolveTarget(actor.getServer(), targetId);
        if (target == null) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.role.target_missing"), true);
            resync(actor);
            return;
        }
        if (!authority.teamId().equals(target.teamId())) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.role.target_wrong_faction"), true);
            resync(actor);
            return;
        }
        kickCore(actor, authority.teamId(), targetId, target.name(), target.online());
        resync(actor);
    }

    // ---------------------------------------------------------------- заявки на снабжение

    /** Решение по заявке на снабжение из вкладки «Заявки». Права проверяет менеджер. */
    public static void handleSupplyDecision(ServerPlayer actor, UUID requestId, boolean approve) {
        if (actor == null || actor.getServer() == null) return;
        boolean ok = approve
                ? SupplyApprovalManager.approve(actor.getServer(), requestId, actor)
                : SupplyApprovalManager.deny(actor.getServer(), requestId, actor);
        if (!ok) {
            actor.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
        }
        resync(actor);
    }

    // ---------------------------------------------------------------- гауптвахта

    /**
     * Посадка ({@code minutes > 0}) или освобождение ({@code minutes = 0}) из вкладки «Гауптвахта».
     *
     * <p>{@link BrigService#release} намеренно не проверяет права — его зовут системно (истечение
     * срока, смена фракции). Здесь пользовательский путь, поэтому право {@code canBrig()} и
     * принадлежность цели к фракции зрителя проверяются перед освобождением так же, как перед
     * посадкой — иначе зам с правом BRIG в одной фракции освободил бы арестанта другой фракции
     * поддельным пакетом с чужим {@code targetId} (та же дыра, что уже закрыта в
     * {@code PjmCommands.canReleaseFromBrig}).</p>
     */
    public static void handleBrig(ServerPlayer actor, UUID targetId, int minutes, String reason) {
        if (actor == null || actor.getServer() == null || targetId == null) return;
        Authority authority = authority(actor);
        if (!authority.valid() || !authority.canBrig()) {
            actor.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
            return;
        }
        MinecraftServer server = actor.getServer();

        if (minutes <= 0) {
            BrigSavedData.Sentence sentence = BrigSavedData.get(server).sentence(targetId);
            if (sentence != null && authority.teamId().equals(sentence.teamId())) {
                BrigService.release(server, targetId);
            }
            resync(actor);
            return;
        }

        ServerPlayer target = server.getPlayerList().getPlayer(targetId);
        BrigService.Result result = BrigService.sentence(actor, target, minutes, reason);
        if (result != BrigService.Result.OK) {
            actor.displayClientMessage(Component.translatable(
                    "gui.pjmbasemod.brig.fail." + result.name().toLowerCase(java.util.Locale.ROOT)), true);
        }
        resync(actor);
    }

    /**
     * Исключает игрока (в т.ч. оффлайн) из фракции по имени — для команды {@code /pjm faction kick}.
     * Право проверяет вызывающий (командир/зам с {@code MANAGE}/админ через resolve-фракции).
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
     * Общее ядро кика: снимает игрока со scoreboard-команды фракции, чистит роль, статус зама,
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
        FactionDeputySavedData.get(server).removeDeputy(team, targetId);
        ru.liko.pjmbasemod.common.squad.SquadManager.removeFromSquad(server, targetId);
        FactionSelectionSavedData.get(server).clear(targetId);
        BrigService.onTeamChanged(server, targetId, null);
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
        BrigService.onTeamChanged(server, player.getUUID(), team);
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

    /**
     * Члены фракции по scoreboard-команде — включая оффлайн: членство хранится по имени и
     * переживает выход. UUID берём у живого игрока, иначе из кэша профилей; запись без
     * профиля (в команду можно добавить и не-игрока) пропускаем.
     */
    private static List<FactionManagementSnapshot.MemberEntry> memberEntries(MinecraftServer server, String team,
                                                                            FactionDeputySavedData deputies) {
        FactionCommanderSavedData.CommanderEntry commander = FactionCommanderSavedData.get(server).commander(team);
        List<FactionManagementSnapshot.MemberEntry> members = new ArrayList<>();
        for (String name : Teams.memberNames(server, team)) {
            ServerPlayer online = server.getPlayerList().getPlayerByName(name);
            UUID id = online != null ? online.getUUID() : profileId(server, name);
            if (id == null) continue;
            String roleId = online != null ? RoleService.currentRoleId(online)
                    : RoleService.storedRoleId(server, id, team);
            members.add(new FactionManagementSnapshot.MemberEntry(id, name, roleId,
                    commander != null && commander.playerId().equals(id),
                    deputies.isDeputy(team, id), deputies.permissions(team, id),
                    online != null));
        }
        // Командир → замы → онлайн выше оффлайна → по имени.
        members.sort(Comparator.comparing(FactionManagementSnapshot.MemberEntry::commander).reversed()
                .thenComparing(FactionManagementSnapshot.MemberEntry::deputy, Comparator.reverseOrder())
                .thenComparing(FactionManagementSnapshot.MemberEntry::online, Comparator.reverseOrder())
                .thenComparing(FactionManagementSnapshot.MemberEntry::name, String.CASE_INSENSITIVE_ORDER));
        return members;
    }

    @Nullable
    private static UUID profileId(MinecraftServer server, String name) {
        GameProfileCache cache = server.getProfileCache();
        return cache == null ? null : cache.get(name).map(GameProfile::getId).orElse(null);
    }

    /**
     * Ник по UUID — онлайн-игрок или запись в кэше профилей (тот же паттерн, что у
     * {@link #profileId} и {@link #resolveTarget}, только имя ищется по UUID, а не наоборот).
     * Используется везде, где список сидящих на гауптвахте показывает оффлайн-арестанта
     * (GUI-снапшот и {@code /pjm brig list}) — иначе вместо ника был бы сырой UUID.
     * Профиля нет вовсе — сырой UUID как последний резерв.
     */
    public static String resolveName(MinecraftServer server, UUID id) {
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getName().getString();
        GameProfileCache cache = server.getProfileCache();
        if (cache != null) {
            var profile = cache.get(id);
            if (profile.isPresent()) return profile.get().getName();
        }
        return id.toString();
    }

    /** Цель действия управления: работает и для оффлайн-игрока — имя и команда берутся из scoreboard. */
    @Nullable
    private static ManagedTarget resolveTarget(MinecraftServer server, UUID targetId) {
        ServerPlayer online = server.getPlayerList().getPlayer(targetId);
        if (online != null) {
            return new ManagedTarget(targetId, online.getName().getString(),
                    Teams.resolvePlayerTeamId(online), online);
        }
        GameProfileCache cache = server.getProfileCache();
        if (cache == null) return null;
        return cache.get(targetId)
                .map(profile -> new ManagedTarget(targetId, profile.getName(),
                        Teams.resolveTeamIdByName(server, profile.getName()), null))
                .orElse(null);
    }

    private record ManagedTarget(UUID id, String name, @Nullable String teamId, @Nullable ServerPlayer online) {
    }

    private static List<FactionSelectionSnapshot.TeamEntry> teamEntries(ServerPlayer viewer) {
        MinecraftServer server = viewer.getServer();
        List<FactionSelectionSnapshot.TeamEntry> teams = new ArrayList<>();
        for (var team : Teams.all()) {
            teams.add(new FactionSelectionSnapshot.TeamEntry(team.id(),
                    Teams.displayName(server, team.id()),
                    Teams.color(server, team.id()),
                    lockedFor(viewer, team.id()),
                    roleEntries(server, team.id(), viewer)));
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
                    accessPlayer != null && !RolePermissions.hasRoleAccess(accessPlayer, role)));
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
