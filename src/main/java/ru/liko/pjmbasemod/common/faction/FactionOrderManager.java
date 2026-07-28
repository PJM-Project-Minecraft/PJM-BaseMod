package ru.liko.pjmbasemod.common.faction;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.capturepoint.CapturePoint;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointSavedData;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.FactionOrderSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;
import ru.liko.pjmbasemod.common.tutorial.TutorialHints;

import javax.annotation.Nullable;
import java.util.Map;

/** Установка/снятие/рассылка приказа фракции, проверка истечения и награды за выполнение. */
public final class FactionOrderManager {

    private static final long NOTIFY_DURATION_MS = 5000L;
    private static int tickCounter;

    private FactionOrderManager() {
    }

    public static void setOrder(ServerPlayer actor, String rawText, int ttlMinutes) {
        setOrder(actor, OrderType.TEXT, rawText, "", ttlMinutes);
    }

    public static void setOrder(ServerPlayer actor, OrderType type, String rawText,
            String targetPointId, int ttlMinutes) {
        if (actor == null || actor.getServer() == null) return;
        MinecraftServer server = actor.getServer();
        FactionMenuService.Authority authority = FactionMenuService.authority(actor);
        if (!authority.valid() || !authority.canSetOrder()) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
            return;
        }
        String team = authority.teamId();
        OrderType orderType = type == null ? OrderType.TEXT : type;

        String text = rawText == null ? "" : rawText.trim();
        String target = targetPointId == null ? "" : targetPointId;

        if (orderType.isCombat()) {
            if (CapturePointSavedData.get(server).entry(target) == null) {
                actor.displayClientMessage(
                        Component.translatable("gui.pjmbasemod.faction.order.point_missing"), true);
                return;
            }
            text = "";
        } else {
            if (text.isBlank()) {
                clearOrder(actor);
                return;
            }
            int maxLen = Config.getFactionOrderMaxLength();
            if (text.length() > maxLen) text = text.substring(0, maxLen);
            target = "";
        }

        int ttl = Mth.clamp(ttlMinutes, 0, Config.getFactionOrderMaxTtlMinutes());
        long now = server.overworld().getGameTime();
        long expires = ttl <= 0 ? -1L : now + (long) ttl * 60L * 20L;

        FactionOrderSavedData.get(server).setOrder(team, new FactionOrderSavedData.OrderEntry(
                orderType, text, target, actor.getName().getString(), now, expires));

        broadcast(server, team);

        Component title = Component.translatable("gui.pjmbasemod.faction.order.notify_title");
        Component subtitle = describe(server, orderType, text, target);
        int color = accentColor(server, orderType, team);
        for (ServerPlayer member : server.getPlayerList().getPlayers()) {
            if (team.equals(Teams.resolvePlayerTeamId(member))) {
                PjmNetworking.sendToPlayer(member, new NotificationPacket(title, subtitle, color, NOTIFY_DURATION_MS));
                TutorialHints.show(member, TutorialHints.Hint.FACTION_ORDER);
            }
        }
        FactionMenuService.resync(actor);
    }

    public static void clearOrder(ServerPlayer actor) {
        if (actor == null || actor.getServer() == null) return;
        FactionMenuService.Authority authority = FactionMenuService.authority(actor);
        if (!authority.valid() || !authority.canSetOrder()) {
            actor.displayClientMessage(Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
            return;
        }
        MinecraftServer server = actor.getServer();
        FactionOrderSavedData.get(server).clearOrder(authority.teamId());
        broadcast(server, authority.teamId());
        FactionMenuService.resync(actor);
    }

    /** Отправляет игроку актуальный приказ его команды (или «пусто»). Вызывается при логине. */
    public static void syncTo(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) {
            PjmNetworking.sendToPlayer(player, FactionOrderSyncPacket.empty(0xFFFFFF));
            return;
        }
        PjmNetworking.sendToPlayer(player, buildPacket(player.getServer(), team));
    }

    /** Активный боевой приказ команды или null. */
    @Nullable
    public static FactionOrderSavedData.OrderEntry activeCombatOrder(MinecraftServer server, String team) {
        if (server == null || team == null || team.isBlank()) return null;
        FactionOrderSavedData.OrderEntry order = FactionOrderSavedData.get(server).order(team);
        if (order == null || !order.type().isCombat()) return null;
        long now = server.overworld().getGameTime();
        if (order.expiresAtGameTime() >= 0 && now >= order.expiresAtGameTime()) return null;
        return order;
    }

    /**
     * Точка перешла к команде — если это была её задача ATTACK, приказ выполнен:
     * награда исполнителям в зоне и снятие приказа. Вызывается из {@code CapturePointManager}.
     */
    public static void onPointCaptured(MinecraftServer server, String pointId, String newOwnerTeam) {
        if (server == null || newOwnerTeam == null || newOwnerTeam.isBlank()) return;
        FactionOrderSavedData.OrderEntry order = activeCombatOrder(server, newOwnerTeam);
        if (order == null || order.type() != OrderType.ATTACK) return;
        if (!order.targetPointId().equals(pointId)) return;

        reward(server, newOwnerTeam, order);
        FactionOrderSavedData.get(server).clearOrder(newOwnerTeam);
        broadcast(server, newOwnerTeam);
    }

    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        if (++tickCounter < 20) return;
        tickCounter = 0;
        FactionOrderSavedData data = FactionOrderSavedData.get(server);
        long now = server.overworld().getGameTime();
        for (Map.Entry<String, FactionOrderSavedData.OrderEntry> entry : data.orders().entrySet()) {
            FactionOrderSavedData.OrderEntry order = entry.getValue();
            if (order.expiresAtGameTime() < 0 || now < order.expiresAtGameTime()) continue;

            // DEFEND, доживший до истечения при своей точке — выполнен.
            if (order.type() == OrderType.DEFEND && ownsTarget(server, entry.getKey(), order)) {
                reward(server, entry.getKey(), order);
            }
            data.clearOrder(entry.getKey());
            broadcast(server, entry.getKey());
        }
    }

    private static boolean ownsTarget(MinecraftServer server, String team,
            FactionOrderSavedData.OrderEntry order) {
        CapturePointSavedData.Entry point = CapturePointSavedData.get(server).entry(order.targetPointId());
        return point != null && team.equalsIgnoreCase(point.ownerTeamId);
    }

    /** XP исполнителям, которые в момент выполнения находятся в зоне задачи. */
    private static void reward(MinecraftServer server, String team, FactionOrderSavedData.OrderEntry order) {
        int xp = Config.getFactionOrderCompleteXp();
        Component title = Component.translatable("gui.pjmbasemod.faction.order.complete_title");
        Component subtitle = describe(server, order.type(), order.text(), order.targetPointId());
        int color = accentColor(server, order.type(), team);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!team.equals(Teams.resolvePlayerTeamId(player))) continue;
            PjmNetworking.sendToPlayer(player, new NotificationPacket(title, subtitle, color, NOTIFY_DURATION_MS));
            if (xp > 0 && inOrderZone(player, order)) {
                RankService.addXp(player, xp, "order_complete");
            }
        }
    }

    /**
     * Находится ли игрок в зоне задачи: внутри полигона целевой точки или в
     * {@code faction.orderZoneRadius} блоков от её bounding box. По этому признаку
     * начисляется XP за выполнение.
     */
    public static boolean inOrderZone(ServerPlayer player, @Nullable FactionOrderSavedData.OrderEntry order) {
        if (player == null || order == null || !order.type().isCombat()) return false;
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        CapturePointSavedData.Entry point = CapturePointSavedData.get(server).entry(order.targetPointId());
        if (point == null || point.vertices.size() < 3) return false;
        if (!point.dimension.equals(player.level().dimension().location().toString())) return false;

        int x = player.getBlockX();
        int z = player.getBlockZ();
        if (CapturePoint.contains(point.vertices, x, z)) return true;

        // Радиус вокруг bounding box полигона: для боевых площадок разница с точным
        // расстоянием до рёбер незаметна, а кода вдвое меньше.
        // ponytail: bbox + radius; перейти к расстоянию до рёбер, если появятся вытянутые полигоны
        int radius = Config.getFactionOrderZoneRadius();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (CapturePoint.Vertex v : point.vertices) {
            minX = Math.min(minX, v.x());
            maxX = Math.max(maxX, v.x());
            minZ = Math.min(minZ, v.z());
            maxZ = Math.max(maxZ, v.z());
        }
        return x >= minX - radius && x <= maxX + radius && z >= minZ - radius && z <= maxZ + radius;
    }

    /** Подпись приказа: текст как есть, боевой — «Захватить: Северная точка». */
    public static Component describe(MinecraftServer server, OrderType type, String text, String targetPointId) {
        if (!type.isCombat()) return Component.literal(text);
        CapturePointSavedData.Entry point = CapturePointSavedData.get(server).entry(targetPointId);
        String name = point == null ? targetPointId : point.displayName;
        return Component.translatable(type.translationKey()).append(": ").append(Component.literal(name));
    }

    private static int accentColor(MinecraftServer server, OrderType type, String team) {
        int typeColor = type.accentColor();
        return typeColor != 0 ? typeColor : Teams.color(server, team);
    }

    private static void broadcast(MinecraftServer server, String team) {
        PjmNetworking.sendToTeam(server, team, buildPacket(server, team));
    }

    private static FactionOrderSyncPacket buildPacket(MinecraftServer server, String team) {
        FactionOrderSavedData.OrderEntry order = FactionOrderSavedData.get(server).order(team);
        int color = Teams.color(server, team);
        long now = server.overworld().getGameTime();
        if (order == null || (order.expiresAtGameTime() >= 0 && now >= order.expiresAtGameTime())) {
            return FactionOrderSyncPacket.empty(color);
        }
        int secs = order.expiresAtGameTime() < 0 ? -1
                : (int) Math.max(1, (order.expiresAtGameTime() - now) / 20);

        String targetName = "";
        if (order.type().isCombat()) {
            CapturePointSavedData.Entry point = CapturePointSavedData.get(server).entry(order.targetPointId());
            targetName = point == null ? order.targetPointId() : point.displayName;
        }
        return new FactionOrderSyncPacket(true, order.type(), order.text(), order.targetPointId(),
                targetName, order.author(), color, secs);
    }
}
