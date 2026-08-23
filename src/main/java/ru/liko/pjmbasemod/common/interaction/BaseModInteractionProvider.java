package ru.liko.pjmbasemod.common.interaction;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmapi.api.interaction.InteractionAction;
import ru.liko.pjmapi.api.interaction.InteractionContext;
import ru.liko.pjmapi.api.interaction.InteractionProvider;
import ru.liko.pjmapi.api.interaction.ServerInteractionContext;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagManager;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagRules;
import ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier;
import ru.liko.pjmbasemod.common.entity.AmmoBagEntity;
import ru.liko.pjmbasemod.common.entity.NotebookEntity;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;
import ru.liko.pjmbasemod.common.garage.GarageManager;
import ru.liko.pjmbasemod.common.garage.GarageType;
import ru.liko.pjmbasemod.common.init.PjmItems;
import ru.liko.pjmbasemod.common.knockdown.KnockdownManager;
import ru.liko.pjmbasemod.common.knockdown.KnockdownReviveItems;
import ru.liko.pjmbasemod.common.knockdown.KnockdownRules;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.rally.RallyManager;
import ru.liko.pjmbasemod.common.rally.RallyRules;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmragdoll.entity.RagdollEntity;

import java.util.ArrayList;
import java.util.List;

/** Действия BaseMod, подключённые к общему interaction-движку PJM-API. */
public final class BaseModInteractionProvider implements InteractionProvider<Entity> {

    public static final ResourceLocation PROVIDER_ID = id("base_actions");
    private static final ResourceLocation AMMO_REFILL = id("ammo_bag/refill");
    private static final ResourceLocation AMMO_PICKUP = id("ammo_bag/pickup");
    private static final ResourceLocation NOTEBOOK_OPEN = id("notebook/open");
    private static final ResourceLocation RALLY_REFILL = id("rally/refill_ammo");
    private static final ResourceLocation CONSTRUCTION_DISMANTLE = id("construction/dismantle");
    private static final ResourceLocation RALLY_SABOTAGE = id("rally/sabotage");
    private static final ResourceLocation RALLY_STABILIZE = id("rally/stabilize");
    private static final ResourceLocation GARAGE_STORE = id("garage/store_vehicle");
    private static final ResourceLocation KNOCKDOWN_REVIVE = id("knockdown/revive");

    @Override
    public List<InteractionAction> actions(InteractionContext<Entity> context) {
        Entity target = context.target();
        if (target instanceof RagdollEntity ragdoll) {
            boolean hasLivingPlayerRider = ragdoll.getPassengers().stream()
                    .anyMatch(passenger -> passenger instanceof Player player && player.isAlive());
            if (!KnockdownRules.shouldOfferReviveAction(hasLivingPlayerRider)) {
                return List.of();
            }
            boolean canRevive = KnockdownReviveItems.canRevive(
                    context.player().getMainHandItem(), isMedic(context.player()));
            return List.of(action(KNOCKDOWN_REVIVE, "interaction.pjmbasemod.knockdown.revive",
                    canRevive, center(target), -100));
        }
        if (target instanceof AmmoBagEntity bag) return ammoBagActions(context, bag);
        if (target instanceof NotebookEntity) {
            return List.of(action(NOTEBOOK_OPEN, "interaction.pjmbasemod.notebook.open",
                    true, center(target), 0));
        }
        if (target instanceof RallyEntity rally) return rallyActions(context, rally);
        if (holdingNotebook(context) && SbwVehicleClassifier.isVehicleEntity(target)) {
            return List.of(action(GARAGE_STORE, "interaction.pjmbasemod.garage.store_vehicle",
                    true, center(target), 0));
        }
        return List.of();
    }

    @Override
    public void execute(ServerInteractionContext<Entity> context, ResourceLocation actionId) {
        Entity target = context.target();
        if (KNOCKDOWN_REVIVE.equals(actionId) && target instanceof RagdollEntity) {
            KnockdownManager.beginContextRevive(context.player(), target);
        } else if (AMMO_REFILL.equals(actionId) && target instanceof AmmoBagEntity bag) {
            AmmoBagManager.interact(context.player(), bag.getUUID(), false);
        } else if (AMMO_PICKUP.equals(actionId) && target instanceof AmmoBagEntity bag) {
            AmmoBagManager.interact(context.player(), bag.getUUID(), true);
        } else if (NOTEBOOK_OPEN.equals(actionId) && target instanceof NotebookEntity notebook) {
            GarageManager.openGarage(context.player(), notebook);
        } else if (RALLY_REFILL.equals(actionId) && target instanceof RallyEntity rally) {
            if (rally.isStandaloneAmmoPallet()) {
                RallyManager.handleStandaloneAmmoPalletInteract(context.player(), rally);
            } else {
                RallyManager.handleInteract(context.player(), rally.getUUID());
            }
        } else if (CONSTRUCTION_DISMANTLE.equals(actionId) && target instanceof RallyEntity rally) {
            RallyManager.handleDismantle(context.player(), rally);
        } else if (RALLY_SABOTAGE.equals(actionId) && target instanceof RallyEntity rally) {
            RallyManager.handleSabotageStart(context.player(), rally.getUUID());
        } else if (RALLY_STABILIZE.equals(actionId) && target instanceof RallyEntity rally) {
            RallyManager.handleSabotageStop(context.player(), rally.getUUID());
        } else if (GARAGE_STORE.equals(actionId)) {
            GarageType garageType = garageType(context.player().getMainHandItem());
            if (garageType != null && SbwVehicleClassifier.isVehicleEntity(target)) {
                GarageManager.storeVehicle(context.player(), target, garageType);
            }
        }
    }

    private static List<InteractionAction> ammoBagActions(InteractionContext<Entity> context,
                                                           AmmoBagEntity bag) {
        String team = context.player().getTeam() == null
                ? null : Teams.normalize(context.player().getTeam().getName());
        boolean ally = AmmoBagRules.sameTeam(team, bag.teamId());
        boolean owner = AmmoBagRules.isOwner(context.player().getUUID(), bag.ownerId());
        Vec3 anchor = center(bag);
        List<InteractionAction> actions = new ArrayList<>(2);
        actions.add(new InteractionAction(AMMO_REFILL,
                Component.translatable("interaction.pjmbasemod.ammo_bag.refill",
                        bag.remainingUses(), AmmoBagRules.MAX_USES), ally, anchor, 0));
        if (owner) {
            actions.add(action(AMMO_PICKUP, "interaction.pjmbasemod.ammo_bag.pickup",
                    true, anchor, 10));
        }
        return List.copyOf(actions);
    }

    private static List<InteractionAction> rallyActions(InteractionContext<Entity> context,
                                                         RallyEntity rally) {
        String playerTeam = context.player().getTeam() == null
                ? null : Teams.normalize(context.player().getTeam().getName());
        boolean enemy = RallyRules.opposingTeams(playerTeam, rally.teamId());
        boolean ally = RallyRules.alliedTeams(playerTeam, rally.teamId());

        // Враг работает с точкой целиком: поддон не даёт ему обойти подрыв.
        if (!rally.isStandaloneAmmoPallet() && enemy) {
            int seconds = rally.sabotageSecondsLeft();
            String key = rally.sabotageActive()
                    ? "interaction.pjmbasemod.rally.sabotage_active"
                    : "interaction.pjmbasemod.rally.sabotage";
            return List.of(new InteractionAction(RALLY_SABOTAGE,
                    Component.translatable(key, seconds), !rally.sabotageActive(), center(rally), 0));
        }
        if (rally.isStandaloneAmmoPallet() && !ally) return List.of();
        if (ally && context.player().isShiftKeyDown()) {
            return List.of(action(CONSTRUCTION_DISMANTLE,
                    "interaction.pjmbasemod.construction.dismantle", true, center(rally), 0));
        }
        if (!rally.isStandaloneAmmoPallet() && ally && rally.sabotageActive()) {
            return List.of(new InteractionAction(RALLY_STABILIZE,
                    Component.translatable("interaction.pjmbasemod.rally.sabotage_stop",
                            rally.sabotageSecondsLeft()), true, center(rally), 0));
        }

        boolean palletPart = context.hitPartId() != null
                && context.hitPartId().getPath().startsWith("ammo_pallet/");
        if (rally.isStandaloneAmmoPallet() || palletPart && rally.hasAmmoPallet()) {
            Vec3 anchor = rally.isStandaloneAmmoPallet()
                    ? RallyHitboxes.ammoPalletBounds(rally.position(), rally.getYRot()).getCenter()
                    : RallyHitboxes.ammoPalletBounds(
                            rally.position().add(rally.ammoPalletOffset()), rally.getYRot()).getCenter();
            return List.of(new InteractionAction(RALLY_REFILL,
                    Component.translatable("interaction.pjmbasemod.ammo_bag.refill", "∞", "∞"),
                    true, anchor, 0));
        }
        return List.of();
    }

    private static boolean holdingNotebook(InteractionContext<Entity> context) {
        return garageType(context.player().getMainHandItem()) != null;
    }

    private static boolean isMedic(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            return RoleService.currentRole(serverPlayer) == CombatRole.MEDIC;
        }
        return CombatRole.MEDIC.id().equals(PjmNetworking.client().currentRoleId());
    }

    private static GarageType garageType(net.minecraft.world.item.ItemStack stack) {
        if (stack.is(PjmItems.NOTEBOOK.get())) return GarageType.GROUND;
        if (stack.is(PjmItems.NOTEBOOK_AIR.get())) return GarageType.AVIATION;
        return null;
    }

    private static InteractionAction action(ResourceLocation id, String label, boolean enabled,
                                            Vec3 anchor, int order) {
        return new InteractionAction(id, Component.translatable(label), enabled, anchor, order);
    }

    private static Vec3 center(Entity entity) {
        return entity.position().add(0.0D, entity.getBbHeight() * 0.5D, 0.0D);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, path);
    }
}
