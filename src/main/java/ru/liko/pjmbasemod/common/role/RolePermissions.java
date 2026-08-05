package ru.liko.pjmbasemod.common.role;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.permission.PermissionReady;

import java.util.EnumMap;
import java.util.Map;

@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class RolePermissions {

    public static final PermissionNode<Boolean> ADMIN = boolNode("role.admin",
            (player, uuid, ctx) -> player != null && player.hasPermissions(2));
    private static final Map<CombatRole, PermissionNode<Boolean>> ROLE_UNLOCKS = buildRoleUnlocks();

    private RolePermissions() {}

    private static PermissionNode<Boolean> boolNode(String path, PermissionNode.PermissionResolver<Boolean> resolver) {
        return new PermissionNode<>(Pjmbasemod.MODID, path, PermissionTypes.BOOLEAN, resolver);
    }

    private static Map<CombatRole, PermissionNode<Boolean>> buildRoleUnlocks() {
        Map<CombatRole, PermissionNode<Boolean>> nodes = new EnumMap<>(CombatRole.class);
        for (CombatRole role : CombatRole.values()) {
            String path = RoleUnlockPolicy.permissionPath(role);
            if (!path.isBlank()) {
                nodes.put(role, boolNode(path,
                        (player, uuid, ctx) -> player != null && player.hasPermissions(2)));
            }
        }
        return Map.copyOf(nodes);
    }

    @SubscribeEvent
    public static void onGatherNodes(PermissionGatherEvent.Nodes event) {
        event.addNodes(ADMIN);
        for (PermissionNode<Boolean> node : ROLE_UNLOCKS.values()) event.addNodes(node);
    }

    public static boolean can(ServerPlayer player, PermissionNode<Boolean> node) {
        if (player == null) return false;
        // До PlayerLoggedInEvent capability LuckPerms ещё не инициализирована — откат к ванильному OP.
        if (!PermissionReady.isReady(player)) return player.hasPermissions(2);
        return Boolean.TRUE.equals(PermissionAPI.getPermission(player, node));
    }

    /** Обычные роли доступны всем; донатные — только по своей ноде либо ADMIN/OP. */
    public static boolean hasRoleAccess(ServerPlayer player, CombatRole role) {
        PermissionNode<Boolean> node = ROLE_UNLOCKS.get(role);
        return node == null || can(player, ADMIN) || can(player, node);
    }
}
