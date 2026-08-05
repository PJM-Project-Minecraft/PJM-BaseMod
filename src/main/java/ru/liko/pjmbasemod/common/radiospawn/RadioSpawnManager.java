package ru.liko.pjmbasemod.common.radiospawn;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.basezone.BaseZone;
import ru.liko.pjmbasemod.common.basezone.BaseZoneSavedData;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.teams.Teams;
import top.theillusivec4.curios.api.CuriosApi;

import javax.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Спавн на радейках (как Radio Backpack в Arma Reforger): живой сокомандник
 * с надетым на спину {@code warbornrenewed:backpack-ussr-radio} (curio-слот
 * "back") — мобильная точка возрождения фракции.
 *
 * <p>Активны только {@value #MAX_ACTIVE} рации на фракцию — слоты занимают
 * онлайн-носители в порядке появления (надел рацию / зашёл на сервер). Вышел —
 * слот освобождается и переходит следующему; вернувшийся при занятых слотах
 * видит в actionbar «рация недоступна». Раз в секунду {@link #onServerTick}
 * пересчитывает слоты.</p>
 *
 * <p>Класс — чистый учёт слотов и правил доступности рации. Выбор точки, экран
 * смерти и сам телепорт живут в {@code common/deploy/DeploymentService}: рация
 * там лишь один из видов развёртывания наравне с базой и ралли.</p>
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class RadioSpawnManager {

    /** Максимум активных раций (точек возрождения) на фракцию. */
    public static final int MAX_ACTIVE = 3;
    /** Перезарядка рации после возрождения на ней, секунды: не даёт вывалить на неё всё отделение разом. */
    public static final int SPAWN_COOLDOWN_SECONDS = 20;
    /** Радиус вокруг носителя, в котором живой противник блокирует возрождение на его рации. */
    public static final double ENEMY_BLOCK_RADIUS = 15.0;

    private static final ResourceLocation RADIO_ITEM_ID =
            ResourceLocation.fromNamespaceAndPath("warbornrenewed", "backpack-ussr-radio");

    /** Слоты раций: фракция → UUID онлайн-носителей в порядке занятия. Активны первые {@link #MAX_ACTIVE}. */
    private static final Map<String, List<UUID>> CLAIMS = new HashMap<>();

    /** Рации на перезарядке: носитель → игровой тик, начиная с которого рация снова доступна. */
    private static final Map<UUID, Long> COOLDOWNS = new ConcurrentHashMap<>();

    private static int tickCounter;

    private RadioSpawnManager() {}

    /** Носит ли игрок радио-рюкзак в curio-слоте (Curios обязателен для Warborn, но подстрахуемся). */
    private static boolean isWearingRadio(ServerPlayer player) {
        if (!ModList.get().isLoaded("curios")) return false;
        return CuriosHolder.check(player);
    }

    /** Отдельный класс, чтобы classloader не трогал Curios API без установленного мода. */
    private static final class CuriosHolder {
        static boolean check(ServerPlayer player) {
            return CuriosApi.getCuriosInventory(player)
                    .map(inv -> inv.findFirstCurio(stack ->
                            RADIO_ITEM_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))).isPresent())
                    .orElse(false);
        }
    }

    // ---------------------------------------------------------------- слоты раций

    /** Раз в секунду: актуализирует слоты и шлёт actionbar вытесненным носителям. */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (++tickCounter % 20 != 0) return;
        refresh(event.getServer());
    }

    private static void refresh(MinecraftServer server) {
        long now = server.overworld().getGameTime();
        COOLDOWNS.values().removeIf(readyAt -> readyAt <= now);

        // Текущие носители по фракциям. Смерть слота не отнимает — иначе каждая
        // смерть носителя перетасовывала бы порядок раций.
        Map<String, List<UUID>> wearers = new HashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            String team = Teams.resolvePlayerTeamId(p);
            if (team == null || team.isBlank() || p.isSpectator()) continue;
            if (!isWearingRadio(p)) continue;
            wearers.computeIfAbsent(team, k -> new ArrayList<>()).add(p.getUUID());
        }

        Set<String> teams = new HashSet<>(CLAIMS.keySet());
        teams.addAll(wearers.keySet());
        for (String team : teams) {
            List<UUID> current = wearers.getOrDefault(team, List.of());
            List<UUID> claims = CLAIMS.computeIfAbsent(team, k -> new ArrayList<>());
            claims.retainAll(current);                       // вышел / снял рацию / сменил фракцию
            for (UUID id : current) {
                if (!claims.contains(id)) claims.add(id);    // новый носитель — в конец очереди
            }
            if (claims.isEmpty()) {
                CLAIMS.remove(team);
                continue;
            }
            // Вытесненные (за пределами лимита) — статус в actionbar.
            for (int i = MAX_ACTIVE; i < claims.size(); i++) {
                ServerPlayer p = server.getPlayerList().getPlayer(claims.get(i));
                if (p != null) {
                    p.displayClientMessage(Component.literal(
                            "Ваша рация недоступна: у фракции уже " + MAX_ACTIVE + " активных.")
                            .withStyle(ChatFormatting.RED), true);
                }
            }
        }
    }

    private static boolean isActiveCarrier(String team, UUID playerId) {
        List<UUID> claims = CLAIMS.get(team);
        if (claims == null) return false;
        int index = claims.indexOf(playerId);
        return index >= 0 && index < MAX_ACTIVE;
    }

    /**
     * Живые активные носители рации команды — единственный отбор на весь мод.
     * Раньше их было два почти одинаковых ({@code activeCarriers} и {@code activeCarriersOfTeam}),
     * и фильтр по измерению был только в одном: рация из другого мира попадала в список
     * развёртывания и рисовалась по координатам текущего.
     *
     * @param exclude          кого не показывать (сам погибший, сам зритель)
     * @param skipEnemyBlocked отбрасывать носителей, рядом с которыми стоит противник
     * @param sameDimensionAs  измерение зрителя; {@code null} — не фильтровать
     */
    public static List<ServerPlayer> activeCarriers(MinecraftServer server, String team,
                                                    @Nullable ServerPlayer exclude,
                                                    boolean skipEnemyBlocked,
                                                    @Nullable ResourceKey<Level> sameDimensionAs) {
        List<ServerPlayer> result = new ArrayList<>();
        if (server == null || team == null || team.isBlank()) return result;
        // Выбывшая фракция не возрождается: рации гаснут вместе с её тикетами.
        if (ru.liko.pjmbasemod.common.match.MatchManager.isTeamEliminated(server, team)) return result;
        List<UUID> claims = CLAIMS.getOrDefault(team, List.of());
        for (int i = 0; i < claims.size() && i < MAX_ACTIVE; i++) {
            ServerPlayer p = server.getPlayerList().getPlayer(claims.get(i));
            if (p == null || p == exclude || p.isDeadOrDying() || p.isSpectator()) continue;
            if (sameDimensionAs != null && !p.level().dimension().equals(sameDimensionAs)) continue;
            if (skipEnemyBlocked && enemyNearby(p, team)) continue;
            result.add(p);
        }
        return result;
    }

    /** Есть ли живой противник в {@link #ENEMY_BLOCK_RADIUS} блоках от носителя. */
    private static boolean enemyNearby(ServerPlayer carrier, String team) {
        double r2 = ENEMY_BLOCK_RADIUS * ENEMY_BLOCK_RADIUS;
        for (ServerPlayer other : carrier.serverLevel().players()) {
            if (other == carrier || other.isSpectator() || other.isDeadOrDying()) continue;
            String otherTeam = Teams.resolvePlayerTeamId(other);
            if (otherTeam == null || otherTeam.isBlank()) continue;
            if (otherTeam.equals(team)) continue;
            if (other.distanceToSqr(carrier) <= r2) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- доступность рации

    /** Секунд до готовности рации носителя; 0 — доступна. */
    public static int cooldownSeconds(MinecraftServer server, UUID carrierId) {
        Long readyAt = COOLDOWNS.get(carrierId);
        if (readyAt == null) return 0;
        long left = readyAt - server.overworld().getGameTime();
        return left <= 0 ? 0 : (int) Math.ceil(left / 20.0);
    }

    /** Годится ли носитель как точка возрождения прямо сейчас. Авторитетная проверка. */
    public static boolean isValidCarrier(MinecraftServer server, String team, UUID carrierId) {
        ServerPlayer carrier = server.getPlayerList().getPlayer(carrierId);
        if (carrier == null || carrier.isDeadOrDying() || carrier.isSpectator()) return false;
        if (!team.equals(Teams.resolvePlayerTeamId(carrier))) return false;
        if (!isWearingRadio(carrier) || !isActiveCarrier(team, carrierId)) return false;
        if (cooldownSeconds(server, carrierId) > 0) return false;
        return !enemyNearby(carrier, team);
    }

    /** Позиция носителя для телепорта; {@code null} — носитель исчез. */
    @Nullable
    public static ServerPlayer carrier(MinecraftServer server, UUID carrierId) {
        return server.getPlayerList().getPlayer(carrierId);
    }

    /** После возрождения на рации: кулдаун носителю и XP за помощь. */
    public static void markSpawned(MinecraftServer server, ServerPlayer respawned, UUID carrierId) {
        COOLDOWNS.put(carrierId, server.overworld().getGameTime() + SPAWN_COOLDOWN_SECONDS * 20L);
        ServerPlayer carrier = server.getPlayerList().getPlayer(carrierId);
        if (carrier == null) return;
        int carrierXp = ru.liko.pjmbasemod.common.rank.RankRegistry.get().config().radioSpawnXp();
        RankService.addXp(carrier, carrierXp, "radio_spawn");
        carrier.sendSystemMessage(Component.literal(respawned.getGameProfile().getName()
                + " возродился на вашей рации"
                + (carrierXp > 0 ? " (+" + carrierXp + " XP)" : "") + ".").withStyle(ChatFormatting.YELLOW));
    }

    /** Сброс сессионного состояния между раундами: очередь слотов и кулдауны не переезжают. */
    public static void clearSession() {
        CLAIMS.clear();
        COOLDOWNS.clear();
    }

    // ---------------------------------------------------------------- десант живого игрока

    /** Обработчик {@code DeployToRadioPacket}: десант из своей базы к носителю рации. */
    public static void handleDeploy(ServerPlayer player, UUID carrierId) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) return;

        String dim = player.serverLevel().dimension().location().toString();
        BaseZone zone = BaseZoneSavedData.get(server).findZoneAt(dim, player.blockPosition());
        if (zone == null || !zone.owner().equals(team)) {
            player.sendSystemMessage(Component.literal("Десант доступен только из своей базы.")
                    .withStyle(ChatFormatting.RED));
            return;
        }
        if (!isValidCarrier(server, team, carrierId)) {
            player.sendSystemMessage(Component.literal("Носитель рации недоступен.")
                    .withStyle(ChatFormatting.RED));
            return;
        }
        ServerPlayer carrier = carrier(server, carrierId);
        if (carrier == null || carrier == player) return;
        player.teleportTo(carrier.serverLevel(), carrier.getX(), carrier.getY(), carrier.getZ(),
                carrier.getYRot(), carrier.getXRot());
        // Десант жжёт ту же перезарядку, что и возрождение: иначе живой игрок прыгал бы
        // к носителю сколько угодно раз подряд, а мёртвый ждал бы очереди.
        COOLDOWNS.put(carrierId, server.overworld().getGameTime() + SPAWN_COOLDOWN_SECONDS * 20L);
        player.sendSystemMessage(Component.literal("Десант к " + carrier.getGameProfile().getName() + ".")
                .withStyle(ChatFormatting.GREEN));
    }
}
