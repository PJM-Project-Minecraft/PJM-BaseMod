package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.List;

/**
 * S→C: снимок матча для HUD. {@code secondsLeft} — остаток текущей фазы, клиент
 * досчитывает его локально от момента получения (как приказ фракции).
 */
public record MatchSyncPacket(
        boolean active,
        String phase,
        int secondsLeft,
        List<TeamLine> teams
) implements CustomPacketPayload {

    /** Строка счёта одной фракции. */
    public record TeamLine(String displayName, int color, int tickets, int points, boolean eliminated) {}

    public static final Type<MatchSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "match_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MatchSyncPacket> STREAM_CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeBoolean(packet.active());
                buf.writeUtf(packet.phase());
                buf.writeInt(packet.secondsLeft());
                buf.writeVarInt(packet.teams().size());
                for (TeamLine line : packet.teams()) {
                    buf.writeUtf(line.displayName());
                    buf.writeVarInt(line.color());
                    buf.writeVarInt(line.tickets());
                    buf.writeVarInt(line.points());
                    buf.writeBoolean(line.eliminated());
                }
            },
            buf -> {
                boolean active = buf.readBoolean();
                String phase = buf.readUtf();
                int secondsLeft = buf.readInt();
                int count = buf.readVarInt();
                List<TeamLine> teams = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    teams.add(new TeamLine(buf.readUtf(), buf.readVarInt(),
                            buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
                }
                return new MatchSyncPacket(active, phase, secondsLeft, List.copyOf(teams));
            }
    );

    public static MatchSyncPacket empty() {
        return new MatchSyncPacket(false, "LOBBY", 0, List.of());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
