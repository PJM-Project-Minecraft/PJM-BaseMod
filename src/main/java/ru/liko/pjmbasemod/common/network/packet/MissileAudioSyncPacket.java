package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.UUID;

/**
 * S→C: удалённый трек летящей ракеты — позиция + профиль модели. Шлётся всем игрокам
 * измерения независимо от entity-трекинга, поэтому ракету и слышно, и видно вне прогруза.
 * Два потребителя на клиенте: {@code MissileSoundController} (звук) и
 * {@code DistantMissileRenderer} (дальний призрак поверх LOD-террейна Voxy).
 * {@code entityId} — сетевой id настоящей сущности: по нему клиент отсекает призрака,
 * когда ракета уже в ванильном трекинге. {@code active=false} — полёт закончился.
 */
public record MissileAudioSyncPacket(UUID missileId, int entityId, String profileId,
                                     boolean ballistic, boolean active,
                                     double x, double y, double z)
        implements CustomPacketPayload {

    public static final Type<MissileAudioSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "missile_audio_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MissileAudioSyncPacket> STREAM_CODEC =
            StreamCodec.of(MissileAudioSyncPacket::write, MissileAudioSyncPacket::read);

    private static void write(RegistryFriendlyByteBuf buf, MissileAudioSyncPacket packet) {
        buf.writeUUID(packet.missileId);
        buf.writeVarInt(packet.entityId);
        buf.writeUtf(packet.profileId, 64);
        buf.writeBoolean(packet.ballistic);
        buf.writeBoolean(packet.active);
        buf.writeDouble(packet.x);
        buf.writeDouble(packet.y);
        buf.writeDouble(packet.z);
    }

    private static MissileAudioSyncPacket read(RegistryFriendlyByteBuf buf) {
        return new MissileAudioSyncPacket(buf.readUUID(), buf.readVarInt(), buf.readUtf(64),
                buf.readBoolean(), buf.readBoolean(),
                buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
