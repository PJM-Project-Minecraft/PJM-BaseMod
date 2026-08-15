package ru.liko.pjmbasemod.common.session;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Восстанавливает фракцию и точную позицию после краткого переподключения. */
public final class PlayerReconnectService {

    private static final PlayerReconnectTracker LEFT = new PlayerReconnectTracker();
    private static final Map<UUID, PlayerReconnectTracker.Snapshot> PENDING_POSITION = new HashMap<>();

    private PlayerReconnectService() {}

    public static void onLogout(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        // Труп нельзя возвращать на место смерти после ванильного respawn;
        // команду при этом всё равно сохраняем.
        String dimension = player.isDeadOrDying() || player.isRemoved()
                ? "" : player.serverLevel().dimension().location().toString();
        LEFT.remember(player.getUUID(), new PlayerReconnectTracker.Snapshot(
                dimension,
                player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot(),
                Teams.resolvePlayerTeamId(player)));
    }

    /** Команду возвращаем уже на login, до проверки роли и первого выбора фракции. */
    public static void onLogin(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        PlayerReconnectTracker.Snapshot snapshot = LEFT.claim(player.getUUID());
        if (snapshot == null) return;

        String currentTeam = Teams.resolvePlayerTeamId(player);
        if ((currentTeam == null || !Teams.isCombatTeam(currentTeam))
                && Teams.isCombatTeam(snapshot.teamId())) {
            PlayerTeam savedTeam = player.getServer().getScoreboard().getPlayerTeam(snapshot.teamId());
            if (savedTeam != null) {
                player.getServer().getScoreboard().addPlayerToTeam(player.getScoreboardName(), savedTeam);
            }
        }
        if (!snapshot.dimension().isBlank()) PENDING_POSITION.put(player.getUUID(), snapshot);
    }

    /** Междименсионный телепорт делаем на первом живом тике, а не в PlayerLoggedInEvent. */
    public static void onPlayerTick(ServerPlayer player) {
        if (player == null || player.getServer() == null || player.isDeadOrDying() || player.isRemoved()) return;
        PlayerReconnectTracker.Snapshot snapshot = PENDING_POSITION.remove(player.getUUID());
        if (snapshot == null) return;
        ResourceLocation id = ResourceLocation.tryParse(snapshot.dimension());
        if (id == null) return;
        ServerLevel level = player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) return;
        player.teleportTo(level, snapshot.x(), snapshot.y(), snapshot.z(), snapshot.yaw(), snapshot.pitch());
    }

    /** Кик или другое явное снятие фракции не должно откатываться старым logout-снимком. */
    public static void forget(UUID playerId) {
        LEFT.forget(playerId);
        PENDING_POSITION.remove(playerId);
    }

    /** Новый раунд или остановка сервера делают снимки прошлой сессии недействительными. */
    public static void clear() {
        LEFT.clear();
        PENDING_POSITION.clear();
    }
}
