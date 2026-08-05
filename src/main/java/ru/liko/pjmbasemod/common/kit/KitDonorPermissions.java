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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Динамические permission-ноды записей из {@code kits.json}. */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class KitDonorPermissions {

    private static final Map<String, PermissionNode<Boolean>> NODES = new ConcurrentHashMap<>();

    private KitDonorPermissions() {}

    @SubscribeEvent
    public static void onGatherNodes(PermissionGatherEvent.Nodes event) {
        for (String key : KitRegistry.permissionKeysFromDisk()) {
            PermissionNode<Boolean> node = NODES.computeIfAbsent(key, KitDonorPermissions::createNode);
            event.addNodes(node);
        }
    }

    private static PermissionNode<Boolean> createNode(String key) {
        return new PermissionNode<>(Pjmbasemod.MODID, KitPermission.permissionPath(key),
                PermissionTypes.BOOLEAN,
                (player, uuid, ctx) -> player != null && player.hasPermissions(2));
    }

    /** Пустой ключ доступен всем; незарегистрированный после старта ключ — только OP. */
    public static boolean canAccess(ServerPlayer player, String rawPermission) {
        String key = KitPermission.normalize(rawPermission);
        if (key.isBlank()) return true;
        if (player == null) return false;
        PermissionNode<Boolean> node = NODES.get(key);
        if (node == null || !PermissionReady.isReady(player)) return player.hasPermissions(2);
        return Boolean.TRUE.equals(PermissionAPI.getPermission(player, node));
    }
}
