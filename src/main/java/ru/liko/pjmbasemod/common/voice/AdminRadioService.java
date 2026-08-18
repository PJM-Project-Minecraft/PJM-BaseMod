package ru.liko.pjmbasemod.common.voice;

import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.AdminRadioSyncPacket;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Временный выбор наблюдаемой радиосети для OP. Доступен из потока Simple Voice Chat. */
public final class AdminRadioService {

    private static final Map<UUID, String> SELECTED = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> KNOWN_ADMIN = new ConcurrentHashMap<>();

    private AdminRadioService() {}

    public static boolean isAdmin(@Nullable ServerPlayer player) {
        return player != null && player.hasPermissions(2);
    }

    @Nullable
    public static String selectedTeam(@Nullable ServerPlayer player) {
        if (!isAdmin(player)) {
            if (player != null) SELECTED.remove(player.getUUID());
            return null;
        }
        String selected = SELECTED.get(player.getUUID());
        return selected != null && Teams.exists(selected) ? selected : null;
    }

    @Nullable
    public static String effectiveTeam(@Nullable ServerPlayer player) {
        String selected = selectedTeam(player);
        return selected != null ? selected : Teams.resolvePlayerTeamId(player);
    }

    public static boolean observes(@Nullable ServerPlayer player, @Nullable String teamId) {
        String selected = selectedTeam(player);
        return selected != null && teamId != null && selected.equalsIgnoreCase(teamId);
    }

    public static void select(ServerPlayer player, String requestedTeam) {
        if (!isAdmin(player)) {
            SELECTED.remove(player.getUUID());
            sync(player);
            return;
        }
        String normalized = Teams.normalize(requestedTeam);
        if (normalized.isBlank()) {
            SELECTED.remove(player.getUUID());
        } else if (Teams.exists(normalized)) {
            SELECTED.put(player.getUUID(), normalized);
        }
        sync(player);
    }

    public static void sync(ServerPlayer player) {
        boolean admin = isAdmin(player);
        KNOWN_ADMIN.put(player.getUUID(), admin);
        List<AdminRadioSyncPacket.TeamEntry> teams = admin ? Teams.all().stream()
                .map(team -> new AdminRadioSyncPacket.TeamEntry(team.id(),
                        Teams.displayName(player.getServer(), team.id()),
                        Teams.color(player.getServer(), team.id())))
                .toList() : List.of();
        String selected = admin ? SELECTED.getOrDefault(player.getUUID(), "") : "";
        PjmNetworking.sendToPlayer(player, new AdminRadioSyncPacket(admin, selected, teams));
    }

    /** Обновляет клиентское меню, если OP был выдан или снят без переподключения. */
    public static void onPlayerTick(ServerPlayer player) {
        if (player.tickCount % 20 != 0) return;
        boolean admin = isAdmin(player);
        Boolean known = KNOWN_ADMIN.get(player.getUUID());
        if (known == null || known != admin) {
            if (!admin) SELECTED.remove(player.getUUID());
            sync(player);
        }
    }

    public static void onLogout(ServerPlayer player) {
        if (player != null) {
            SELECTED.remove(player.getUUID());
            KNOWN_ADMIN.remove(player.getUUID());
        }
    }

    public static void clear() {
        SELECTED.clear();
        KNOWN_ADMIN.clear();
    }
}
