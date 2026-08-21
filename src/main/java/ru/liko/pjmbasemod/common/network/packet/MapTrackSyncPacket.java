package ru.liko.pjmbasemod.common.network.packet;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.maptrack.MapPlayerMarker;

/**
 * S→C: живые тиммейты и техника своей фракции для полноэкранной карты. Полный список —
 * пришедший пакет целиком заменяет клиентское состояние. Приватность гарантирует сервер:
 * пакет уходит только своей команде.
 */
public record MapTrackSyncPacket(List<Mate> mates, List<Vehicle> vehicles) implements CustomPacketPayload {

    /**
     * @param yaw направление взгляда — клиент поворачивает иконку.
     * @param squadId id отряда или -1; клиент подсвечивает свой отряд.
     * @param marker отдельная иконка обычного игрока, лидера отряда или командира фракции.
     */
    public record Mate(String name, int x, int z, float yaw, String dimension, int squadId,
                       MapPlayerMarker marker) {}

    /**
     * @param id   UUID сущности — ключ интерполяции на клиенте.
     * @param kind чем рисовать метку. Без двоеточия — имя тактического маркера
     *             ({@link #KIND_VEHICLE}, {@link #KIND_DRONE}): клиент подставляет его в
     *             {@code textures/gui/map/marker_<kind>.png} и тинтует цветом фракции.
     *             С двоеточием — id предмета ({@code fpvdrone:mavic_drone}), и рисуется его
     *             инвентарная иконка как есть: борта различаются моделью, а силуэт
     *             квадрокоптера у всех одинаковый и FPV от «Мавика» не отличает.
     *             Строка, а не enum, ровно поэтому — набор бортов живёт в чужом моде.
     */
    public record Vehicle(UUID id, String name, int x, int z, String dimension, String kind) {}

    public static final String KIND_VEHICLE = "vehicle";
    public static final String KIND_DRONE = "drone";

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
            buf.writeByte(m.marker.networkId());
        }
        buf.writeVarInt(p.vehicles.size());
        for (Vehicle v : p.vehicles) {
            buf.writeUUID(v.id);
            buf.writeUtf(v.name);
            buf.writeVarInt(v.x);
            buf.writeVarInt(v.z);
            buf.writeUtf(v.dimension);
            buf.writeUtf(v.kind);
        }
    }

    private static MapTrackSyncPacket read(RegistryFriendlyByteBuf buf) {
        int mateCount = buf.readVarInt();
        List<Mate> mates = new ArrayList<>(mateCount);
        for (int i = 0; i < mateCount; i++) {
            mates.add(new Mate(buf.readUtf(), buf.readVarInt(), buf.readVarInt(),
                    buf.readFloat(), buf.readUtf(), buf.readVarInt(),
                    MapPlayerMarker.byNetworkId(buf.readUnsignedByte())));
        }
        int vehicleCount = buf.readVarInt();
        List<Vehicle> vehicles = new ArrayList<>(vehicleCount);
        for (int i = 0; i < vehicleCount; i++) {
            vehicles.add(new Vehicle(buf.readUUID(), buf.readUtf(),
                    buf.readVarInt(), buf.readVarInt(), buf.readUtf(), buf.readUtf()));
        }
        return new MapTrackSyncPacket(List.copyOf(mates), List.copyOf(vehicles));
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
