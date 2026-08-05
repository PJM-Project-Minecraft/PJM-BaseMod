package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.List;
import java.util.UUID;

/**
 * S→C: точки развёртывания, доступные получателю — база, рации, ралли.
 * Пустой список очищает варианты.
 */
public record DeploymentOptionsPacket(List<Entry> entries) implements CustomPacketPayload {

    /**
     * Одна точка развёртывания.
     *
     * @param kind            id из {@code DeploymentKind}
     * @param id              носитель рации или ралли; для базы — нулевой UUID
     * @param label           готовая подпись для UI (ник носителя, позывной отряда)
     * @param pos             координаты точки
     * @param cooldownSeconds секунд до готовности на момент отправки; 0 — доступна
     * @param remainingSpawns остаток возрождений (ралли); −1 — не ограничено
     */
    public record Entry(int kind, UUID id, String label, BlockPos pos,
                        int cooldownSeconds, int remainingSpawns) {
        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Entry::kind,
                UUIDUtil.STREAM_CODEC, Entry::id,
                ByteBufCodecs.STRING_UTF8, Entry::label,
                BlockPos.STREAM_CODEC, Entry::pos,
                ByteBufCodecs.VAR_INT, Entry::cooldownSeconds,
                ByteBufCodecs.VAR_INT, Entry::remainingSpawns,
                Entry::new
        );
    }

    public static final Type<DeploymentOptionsPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "deployment_options"));

    public static final StreamCodec<ByteBuf, DeploymentOptionsPacket> STREAM_CODEC =
            StreamCodec.composite(
                    Entry.STREAM_CODEC.apply(ByteBufCodecs.list()), DeploymentOptionsPacket::entries,
                    DeploymentOptionsPacket::new
            );

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
