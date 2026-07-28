package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * C→S: действие над сквадом. Один пакет на все операции — сервер сам проверяет права
 * под конкретный {@link Action}.
 */
public record SquadActionPacket(Action action, int squadId, UUID target, boolean flag, String text)
        implements CustomPacketPayload {

    public enum Action {
        CREATE,
        JOIN,
        LEAVE,
        DISBAND,
        INVITE,
        KICK,
        SET_OPEN,
        TRANSFER,
        RENAME
    }

    private static final UUID NO_TARGET = new UUID(0L, 0L);

    public static final Type<SquadActionPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "squad_action"));

    public static final StreamCodec<ByteBuf, SquadActionPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.idMapper(i -> Action.values()[i], Action::ordinal), SquadActionPacket::action,
            ByteBufCodecs.VAR_INT, SquadActionPacket::squadId,
            UUIDUtil.STREAM_CODEC, SquadActionPacket::target,
            ByteBufCodecs.BOOL, SquadActionPacket::flag,
            ByteBufCodecs.stringUtf8(64), SquadActionPacket::text,
            SquadActionPacket::new
    );

    public static SquadActionPacket simple(Action action) {
        return new SquadActionPacket(action, -1, NO_TARGET, false, "");
    }

    public static SquadActionPacket forSquad(Action action, int squadId) {
        return new SquadActionPacket(action, squadId, NO_TARGET, false, "");
    }

    public static SquadActionPacket forTarget(Action action, UUID target) {
        return new SquadActionPacket(action, -1, target == null ? NO_TARGET : target, false, "");
    }

    public static SquadActionPacket setOpen(boolean open) {
        return new SquadActionPacket(Action.SET_OPEN, -1, NO_TARGET, open, "");
    }

    public static SquadActionPacket rename(String name) {
        return new SquadActionPacket(Action.RENAME, -1, NO_TARGET, false, name == null ? "" : name);
    }

    /** UUID цели или null, если действие цели не требует. */
    @Nullable
    public UUID targetOrNull() {
        return NO_TARGET.equals(target) ? null : target;
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
