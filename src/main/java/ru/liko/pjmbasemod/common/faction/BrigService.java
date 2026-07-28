package ru.liko.pjmbasemod.common.faction;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.logging.LogCategory;
import ru.liko.pjmbasemod.common.logging.PjmActionLogger;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;

/**
 * Гауптвахта: командир или зам с правом {@link DeputyPermission#BRIG} сажает члена фракции
 * до {@code faction.brigMaxMinutes} с обязательной причиной.
 *
 * <p>Удержание — не своя геометрия, а три вставки в уже работающие хуки: тик игрока возвращает
 * вышедшего за радиус, {@code PlayerRespawnEvent} возвращает умершего, логин возвращает
 * вернувшегося. {@code BaseZone} не переиспользуется: он решает обратную задачу — не пускать
 * чужих внутрь, а не удерживать своего.</p>
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class BrigService {

    private static final long NOTIFY_DURATION_MS = 6000L;
    private static int tickCounter;

    /** Причина отказа в приговоре — переводится в сообщение вызывающим кодом. */
    public enum Result { OK, NO_ACCESS, NO_CELL, OFFLINE, ROOKIE, COOLDOWN, BAD_TARGET, BAD_DURATION,
        NO_REASON, ALREADY_JAILED }

    private BrigService() {}

    // ------------------------------------------------------------------ приговор

    public static Result sentence(ServerPlayer actor, @Nullable ServerPlayer target,
            int minutes, String reason) {
        if (actor == null || actor.getServer() == null) return Result.NO_ACCESS;
        MinecraftServer server = actor.getServer();

        FactionMenuService.Authority authority = FactionMenuService.authority(actor);
        if (!authority.valid() || !authority.canBrig()) return Result.NO_ACCESS;

        // Только онлайн: отсчёт идёт в actionbar, сажать того, кого нет на сервере, нечем.
        if (target == null) return Result.OFFLINE;
        if (target.getUUID().equals(actor.getUUID())) return Result.BAD_TARGET;

        String team = authority.teamId();
        if (!team.equals(Teams.resolvePlayerTeamId(target))) return Result.BAD_TARGET;
        // Командира фракции сажать нельзя: иначе зам с правом BRIG свергает начальство.
        if (team.equals(FactionCommanderService.activeCommanderTeam(target))) return Result.BAD_TARGET;
        if (target.hasPermissions(2)) return Result.BAD_TARGET;

        String text = reason == null ? "" : reason.trim();
        if (text.isBlank()) return Result.NO_REASON;
        int maxLen = Config.getFactionOrderMaxLength();
        if (text.length() > maxLen) text = text.substring(0, maxLen);

        if (minutes < 1 || minutes > Config.getFactionBrigMaxMinutes()) return Result.BAD_DURATION;

        if (isRookie(target)) return Result.ROOKIE;

        BrigSavedData data = BrigSavedData.get(server);
        if (data.cell(team) == null) return Result.NO_CELL;

        long now = System.currentTimeMillis();
        if (data.cooldownUntil(target.getUUID()) > now) return Result.COOLDOWN;
        // Иначе повторный приговор поверх активного молча продлевает срок и обходит кулдаун,
        // который выставляется только в release() — единственный ограничитель повторных посадок.
        if (isJailed(target)) return Result.ALREADY_JAILED;

        data.put(target.getUUID(), new BrigSavedData.Sentence(team, now + minutes * 60_000L,
                text, actor.getName().getString()));
        teleportToCell(target, data.cell(team));

        announce(server, team, target.getName().getString(), minutes, text);
        PjmActionLogger.instance().logSubsystem(LogCategory.FACTION, String.format(
                "BRIG %s -> %s, %d мин, причина: %s",
                actor.getName().getString(), target.getName().getString(), minutes, text));
        return Result.OK;
    }

    /**
     * Новичок сервера неприкосновенен. Мерило — ванильная статистика наигранного времени:
     * своего хранилища не требует и считает суммарный онлайн, а не время в текущей фракции.
     */
    public static boolean isRookie(ServerPlayer player) {
        int minMinutes = Config.getFactionBrigMinPlaytimeMinutes();
        if (minMinutes <= 0) return false;
        int playedTicks = player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
        return playedTicks < minMinutes * 60 * 20;
    }

    public static boolean release(MinecraftServer server, UUID playerId) {
        return release(server, playerId, System.currentTimeMillis(), true);
    }

    /**
     * @param cooldownBaseMs момент, от которого отсчитывается {@code brigCooldownMinutes}:
     *        "сейчас" при обычном освобождении, но момент истечения срока при системном закрытии
     *        приговора оффлайн-игрока — иначе кулдаун стартовал бы не с истечения, а с момента
     *        возвращения игрока в игру.
     * @param notify слать ли игроку "ты освобождён" — молчим при системном закрытии, некому слать.
     */
    private static boolean release(MinecraftServer server, UUID playerId, long cooldownBaseMs, boolean notify) {
        if (server == null || playerId == null) return false;
        long cooldownUntil = cooldownBaseMs + (long) Config.getFactionBrigCooldownMinutes() * 60_000L;
        if (!BrigSavedData.get(server).release(playerId, cooldownUntil)) return false;

        if (notify) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player != null) {
                player.displayClientMessage(Component.translatable("gui.pjmbasemod.brig.released"), false);
            }
        }
        return true;
    }

    /**
     * Раз в секунду: закрывает истёкшие приговоры <b>оффлайн</b>-игроков — их тик не идёт, и
     * {@link #onPlayerTick} для них не вызывается. Онлайн-арестантов не трогаем: их освобождает
     * штатный путь через {@code onPlayerTick} — с сообщением игроку и кулдауном от "сейчас"
     * (для них "сейчас" и есть честный момент истечения, т.к. тик идёт каждую секунду).
     */
    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        if (++tickCounter < 20) return;
        tickCounter = 0;

        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, BrigSavedData.Sentence> entry : BrigSavedData.get(server).active().entrySet()) {
            UUID playerId = entry.getKey();
            BrigSavedData.Sentence sentence = entry.getValue();
            if (sentence.releaseAtMs() > now) continue;
            if (server.getPlayerList().getPlayer(playerId) != null) continue; // онлайн — освободит onPlayerTick
            release(server, playerId, sentence.releaseAtMs(), false);
        }
    }

    // ------------------------------------------------------------------ удержание

    public static boolean isJailed(ServerPlayer player) {
        if (player == null || player.getServer() == null) return false;
        return activeSentence(player) != null;
    }

    @Nullable
    private static BrigSavedData.Sentence activeSentence(ServerPlayer player) {
        BrigSavedData.Sentence sentence = BrigSavedData.get(player.getServer()).sentence(player.getUUID());
        if (sentence == null) return null;
        if (System.currentTimeMillis() >= sentence.releaseAtMs()) return null;
        return sentence;
    }

    /** Тик игрока: истечение срока, возврат в камеру, отсчёт в actionbar раз в секунду. */
    public static void onPlayerTick(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        MinecraftServer server = player.getServer();
        BrigSavedData data = BrigSavedData.get(server);

        BrigSavedData.Sentence sentence = data.sentence(player.getUUID());
        if (sentence == null) return;

        long now = System.currentTimeMillis();
        if (now >= sentence.releaseAtMs()) {
            release(server, player.getUUID());
            return;
        }

        // Камеру могли снести — тогда держать негде, но склад/гараж всё ещё заперты
        // (isJailed) и отсчёт ниже обязан продолжать идти, а не гаснуть молча.
        BrigSavedData.Cell cell = data.cell(sentence.teamId());
        if (cell != null && outsideCell(player, cell)) {
            teleportToCell(player, cell);
        }

        // Отсчёт раз в секунду: серверный тик — 20 раз в секунду, чаще actionbar не нужен.
        if (player.tickCount % 20 != 0) return;
        long secondsLeft = Math.max(0, (sentence.releaseAtMs() - now) / 1000L);
        player.displayClientMessage(Component.translatable("gui.pjmbasemod.brig.actionbar",
                secondsLeft / 60, String.format("%02d", secondsLeft % 60), sentence.reason()), true);
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        BrigSavedData.Sentence sentence = activeSentence(player);
        if (sentence == null) return;
        BrigSavedData.Cell cell = BrigSavedData.get(player.getServer()).cell(sentence.teamId());
        if (cell != null) teleportToCell(player, cell);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        onLogin(player);
    }

    /** Смена фракции снимает приговор: иначе игрок застрянет в камере чужой команды. */
    public static void onTeamChanged(MinecraftServer server, UUID playerId, @Nullable String newTeam) {
        if (server == null || playerId == null) return;
        BrigSavedData.Sentence sentence = BrigSavedData.get(server).sentence(playerId);
        if (sentence == null) return;
        if (newTeam == null || !sentence.teamId().equals(newTeam)) {
            release(server, playerId);
        }
    }

    private static boolean outsideCell(ServerPlayer player, BrigSavedData.Cell cell) {
        if (!player.level().dimension().location().toString().equals(cell.dimension())) return true;
        double dx = player.getX() - (cell.x() + 0.5);
        double dz = player.getZ() - (cell.z() + 0.5);
        double dy = player.getY() - cell.y();
        return dx * dx + dy * dy + dz * dz > (double) cell.radius() * cell.radius();
    }

    private static void teleportToCell(ServerPlayer player, @Nullable BrigSavedData.Cell cell) {
        if (cell == null) return;
        ResourceLocation dimId = ResourceLocation.tryParse(cell.dimension());
        if (dimId == null) return; // битый/пустой Dim в NBT — держать некуда, не роняем тик
        ServerLevel level = player.getServer().getLevel(ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION, dimId));
        if (level == null) return;
        player.teleportTo(level, cell.x() + 0.5, cell.y(), cell.z() + 0.5,
                player.getYRot(), player.getXRot());
    }

    private static void announce(MinecraftServer server, String team, String targetName,
            int minutes, String reason) {
        Component title = Component.translatable("gui.pjmbasemod.brig.notify_title");
        Component subtitle = Component.translatable("gui.pjmbasemod.brig.notify_body",
                targetName, minutes, reason);
        int color = Teams.color(server, team);
        for (ServerPlayer member : server.getPlayerList().getPlayers()) {
            if (team.equals(Teams.resolvePlayerTeamId(member))) {
                PjmNetworking.sendToPlayer(member,
                        new NotificationPacket(title, subtitle, color, NOTIFY_DURATION_MS));
            }
        }
    }
}
