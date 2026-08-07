package ru.liko.pjmbasemod.common.wipe;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.GameProfileCache;
import net.minecraft.world.scores.PlayerTeam;
import ru.liko.pjmbasemod.common.faction.FactionCommanderSavedData;
import ru.liko.pjmbasemod.common.faction.FactionCommanderService;
import ru.liko.pjmbasemod.common.faction.FactionMenuService;
import ru.liko.pjmbasemod.common.faction.FactionOrderManager;
import ru.liko.pjmbasemod.common.faction.FactionOrderSavedData;
import ru.liko.pjmbasemod.common.faction.FactionSelectionSavedData;
import ru.liko.pjmbasemod.common.fleet.VehicleFleetSavedData;
import ru.liko.pjmbasemod.common.garage.GarageSavedData;
import ru.liko.pjmbasemod.common.rank.RankSavedData;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.role.RoleSavedData;
import ru.liko.pjmbasemod.common.role.RoleService;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Оркестратор сброса поля боя между раундами матча ({@link #resetForRound}) и точечного
 * сброса званий админскими командами. Сезонного вайпа больше нет: его заменили раундовые
 * матчи, и ранги с XP раунд переживают. Админ-разметку (зоны базы,
 * терминалы, скины, баны) не трогает ни один из методов.
 */
public final class WipeService {

    private WipeService() {}

    /** Сброс званий (XP) у всех игроков. */
    public static void wipeRanks(MinecraftServer server) {
        RankSavedData data = RankSavedData.get(server);
        // Снимок нужен до очистки: иначе после clearAll() узнать, кого затронул сброс,
        // уже неоткуда — а без пометки бэкенд бессрочно останется с довайповыми значениями,
        // особенно для офлайн-игроков, у которых XP больше никогда не изменится.
        Set<UUID> affected = data.playerIds();
        data.clearAll();
        affected.forEach(ru.liko.pjmbasemod.common.backend.BackendClient::markDirty);
        resyncAll(server);
    }

    /** Сброс званий (XP) у указанного набора игроков (членов команды). */
    public static void wipeRanksForTeam(MinecraftServer server, Set<UUID> members) {
        RankSavedData.get(server).clearPlayers(members);
        members.forEach(ru.liko.pjmbasemod.common.backend.BackendClient::markDirty);
        resyncAll(server);
    }

    /**
     * Сброс поля боя между раундами. Ранги и XP НЕ трогаются: прогресс игрока
     * персистентен и раунды переживает — этим сброс раунда отличается от вайпа сезона.
     * Админ-разметка (зоны, терминалы, скины, баны) сохраняется.
     */
    public static void resetForRound(MinecraftServer server) {
        GarageSavedData.get(server).clearVehicles();
        VehicleFleetSavedData.get(server).clearAll();
        FactionSelectionSavedData.get(server).clearAll();
        FactionCommanderSavedData.get(server).clearAll();
        // Новый раунд начинается с чистого листа: активное голосование отменяется,
        // кулдауны переизбрания обнуляются.
        FactionCommanderSavedData.get(server).clearReapplyCooldowns();
        ru.liko.pjmbasemod.common.faction.CommanderElection.clearAll();
        FactionOrderSavedData.get(server).clearAll();
        RoleSavedData.get(server).clearAll();
        ru.liko.pjmbasemod.common.squad.SquadManager.clearAll(server);
        ru.liko.pjmbasemod.common.mapmarker.MapMarkerManager.clearAll(server);
        ru.liko.pjmbasemod.common.missile.MissileStrikeManager.clearAll(server);
        resyncAll(server);
    }

    /**
     * Резолв UUID членов scoreboard-команды: онлайн — напрямую, офлайн — через
     * кэш профилей сервера. Имена, которых нет в кэше, молча пропускаются
     * (вызывающий может сравнить размеры и сообщить о пропущенных).
     */
    public static Set<UUID> resolveTeamMemberUuids(MinecraftServer server, String teamId) {
        Set<UUID> result = new LinkedHashSet<>();
        PlayerTeam team = server.getScoreboard().getPlayerTeam(teamId);
        if (team == null) return result;
        GameProfileCache cache = server.getProfileCache();
        for (String name : team.getPlayers()) {
            ServerPlayer online = server.getPlayerList().getPlayerByName(name);
            if (online != null) {
                result.add(online.getUUID());
                continue;
            }
            if (cache != null) {
                cache.get(name).ifPresent(profile -> result.add(profile.getId()));
            }
        }
        return result;
    }

    /** Мгновенно обновляет клиентов онлайн-игроков после вайпа — без релога. */
    private static void resyncAll(MinecraftServer server) {
        RankService.syncAll(server);
        RoleService.syncAll(server);
        FactionCommanderService.syncAll(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            FactionOrderManager.syncTo(player);
            FactionMenuService.onPlayerLogin(player);
        }
    }
}
