package ru.liko.pjmbasemod.common.network.packet;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * S→C: живые тиммейты и техника своей фракции для полноэкранной карты. Полный список —
 * пришедший пакет целиком заменяет клиентское состояние. Приватность гарантирует сервер:
 * пакет уходит только своей команде.
 */
public record MapTrackSyncPacket(List<Mate> mates, List<Vehicle> vehicles) implements CustomPacketPayload {

    /**
     * @param yaw направление взгляда — клиент поворачивает иконку.
     * @param squadId id отряда или -1; клиент подсвечивает свой отряд.
     */
    public record Mate(String name, int x, int z, float yaw, String dimension, int squadId) {}

    /** @param id UUID сущности — ключ интерполяции на клиенте. */
    public record Vehicle(UUID id, String name, int x, int z, String dimension) {}

    public static final Type<MapTrackSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "map_track_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MapTrackSyncPacket> STREAM_CODEC =
            StreamCodec.of(MapTrackSyncPacket::write, MapTrackSyncPacket::read);

    private static void write(RegistryFriendlyByteBuf buf, MapTrackSyncPacket p) {
        buf.writeVarInt(p.mates.size());
        for (Mate m : p.mates) {
            buf.writeUtf(m.name);
            buf.writeVarInt(m.x);
            buf.writeVarInt(m.z);
            buf.writeFloat(m.yaw);
            buf.writeUtf(m.dimension);
            buf.writeVarInt(m.squadId);
        }
        buf.writeVarInt(p.vehicles.size());
        for (Vehicle v : p.vehicles) {
            buf.writeUUID(v.id);
            buf.writeUtf(v.name);
            buf.writeVarInt(v.x);
            buf.writeVarInt(v.z);
            buf.writeUtf(v.dimension);
        }
    }

    private static MapTrackSyncPacket read(RegistryFriendlyByteBuf buf) {
        int mateCount = buf.readVarInt();
        List<Mate> mates = new ArrayList<>(mateCount);
        for (int i = 0; i < mateCount; i++) {
            mates.add(new Mate(buf.readUtf(), buf.readVarInt(), buf.readVarInt(),
                    buf.readFloat(), buf.readUtf(), buf.readVarInt()));
        }
        int vehicleCount = buf.readVarInt();
        List<Vehicle> vehicles = new ArrayList<>(vehicleCount);
        for (int i = 0; i < vehicleCount; i++) {
            vehicles.add(new Vehicle(buf.readUUID(), buf.readUtf(),
                    buf.readVarInt(), buf.readVarInt(), buf.readUtf()));
        }
        return new MapTrackSyncPacket(List.copyOf(mates), List.copyOf(vehicles));
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
