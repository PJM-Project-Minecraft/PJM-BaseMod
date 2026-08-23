package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** S→C: полный список разрешённых маркеров; пакет целиком заменяет client state. */
public record KnockdownMarkerPacket(List<Marker> markers) implements CustomPacketPayload {
    private static final int MAX_MARKERS = 128;
    public enum Phase { CALLED, REVIVING }
    public record Marker(UUID bodyId, int entityId, String patientName, String dimension,
                         double x, double y, double z, int remainingTicks,
                         Phase phase, float reviveProgress) {}

    public KnockdownMarkerPacket {
        markers = markers == null ? List.of() : List.copyOf(markers);
        if (markers.size() > MAX_MARKERS) throw new IllegalArgumentException("too many markers");
    }

    public static final Type<KnockdownMarkerPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "knockdown_markers"));
    public static final StreamCodec<RegistryFriendlyByteBuf, KnockdownMarkerPacket> STREAM_CODEC =
            StreamCodec.of(KnockdownMarkerPacket::write, KnockdownMarkerPacket::read);

    private static void write(RegistryFriendlyByteBuf buf, KnockdownMarkerPacket packet) {
        buf.writeVarInt(packet.markers.size());
        for (Marker marker : packet.markers) {
            buf.writeUUID(marker.bodyId);
            buf.writeVarInt(marker.entityId);
            buf.writeUtf(marker.patientName, 64);
            buf.writeUtf(marker.dimension, 128);
            buf.writeDouble(marker.x);
            buf.writeDouble(marker.y);
            buf.writeDouble(marker.z);
            buf.writeVarInt(Math.max(0, marker.remainingTicks));
            buf.writeByte(marker.phase.ordinal());
            buf.writeFloat(marker.reviveProgress);
        }
    }

    private static KnockdownMarkerPacket read(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_MARKERS) throw new IllegalArgumentException("invalid marker count");
        List<Marker> markers = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            markers.add(new Marker(buf.readUUID(), buf.readVarInt(), buf.readUtf(64), buf.readUtf(128),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readVarInt(),
                    Phase.values()[Math.min(buf.readUnsignedByte(), Phase.values().length - 1)],
                    buf.readFloat()));
        }
        return new KnockdownMarkerPacket(markers);
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
