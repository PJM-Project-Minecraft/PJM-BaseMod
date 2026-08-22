package ru.liko.pjmbasemod.common.visual;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.WarVisualSyncPacket;

/** Серверный фасад глобальной настройки: персистентность, изменение и синхронизация. */
public final class WarVisualManager {

    private WarVisualManager() {}

    public static boolean enabled(MinecraftServer server) {
        return WarVisualSavedData.get(server).enabled();
    }

    /** @return {@code true}, если состояние изменилось и было разослано игрокам. */
    public static boolean setEnabled(MinecraftServer server, boolean enabled) {
        WarVisualSavedData data = WarVisualSavedData.get(server);
        if (!data.setEnabled(enabled)) return false;
        syncAll(server);
        return true;
    }

    public static void sync(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        PjmNetworking.sendToPlayer(player, new WarVisualSyncPacket(enabled(server)));
    }

    public static void syncAll(MinecraftServer server) {
        PjmNetworking.sendToAll(server, new WarVisualSyncPacket(enabled(server)));
    }
}
