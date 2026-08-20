package ru.liko.pjmbasemod.common.medkit;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import ru.liko.pjmbasemod.common.compat.TraumaCompat;
import ru.liko.pjmbasemod.common.init.PjmItems;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Серверно-авторитетное непрерывное лечение аптечкой медика. */
public final class MedkitManager {

    private static final Map<UUID, AllyTreatment> ALLY_TREATMENTS = new HashMap<>();

    private MedkitManager() {}

    /** C→S keepalive удержания ЛКМ на союзнике; {@code active=false} завершает лечение. */
    public static void handleAllyUse(ServerPlayer medic, int entityId, boolean active) {
        if (medic == null) return;
        if (!active) {
            stop(medic);
            return;
        }
        if (!(medic.serverLevel().getEntity(entityId) instanceof ServerPlayer patient)
                || patient == medic) {
            stop(medic);
            return;
        }

        Denial denial = denial(medic, patient, true);
        if (denial != null) {
            if (!ALLY_TREATMENTS.containsKey(medic.getUUID())) notifyDenial(medic, denial);
            stop(medic);
            return;
        }

        long now = medic.serverLevel().getGameTime();
        AllyTreatment previous = ALLY_TREATMENTS.get(medic.getUUID());
        long nextPulse = previous != null && previous.patientId().equals(patient.getUUID())
                ? previous.nextPulseTick()
                : now + MedkitRules.HEAL_PULSE_TICKS;
        boolean started = previous == null || !previous.patientId().equals(patient.getUUID());
        ALLY_TREATMENTS.put(medic.getUUID(), new AllyTreatment(patient.getUUID(), now, nextPulse));

        if (started) medic.awardStat(Stats.ITEM_USED.get(PjmItems.MEDKIT.get()));
        if (!medic.isUsingItem() || medic.getUsedItemHand() != InteractionHand.MAIN_HAND) {
            medic.startUsingItem(InteractionHand.MAIN_HAND);
        }
    }

    /** Вызывается каждый серверный тик игрока; лечит только пока клиент подтверждает удержание. */
    public static void onPlayerTick(ServerPlayer medic) {
        AllyTreatment treatment = medic == null ? null : ALLY_TREATMENTS.get(medic.getUUID());
        if (treatment == null) return;

        long now = medic.serverLevel().getGameTime();
        if (MedkitRules.keepaliveExpired(treatment.lastKeepaliveTick(), now)) {
            stop(medic);
            return;
        }
        ServerPlayer patient = medic.getServer() == null
                ? null
                : medic.getServer().getPlayerList().getPlayer(treatment.patientId());
        if (patient == null || denial(medic, patient, true) != null) {
            stop(medic);
            return;
        }
        if (now < treatment.nextPulseTick()) return;

        if (!heal(patient)) {
            stop(medic);
            return;
        }
        ALLY_TREATMENTS.put(medic.getUUID(), treatment.withNextPulse(
                now + MedkitRules.HEAL_PULSE_TICKS));
        if (patient.getHealth() + 1.0e-4F >= patient.getMaxHealth()) stop(medic);
    }

    public static boolean canStartSelfTreatment(ServerPlayer medic, boolean notify) {
        Denial denial = denial(medic, medic, false);
        if (denial == null) return true;
        if (notify) notifyDenial(medic, denial);
        return false;
    }

    /** Один импульс самостоятельного лечения при удержании ПКМ. */
    public static boolean healSelf(ServerPlayer medic) {
        if (!canStartSelfTreatment(medic, false)) return false;
        return heal(medic);
    }

    public static boolean isTreatingAlly(ServerPlayer medic) {
        return medic != null && ALLY_TREATMENTS.containsKey(medic.getUUID());
    }

    public static void onPlayerLogout(ServerPlayer player) {
        if (player == null) return;
        UUID playerId = player.getUUID();
        stop(player);
        var affectedMedics = ALLY_TREATMENTS.entrySet().stream()
                .filter(entry -> entry.getValue().patientId().equals(playerId))
                .map(Map.Entry::getKey)
                .toList();
        if (player.getServer() == null) {
            ALLY_TREATMENTS.keySet().removeAll(affectedMedics);
            return;
        }
        for (UUID medicId : affectedMedics) {
            ServerPlayer medic = player.getServer().getPlayerList().getPlayer(medicId);
            if (medic == null) ALLY_TREATMENTS.remove(medicId);
            else stop(medic);
        }
    }

    public static void clear() {
        ALLY_TREATMENTS.clear();
    }

    private static boolean heal(ServerPlayer patient) {
        float amount = MedkitRules.pulseAmount(patient.getHealth(), patient.getMaxHealth());
        if (amount <= 0.0F) return false;
        patient.heal(amount);
        patient.serverLevel().sendParticles(ParticleTypes.HEART,
                patient.getX(), patient.getY() + patient.getBbHeight() * 0.75D, patient.getZ(),
                1, 0.18D, 0.18D, 0.18D, 0.0D);
        return true;
    }

    private static Denial denial(ServerPlayer medic, ServerPlayer patient, boolean allyTreatment) {
        if (medic == null || patient == null) return Denial.UNAVAILABLE;
        boolean medicRole = MedkitRules.isMedic(RoleService.currentRoleId(medic));
        boolean sameTeam = !allyTreatment || MedkitRules.sameTeam(
                Teams.resolvePlayerTeamId(medic), Teams.resolvePlayerTeamId(patient));
        boolean patientAlive = patient.isAlive() && !patient.isSpectator();
        boolean patientDowned = TraumaCompat.isDowned(patient);
        if (!MedkitRules.canTreat(medicRole, sameTeam, patientAlive, patientDowned,
                patient.getHealth(), patient.getMaxHealth())) {
            if (!medicRole) return Denial.MEDIC_ONLY;
            if (!sameTeam) return Denial.ALLIES_ONLY;
            if (!patientAlive) return Denial.UNAVAILABLE;
            if (patientDowned) return Denial.DOWNED;
            return Denial.FULL_HEALTH;
        }
        if (!medic.isAlive() || medic.isSpectator() || TraumaCompat.isDowned(medic)) return Denial.UNAVAILABLE;
        if (!medic.getMainHandItem().is(PjmItems.MEDKIT.get()) && allyTreatment) return Denial.UNAVAILABLE;
        if (allyTreatment) {
            if (medic.level() != patient.level()
                    || !medic.canInteractWithEntity(patient.getBoundingBox(), 1.0D)
                    || !medic.hasLineOfSight(patient)) {
                return Denial.TOO_FAR;
            }
        }
        return null;
    }

    private static void stop(ServerPlayer medic) {
        if (medic == null || ALLY_TREATMENTS.remove(medic.getUUID()) == null) return;
        if (medic.isUsingItem() && medic.getUseItem().is(PjmItems.MEDKIT.get())) medic.stopUsingItem();
    }

    private static void notifyDenial(ServerPlayer medic, Denial denial) {
        medic.displayClientMessage(Component.translatable(denial.translationKey)
                .withStyle(ChatFormatting.YELLOW), true);
    }

    private enum Denial {
        MEDIC_ONLY("message.pjmbasemod.medkit.medic_only"),
        ALLIES_ONLY("message.pjmbasemod.medkit.allies_only"),
        DOWNED("message.pjmbasemod.medkit.downed"),
        FULL_HEALTH("message.pjmbasemod.medkit.full_health"),
        TOO_FAR("message.pjmbasemod.medkit.too_far"),
        UNAVAILABLE("message.pjmbasemod.medkit.unavailable");

        private final String translationKey;

        Denial(String translationKey) {
            this.translationKey = translationKey;
        }
    }

    private record AllyTreatment(UUID patientId, long lastKeepaliveTick, long nextPulseTick) {
        private AllyTreatment withNextPulse(long tick) {
            return new AllyTreatment(patientId, lastKeepaliveTick, tick);
        }
    }
}
