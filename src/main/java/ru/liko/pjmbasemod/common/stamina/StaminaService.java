package ru.liko.pjmbasemod.common.stamina;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.StaminaSyncPacket;
import ru.liko.pjmbasemod.common.rank.RankDefinition;
import ru.liko.pjmbasemod.common.rank.RankRegistry;
import ru.liko.pjmbasemod.common.rank.RankService;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Выносливость игрока. Состояние серверное и НЕ персистентное: при входе шкала полная.
 *
 * <p>Трата: бег, плавание (за секунду), прыжок и удар в ближнем бою (разово, из событий
 * {@code LivingJumpEvent} / {@code AttackEntityEvent} в {@code PjmServerEvents}). Восстановление
 * идёт после паузы {@code regenDelaySeconds} без трат.</p>
 *
 * <p>Шкала и скорость восстановления берутся у ранга игрока ({@code ranks.json}: {@code staminaMax},
 * {@code staminaRegenPerSecond}), а если ранг их не задаёт или система рангов выключена — из
 * секции {@code stamina} конфига.</p>
 *
 * <p>На нуле — истощение: сервер снимает спринт и вешает замедление, клиент (см.
 * {@code ClientStaminaState.enforce}) гасит клавиши бега и прыжка — на сервере движение
 * игрока не остановить, оно авторитетно у клиента. Истощение снимается, когда шкала
 * дорастает до {@code exhaustedRecoverPercent}.</p>
 */
public final class StaminaService {

    /** Состояния онлайн-игроков. Только серверный поток — обычная HashMap. */
    private static final Map<UUID, State> STATES = new HashMap<>();

    private StaminaService() {}

    /** Порог «игрок реально бежит» — квадрат горизонтального сдвига за тик (0.05 блока). */
    private static final double MOVE_EPSILON_SQR = 0.0025D;

    private static final class State {
        StaminaRules.State stamina;
        StaminaRules.SyncState sent;
        double lastX = Double.NaN;
        double lastZ;

        State(float max) { this.stamina = StaminaRules.full(max); }

        /**
         * Сдвиг игрока по горизонтали за этот тик. {@code getDeltaMovement()} на сервере для
         * игрока почти всегда ноль (движение авторитетно у клиента и приходит пакетами позиции),
         * поэтому считаем по фактическим координатам.
         */
        double stepSqr(ServerPlayer player) {
            double x = player.getX();
            double z = player.getZ();
            double dx = Double.isNaN(lastX) ? 0D : x - lastX;
            double dz = Double.isNaN(lastX) ? 0D : z - lastZ;
            lastX = x;
            lastZ = z;
            return dx * dx + dz * dz;
        }
    }

    public static void onPlayerLogout(UUID playerId) {
        STATES.remove(playerId);
    }

    public static void onPlayerTick(ServerPlayer player) {
        float max = maxFor(player);

        if (!Config.isStaminaEnabled()) {
            // Конфиг выключили на лету — снимаем HUD у тех, кому уже слали шкалу.
            if (STATES.remove(player.getUUID()) != null) {
                PjmNetworking.sendToPlayer(player, StaminaSyncPacket.full());
            }
            return;
        }

        State st = STATES.computeIfAbsent(player.getUUID(), id -> new State(max));
        st.stamina = StaminaRules.rebaseMax(st.stamina, max);

        double stepSqr = st.stepSqr(player);

        // Креатив/спектатор/пассажир техники выносливость не тратят и не копят усталость.
        if (player.isCreative() || player.isSpectator() || player.isPassenger()) {
            st.stamina = StaminaRules.full(max);
            sync(player, st, max);
            return;
        }

        // Плавание в ванилле требует зажатого спринта, поэтому траты НЕ складываются:
        // в воде берём только плавание, иначе — бег.
        float drainPerSecond = 0f;
        if (stepSqr > MOVE_EPSILON_SQR) {
            if (player.isSwimming()) {
                drainPerSecond = (float) Config.getStaminaSwimDrainPerSecond();
            } else if (player.isSprinting()) {
                drainPerSecond = (float) Config.getStaminaSprintDrainPerSecond();
            }
        }

        st.stamina = StaminaRules.tick(st.stamina,
                drainPerSecond / 20f,
                regenPerSecondFor(player) / 20f,
                Math.round((float) Config.getStaminaRegenDelaySeconds() * 20f),
                (float) Config.getStaminaExhaustedRecoverPercent());

        if (st.stamina.exhausted()) {
            player.setSprinting(false);
            int amplifier = Config.getStaminaExhaustedSlowness();
            // Раз в секунду с запасом по длительности — чтобы не пересоздавать эффект каждый тик.
            if (amplifier >= 0 && player.tickCount % 20 == 0) {
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, amplifier, true, false, false));
            }
        }
        sync(player, st, max);
    }

    /** Прыжок — разовая трата ({@code LivingJumpEvent} долетает и до серверного игрока). */
    public static void onJump(ServerPlayer player) {
        spend(player, (float) Config.getStaminaJumpCost());
    }

    /** Удар в ближнем бою — разовая трата. */
    public static void onMeleeAttack(ServerPlayer player) {
        spend(player, (float) Config.getStaminaAttackCost());
    }

    /**
     * Атомарно проверяет и списывает стоимость действия. При выключенной выносливости,
     * в creative/spectator стоимость считается оплаченной без изменения шкалы.
     */
    public static boolean trySpend(ServerPlayer player, float amount) {
        if (player == null) return false;
        if (!Config.isStaminaEnabled() || amount <= 0f
                || player.isCreative() || player.isSpectator()) return true;
        if (player.isPassenger()) return false;

        float max = maxFor(player);
        State st = STATES.computeIfAbsent(player.getUUID(), id -> new State(max));
        st.stamina = StaminaRules.rebaseMax(st.stamina, max);
        if (st.stamina.exhausted() || st.stamina.value() < amount) return false;
        st.stamina = StaminaRules.spend(st.stamina, amount,
                (float) Config.getStaminaExhaustedRecoverPercent());
        sync(player, st, max);
        return true;
    }

    private static void spend(ServerPlayer player, float amount) {
        if (!Config.isStaminaEnabled() || amount <= 0f) return;
        if (player.isCreative() || player.isSpectator() || player.isPassenger()) return;

        float max = maxFor(player);
        State st = STATES.computeIfAbsent(player.getUUID(), id -> new State(max));
        st.stamina = StaminaRules.rebaseMax(st.stamina, max);
        st.stamina = StaminaRules.spend(st.stamina, amount,
                (float) Config.getStaminaExhaustedRecoverPercent());
        sync(player, st, max);
    }

    /** Смерть завершает старую боевую жизнь: после респавна шкала снова полная. */
    public static void onPlayerRespawn(ServerPlayer player) {
        if (player == null) return;
        if (!Config.isStaminaEnabled()) {
            STATES.remove(player.getUUID());
            PjmNetworking.sendToPlayer(player, StaminaSyncPacket.full());
            return;
        }
        State st = new State(maxFor(player));
        STATES.put(player.getUUID(), st);
        sync(player, st, st.stamina.max());
    }

    /** Полная шкала игрока: значение ранга из {@code ranks.json}, иначе {@code stamina.max}. */
    private static float maxFor(ServerPlayer player) {
        RankDefinition rank = rank(player);
        Double fromRank = rank == null ? null : rank.staminaMax();
        return (float) (fromRank == null ? Config.getStaminaMax() : fromRank);
    }

    /** Восстановление игрока: значение ранга, иначе {@code stamina.regenPerSecond}. */
    private static float regenPerSecondFor(ServerPlayer player) {
        RankDefinition rank = rank(player);
        Double fromRank = rank == null ? null : rank.staminaRegenPerSecond();
        return (float) (fromRank == null ? Config.getStaminaRegenPerSecond() : fromRank);
    }

    @Nullable
    private static RankDefinition rank(ServerPlayer player) {
        if (!RankRegistry.get().config().enabled()) return null;
        return RankRegistry.get().rankForXp(RankService.xp(player));
    }

    private static void sync(ServerPlayer player, State st, float max) {
        StaminaRules.SyncState current = new StaminaRules.SyncState(
                StaminaRules.percent(st.stamina.value(), max),
                st.stamina.exhausted(),
                Config.isStaminaBlockJumpWhenExhausted());
        if (!StaminaRules.needsSync(st.sent, current)) return;
        st.sent = current;
        PjmNetworking.sendToPlayer(player,
                new StaminaSyncPacket(current.percent(), current.exhausted(), current.blockJump()));
    }
}
