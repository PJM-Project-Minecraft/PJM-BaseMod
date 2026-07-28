package ru.liko.pjmbasemod.common.faction;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Заявки на дорогое снабжение: техника и предметы дороже порога (или помеченные
 * {@code requiresApproval}) выдаются только с санкции командира или зама с правом
 * {@link DeputyPermission#APPROVE_SUPPLY}.
 *
 * <p>Одобрение не доигрывает действие за игрока, а выдаёт <b>талон</b>: игрок повторяет то же
 * действие обычным путём, талон гасится. Это избавляет от повторного входа в выдачу и от случая,
 * когда экран склада уже закрыт ({@code WarehouseManager.handleWithdraw} работает только при
 * открытой сессии).</p>
 *
 * <p>Состояние живёт в памяти: заявка, пережившая рестарт сервера, — мусор, а не ценность.</p>
 */
public final class SupplyApprovalManager {

    private static final long NOTIFY_DURATION_MS = 5000L;

    public enum Kind { GARAGE_CRAFT, WAREHOUSE_WITHDRAW }

    /** Заявка, ждущая решения командира. */
    public record Request(UUID id, UUID playerId, String playerName, String teamId,
                          Kind kind, String defId, String displayName, int cost, long createdMs) {}

    private static final Map<UUID, Request> REQUESTS = new LinkedHashMap<>();
    /** Выданные талоны: ключ «игрок|вид|позиция» → момент истечения в мс эпохи. */
    private static final Map<String, Long> TOKENS = new LinkedHashMap<>();
    private static int tickCounter;

    private SupplyApprovalManager() {}

    private static String tokenKey(UUID playerId, Kind kind, String defId) {
        return playerId + "|" + kind.name() + "|" + defId;
    }

    /** Нужна ли санкция на эту позицию: дороже порога либо помечена флагом в JSON. */
    public static boolean needsApproval(int cost, boolean flagged) {
        if (flagged) return true;
        int threshold = Config.getFactionApprovalCostThreshold();
        return threshold > 0 && cost >= threshold;
    }

    /**
     * Шлюз перед выдачей. Возвращает {@code true}, если действие выполнять нельзя: либо санкции
     * не требуется и метод пропускает ({@code false}), либо талон есть и гасится ({@code false}),
     * либо создана заявка и игрок ждёт ({@code true}).
     *
     * <p>Талон гасится здесь, а не по факту успешной выдачи: протаскивать его через весь путь
     * выдачи дороже, чем редкий повтор заявки.</p>
     * ponytail: талон гасится до выдачи; если после этого выдача сорвётся по очкам склада, нужна новая заявка
     */
    public static boolean gate(ServerPlayer player, Kind kind, String defId, String displayName,
            int cost, boolean flagged) {
        if (player == null || player.getServer() == null) return false;
        if (!needsApproval(cost, flagged)) return false;
        if (player.hasPermissions(2)) return false;

        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) return false;

        long now = System.currentTimeMillis();
        String key = tokenKey(player.getUUID(), kind, defId);
        Long expires = TOKENS.get(key);
        if (expires != null && expires > now) {
            TOKENS.remove(key);
            return false;
        }
        TOKENS.remove(key);

        // Повторное нажатие не плодит заявки: у игрока на позицию висит ровно одна.
        for (Request existing : REQUESTS.values()) {
            if (existing.playerId().equals(player.getUUID()) && existing.kind() == kind
                    && existing.defId().equals(defId)) {
                player.displayClientMessage(
                        Component.translatable("gui.pjmbasemod.supply.request_pending"), true);
                return true;
            }
        }

        Request request = new Request(UUID.randomUUID(), player.getUUID(),
                player.getName().getString(), team, kind, defId, displayName, cost, now);
        REQUESTS.put(request.id(), request);

        player.displayClientMessage(Component.translatable("gui.pjmbasemod.supply.request_sent"), true);
        notifyApprovers(player.getServer(), request);
        return true;
    }

    /** Заявки команды, свежие первыми снизу — порядок вставки. */
    public static List<Request> forTeam(String teamId) {
        List<Request> result = new ArrayList<>();
        if (teamId == null || teamId.isBlank()) return result;
        for (Request request : REQUESTS.values()) {
            if (teamId.equals(request.teamId())) result.add(request);
        }
        return result;
    }

    public static boolean approve(MinecraftServer server, UUID requestId, ServerPlayer approver) {
        Request request = REQUESTS.get(requestId);
        if (server == null || request == null) return false;
        if (approver != null && !canApprove(approver, request.teamId())) return false;

        REQUESTS.remove(requestId);
        TOKENS.put(tokenKey(request.playerId(), request.kind(), request.defId()),
                System.currentTimeMillis() + ttlMs());
        notifyRequester(server, request, true);
        return true;
    }

    public static boolean deny(MinecraftServer server, UUID requestId, ServerPlayer approver) {
        Request request = REQUESTS.get(requestId);
        if (server == null || request == null) return false;
        if (approver != null && !canApprove(approver, request.teamId())) return false;

        REQUESTS.remove(requestId);
        notifyRequester(server, request, false);
        return true;
    }

    /** Раз в секунду: истечение заявок и талонов, авто-одобрение без командира онлайн. */
    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        if (++tickCounter < 20) return;
        tickCounter = 0;

        long now = System.currentTimeMillis();
        TOKENS.entrySet().removeIf(entry -> entry.getValue() <= now);

        long autoMs = (long) Config.getFactionApprovalAutoMinutes() * 60_000L;
        List<UUID> autoApprove = new ArrayList<>();
        for (Iterator<Map.Entry<UUID, Request>> it = REQUESTS.entrySet().iterator(); it.hasNext(); ) {
            Request request = it.next().getValue();
            long age = now - request.createdMs();

            if (age >= ttlMs()) {
                it.remove();
                notifyExpired(server, request);
                continue;
            }
            // Авто-одобрение только когда решать реально некому: иначе командира просто обходят.
            if (autoMs > 0 && age >= autoMs && !hasApproverOnline(server, request.teamId())) {
                autoApprove.add(request.id());
            }
        }
        for (UUID id : autoApprove) {
            approve(server, id, null);
        }
    }

    /** Игрок вышел — его заявки снимаются: выдавать технику отсутствующему бессмысленно. */
    public static void onPlayerLogout(UUID playerId) {
        if (playerId == null) return;
        REQUESTS.entrySet().removeIf(entry -> entry.getValue().playerId().equals(playerId));
        TOKENS.keySet().removeIf(key -> key.startsWith(playerId + "|"));
    }

    /**
     * Останов сервера: карты статические и переживают смену мира на интегрированном сервере —
     * без явной очистки заявки и талоны одного мира протекли бы в следующий, открытый после
     * выхода в меню и захода в другой мир той же JVM.
     */
    public static void onServerStop() {
        REQUESTS.clear();
        TOKENS.clear();
    }

    private static long ttlMs() {
        return (long) Config.getFactionApprovalTtlMinutes() * 60_000L;
    }

    private static boolean canApprove(ServerPlayer player, String teamId) {
        FactionMenuService.Authority authority = FactionMenuService.authority(player);
        return authority.valid() && authority.canApproveSupply() && authority.teamId().equals(teamId);
    }

    private static boolean hasApproverOnline(MinecraftServer server, String teamId) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (canApprove(player, teamId)) return true;
        }
        return false;
    }

    private static void notifyApprovers(MinecraftServer server, Request request) {
        Component title = Component.translatable("gui.pjmbasemod.supply.notify_title");
        Component subtitle = Component.translatable("gui.pjmbasemod.supply.notify_body",
                request.playerName(), request.displayName(), request.cost());
        int color = Teams.color(server, request.teamId());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (canApprove(player, request.teamId())) {
                PjmNetworking.sendToPlayer(player,
                        new NotificationPacket(title, subtitle, color, NOTIFY_DURATION_MS));
            }
        }
    }

    private static void notifyRequester(MinecraftServer server, Request request, boolean approved) {
        ServerPlayer player = server.getPlayerList().getPlayer(request.playerId());
        if (player == null) return;
        player.displayClientMessage(Component.translatable(approved
                ? "gui.pjmbasemod.supply.approved"
                : "gui.pjmbasemod.supply.denied", request.displayName()), false);
    }

    private static void notifyExpired(MinecraftServer server, Request request) {
        ServerPlayer player = server.getPlayerList().getPlayer(request.playerId());
        if (player == null) return;
        player.displayClientMessage(
                Component.translatable("gui.pjmbasemod.supply.expired", request.displayName()), false);
    }
}
