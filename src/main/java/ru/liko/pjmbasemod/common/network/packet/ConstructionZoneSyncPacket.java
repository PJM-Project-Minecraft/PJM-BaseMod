package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** S→C: полный снимок зон ралли своей фракции. */
public record ConstructionZoneSyncPacket(List<Entry> zones) implements CustomPacketPayload {

    public record Entry(UUID anchorId, int squadId, String dimension,
                        double x, double y, double z, float radius, int color) {}

    public static final Type<ConstructionZoneSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "construction_zone_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ConstructionZoneSyncPacket> STREAM_CODEC =
            StreamCodec.of(ConstructionZoneSyncPacket::write, ConstructionZoneSyncPacket::read);

    private static void write(RegistryFriendlyByteBuf buffer, ConstructionZoneSyncPacket packet) {
        buffer.writeVarInt(packet.zones.size());
        for (Entry entry : packet.zones) {
            buffer.writeUUID(entry.anchorId);
            buffer.writeVarInt(entry.squadId);
            buffer.writeUtf(entry.dimension);
            buffer.writeDouble(entry.x);
            buffer.writeDouble(entry.y);
            buffer.writeDouble(entry.z);
            buffer.writeFloat(entry.radius);
            buffer.writeInt(entry.color);
        }
    }

    private static ConstructionZoneSyncPacket read(RegistryFriendlyByteBuf buffer) {
        int size = Math.max(0, Math.min(buffer.readVarInt(), 4096));
        List<Entry> zones = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            zones.add(new Entry(buffer.readUUID(), buffer.readVarInt(), buffer.readUtf(),
                    buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                    buffer.readFloat(), buffer.readInt()));
        }
        return new ConstructionZoneSyncPacket(List.copyOf(zones));
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
