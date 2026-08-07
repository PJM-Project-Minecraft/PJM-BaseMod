package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.faction.FactionCommanderService;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record FactionCommanderSyncPacket(
        UUID playerId,
        boolean active,
        boolean canCommand,
        String teamId,
        String teamName,
        int teamColor,
        String roleShortName,
        String roleDisplayName,
        /** Ник действующего командира своей фракции; пусто — поста никто не занимает. */
        String commanderName,
        /** Кандидаты идущих выборов в порядке подачи заявок; пусто — выборы не идут. */
        List<String> candidates,
        /** Сколько секунд осталось окну голосования; 0 — окна нет. */
        int voteSecondsLeft,
        /** Сколько минут получателю ещё нельзя заявляться после снятия голосованием; 0 — можно. */
        int reapplyCooldownMinutes
) implements CustomPacketPayload {

    public static final Type<FactionCommanderSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "faction_commander_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FactionCommanderSyncPacket> STREAM_CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeUUID(packet.playerId());
                buf.writeBoolean(packet.active());
                buf.writeBoolean(packet.canCommand());
                buf.writeUtf(packet.teamId());
                buf.writeUtf(packet.teamName());
                buf.writeVarInt(packet.teamColor());
                buf.writeUtf(packet.roleShortName());
                buf.writeUtf(packet.roleDisplayName());
                buf.writeUtf(packet.commanderName());
                buf.writeVarInt(packet.candidates().size());
                for (String candidate : packet.candidates()) buf.writeUtf(candidate);
                buf.writeVarInt(packet.voteSecondsLeft());
                buf.writeVarInt(packet.reapplyCooldownMinutes());
            },
            buf -> {
                UUID playerId = buf.readUUID();
                boolean active = buf.readBoolean();
                boolean canCommand = buf.readBoolean();
                String teamId = buf.readUtf();
                String teamName = buf.readUtf();
                int teamColor = buf.readVarInt();
                String roleShortName = buf.readUtf();
                String roleDisplayName = buf.readUtf();
                String commanderName = buf.readUtf();
                int count = buf.readVarInt();
                List<String> candidates = new ArrayList<>(count);
                for (int i = 0; i < count; i++) candidates.add(buf.readUtf());
                return new FactionCommanderSyncPacket(playerId, active, canCommand, teamId, teamName,
                        teamColor, roleShortName, roleDisplayName, commanderName,
                        List.copyOf(candidates), buf.readVarInt(), buf.readVarInt());
            }
    );

    public static FactionCommanderSyncPacket from(ServerPlayer player, @Nullable String teamId, boolean canCommand,
                                                  String commanderName, List<String> candidates, int voteSecondsLeft,
                                                  int reapplyCooldownMinutes) {
        boolean active = teamId != null && !teamId.isBlank();
        String team = active ? teamId : "";
        return new FactionCommanderSyncPacket(
                player.getUUID(),
                active,
                canCommand,
                team,
                active ? Teams.displayName(player.getServer(), team) : "",
                active ? Teams.color(player.getServer(), team) : FactionCommanderService.ROLE_COLOR,
                FactionCommanderService.ROLE_SHORT_NAME,
                FactionCommanderService.ROLE_DISPLAY_NAME,
                commanderName,
                List.copyOf(candidates),
                voteSecondsLeft,
                reapplyCooldownMinutes
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
