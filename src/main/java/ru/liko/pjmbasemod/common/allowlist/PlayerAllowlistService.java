package ru.liko.pjmbasemod.common.allowlist;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/** Серверный gate и немедленное применение удаления из allowlist. */
public final class PlayerAllowlistService {

    private PlayerAllowlistService() {
    }

    public static boolean isAllowed(MinecraftServer server, GameProfile profile) {
        return server != null && profile != null
                && PlayerAllowlistSavedData.get(server).isAllowed(server.isDedicatedServer(), profile.getId());
    }

    public static boolean remove(MinecraftServer server, UUID playerId) {
        if (server == null || playerId == null || !PlayerAllowlistSavedData.get(server).remove(playerId)) {
            return false;
        }
        ServerPlayer online = server.getPlayerList().getPlayer(playerId);
        if (online != null) online.connection.disconnect(PlayerAllowlistMessages.rejection());
        return true;
    }
}
