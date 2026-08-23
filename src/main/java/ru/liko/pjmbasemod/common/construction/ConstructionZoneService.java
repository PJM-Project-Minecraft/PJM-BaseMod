package ru.liko.pjmbasemod.common.construction;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.ConstructionZoneSyncPacket;
import ru.liko.pjmbasemod.common.rally.Rally;
import ru.liko.pjmbasemod.common.rally.RallySavedData;
import ru.liko.pjmbasemod.common.squad.Squad;
import ru.liko.pjmbasemod.common.squad.SquadManager;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.ArrayList;
import java.util.List;

/** Производное командное представление строительных зон ралли. */
public final class ConstructionZoneService {

    private ConstructionZoneService() {}

    public static void sendTo(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) return;
        String team = Teams.resolvePlayerTeamId(player);
        List<ConstructionZoneSyncPacket.Entry> zones = new ArrayList<>();
        if (team != null && !team.isBlank() && Config.isRallyEnabled()) {
            int color = Teams.color(server, team);
            float radius = Config.getRallyBuildZoneRadius();
            for (Rally rally : RallySavedData.get(server).all()) {
                if (!team.equalsIgnoreCase(rally.teamId())) continue;
                Vec3 pos = rally.position();
                zones.add(new ConstructionZoneSyncPacket.Entry(rally.id(), rally.squadId(), rally.dimension(),
                        pos.x, pos.y, pos.z, radius, color));
            }
        }
        PjmNetworking.sendToPlayer(player, new ConstructionZoneSyncPacket(List.copyOf(zones)));
    }

    public static void broadcast(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) sendTo(player);
    }

    public static boolean insideOwnSquadZone(ServerPlayer player, Vec3 position) {
        MinecraftServer server = player == null ? null : player.getServer();
        Squad squad = SquadManager.squadOf(player);
        if (server == null || squad == null || position == null) return false;
        String dimension = player.serverLevel().dimension().location().toString();
        Rally rally = RallySavedData.get(server).ofSquad(squad.teamId(), squad.id());
        if (rally == null) return false;
        return ConstructionRules.withinBuildZone(dimension, squad.id(), position.x, position.z,
                rally.dimension(), rally.squadId(), rally.position().x, rally.position().z,
                Config.getRallyBuildZoneRadius());
    }
}
