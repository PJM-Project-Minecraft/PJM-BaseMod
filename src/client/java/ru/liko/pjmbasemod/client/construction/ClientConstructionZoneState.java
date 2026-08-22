package ru.liko.pjmbasemod.client.construction;

import ru.liko.pjmbasemod.common.network.packet.ConstructionZoneSyncPacket;

import javax.annotation.Nullable;
import java.util.List;

/** Клиентский полный снимок строительных зон своей фракции. */
public final class ClientConstructionZoneState {

    private static volatile List<ConstructionZoneSyncPacket.Entry> zones = List.of();

    private ClientConstructionZoneState() {}

    public static void update(ConstructionZoneSyncPacket packet) {
        zones = packet == null ? List.of() : List.copyOf(packet.zones());
    }

    public static void reset() {
        zones = List.of();
    }

    public static List<ConstructionZoneSyncPacket.Entry> zones() {
        return zones;
    }

    @Nullable
    public static ConstructionZoneSyncPacket.Entry forSquad(int squadId, String dimension) {
        for (ConstructionZoneSyncPacket.Entry zone : zones) {
            if (zone.squadId() == squadId && zone.dimension().equals(dimension)) return zone;
        }
        return null;
    }
}
