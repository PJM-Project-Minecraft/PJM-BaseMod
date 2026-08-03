package ru.liko.pjmbasemod.common.maptrack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier;
import ru.liko.pjmbasemod.common.fleet.FleetRecord;
import ru.liko.pjmbasemod.common.fleet.VehicleFleetSavedData;
import ru.liko.pjmbasemod.common.garage.VehicleDefinition;
import ru.liko.pjmbasemod.common.garage.VehicleRegistry;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.MapTrackSyncPacket;
import ru.liko.pjmbasemod.common.squad.Squad;
import ru.liko.pjmbasemod.common.squad.SquadManager;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.vanish.VanishService;

/**
 * Живые тиммейты и техника фракции на полноэкранной карте: раз в секунду каждой боевой
 * команде уходит её собственный снимок ({@link MapTrackSyncPacket}). Чужой команде пакет
 * не отправляется вовсе — приватность обеспечивается сервером, а не клиентом.
 *
 * <p>Своих реестров класс не заводит: люди берутся из scoreboard-команды, техника — из
 * реестра флота ({@link VehicleFleetSavedData}), который и так реконсилится с миром.</p>
 */
public final class MapTrackService {

    private static final int INTERVAL_TICKS = 20;

    private static int tickCounter = 0;

    private MapTrackService() {}

    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        if (++tickCounter < INTERVAL_TICKS) return;
        tickCounter = 0;

        Map<String, List<ServerPlayer>> byTeam = new LinkedHashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            String team = Teams.resolvePlayerTeamId(p);
            if (team == null || team.isBlank()) continue;
            byTeam.computeIfAbsent(team, k -> new ArrayList<>()).add(p);
        }
        if (byTeam.isEmpty()) return;

        VehicleFleetSavedData fleet = VehicleFleetSavedData.get(server);
        for (Map.Entry<String, List<ServerPlayer>> e : byTeam.entrySet()) {
            PjmNetworking.sendToTeam(server, e.getKey(),
                    new MapTrackSyncPacket(mates(e.getValue()), vehicles(server, fleet, e.getKey(), e.getValue())));
        }
    }

    /** Онлайн-состав команды; себя клиент отфильтрует сам — у него есть собственный маркер. */
    private static List<MapTrackSyncPacket.Mate> mates(List<ServerPlayer> teamPlayers) {
        List<MapTrackSyncPacket.Mate> out = new ArrayList<>(teamPlayers.size());
        for (ServerPlayer p : teamPlayers) {
            if (p.isSpectator() || VanishService.isVanished(p)) continue;
            Squad squad = SquadManager.squadOf(p);
            out.add(new MapTrackSyncPacket.Mate(p.getGameProfile().getName(),
                    p.blockPosition().getX(), p.blockPosition().getZ(), p.getYRot(),
                    p.level().dimension().location().toString(),
                    squad == null ? -1 : squad.id()));
        }
        return out;
    }

    /**
     * Техника команды: записи флота (в т.ч. брошенная и в выгруженных чанках — по последней
     * известной позиции) плюс та, в которой прямо сейчас сидит тиммейт. Второе нужно, когда
     * учёт флота выключен конфигом или техника появилась не из гаража.
     */
    private static List<MapTrackSyncPacket.Vehicle> vehicles(MinecraftServer server,
                                                             VehicleFleetSavedData fleet,
                                                             String teamId,
                                                             List<ServerPlayer> teamPlayers) {
        List<MapTrackSyncPacket.Vehicle> out = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (FleetRecord r : fleet.all()) {
            if (!teamId.equals(Teams.normalize(r.teamId))) continue;
            ServerLevel level = server.getLevel(r.dimension);
            Entity entity = level == null ? null : level.getEntity(r.entityId);
            BlockPos pos = entity != null ? entity.blockPosition() : r.lastPos;
            if (!seen.add(r.entityId)) continue;
            out.add(new MapTrackSyncPacket.Vehicle(r.entityId, displayName(r),
                    pos.getX(), pos.getZ(), r.dimension.location().toString()));
        }
        for (ServerPlayer p : teamPlayers) {
            Entity vehicle = p.getRootVehicle();
            if (vehicle == p || !SbwVehicleClassifier.isVehicleEntity(vehicle)) continue;
            if (!seen.add(vehicle.getUUID())) continue;
            out.add(new MapTrackSyncPacket.Vehicle(vehicle.getUUID(),
                    vehicle.getType().getDescription().getString(),
                    vehicle.blockPosition().getX(), vehicle.blockPosition().getZ(),
                    vehicle.level().dimension().location().toString()));
        }
        return out;
    }

    private static String displayName(FleetRecord record) {
        VehicleDefinition def = VehicleRegistry.get().get(record.defId);
        return def != null ? def.displayName() : record.defId;
    }
}
