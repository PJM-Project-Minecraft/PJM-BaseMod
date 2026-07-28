package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * S→C: выносливость игрока в процентах + флаг истощения. Шлётся только при изменении.
 * {@code blockJump} — копия конфига: истощённому клиент гасит и прыжок, не только спринт.
 */
public record StaminaSyncPacket(int percent, boolean exhausted, boolean blockJump) implements CustomPacketPayload {

    public static final Type<StaminaSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "stamina_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StaminaSyncPacket> STREAM_CODEC =
            StreamCodec.of(StaminaSyncPacket::write, StaminaSyncPacket::read);

    private static void write(RegistryFriendlyByteBuf buf, StaminaSyncPacket p) {
        buf.writeVarInt(p.percent);
        buf.writeBoolean(p.exhausted);
        buf.writeBoolean(p.blockJump);
    }

    private static StaminaSyncPacket read(RegistryFriendlyByteBuf buf) {
        return new StaminaSyncPacket(buf.readVarInt(), buf.readBoolean(), buf.readBoolean());
    }

    /** Выносливость выключена/не тратится — полная шкала, HUD прячется. */
    public static StaminaSyncPacket full() {
        return new StaminaSyncPacket(100, false, false);
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
