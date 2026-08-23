package ru.liko.pjmbasemod.client.construction;

import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import ru.liko.pjmbasemod.client.rally.ClientRallyMenuState;
import ru.liko.pjmbasemod.client.role.ClientRoleState;
import ru.liko.pjmbasemod.client.squad.ClientSquadState;
import ru.liko.pjmbasemod.common.construction.ConstructionCandidate;
import ru.liko.pjmbasemod.common.construction.ConstructionPlacementEvaluator;
import ru.liko.pjmbasemod.common.construction.ConstructionPlacementGeometry;
import ru.liko.pjmbasemod.common.construction.ConstructionRules;
import ru.liko.pjmbasemod.common.construction.PlacementFailure;
import ru.liko.pjmbasemod.common.construction.PlacementKind;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.ConstructionPlacePacket;
import ru.liko.pjmbasemod.common.network.packet.ConstructionPlacementResultPacket;
import ru.liko.pjmbasemod.common.network.packet.ConstructionZoneSyncPacket;
import ru.liko.pjmbasemod.common.role.CombatRole;

import javax.annotation.Nullable;

/** Единый клиентский placement-режим ралли и отдельного поддона БК. */
public final class PlacementController {

    private static PlacementKind kind;
    private static Vec3 origin;
    private static Vec3 surfaceCenter;
    private static float yaw;
    private static PlacementFailure failure = PlacementFailure.NO_SURFACE;
    private static boolean pending;
    private static int hudTicks;
    private static int serverFailureTicks;

    private PlacementController() {}

    public static void begin(PlacementKind placementKind) {
        Minecraft minecraft = Minecraft.getInstance();
        if (placementKind == null || minecraft.player == null || minecraft.level == null) return;
        // Режим размещения управляется непосредственно из мира: после выбора объекта
        // никакой GUI не должен оставаться поверх preview или задерживать его обновление.
        minecraft.setScreen(null);
        if (active() && pending) {
            show(Component.translatable("message.pjmbasemod.construction.waiting"));
            return;
        }
        kind = placementKind;
        yaw = ConstructionRules.snapYaw(minecraft.player.getYRot());
        origin = null;
        surfaceCenter = null;
        failure = PlacementFailure.NO_SURFACE;
        pending = false;
        hudTicks = 0;
        serverFailureTicks = 0;
        tick(minecraft);
    }

    public static void reset() {
        kind = null;
        origin = null;
        surfaceCenter = null;
        failure = PlacementFailure.NO_SURFACE;
        pending = false;
        serverFailureTicks = 0;
    }

    public static boolean active() {
        return kind != null;
    }

    public static void tick(Minecraft minecraft) {
        if (!active()) return;
        if (minecraft.player == null || minecraft.level == null || minecraft.player.isRemoved()
                || minecraft.player.isSpectator()) {
            reset();
            return;
        }
        if (minecraft.screen != null) {
            // Экран только приостанавливает preview. RadialMenuScreen закрывается
            // с анимацией, поэтому автоотмена здесь гасила только что выбранный ралли.
            return;
        }

        Vec3 eye = minecraft.player.getEyePosition();
        Vec3 end = eye.add(minecraft.player.getViewVector(1.0F)
                .scale(ConstructionRules.MAX_PLACEMENT_DISTANCE));
        BlockHitResult hit = minecraft.level.clip(new ClipContext(eye, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, minecraft.player));
        boolean topSurface = hit.getType() == HitResult.Type.BLOCK && hit.getDirection() == Direction.UP;
        Vec3 surface = topSurface ? hit.getLocation() : end;
        origin = ConstructionPlacementGeometry.originForSurface(kind, surface, yaw);
        surfaceCenter = ConstructionPlacementGeometry.surfaceCenter(kind, origin, yaw);

        PlacementFailure localFailure = validateClient(minecraft, topSurface);
        if (serverFailureTicks > 0) {
            serverFailureTicks--;
        } else {
            failure = localFailure;
        }
        if (++hudTicks >= 8) {
            hudTicks = 0;
            showStatus(minecraft);
        }
    }

    private static PlacementFailure validateClient(Minecraft minecraft, boolean topSurface) {
        if (!ClientSquadState.amLeader()
                || ClientRoleState.currentRoleEnum() != CombatRole.SQUAD_LEADER) {
            return PlacementFailure.NO_PERMISSION;
        }
        if (!minecraft.player.onGround() || minecraft.player.isPassenger() || minecraft.player.isInWater()) {
            return PlacementFailure.NOT_ON_GROUND;
        }
        if (!topSurface) return PlacementFailure.NO_SURFACE;
        Vec3 delta = surfaceCenter.subtract(minecraft.player.getEyePosition());
        if (!ConstructionRules.withinPlacementReach(delta.x, delta.y, delta.z)) {
            return PlacementFailure.TOO_FAR;
        }
        PlacementFailure world = ConstructionPlacementEvaluator.evaluateWorld(
                minecraft.level, kind, origin, yaw, minecraft.player);
        if (world != PlacementFailure.NONE) return world;
        if (kind == PlacementKind.RALLY) {
            return ClientRallyMenuState.remainingSeconds() > 0
                    ? PlacementFailure.COOLDOWN : PlacementFailure.NONE;
        }

        String dimension = minecraft.level.dimension().location().toString();
        int squadId = ClientSquadState.mySquadId();
        ConstructionZoneSyncPacket.Entry zone = ClientConstructionZoneState.forSquad(squadId, dimension);
        if (zone == null) return PlacementFailure.NO_RALLY;
        return ConstructionRules.withinBuildZone(dimension, squadId, surfaceCenter.x, surfaceCenter.z,
                zone.dimension(), zone.squadId(), zone.x(), zone.z(), zone.radius())
                ? PlacementFailure.NONE : PlacementFailure.OUTSIDE_BUILD_ZONE;
    }

    public static boolean confirm() {
        if (!active()) return false;
        if (!pending && failure == PlacementFailure.NONE && origin != null) {
            pending = true;
            PjmNetworking.sendToServer(new ConstructionPlacePacket(
                    kind.id(), origin.x, origin.y, origin.z, yaw));
            show(Component.translatable("message.pjmbasemod.construction.waiting"));
        }
        return true;
    }

    public static boolean cancel() {
        if (!active()) return false;
        if (pending) {
            show(Component.translatable("message.pjmbasemod.construction.waiting"));
            return true;
        }
        reset();
        show(Component.translatable("message.pjmbasemod.construction.cancelled"));
        return true;
    }

    public static boolean rotate(double scrollDelta) {
        if (!active() || scrollDelta == 0.0D) return false;
        yaw = ConstructionRules.snapYaw(yaw + (scrollDelta > 0.0D ? -15.0F : 15.0F));
        serverFailureTicks = 0;
        return true;
    }

    public static boolean keyPressed(int key, int scanCode, int action) {
        if (!active() || action == GLFW.GLFW_RELEASE) return false;
        if (key == GLFW.GLFW_KEY_ESCAPE) return action != GLFW.GLFW_PRESS || cancel();
        if (key == GLFW.GLFW_KEY_R) {
            if (action == GLFW.GLFW_PRESS) {
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft.player != null) yaw = ConstructionRules.snapYaw(minecraft.player.getYRot());
                serverFailureTicks = 0;
            }
            return true;
        }
        InputConstants.Key input = InputConstants.getKey(key, scanCode);
        for (var hotbarKey : Minecraft.getInstance().options.keyHotbarSlots) {
            if (hotbarKey.isActiveAndMatches(input)) return true;
        }
        return false;
    }

    public static void acceptResult(ConstructionPlacementResultPacket packet) {
        if (!active() || packet == null || kind.id() != packet.kind()) return;
        pending = false;
        if (packet.accepted()) {
            PlacementKind placed = kind;
            reset();
            show(Component.translatable(placed == PlacementKind.RALLY
                    ? "message.pjmbasemod.construction.rally_placed"
                    : "message.pjmbasemod.construction.pallet_placed"));
            return;
        }
        failure = PlacementFailure.byId(packet.failure());
        serverFailureTicks = 40;
        show(Component.translatable(failure.translationKey()));
    }

    private static void showStatus(Minecraft minecraft) {
        if (pending) {
            show(Component.translatable("message.pjmbasemod.construction.waiting"));
        } else if (failure == PlacementFailure.NONE) {
            show(Component.translatable("message.pjmbasemod.construction.controls"));
        } else if (failure == PlacementFailure.COOLDOWN) {
            show(Component.translatable(failure.translationKey(), ClientRallyMenuState.timerText()));
        } else {
            show(Component.translatable(failure.translationKey()));
        }
    }

    private static void show(Component component) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) minecraft.player.displayClientMessage(component, true);
    }

    @Nullable
    public static Preview preview() {
        if (!active() || origin == null || surfaceCenter == null) return null;
        return new Preview(new ConstructionCandidate(kind, origin, yaw), surfaceCenter, failure, pending);
    }

    public record Preview(ConstructionCandidate candidate, Vec3 surfaceCenter,
                          PlacementFailure failure, boolean pending) {
        public PlacementKind kind() { return candidate.kind(); }
        public Vec3 origin() { return candidate.origin(); }
        public float yaw() { return candidate.yaw(); }
    }
}
