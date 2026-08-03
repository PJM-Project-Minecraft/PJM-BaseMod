package ru.liko.pjmbasemod.client.maptrack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.Util;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.common.network.packet.MapTrackSyncPacket;

/**
 * Клиентское зеркало тиммейтов и техники фракции (слой карты). Сервер шлёт снимок раз в
 * секунду, поэтому позиции интерполируются между двумя последними снимками — иначе точки
 * прыгают раз в секунду. Ключ интерполяции: ник у людей, UUID сущности у техники.
 */
public final class ClientMapTrackState {

    /** Интервал серверного синка; за это же время докатываем точку до новой позиции. */
    private static final float LERP_MS = 1000f;

    private static volatile Snapshot snapshot = new Snapshot(List.of(), List.of(), Map.of(), Map.of(), 0L);

    private record Snapshot(List<MapTrackSyncPacket.Mate> mates,
                            List<MapTrackSyncPacket.Vehicle> vehicles,
                            Map<String, double[]> mateFrom,
                            Map<UUID, double[]> vehicleFrom,
                            long at) {}

    private ClientMapTrackState() {}

    public static List<MapTrackSyncPacket.Mate> mates() {
        return snapshot.mates;
    }

    public static List<MapTrackSyncPacket.Vehicle> vehicles() {
        return snapshot.vehicles;
    }

    public static void update(MapTrackSyncPacket packet) {
        Snapshot old = snapshot;
        // Стартовая точка новой интерполяции — там, где объект нарисован ПРЯМО СЕЙЧАС
        // по прошлому снимку; для новичков в списке — сразу конечная позиция.
        Map<String, double[]> renderedMates = new HashMap<>();
        for (MapTrackSyncPacket.Mate m : old.mates) {
            renderedMates.put(m.name(), lerp(old.mateFrom.get(m.name()), m.x(), m.z(), old.at));
        }
        Map<UUID, double[]> renderedVehicles = new HashMap<>();
        for (MapTrackSyncPacket.Vehicle v : old.vehicles) {
            renderedVehicles.put(v.id(), lerp(old.vehicleFrom.get(v.id()), v.x(), v.z(), old.at));
        }
        Map<String, double[]> mateFrom = new HashMap<>();
        for (MapTrackSyncPacket.Mate m : packet.mates()) {
            double[] from = renderedMates.get(m.name());
            if (from != null) mateFrom.put(m.name(), from);
        }
        Map<UUID, double[]> vehicleFrom = new HashMap<>();
        for (MapTrackSyncPacket.Vehicle v : packet.vehicles()) {
            double[] from = renderedVehicles.get(v.id());
            if (from != null) vehicleFrom.put(v.id(), from);
        }
        snapshot = new Snapshot(List.copyOf(packet.mates()), List.copyOf(packet.vehicles()),
                mateFrom, vehicleFrom, Util.getMillis());
    }

    public static void reset() {
        snapshot = new Snapshot(List.of(), List.of(), Map.of(), Map.of(), 0L);
    }

    /** Позиция тиммейта {x, z} с интерполяцией между снимками. */
    public static double[] matePos(MapTrackSyncPacket.Mate mate) {
        Snapshot s = snapshot;
        return lerp(s.mateFrom.get(mate.name()), mate.x(), mate.z(), s.at);
    }

    /** Позиция техники {x, z} с интерполяцией между снимками. */
    public static double[] vehiclePos(MapTrackSyncPacket.Vehicle vehicle) {
        Snapshot s = snapshot;
        return lerp(s.vehicleFrom.get(vehicle.id()), vehicle.x(), vehicle.z(), s.at);
    }

    private static double[] lerp(double[] from, int x, int z, long at) {
        double tx = x + 0.5, tz = z + 0.5;
        if (from == null || at == 0L) return new double[]{tx, tz};
        float t = Mth.clamp((Util.getMillis() - at) / LERP_MS, 0f, 1f);
        return new double[]{Mth.lerp(t, from[0], tx), Mth.lerp(t, from[1], tz)};
    }
}
