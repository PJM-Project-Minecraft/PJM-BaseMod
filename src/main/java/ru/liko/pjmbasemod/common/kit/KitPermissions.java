package ru.liko.pjmbasemod.common.kit;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.permission.PermissionReady;

/**
 * Ноды прав системы китов.
 *
 * <ul>
 *   <li>{@code pjmbasemod.kit.admin} — редактор китов (по умолчанию OP&nbsp;2).</li>
 * </ul>
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class KitPermissions {

    public static final PermissionNode<Boolean> ADMIN = new PermissionNode<>(
            Pjmbasemod.MODID, "kit.admin", PermissionTypes.BOOLEAN,
            (player, uuid, ctx) -> player != null && player.hasPermissions(2));

    private KitPermissions() {}

    @SubscribeEvent
    public static void onGatherNodes(PermissionGatherEvent.Nodes event) {
        event.addNodes(ADMIN);
    }

    public static boolean can(ServerPlayer player, PermissionNode<Boolean> node) {
        if (player == null) return false;
        // До PlayerLoggedInEvent capability LuckPerms ещё не инициализирована — откат к дефолту ноды.
        if (!PermissionReady.isReady(player)) {
            return Boolean.TRUE.equals(node.getDefaultResolver().resolve(player, player.getUUID()));
        }
        return Boolean.TRUE.equals(PermissionAPI.getPermission(player, node));
    }
}
