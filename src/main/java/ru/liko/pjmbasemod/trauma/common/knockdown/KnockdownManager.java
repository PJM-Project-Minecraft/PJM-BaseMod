package ru.liko.pjmbasemod.trauma.common.knockdown;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import ru.liko.pjmragdoll.api.PjmRagdollApi;
import ru.liko.pjmragdoll.api.event.RagdollDamageEvent;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.trauma.Config;
import ru.liko.pjmbasemod.trauma.Trauma;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative Squad-style knockdown state.
 *
 * <p>The player's inventory and identity stay on the real player. PJM-Ragdoll
 * only provides the physical body they ride while incapacitated.</p>
 */
@EventBusSubscriber(modid = Trauma.MODID)
public final class KnockdownManager {
    private static final Map<UUID, DownedState> DOWNED = new HashMap<>();
    /** Players intentionally being killed after bleed-out must not be knocked down again. */
    private static final Set<UUID> FORCED_DEATH = new HashSet<>();

    private KnockdownManager() {
    }

    public static boolean isDowned(Player player) {
        return player instanceof ServerPlayer serverPlayer
                && DOWNED.containsKey(serverPlayer.getUUID())
                && PjmRagdollApi.isDown(serverPlayer);
    }

    /** Revives a player and returns true only if they were actually down. */
    public static boolean reviveWithItem(ServerPlayer medic, ServerPlayer patient) {
        if (medic == null || patient == null || medic == patient || !isDowned(patient)) {
            return false;
        }
        DOWNED.remove(patient.getUUID());
        PjmRagdollApi.standUp(patient);
        patient.setHealth((float) Math.min(patient.getMaxHealth(), Config.KNOCKDOWN_REVIVE_HEALTH.get()));
        RankService.handleRevive(medic, patient);
        patient.displayClientMessage(Component.translatable("message.pjmbasemod.knockdown.revived"), true);
        return true;
    }

    /** Gives up while down. Used by the non-OP {@code /trauma giveup} command. */
    public static boolean giveUp(ServerPlayer player) {
        if (player == null || !isDowned(player)) {
            return false;
        }
        bleedOut(player);
        return true;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingDamage(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (FORCED_DEATH.contains(player.getUUID())) {
            return;
        }
        if (isDowned(player)) {
            event.setNewDamage(0.0F);
            shortenTimer(player);
            return;
        }
        if (!Config.KNOCKDOWN_ENABLED.get() || player.isCreative() || player.isSpectator()
                || event.getNewDamage() < player.getHealth()) {
            return;
        }

        // The lethal hit is consumed, then the player mounts their living ragdoll.
        // Keeping 1 HP makes the revive target visible to the normal medical item logic.
        event.setNewDamage(0.0F);
        player.setHealth(1.0F);
        long endTick = player.serverLevel().getGameTime()
                + Config.KNOCKDOWN_BLEED_OUT_SECONDS.get() * 20L;
        DOWNED.put(player.getUUID(), new DownedState(endTick));
        PjmRagdollApi.knockDown(player, 0);
        player.displayClientMessage(Component.translatable("message.pjmbasemod.knockdown.downed"), true);
    }

    /** A hit routed to the physical ragdoll still shortens the owner's bleed-out timer. */
    @SubscribeEvent
    public static void onRagdollDamage(RagdollDamageEvent event) {
        ServerPlayer player = PjmRagdollApi.rider(event.ragdoll());
        if (player != null && isDowned(player)) {
            shortenTimer(player);
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long now = server.overworld().getGameTime();
        Iterator<Map.Entry<UUID, DownedState>> iterator = DOWNED.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, DownedState> entry = iterator.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null || !player.isAlive()) {
                iterator.remove();
                continue;
            }
            if (!PjmRagdollApi.isDown(player)) {
                iterator.remove();
                continue;
            }
            long remaining = entry.getValue().endTick - now;
            if (remaining <= 0L) {
                iterator.remove();
                bleedOut(player);
                continue;
            }
            if (now % 20L == 0L) {
                long seconds = (remaining + 19L) / 20L;
                player.displayClientMessage(Component.translatable(
                        "message.pjmbasemod.knockdown.bleed_out", seconds), true);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && DOWNED.remove(player.getUUID()) != null) {
            PjmRagdollApi.standUp(player);
            killWithoutKnockdown(player);
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            DOWNED.remove(player.getUUID());
        }
    }

    private static void shortenTimer(ServerPlayer player) {
        DownedState state = DOWNED.get(player.getUUID());
        if (state == null) {
            return;
        }
        long now = player.serverLevel().getGameTime();
        long shortened = state.endTick - Config.KNOCKDOWN_DAMAGE_PENALTY_SECONDS.get() * 20L;
        state.endTick = Math.max(now, shortened);
    }

    private static void bleedOut(ServerPlayer player) {
        DOWNED.remove(player.getUUID());
        PjmRagdollApi.standUp(player);
        killWithoutKnockdown(player);
    }

    private static void killWithoutKnockdown(ServerPlayer player) {
        UUID playerId = player.getUUID();
        FORCED_DEATH.add(playerId);
        try {
            player.kill();
        } finally {
            FORCED_DEATH.remove(playerId);
        }
    }

    private static final class DownedState {
        private long endTick;

        private DownedState(long endTick) {
            this.endTick = endTick;
        }
    }
}
