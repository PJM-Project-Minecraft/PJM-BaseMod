package ru.liko.pjmbasemod.common.match;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import ru.liko.pjmbasemod.common.basezone.BaseZoneManager;
import ru.liko.pjmbasemod.common.deploy.DeploymentService;
import ru.liko.pjmbasemod.common.dimension.LobbyService;
import ru.liko.pjmbasemod.common.dimension.PjmDimensions;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Временный vanilla-spectator для игроков выбывшей фракции.
 *
 * <p>Scoreboard-команду намеренно сохраняем: она остаётся серверным источником того, какая
 * сторона выбыла, и не даёт наблюдателю притвориться новым игроком. Маркер и прежний режим
 * лежат в persisted NBT, поэтому рестарт во время боя не оставит человека spectator навсегда.</p>
 */
final class MatchSpectatorService {

    private static final String MANAGED_KEY = "pjm_match_elimination_spectator";
    private static final String PREVIOUS_MODE_KEY = "pjm_match_previous_game_mode";

    /** Респавн из LivingDeathEvent небезопасен, поэтому погибших обрабатывает следующий тик. */
    private static final Set<UUID> PENDING = new HashSet<>();

    private MatchSpectatorService() {}

    static boolean isManaged(ServerPlayer player) {
        return player != null && persisted(player).getBoolean(MANAGED_KEY);
    }

    /** Переводит всех доступных онлайн-бойцов стороны; погибших ставит в безопасную очередь. */
    static void enterTeam(MinecraftServer server, MatchSavedData data, String teamId) {
        if (server == null || data.phase() != MatchPhase.BATTLE) return;
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            if (!teamId.equals(Teams.resolvePlayerTeamId(player))) continue;
            reconcile(player, true, data.phase(), true);
        }
    }

    /** Доводит до spectator игрока, который был мёртв в момент выбывания команды. */
    static void onServerTick(MinecraftServer server, MatchSavedData data) {
        if (PENDING.isEmpty()) return;
        for (UUID playerId : List.copyOf(PENDING)) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player == null) continue;
            String team = Teams.resolvePlayerTeamId(player);
            boolean eligible = data.phase() == MatchPhase.BATTLE
                    && team != null && data.isEliminated(team);
            if (!eligible) {
                PENDING.remove(playerId);
                continue;
            }

            ServerPlayer current = player.isDeadOrDying()
                    ? DeploymentService.respawnNow(player) : player;
            PENDING.remove(playerId);
            enterAlive(current, true);
        }
    }

    /** Сбрасывает отложенные переходы, если матчи выключили до безопасного тика. */
    static void clearPending() {
        PENDING.clear();
    }

    /**
     * Сводит реальный режим игрока с состоянием матча. {@code true} означает, что игроком
     * сейчас владеет spectator-lifecycle и остальные match-телепорты в этом тике не нужны.
     */
    static boolean reconcile(ServerPlayer player, boolean matchEnabled, MatchPhase phase,
                             boolean teamEliminated) {
        if (player == null || player.isRemoved()) return false;

        boolean managed = isManaged(player);
        if (MatchLifecycleRules.shouldRestoreEliminationSpectator(
                matchEnabled, phase, teamEliminated, managed)) {
            restore(player);
            return false;
        }

        if (managed) {
            if (!player.isSpectator()) player.setGameMode(GameType.SPECTATOR);
            return true;
        }

        if (!MatchLifecycleRules.shouldEnterEliminationSpectator(
                phase, teamEliminated, player.isCreative(), player.isSpectator(), false)) {
            return false;
        }
        if (player.isDeadOrDying()) {
            PENDING.add(player.getUUID());
            return true;
        }
        enterAlive(player, player.level().dimension() == PjmDimensions.LOBBY);
        return true;
    }

    private static void enterAlive(ServerPlayer player, boolean moveToBattlefield) {
        MinecraftServer server = player.getServer();
        if (server == null || player.isRemoved() || isManaged(player)) return;

        if (moveToBattlefield && !BaseZoneManager.teleportToOwnBase(server, player)) {
            LobbyService.returnToOverworld(player);
        }

        CompoundTag persisted = persisted(player);
        persisted.putBoolean(MANAGED_KEY, true);
        persisted.putInt(PREVIOUS_MODE_KEY, player.gameMode.getGameModeForPlayer().getId());
        savePersisted(player, persisted);

        // sendToLobby мог оставить обычную invulnerable-метку; spectator защищён своим режимом.
        player.setInvulnerable(false);
        player.setGameMode(GameType.SPECTATOR);
        player.displayClientMessage(Component.translatable(
                "gui.pjmbasemod.match.eliminated_spectator"), true);
    }

    private static void restore(ServerPlayer player) {
        CompoundTag persisted = persisted(player);
        GameType previous = GameType.byId(persisted.getInt(PREVIOUS_MODE_KEY));
        // Повреждённый/старый тег не должен закрепить служебного наблюдателя навсегда.
        if (previous == GameType.SPECTATOR) previous = GameType.SURVIVAL;
        persisted.remove(MANAGED_KEY);
        persisted.remove(PREVIOUS_MODE_KEY);
        savePersisted(player, persisted);

        player.setInvulnerable(false);
        player.setGameMode(previous);
    }

    private static CompoundTag persisted(ServerPlayer player) {
        return player.getPersistentData().getCompound(ServerPlayer.PERSISTED_NBT_TAG);
    }

    private static void savePersisted(ServerPlayer player, CompoundTag persisted) {
        player.getPersistentData().put(ServerPlayer.PERSISTED_NBT_TAG, persisted);
    }
}
