package ru.liko.pjmbasemod.common.knockdown;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier;
import ru.liko.pjmbasemod.common.match.MatchManager;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KnockdownMarkerPacket;
import ru.liko.pjmbasemod.common.network.packet.KnockdownReviverPacket;
import ru.liko.pjmbasemod.common.network.packet.KnockdownSelfPacket;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.squad.Squad;
import ru.liko.pjmbasemod.common.squad.SquadManager;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.trauma.Config;
import ru.liko.pjmbasemod.trauma.common.item.MedicalItem;
import ru.liko.pjmragdoll.api.PjmRagdollApi;
import ru.liko.pjmragdoll.api.event.RagdollDamageEvent;
import ru.liko.pjmragdoll.entity.RagdollEntity;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server-authoritative state machine нокдауна. Клиент отправляет только intents. */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class KnockdownManager {
    private static final long REVIVE_KEEPALIVE_GRACE_TICKS = 10L;
    private static final long REVIVE_SPRINT_LOCK_TICKS = 100L;

    private static final Map<UUID, DownedSession> SESSIONS = new HashMap<>();
    private static final Map<UUID, DownedAttribution> ATTRIBUTION = new HashMap<>();
    private static final Map<UUID, FinalDeathContext> FINAL_DEATHS = new HashMap<>();
    private static final Map<UUID, Long> REVIVE_KEEPALIVES = new HashMap<>();
    private static final Map<UUID, Long> SPRINT_LOCKS = new HashMap<>();
    private static final Map<RevivePair, Long> REVIVE_REWARDS = new HashMap<>();
    private static final Map<UUID, Map<String, Long>> ENVIRONMENTAL_DAMAGE = new HashMap<>();
    private static final Map<UUID, Long> VEHICLE_DESTRUCTION = new HashMap<>();
    private static final Set<UUID> FORCED_DEATHS = new HashSet<>();

    private KnockdownManager() {}

    public static boolean isDowned(Player player) {
        return player instanceof ServerPlayer serverPlayer && SESSIONS.containsKey(player.getUUID())
                && PjmRagdollApi.bodyOf(serverPlayer) != null;
    }

    @Nullable
    public static DownedSession session(ServerPlayer player) {
        return player == null ? null : SESSIONS.get(player.getUUID());
    }

    @Nullable
    public static FinalDeathContext finalDeathContext(ServerPlayer player) {
        return player == null ? null : FINAL_DEATHS.get(player.getUUID());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingDamage(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) return;
        if (FORCED_DEATHS.contains(player.getUUID())) return;
        if (event.getNewDamage() > 0.0F) cancelActiveReviveBy(player, null);

        DownedSession existing = SESSIONS.get(player.getUUID());
        if (existing != null) {
            float amount = event.getNewDamage();
            event.setNewDamage(0.0F);
            applyDownedDamage(player, existing, event.getSource(), amount);
            return;
        }

        KnockdownRules.DamageContext context = new KnockdownRules.DamageContext(
                Config.KNOCKDOWN_ENABLED.get(), eligiblePhase(player), player.isCreative(), player.isSpectator(),
                player.getHealth(), event.getNewDamage(), lethalCause(player, event.getSource()),
                explosionDistance(player, event.getSource()),
                Config.KNOCKDOWN_INSTANT_EXPLOSION_RADIUS.get(),
                Config.KNOCKDOWN_INSTANT_OVERKILL_MARGIN.get().floatValue());
        if (KnockdownRules.decideDamage(context) != KnockdownRules.DamageDecision.KNOCKDOWN) return;

        start(player, event.getSource(), event);
    }

    @SubscribeEvent
    public static void onRagdollDamage(RagdollDamageEvent event) {
        ServerPlayer player = PjmRagdollApi.rider(event.ragdoll());
        DownedSession session = player == null ? null : SESSIONS.get(player.getUUID());
        if (session != null) applyDownedDamage(player, session, event.source(), event.amount());
    }

    public static void handleMedicCall(ServerPlayer player) {
        DownedSession session = session(player);
        if (session == null) return;
        long now = player.serverLevel().getGameTime();
        if (!session.callMedic(now, seconds(Config.KNOCKDOWN_MEDIC_CALL_COOLDOWN_SECONDS.get()))) return;
        player.displayClientMessage(Component.translatable("message.pjmbasemod.knockdown.medic_called"), true);
        syncAllViewers(player.getServer());
    }

    public static void handleRevive(ServerPlayer reviver, int bodyEntityId, boolean active) {
        if (reviver == null) return;
        if (!active) {
            cancelReviveBy(reviver);
            return;
        }
        Entity entity = reviver.serverLevel().getEntity(bodyEntityId);
        ServerPlayer patient = PjmRagdollApi.rider(entity);
        DownedSession session = patient == null ? null : SESSIONS.get(patient.getUUID());
        if (!validRevive(reviver, patient, session, entity)) {
            cancelReviveBy(reviver);
            return;
        }
        if (session.phase() == DownedSession.Phase.REVIVING
                && !reviver.getUUID().equals(session.reviverId())) return;
        cancelActiveReviveBy(reviver, patient.getUUID());
        boolean medic = RoleService.currentRole(reviver) == CombatRole.MEDIC;
        long duration = KnockdownRules.reviveDurationTicks(medic,
                Config.KNOCKDOWN_ALLY_REVIVE_SECONDS.get(), Config.KNOCKDOWN_MEDIC_REVIVE_SECONDS.get());
        long now = reviver.serverLevel().getGameTime();
        if (!session.beginRevive(reviver.getUUID(), now, duration)) return;
        REVIVE_KEEPALIVES.put(reviver.getUUID(), now);
        syncSession(patient, session, now);
        syncAllViewers(reviver.getServer());
    }

    public static void handleSurrender(ServerPlayer player, boolean active) {
        DownedSession session = session(player);
        if (session == null) return;
        if (!active) {
            session.cancelSurrender();
            syncSelf(player, session, player.serverLevel().getGameTime());
            return;
        }
        long unlock = session.downedAtTick() + seconds(Config.KNOCKDOWN_GIVE_UP_DELAY_SECONDS.get());
        session.beginSurrender(player.serverLevel().getGameTime(), unlock);
        syncSelf(player, session, player.serverLevel().getGameTime());
    }

    /** Запуск из contextual interaction; последующие keepalive приходят отдельным C→S packet. */
    public static void beginContextRevive(ServerPlayer reviver, Entity body) {
        if (body != null) handleRevive(reviver, body.getId(), true);
    }

    /** OP-диагностика: создаёт реальную сессию, но не зависит от фазы матча и летального урона. */
    public static boolean debugKnockDown(ServerPlayer player) {
        if (player == null || !KnockdownRules.canStartDebugKnockdown(
                player.isAlive(), player.isSpectator(), isDowned(player))) return false;
        return start(player, player.damageSources().magic(), null);
    }

    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        long now = server.overworld().getGameTime();
        for (UUID playerId : List.copyOf(SESSIONS.keySet())) {
            DownedSession session = SESSIONS.get(playerId);
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (session == null || player == null) continue;
            RagdollEntity body = PjmRagdollApi.bodyOf(player);
            if (!player.isAlive() || body == null || !body.getUUID().equals(session.bodyId())) {
                forceDeath(player, EndReason.BODY_LOST);
                continue;
            }
            if (session.endTick() <= now) {
                forceDeath(player, EndReason.BLED_OUT);
                continue;
            }
            if (session.phase() == DownedSession.Phase.REVIVING) {
                ServerPlayer reviver = server.getPlayerList().getPlayer(session.reviverId());
                long keepalive = REVIVE_KEEPALIVES.getOrDefault(session.reviverId(), Long.MIN_VALUE);
                if (reviver == null || now - keepalive > REVIVE_KEEPALIVE_GRACE_TICKS
                        || !validRevive(reviver, player, session, body)) {
                    cancelRevive(player, session);
                } else if (session.reviveComplete(now)) {
                    completeRevive(reviver, player, session, now);
                    continue;
                }
            }
            if (session.surrenderComplete(now, seconds(Config.KNOCKDOWN_GIVE_UP_HOLD_SECONDS.get()))) {
                forceDeath(player, EndReason.GAVE_UP);
                continue;
            }
            if (now % 20L == 0L) syncSession(player, session, now);
        }
        if (now % 20L == 0L) syncAllViewers(server);
        VEHICLE_DESTRUCTION.entrySet().removeIf(entry -> entry.getValue() < now);
        SPRINT_LOCKS.entrySet().removeIf(entry -> entry.getValue() < now);
        REVIVE_REWARDS.entrySet().removeIf(entry -> entry.getValue() < now);
    }

    public static void onPlayerTick(ServerPlayer player) {
        if (player == null) return;
        long now = player.serverLevel().getGameTime();
        if (SPRINT_LOCKS.getOrDefault(player.getUUID(), 0L) > now) player.setSprinting(false);
        if (KnockdownRecovery.marked(player) && !SESSIONS.containsKey(player.getUUID())
                && player.isAlive() && !FORCED_DEATHS.contains(player.getUUID())) {
            forceDeath(player, EndReason.RECOVERY);
        }
    }

    public static void onLogout(ServerPlayer player) {
        if (SESSIONS.containsKey(player.getUUID())) {
            forceDeath(player, EndReason.LOGOUT);
        } else {
            cancelReviveBy(player);
        }
    }

    public static void onRespawn(ServerPlayer player) {
        cleanup(player, true);
    }

    public static void onDeath(ServerPlayer player) {
        cleanup(player, true);
    }

    public static void onServerStopping(MinecraftServer server) {
        for (UUID playerId : List.copyOf(SESSIONS.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player != null) PjmRagdollApi.standUp(player);
        }
        clearRuntime();
    }

    /** RESULTS не должны порождать новый kill/deploy lifecycle. */
    public static void closeForResults(MinecraftServer server) {
        for (UUID playerId : List.copyOf(SESSIONS.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player != null) cleanup(player, true);
        }
        clearRuntime();
        syncAllViewers(server);
    }

    public static void closeEliminatedTeam(MinecraftServer server, String teamId) {
        for (UUID playerId : List.copyOf(SESSIONS.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player != null && teamId.equals(Teams.resolvePlayerTeamId(player))) {
                forceDeath(player, EndReason.ELIMINATED);
            }
        }
    }

    public static void forceDeath(ServerPlayer player, EndReason reason) {
        DownedAttribution attribution = ATTRIBUTION.get(player.getUUID());
        DamageSource source = attribution == null
                ? player.damageSources().genericKill() : attribution.effectiveSource();
        UUID killer = attribution == null ? null : attribution.effectiveAttackerId();
        cleanup(player, true);
        FINAL_DEATHS.put(player.getUUID(), new FinalDeathContext(killer, source));
        FORCED_DEATHS.add(player.getUUID());
        try {
            player.kill();
        } finally {
            FORCED_DEATHS.remove(player.getUUID());
            FINAL_DEATHS.remove(player.getUUID());
        }
    }

    /** Вызывается в точный момент destroy SBW до урона пассажирам. */
    public static void markVehicleDestructionPassengers(Entity vehicle) {
        if (vehicle == null || vehicle.level().isClientSide()) return;
        long expires = vehicle.level().getGameTime() + 20L;
        for (Entity passenger : vehicle.getPassengers()) {
            if (passenger instanceof ServerPlayer player) {
                VEHICLE_DESTRUCTION.put(player.getUUID(), expires);
            }
        }
    }

    private static boolean start(ServerPlayer player, DamageSource source,
                                 @Nullable LivingDamageEvent.Pre event) {
        KnockdownRecovery.mark(player);
        RagdollEntity body = null;
        try {
            body = PjmRagdollApi.knockDown(player, 0);
            if (body == null || player.getVehicle() != body) throw new IllegalStateException("ragdoll mount failed");
            long now = player.serverLevel().getGameTime();
            DownedSession session = DownedSession.start(player.getUUID(), body.getUUID(), now,
                    now + seconds(Config.KNOCKDOWN_BLEED_OUT_SECONDS.get()));
            SESSIONS.put(player.getUUID(), session);
            ATTRIBUTION.put(player.getUUID(), new DownedAttribution(
                    responsiblePlayerId(player, source), source, null, null));
            if (event != null) event.setNewDamage(0.0F);
            player.setHealth(1.0F);
            player.displayClientMessage(Component.translatable("message.pjmbasemod.knockdown.downed"), true);
            syncSelf(player, session, now);
            return true;
        } catch (RuntimeException failure) {
            if (body != null) body.discard();
            PjmRagdollApi.standUp(player);
            SESSIONS.remove(player.getUUID());
            ATTRIBUTION.remove(player.getUUID());
            KnockdownRecovery.clear(player);
            Pjmbasemod.LOGGER.error("Не удалось создать физическое тело нокдауна для {}",
                    player.getGameProfile().getName(), failure);
            return false;
        }
    }

    private static void applyDownedDamage(ServerPlayer player, DownedSession session,
                                          DamageSource source, float amount) {
        if (!(amount > 0.0F)) return;
        long now = player.serverLevel().getGameTime();
        UUID attacker = responsiblePlayerId(player, source);
        if (attacker == null) {
            String key = source.typeHolder().unwrapKey().map(ResourceKey::location)
                    .map(Object::toString).orElse("unknown");
            Map<String, Long> limits = ENVIRONMENTAL_DAMAGE.computeIfAbsent(player.getUUID(), id -> new HashMap<>());
            if (!KnockdownRules.acceptRateLimitedEvent(now, limits.get(key), 20L)) return;
            limits.put(key, now);
        } else {
            ATTRIBUTION.computeIfPresent(player.getUUID(), (id, old) -> old.finish(attacker, source));
        }
        KnockdownRules.DamageDecision decision = KnockdownRules.decideDamage(
                new KnockdownRules.DamageContext(true, true, false, false,
                        player.getHealth(), amount, lethalCause(player, source),
                        explosionDistance(player, source),
                        Config.KNOCKDOWN_INSTANT_EXPLOSION_RADIUS.get(),
                        Config.KNOCKDOWN_INSTANT_OVERKILL_MARGIN.get().floatValue()));
        if (decision == KnockdownRules.DamageDecision.INSTANT_DEATH) {
            forceDeath(player, EndReason.FINISHED);
            return;
        }
        long penalty = KnockdownRules.damagePenaltyTicks(amount,
                Config.KNOCKDOWN_DAMAGE_SECONDS_PER_POINT.get(),
                Config.KNOCKDOWN_DAMAGE_MAX_PENALTY_SECONDS.get());
        session.shortenBleedOut(now, penalty);
        if (session.endTick() <= now) forceDeath(player, EndReason.FINISHED);
    }

    private static boolean validRevive(ServerPlayer reviver, @Nullable ServerPlayer patient,
                                       @Nullable DownedSession session, @Nullable Entity body) {
        if (patient == null || session == null || body == null || reviver == patient
                || !reviver.isAlive() || reviver.isSpectator() || isDowned(reviver)
                || !body.getUUID().equals(session.bodyId()) || patient.getVehicle() != body) return false;
        String team = Teams.resolvePlayerTeamId(reviver);
        if (team == null || !team.equals(Teams.resolvePlayerTeamId(patient))) return false;
        ItemStack held = reviver.getMainHandItem();
        if (!(held.getItem() instanceof MedicalItem medical)
                || medical.getMedicalType() != MedicalItem.MedicalType.BANDAGE) return false;
        double range = Config.KNOCKDOWN_INTERACTION_RANGE.get();
        return reviver.distanceToSqr(body) <= range * range && reviver.hasLineOfSight(body);
    }

    private static void completeRevive(ServerPlayer reviver, ServerPlayer patient,
                                       DownedSession session, long now) {
        ItemStack bandage = reviver.getMainHandItem();
        if (!reviver.isCreative()) bandage.shrink(1);
        RevivePair pair = new RevivePair(reviver.getUUID(), patient.getUUID());
        if (REVIVE_REWARDS.getOrDefault(pair, 0L) <= now) {
            RankService.handleRevive(reviver, patient);
            REVIVE_REWARDS.put(pair, now + seconds(Config.KNOCKDOWN_REVIVE_REWARD_COOLDOWN_SECONDS.get()));
        }
        cleanup(patient, true);
        patient.setHealth(Math.max(1.0F,
                patient.getMaxHealth() * Config.KNOCKDOWN_REVIVE_HEALTH_PERCENT.get().floatValue()));
        SPRINT_LOCKS.put(patient.getUUID(), now + REVIVE_SPRINT_LOCK_TICKS);
        patient.displayClientMessage(Component.translatable("message.pjmbasemod.knockdown.revived"), true);
        PjmNetworking.sendToPlayer(reviver, KnockdownReviverPacket.empty());
        syncAllViewers(patient.getServer());
    }

    private static void cancelReviveBy(ServerPlayer reviver) {
        if (cancelActiveReviveBy(reviver, null)) return;
        PjmNetworking.sendToPlayer(reviver, KnockdownReviverPacket.empty());
    }

    private static boolean cancelActiveReviveBy(ServerPlayer reviver, @Nullable UUID exceptPatientId) {
        for (DownedSession session : SESSIONS.values()) {
            if (!reviver.getUUID().equals(session.reviverId())) continue;
            if (session.playerId().equals(exceptPatientId)) continue;
            ServerPlayer patient = reviver.getServer().getPlayerList().getPlayer(session.playerId());
            if (patient != null) cancelRevive(patient, session);
            return true;
        }
        return false;
    }

    private static void cancelRevive(ServerPlayer patient, DownedSession session) {
        UUID reviverId = session.reviverId();
        if (reviverId == null || !session.cancelRevive(reviverId)) return;
        REVIVE_KEEPALIVES.remove(reviverId);
        ServerPlayer reviver = patient.getServer().getPlayerList().getPlayer(reviverId);
        if (reviver != null) PjmNetworking.sendToPlayer(reviver, KnockdownReviverPacket.empty());
        syncSession(patient, session, patient.serverLevel().getGameTime());
        syncAllViewers(patient.getServer());
    }

    private static void cleanup(ServerPlayer player, boolean clearRecovery) {
        DownedSession removed = SESSIONS.remove(player.getUUID());
        ATTRIBUTION.remove(player.getUUID());
        ENVIRONMENTAL_DAMAGE.remove(player.getUUID());
        if (removed != null && removed.reviverId() != null) {
            REVIVE_KEEPALIVES.remove(removed.reviverId());
            ServerPlayer reviver = player.getServer().getPlayerList().getPlayer(removed.reviverId());
            if (reviver != null) PjmNetworking.sendToPlayer(reviver, KnockdownReviverPacket.empty());
        }
        PjmRagdollApi.standUp(player);
        if (clearRecovery) KnockdownRecovery.clear(player);
        PjmNetworking.sendToPlayer(player, KnockdownSelfPacket.empty());
    }

    private static void clearRuntime() {
        SESSIONS.clear();
        ATTRIBUTION.clear();
        REVIVE_KEEPALIVES.clear();
        ENVIRONMENTAL_DAMAGE.clear();
        VEHICLE_DESTRUCTION.clear();
        FINAL_DEATHS.clear();
        FORCED_DEATHS.clear();
        SPRINT_LOCKS.clear();
        REVIVE_REWARDS.clear();
    }

    private static void syncSession(ServerPlayer player, DownedSession session, long now) {
        syncSelf(player, session, now);
        if (session.reviverId() == null) return;
        ServerPlayer reviver = player.getServer().getPlayerList().getPlayer(session.reviverId());
        RagdollEntity body = PjmRagdollApi.bodyOf(player);
        if (reviver != null && body != null) {
            int remaining = (int) Math.max(0L,
                    session.reviveDurationTicks() - (now - session.reviveStartedTick()));
            PjmNetworking.sendToPlayer(reviver, new KnockdownReviverPacket(true, body.getId(),
                    session.reviveProgress(now), remaining));
        }
    }

    private static void syncSelf(ServerPlayer player, DownedSession session, long now) {
        int callCooldown = session.lastMedicCallTick() == Long.MIN_VALUE ? 0 : (int) Math.max(0L,
                session.lastMedicCallTick() + seconds(Config.KNOCKDOWN_MEDIC_CALL_COOLDOWN_SECONDS.get()) - now);
        int surrenderUnlock = (int) Math.max(0L,
                session.downedAtTick() + seconds(Config.KNOCKDOWN_GIVE_UP_DELAY_SECONDS.get()) - now);
        float surrender = session.surrenderStartedTick() < 0L ? 0.0F : KnockdownRules.progress(now,
                session.surrenderStartedTick(), seconds(Config.KNOCKDOWN_GIVE_UP_HOLD_SECONDS.get()));
        String reviverName = "";
        if (session.reviverId() != null) {
            ServerPlayer reviver = player.getServer().getPlayerList().getPlayer(session.reviverId());
            if (reviver != null) reviverName = reviver.getGameProfile().getName();
        }
        PjmNetworking.sendToPlayer(player, new KnockdownSelfPacket(true,
                (int) Math.max(0L, session.endTick() - now), callCooldown, surrenderUnlock,
                surrender, session.phase() == DownedSession.Phase.REVIVING,
                reviverName, session.reviveProgress(now)));
    }

    private static void syncAllViewers(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            List<KnockdownMarkerPacket.Marker> markers = new ArrayList<>();
            int viewerSquad = squadId(viewer);
            boolean medic = RoleService.currentRole(viewer) == CombatRole.MEDIC;
            for (DownedSession session : SESSIONS.values()) {
                if (!session.medicCalled()) continue;
                ServerPlayer patient = server.getPlayerList().getPlayer(session.playerId());
                RagdollEntity body = patient == null ? null : PjmRagdollApi.bodyOf(patient);
                if (patient == null || body == null) continue;
                boolean visible = KnockdownRules.canSeeMarker(new KnockdownRules.MarkerContext(
                        Teams.resolvePlayerTeamId(viewer), viewerSquad, medic,
                        viewer.isAlive() && !viewer.isSpectator() && !isDowned(viewer),
                        Teams.resolvePlayerTeamId(patient), squadId(patient),
                        viewer.serverLevel().dimension().equals(patient.serverLevel().dimension()),
                        viewer.distanceTo(body), Config.KNOCKDOWN_MARKER_RANGE.get()));
                if (!visible) continue;
                long now = viewer.serverLevel().getGameTime();
                markers.add(new KnockdownMarkerPacket.Marker(body.getUUID(), body.getId(),
                        patient.getGameProfile().getName(), body.level().dimension().location().toString(),
                        body.getX(), body.getY() + body.getBbHeight(), body.getZ(),
                        (int) Math.max(0L, session.endTick() - now),
                        session.phase() == DownedSession.Phase.REVIVING
                                ? KnockdownMarkerPacket.Phase.REVIVING : KnockdownMarkerPacket.Phase.CALLED,
                        session.reviveProgress(now)));
            }
            PjmNetworking.sendToPlayer(viewer, new KnockdownMarkerPacket(markers));
        }
    }

    private static boolean eligiblePhase(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (!ru.liko.pjmbasemod.Config.isMatchEnabled()) return true;
        String team = Teams.resolvePlayerTeamId(player);
        return MatchManager.isBattle(server) && !MatchManager.isTeamEliminated(server, team);
    }

    private static KnockdownRules.LethalCause lethalCause(ServerPlayer player, DamageSource source) {
        if (source.is(DamageTypes.FELL_OUT_OF_WORLD)) return KnockdownRules.LethalCause.VOID;
        if (source.is(DamageTypes.GENERIC_KILL)) return KnockdownRules.LethalCause.COMMAND_KILL;
        if (VEHICLE_DESTRUCTION.getOrDefault(player.getUUID(), 0L) >= player.serverLevel().getGameTime()) {
            return KnockdownRules.LethalCause.VEHICLE_DESTRUCTION;
        }
        if (source.is(DamageTypeTags.IS_EXPLOSION)) return KnockdownRules.LethalCause.EXPLOSION;
        return KnockdownRules.LethalCause.ORDINARY;
    }

    private static double explosionDistance(ServerPlayer player, DamageSource source) {
        if (!source.is(DamageTypeTags.IS_EXPLOSION)) return Double.POSITIVE_INFINITY;
        Vec3 position = source.getSourcePosition();
        return position == null ? Double.POSITIVE_INFINITY : player.position().distanceTo(position);
    }

    @Nullable
    private static UUID responsiblePlayerId(ServerPlayer victim, DamageSource source) {
        Entity responsible = source.getEntity();
        if (responsible instanceof ServerPlayer player) return player.getUUID();
        Entity vehicle = SbwVehicleClassifier.isVehicleEntity(responsible) ? responsible
                : SbwVehicleClassifier.isVehicleEntity(source.getDirectEntity()) ? source.getDirectEntity() : null;
        if (vehicle != null) {
            if (vehicle.getControllingPassenger() instanceof ServerPlayer driver) return driver.getUUID();
            for (Entity passenger : vehicle.getPassengers()) {
                if (passenger instanceof ServerPlayer player) return player.getUUID();
            }
        }
        return victim.getKillCredit() instanceof ServerPlayer player ? player.getUUID() : null;
    }

    private static int squadId(ServerPlayer player) {
        Squad squad = SquadManager.squadOf(player);
        return squad == null ? -1 : squad.id();
    }

    private static long seconds(int value) {
        return Math.max(0L, value) * 20L;
    }

    private record RevivePair(UUID reviverId, UUID patientId) {}

    public enum EndReason {
        BLED_OUT,
        GAVE_UP,
        FINISHED,
        BODY_LOST,
        LOGOUT,
        RECOVERY,
        ELIMINATED
    }
}
