package ru.liko.pjmbasemod.common.maptrack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import ru.liko.pjmbasemod.common.compat.PjmDronesCompat;
import ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier;
import ru.liko.pjmbasemod.common.fleet.FleetRecord;
import ru.liko.pjmbasemod.common.fleet.VehicleFleetSavedData;
import ru.liko.pjmbasemod.common.faction.FactionCommanderService;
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
 * реестра флота ({@link VehicleFleetSavedData}), который и так реконсилится с миром, а борта
 * PJM-Drones — прямо из мира ({@link PjmDronesCompat}), потому что реестра у них нет вовсе.</p>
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
        // Борта собираются один раз на всех, а не на каждую фракцию: обход сущностей по
        // измерениям не зависит от команды-получателя, а вот раздаются они по владельцу.
        List<Drone> drones = drones(server);
        for (Map.Entry<String, List<ServerPlayer>> e : byTeam.entrySet()) {
            List<MapTrackSyncPacket.Vehicle> marks =
                    vehicles(server, fleet, e.getKey(), e.getValue());
            marks.addAll(dronesOf(drones, e.getValue()));
            PjmNetworking.sendToTeam(server, e.getKey(),
                    new MapTrackSyncPacket(mates(e.getValue()), List.copyOf(marks)));
        }
    }

    /**
     * Борт PJM-Drones до раздачи по фракциям. Готовой меткой стать ещё не может: подпись —
     * ник пилота, а он известен только там, где борт сопоставлен с составом команды.
     */
    private record Drone(UUID id, int x, int z, ResourceKey<Level> dimension,
                         String kind, UUID owner) {}

    /**
     * Последняя известная позиция каждого борта. PJM-Drones не даёт борту умереть: при уроне
     * здоровье форсится в единицу, и аппарат ложится обломком на месте падения — но вместе с
     * падением отпускается и его тикет чанка. Упавший вдали от игроков обломок оказывается в
     * выгруженном чанке, а обход мира отдаёт только загруженные сущности, и борт молча
     * пропадал с карты ровно в тот момент, когда его положение нужнее всего.
     *
     * <p>ponytail: живёт в памяти, рестарт сервера обломки с карты стирает. Персистить —
     * заводить свой SavedData по образцу {@code VehicleFleetSavedData}; делать это стоит, если
     * обломки начнут переживать перезапуск в реальных раундах.</p>
     */
    private static final Map<UUID, Drone> lastSeen = new LinkedHashMap<>();

    /**
     * Все привязанные к игрокам борта PJM-Drones по всем измерениям. Своего реестра у них нет
     * (борт живёт обычной сущностью и появляется не из гаража), поэтому источник — сам мир,
     * дополненный кэшем {@link #lastSeen} для выгруженных чанков.
     */
    private static List<Drone> drones(MinecraftServer server) {
        if (!PjmDronesCompat.isLoaded()) return List.of();

        Set<UUID> present = new HashSet<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (PjmDronesCompat.DroneMark d : PjmDronesCompat.dronesIn(level)) {
                // Иконка предмета, если тип борта опознан; иначе общая метка дрона.
                String kind = d.iconItem().isBlank()
                        ? MapTrackSyncPacket.KIND_DRONE : d.iconItem();
                Drone drone = new Drone(d.id(), d.x(), d.z(), level.dimension(), kind, d.owner());
                lastSeen.put(drone.id(), drone);
                present.add(drone.id());
            }
        }
        lastSeen.entrySet().removeIf(e -> !present.contains(e.getKey()) && gone(server, e.getValue()));
        return List.copyOf(lastSeen.values());
    }

    /**
     * Исчез ли борт насовсем. Отсутствия в обходе мира мало — оно означает и «подобрали», и
     * «чанк выгрузился». Различает их загруженность чанка последней позиции: чанк загружен, а
     * борта в нём нет — значит его действительно подобрали или он был удалён. Чанк выгружен —
     * борт всё ещё там лежит, и запись держится.
     */
    private static boolean gone(MinecraftServer server, Drone drone) {
        ServerLevel level = server.getLevel(drone.dimension());
        return level != null && level.hasChunk(drone.x() >> 4, drone.z() >> 4);
    }

    /**
     * Борта, чей владелец сейчас в этой команде. Фракция берётся у живого владельца, а не
     * пишется борту при запуске: игрок может сменить сторону (или его снимут с команды сбросом
     * раунда), и борт обязан уехать с карты бывших союзников вместе с ним.
     *
     * <p>Подписью борта служит <b>ник пилота</b>, а не название сущности: у всех бортов оно
     * одинаковое («Дрон»), и такая подпись не отвечала ни на один вопрос, который к карте
     * задают. Что за борт, клиент дописывает сам — названием предмета из {@code kind},
     * локализованным у него, а не у сервера.</p>
     */
    private static List<MapTrackSyncPacket.Vehicle> dronesOf(List<Drone> drones,
                                                             List<ServerPlayer> teamPlayers) {
        if (drones.isEmpty()) return List.of();
        Map<UUID, String> owners = new LinkedHashMap<>(teamPlayers.size());
        for (ServerPlayer p : teamPlayers) owners.put(p.getUUID(), p.getGameProfile().getName());

        List<MapTrackSyncPacket.Vehicle> out = new ArrayList<>();
        for (Drone d : drones) {
            String pilot = owners.get(d.owner());
            if (pilot == null) continue;
            out.add(new MapTrackSyncPacket.Vehicle(d.id(), pilot, d.x(), d.z(),
                    d.dimension().location().toString(), d.kind()));
        }
        return out;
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
                    squad == null ? -1 : squad.id(),
                    MapPlayerMarker.resolve(
                            FactionCommanderService.isActiveCommander(p),
                            squad != null && squad.isLeader(p.getUUID()))));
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
                    pos.getX(), pos.getZ(), r.dimension.location().toString(),
                    MapTrackSyncPacket.KIND_VEHICLE));
        }
        for (ServerPlayer p : teamPlayers) {
            Entity vehicle = p.getRootVehicle();
            if (vehicle == p || !SbwVehicleClassifier.isVehicleEntity(vehicle)) continue;
            if (!seen.add(vehicle.getUUID())) continue;
            out.add(new MapTrackSyncPacket.Vehicle(vehicle.getUUID(),
                    vehicle.getType().getDescription().getString(),
                    vehicle.blockPosition().getX(), vehicle.blockPosition().getZ(),
                    vehicle.level().dimension().location().toString(),
                    MapTrackSyncPacket.KIND_VEHICLE));
        }
        return out;
    }

    private static String displayName(FleetRecord record) {
        VehicleDefinition def = VehicleRegistry.get().get(record.defId);
        return def != null ? def.displayName() : record.defId;
    }
}
