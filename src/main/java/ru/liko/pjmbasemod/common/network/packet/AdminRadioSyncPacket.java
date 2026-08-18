package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.List;

/** S→C: доступные администратору радиосети и текущий выбор. */
public record AdminRadioSyncPacket(boolean admin, String selectedTeam, List<TeamEntry> teams)
        implements CustomPacketPayload {

    public record TeamEntry(String id, String displayName, int color) {}

    public AdminRadioSyncPacket {
        selectedTeam = selectedTeam == null ? "" : selectedTeam;
        teams = teams == null ? List.of() : List.copyOf(teams);
    }

    public static final Type<AdminRadioSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "admin_radio_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AdminRadioSyncPacket> STREAM_CODEC =
            StreamCodec.of((buf, packet) -> {
                buf.writeBoolean(packet.admin());
                buf.writeUtf(packet.selectedTeam(), 64);
                buf.writeVarInt(packet.teams().size());
                for (TeamEntry team : packet.teams()) {
                    buf.writeUtf(team.id(), 64);
                    buf.writeUtf(team.displayName(), 128);
                    buf.writeInt(team.color());
                }
            }, buf -> {
                boolean admin = buf.readBoolean();
                String selected = buf.readUtf(64);
                int size = Math.min(32, Math.max(0, buf.readVarInt()));
                List<TeamEntry> teams = new ArrayList<>(size);
                for (int i = 0; i < size; i++) {
                    teams.add(new TeamEntry(buf.readUtf(64), buf.readUtf(128), buf.readInt()));
                }
                return new AdminRadioSyncPacket(admin, selected, teams);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
