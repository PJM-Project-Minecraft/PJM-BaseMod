package ru.liko.pjmbasemod.common.parkour;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3d;
import ru.liko.pjmapi.api.hitbox.HitboxFrame;
import ru.liko.pjmapi.api.hitbox.HitboxPart;
import ru.liko.pjmapi.api.hitbox.HitboxRole;
import ru.liko.pjmapi.api.hitbox.HitboxSample;
import ru.liko.pjmapi.api.hitbox.Obb;
import ru.liko.pjmapi.api.animation.HumanoidPose;
import ru.liko.pjmapi.api.animation.PlayerAnimationPoses;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.network.packet.VaultAnimationPacket;
import ru.liko.pjmragdoll.api.BonePart;
import ru.liko.pjmragdoll.entity.RagdollEntity;

/**
 * Server-authoritative OBB frame matching the animated player root. It replaces
 * the static upright player box only while an animation is active; otherwise
 * vanilla collision and hit detection remain untouched.
 */
public final class PlayerAnimationHitboxes {

    private static final ResourceLocation BASE = ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "player_pose/");
    private static final Vector3d HEAD = new Vector3d(0.0, 1.640625, 0.0);
    private static final Vector3d TORSO = new Vector3d(0.0, 1.0546875, 0.0);
    private static final Vector3d LEFT_ARM = new Vector3d(0.3515625, 1.0546875, 0.0);
    private static final Vector3d RIGHT_ARM = new Vector3d(-0.3515625, 1.0546875, 0.0);
    private static final Vector3d LEFT_LEG = new Vector3d(0.1171875, 0.3515625, 0.0);
    private static final Vector3d RIGHT_LEG = new Vector3d(-0.1171875, 0.3515625, 0.0);
    private static final Vector3d HEAD_HALF = new Vector3d(0.234375, 0.234375, 0.234375);
    private static final Vector3d TORSO_HALF = new Vector3d(0.234375, 0.3515625, 0.1171875);
    private static final Vector3d LIMB_HALF = new Vector3d(0.1171875, 0.3515625, 0.1171875);
    /** Three 0.9375-scaled player-model pixels, kept in sync with RagdollGrab. */
    private static final double LIMB_HAND_GRIP_INSET = 3.0D * 0.9375D / 16.0D;
    private static final Vector3d ARM_DOWN = new Vector3d(0.0, -LIMB_HALF.y, 0.0);
    private static final Vector3d ARM_LEFT_PIVOT = new Vector3d(LEFT_ARM.x, LEFT_ARM.y + LIMB_HALF.y, LEFT_ARM.z);
    private static final Vector3d ARM_RIGHT_PIVOT = new Vector3d(RIGHT_ARM.x, RIGHT_ARM.y + LIMB_HALF.y, RIGHT_ARM.z);
    private static final Vector3d LEG_LEFT_PIVOT = new Vector3d(LEFT_LEG.x, LEFT_LEG.y + LIMB_HALF.y, LEFT_LEG.z);
    private static final Vector3d LEG_RIGHT_PIVOT = new Vector3d(RIGHT_LEG.x, RIGHT_LEG.y + LIMB_HALF.y, RIGHT_LEG.z);
    // Exact vanilla HumanoidModel cubes in model pixels.  Drag OBBs use these
    // directly rather than a hand-written world-space conversion.
    private static final ModelCube MODEL_HEAD = new ModelCube(0, 0, 0, -4, -8, -4, 4, 0, 4);
    private static final ModelCube MODEL_TORSO = new ModelCube(0, 0, 0, -4, 0, -2, 4, 12, 2);
    private static final ModelCube MODEL_RIGHT_ARM = new ModelCube(-5, 2, 0, -3, -2, -2, 1, 10, 2);
    private static final ModelCube MODEL_LEFT_ARM = new ModelCube(5, 2, 0, -1, -2, -2, 3, 10, 2);
    private static final ModelCube MODEL_RIGHT_LEG = new ModelCube(-1.9F, 12, 0, -2, 0, -2, 2, 12, 2);
    private static final ModelCube MODEL_LEFT_LEG = new ModelCube(1.9F, 12, 0, -2, 0, -2, 2, 12, 2);
    /** Client copies of traversal state, used only for F3+B and client-side OBB previews. */
    private static final Map<Integer, ClientTraversal> CLIENT_TRAVERSALS = new HashMap<>();
    /**
     * The local traversal renderer keeps mouse look separate from entity yaw so
     * the head can turn only ±89° around the committed traversal direction.
     * Retain that exact visual look here as well; using raw entity yaw made the
     * head OBB continue past the rendered head while the player turned.
     */
    private static final Map<Integer, ClientLook> CLIENT_LOOKS = new HashMap<>();

    private PlayerAnimationHitboxes() {}

    public static HitboxFrame frame(Player player) {
        return frame(player, HitboxSample.simulation());
    }

    /**
     * Supplies the same pose to physics and F3+B. Render queries interpolate only the root
     * translation, so the visual OBB does not trail a walking drag animation by one client tick.
     */
    public static HitboxFrame frame(Player player, HitboxSample sample) {
        return PlayerAnimationPoses.frame(player, sample);
    }

    /**
     * BaseMod's contribution to the shared player-pose registry.
     * Ragdoll registers its hauling source independently, so this class no
     * longer has to reproduce another mod's arm IK and camera math.
     */
    public static Optional<HumanoidPose> pose(Player player, HitboxSample sample) {
        // The server snapshot advances in whole ticks.  On a client the
        // packet-driven state carries the fractional render time and must win,
        // otherwise camera and F3+B visibly step once per tick during a vault.
        if (player.level().isClientSide()) {
            Optional<HumanoidPose> client = clientPose(player, sample);
            if (client.isPresent()) return client;
        }
        VaultService.TraversalSnapshot traversal = VaultService.snapshot(player);
        return traversal == null ? Optional.empty() : Optional.of(traversalPose(player, traversal));
    }

    /** Called from the client packet handler so F3+B uses the exact visible traversal pose. */
    public static void beginClientTraversal(VaultAnimationPacket packet, long clientGameTime) {
        int elapsed = VaultTiming.elapsedTicks(packet.startGameTime(), clientGameTime, packet.durationTicks());
        CLIENT_TRAVERSALS.put(packet.entityId(), new ClientTraversal(clientGameTime - elapsed,
                Math.max(1, packet.durationTicks()), packet.movementType(), Math.max(0.0F, packet.lift()),
                Mth.clamp(packet.handReach(), 0.0F, 1.0F), Mth.clamp(packet.handTrail(), 0.0F, 1.0F),
                packet.travelYaw(), packet.swingSide() < 0 ? -1 : 1,
                (float) Math.sqrt(Math.pow(packet.endX() - packet.startX(), 2.0D)
                        + Math.pow(packet.endZ() - packet.startZ(), 2.0D)), clientGameTime));
    }

    /** Called by the local traversal input path after it clamps mouse look. */
    public static void rememberClientLook(int entityId, float yaw, float pitch) {
        CLIENT_LOOKS.put(entityId, new ClientLook(yaw, pitch));
    }

    private static VaultService.TraversalSnapshot clientSnapshot(Player player) {
        ClientTraversal state = CLIENT_TRAVERSALS.get(player.getId());
        if (state == null) return null;
        long gameTime = player.level().getGameTime();
        long elapsed = Math.max(0L, gameTime - state.startGameTime());
        if (elapsed >= state.durationTicks()) {
            CLIENT_TRAVERSALS.remove(player.getId());
            return null;
        }
        return new VaultService.TraversalSnapshot(state.type(), state.durationTicks(), (int) elapsed,
                state.lift(), state.handReach(), state.handTrail(), state.travelYaw(), state.swingSide(),
                state.travelDistance());
    }

    private static HitboxFrame traversalFrame(Player player, VaultService.TraversalSnapshot state,
                                              HitboxSample sample) {
        return traversalPose(player, state).frame(sampledPosition(player, sample));
    }

    /**
     * Exact six-cube frame at a proposed traversal position.  The server uses
     * this during path validation, while render/F3+B samples it at the current
     * interpolated player position.  Both paths therefore share the same
     * PlayerRenderer + PlayerModel transform hierarchy.
     */
    public static HitboxFrame traversalFrameAt(Player player, VaultService.TraversalSnapshot state,
                                                Vec3 feet) {
        return traversalPose(player, state).frame(feet);
    }

    /** Client packets carry start time, so interpolate the same pose without client-only state. */
    private static Optional<HumanoidPose> clientPose(Player player, HitboxSample sample) {
        ClientTraversal state = CLIENT_TRAVERSALS.get(player.getId());
        if (state == null) return Optional.empty();
        float partial = sample.kind() == HitboxSample.Kind.RENDER ? sample.partialTick() : 0.0F;
        float elapsed = Math.max(0.0F, player.level().getGameTime() - state.startGameTime() + partial);
        if (elapsed >= state.durationTicks()) {
            CLIENT_TRAVERSALS.remove(player.getId());
            CLIENT_LOOKS.remove(player.getId());
            return Optional.empty();
        }
        VaultService.TraversalSnapshot snapshot = new VaultService.TraversalSnapshot(state.type(),
                state.durationTicks(), Math.min(state.durationTicks() - 1, (int) elapsed), state.lift(),
                state.handReach(), state.handTrail(), state.travelYaw(), state.swingSide(), state.travelDistance());
        ClientLook look = CLIENT_LOOKS.get(player.getId());
        float lookYaw = look == null
                ? Mth.rotLerp(partial, player.yHeadRotO, player.getYHeadRot())
                : look.yaw();
        float lookPitch = look == null
                ? Mth.lerp(partial, player.xRotO, player.getXRot())
                : look.pitch();
        return Optional.of(traversalPose(player, snapshot, elapsed / state.durationTicks(), lookYaw, lookPitch));
    }

    /** Exact shared rig used by the renderer, camera and precise hitboxes. */
    public static HumanoidPose traversalPose(Player player, VaultService.TraversalSnapshot state) {
        return traversalPose(player, state, state.step() / (float) Math.max(1, state.durationTicks()),
                player.getYHeadRot(), player.getXRot());
    }

    /** Render-time counterpart that accepts an interpolated progress. */
    public static HumanoidPose traversalPose(Player player, VaultService.TraversalSnapshot state, float progress) {
        return traversalPose(player, state, progress, player.getYHeadRot(), player.getXRot());
    }

    /**
     * Builds the six-cube traversal rig with the same head look that the
     * renderer applies to the model.  Keeping look values explicit avoids a
     * client-only dependency in the server-safe pose source.
     */
    private static HumanoidPose traversalPose(Player player, VaultService.TraversalSnapshot state, float progress,
                                              float headYawDegrees, float headPitchDegrees) {
        progress = Mth.clamp(progress, 0.0F, 1.0F);
        float pitch;
        float roll;
        float rootY;
        float bodyYaw;
        float backwards;
        float headPitch = headPitchDegrees * Mth.DEG_TO_RAD;
        float headYaw = Mth.wrapDegrees(headYawDegrees - state.travelYaw()) * Mth.DEG_TO_RAD;
        LimbPose leftArm;
        LimbPose rightArm;
        LimbPose leftLeg;
        LimbPose rightLeg;
        if (state.type() == VaultService.TYPE_MANTLE) {
            float pull = pulse(progress, 0.18F, 0.34F, 0.54F, 0.70F);
            float kneel = pulse(progress, 0.48F, 0.62F, 0.82F, 0.96F);
            pitch = -11.0F * pull - 16.0F * kneel;
            roll = state.swingSide() * 4.0F * kneel;
            bodyYaw = state.swingSide() * 3.0F * pulse(progress, 0.42F, 0.58F, 0.80F, 0.94F);
            float collision = mantleCollisionHeight(progress, state.lift());
            float visualHeight = Math.max(0.0F, state.lift() - 0.55F) * phase(progress, 0.12F, 0.50F)
                    + 0.55F * phase(progress, 0.78F, 0.97F);
            rootY = -Math.max(0.0F, collision - visualHeight);
            float crossed = progress < 0.58F ? 0.0F
                    : progress < 0.78F ? phase(progress, 0.58F, 0.78F) : 1.0F;
            backwards = state.travelDistance() * crossed * (1.0F - phase(progress, 0.78F, 0.97F));
            float reachIn = phase(progress, 0.0F, 0.18F);
            float handHold = 1.0F - phase(progress, 0.86F, 0.98F);
            float height = Mth.clamp((state.lift() - 1.25F) / 0.80F, 0.0F, 1.0F);
            float contactPitch = -1.52F - 1.05F * height - 0.14F * state.handReach();
            float shoulderRise = phase(progress, 0.20F, 0.72F);
            float armPitch = reachIn * handHold
                    * (contactPitch + (-0.78F - contactPitch) * shoulderRise);
            leftArm = new LimbPose(armPitch, 0.05F * handHold,
                    0.09F * reachIn + 0.13F * pull);
            rightArm = new LimbPose(armPitch, -0.05F * handHold,
                    -0.09F * reachIn - 0.13F * pull);
            float firstKnee = pulse(progress, 0.40F, 0.55F, 0.74F, 0.90F);
            float bothKnees = pulse(progress, 0.56F, 0.68F, 0.82F, 0.96F);
            float stand = phase(progress, 0.80F, 0.98F);
            headPitch += -0.10F * reachIn + 0.20F * pull
                    + 0.13F * bothKnees - 0.13F * stand;
            LimbPose lead = new LimbPose(-1.48F * firstKnee - 0.55F * bothKnees + 0.12F * stand,
                    state.swingSide() * (0.10F * firstKnee + 0.05F * bothKnees),
                    state.swingSide() * (0.18F * firstKnee + 0.08F * bothKnees));
            LimbPose trail = new LimbPose(0.28F * pull - 1.30F * bothKnees + 0.10F * stand,
                    -state.swingSide() * 0.07F * bothKnees,
                    -state.swingSide() * 0.12F * bothKnees);
            if (state.swingSide() > 0) {
                rightLeg = lead;
                leftLeg = trail;
            } else {
                leftLeg = lead;
                rightLeg = trail;
            }
        } else {
            // Root timing comes from VaultClient.body*Degrees. Limb timing is
            // deliberately separate: PlayerModelVaultMixin keeps the planted
            // hand a fraction longer while the torso carries over the rail.
            float rootPlant = pulse(progress, 0.0F, 0.18F, 0.52F, 0.72F);
            float rootDrive = pulse(progress, 0.10F, 0.31F, 0.48F, 0.68F);
            float cross = pulse(progress, 0.34F, 0.53F, 0.72F, 0.90F);
            float landing = pulse(progress, 0.72F, 0.82F, 0.90F, 1.0F);
            pitch = -9.0F * rootPlant - 7.0F * rootDrive - 5.0F * cross + 4.0F * landing;
            roll = state.swingSide() * (12.0F * rootPlant + 11.0F * rootDrive + 20.0F * cross - 5.0F * landing);
            bodyYaw = state.swingSide() * (-7.0F * rootPlant - 5.0F * cross + 3.0F * landing);
            rootY = -1.14F * vaultLift(progress) - 0.04F * rootDrive + 0.05F * landing;
            backwards = 0.0F;
            float plant = pulse(progress, 0.0F, 0.18F, 0.58F, 0.80F);
            float drive = pulse(progress, 0.10F, 0.30F, 0.44F, 0.62F);
            float leadClear = pulse(progress, 0.20F, 0.39F, 0.61F, 0.80F);
            float trailBack = pulse(progress, 0.12F, 0.30F, 0.40F, 0.58F);
            float trailClear = pulse(progress, 0.43F, 0.61F, 0.78F, 0.95F);
            float transfer = phase(progress, 0.34F, 0.76F);
            float plantedAngle = -0.48F - 0.62F * state.handReach();
            float trailingAngle = 0.48F + 0.62F * state.handTrail();
            float supportArm = (plantedAngle + (trailingAngle - plantedAngle) * transfer) * plant
                    + 0.20F * landing;
            float freeArm = -0.20F * plant - 0.38F * drive + 0.24F * trailClear + 0.16F * landing;
            float supportRoll = -state.swingSide() * (0.12F + 0.48F * transfer) * plant;
            if (state.swingSide() > 0) {
                leftArm = new LimbPose(supportArm, 0.0F, supportRoll);
                rightArm = new LimbPose(freeArm, 0.0F, 0.12F * drive - 0.08F * trailClear);
            } else {
                rightArm = new LimbPose(supportArm, 0.0F, supportRoll);
                leftArm = new LimbPose(freeArm, 0.0F, -0.12F * drive + 0.08F * trailClear);
            }
            LimbPose lead = new LimbPose(-0.98F * leadClear + 0.16F * landing,
                    state.swingSide() * (0.10F * drive + 0.20F * leadClear),
                    state.swingSide() * (0.16F * drive + 0.38F * leadClear - 0.10F * landing));
            LimbPose trail = new LimbPose(0.52F * trailBack - 0.84F * trailClear + 0.24F * landing,
                    state.swingSide() * (0.06F * drive + 0.17F * trailClear),
                    state.swingSide() * (0.05F * drive + 0.31F * trailClear - 0.08F * landing));
            if (state.swingSide() > 0) {
                rightLeg = lead;
                leftLeg = trail;
            } else {
                leftLeg = lead;
                rightLeg = trail;
            }
        }
        return exactTraversalPose(state.travelYaw(), rootY, backwards, bodyYaw, pitch, roll,
                new LimbPose(headPitch, headYaw, 0.0F), leftArm, rightArm, leftLeg, rightLeg);
    }

    /** Mirrors PlayerRendererVaultMixin and PlayerModelVaultMixin pixel for pixel. */
    private static HumanoidPose exactTraversalPose(float travelYaw, float rootY, float backwards,
                                                    float bodyYaw, float pitch, float roll, LimbPose head,
                                                    LimbPose leftArm, LimbPose rightArm,
                                                    LimbPose leftLeg, LimbPose rightLeg) {
        return new HumanoidPose(BASE.withSuffix("traversal"), travelYaw, rootY, backwards, bodyYaw, pitch, roll,
                limb(head), HumanoidPose.Limb.ZERO, limb(leftArm), limb(rightArm), limb(leftLeg), limb(rightLeg),
                HumanoidPose.Crouch.STANDING);
    }

    private static HumanoidPose.Limb limb(LimbPose pose) {
        return new HumanoidPose.Limb(pose.x(), pose.y(), pose.z());
    }

    /** Same root translation and rotations as PlayerRendererDragMixin. */
    private static HitboxFrame dragFrame(Player player, RagdollEntity dragged, boolean limb,
                                         HitboxSample sample) {
        float pitch = limb ? -27.0F : -13.0F;
        float rootY = limb ? -0.08F : -0.035F;
        Quaterniond rotation = rootRotation(player.yBodyRot, 0.0F, pitch, 0.0F);
        LimbPose leftArm;
        LimbPose rightArm;
        // Match RagdollDragAnimation: use the live physical handle, not the
        // nominal player target, and extend each hand OBB to its palm outside
        // while the limb sits three pixels inside the hand cube.
        Vec3 contact = dragged.draggedPoint();
        if (limb) {
            rightArm = dragArmPose(player, contact, true, false, 1.50F, -27.0F,
                    LIMB_HAND_GRIP_INSET);
            leftArm = dragArmPose(player, contact, false, false, 1.50F, -27.0F,
                    LIMB_HAND_GRIP_INSET);
        } else {
            rightArm = dragArmPose(player, contact, true, true, 1.35F, -13.0F, 0.0D);
            leftArm = dragArmPose(player, contact, false, true, 1.35F, -13.0F, 0.0D);
        }
        LimbPose[] walkingLegs = walkingLegPoses(player);
        // The player renderer leans the root to reach the dragged body, while
        // RagdollDragAnimation bends both legs back at their hip pivots.  Apply
        // that same compensation here: these boxes must remain under the
        // pelvis with flat feet rather than continuing the torso's diagonal.
        LimbPose[] plantedLegs = compensateDragHipBend(walkingLegs, pitch);
        return exactDragFrame(player, sample, rootY, pitch, limb, leftArm, rightArm,
                plantedLegs[0], plantedLegs[1]);
    }

    /**
     * The visual rig is ModelPart transforms in pixel/Y-down model space.  The
     * old articulated frame reconstructed them in world space and missed the
     * renderer's final {@code scale(-1, -1, 1)}.  That mirrored a forward arm
     * behind the player.  This is the same transform order as
     * {@code ModelPart.translateAndRotate} and {@code PlayerRenderer}.
     */
    private static HitboxFrame exactDragFrame(Player player, HitboxSample sample, float rootY, float rootPitch,
                                              boolean limbDrag,
                                              LimbPose leftArm, LimbPose rightArm,
                                              LimbPose leftLeg, LimbPose rightLeg) {
        Matrix4f base = new Matrix4f()
                .rotateY((180.0F - player.yBodyRot) * Mth.DEG_TO_RAD)
                .translate(0.0F, rootY, 0.0F)
                .rotateX(rootPitch * Mth.DEG_TO_RAD)
                .scale(-1.0F, -1.0F, 1.0F)
                .scale(0.9375F)
                .translate(0.0F, -1.501F, 0.0F)
                .scale(1.0F / 16.0F);
        Vec3 anchor = sampledPosition(player, sample);
        List<HitboxPart> parts = new ArrayList<>(6);
        boolean crouching = player.isCrouching();
        // Exact HumanoidModel crouch pivots, in model pixels. Its arms would
        // normally get +0.4 xRot as well, but RagdollDragAnimation replaces
        // that angle with the hand IK after vanilla setupAnim has completed.
        float headCrouchY = crouching ? 4.2F : 0.0F;
        float torsoCrouchY = crouching ? 3.2F : 0.0F;
        float armCrouchY = crouching ? 3.2F : 0.0F;
        float legCrouchY = crouching ? 0.2F : 0.0F;
        // Vanilla first pushes leg pivots four pixels backwards. The drag pose
        // then applies its own 1.6px hip compensation, so both are required.
        float legCrouchZ = crouching ? 5.6F : 0.0F;
        LimbPose torso = crouching ? new LimbPose(0.5F, 0.0F, 0.0F) : LimbPose.ZERO;
        appendModelCube(parts, "drag/head", anchor, base, MODEL_HEAD, LimbPose.ZERO, headCrouchY, 0.0F);
        appendModelCube(parts, "drag/torso", anchor, base, MODEL_TORSO, torso, torsoCrouchY, 0.0F);
        appendModelCube(parts, "drag/left_arm", anchor, base, MODEL_LEFT_ARM, leftArm, armCrouchY, 0.0F);
        appendModelCube(parts, "drag/right_arm", anchor, base, MODEL_RIGHT_ARM, rightArm, armCrouchY, 0.0F);
        appendModelCube(parts, "drag/left_leg", anchor, base, MODEL_LEFT_LEG, leftLeg, legCrouchY, legCrouchZ);
        appendModelCube(parts, "drag/right_leg", anchor, base, MODEL_RIGHT_LEG, rightLeg, legCrouchY, legCrouchZ);
        return new HitboxFrame(parts);
    }

    private static void appendModelCube(List<HitboxPart> parts, String id, Vec3 anchor, Matrix4f base,
                                        ModelCube cube, LimbPose pose) {
        appendModelCube(parts, id, anchor, base, cube, pose, 0.0F, 0.0F);
    }

    private static void appendModelCube(List<HitboxPart> parts, String id, Vec3 anchor, Matrix4f base,
                                        ModelCube cube, LimbPose pose, float pivotZOffset) {
        appendModelCube(parts, id, anchor, base, cube, pose, 0.0F, pivotZOffset);
    }

    private static void appendModelCube(List<HitboxPart> parts, String id, Vec3 anchor, Matrix4f base,
                                        ModelCube cube, LimbPose pose, float pivotYOffset, float pivotZOffset) {
        Matrix4f transform = new Matrix4f(base)
                .translate(cube.pivotX, cube.pivotY + pivotYOffset, cube.pivotZ + pivotZOffset)
                .rotateZ(pose.z()).rotateY(pose.y()).rotateX(pose.x());
        Vector3f center = transform.transformPosition(cube.center(new Vector3f()));
        Vector3f xAxis = transform.transformDirection(new Vector3f(1.0F, 0.0F, 0.0F));
        Vector3f yAxis = transform.transformDirection(new Vector3f(0.0F, 1.0F, 0.0F));
        Vector3f zAxis = transform.transformDirection(new Vector3f(0.0F, 0.0F, 1.0F));
        Quaternionf orientation = transform.getUnnormalizedRotation(new Quaternionf()).normalize();
        Vector3d half = new Vector3d(cube.width() * 0.5D * xAxis.length(),
                cube.height() * 0.5D * yAxis.length(), cube.depth() * 0.5D * zAxis.length());
        parts.add(HitboxPart.of(ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "player_pose/" + id),
                Obb.of(anchor.add(center.x, center.y, center.z), half, new Quaterniond(orientation)),
                HitboxRole.DAMAGE, HitboxRole.SOLID, HitboxRole.OCCLUSION));
    }

    /** Mirrors the one-segment arm IK in RagdollDragAnimation for the authoritative OBB rig. */
    private static LimbPose dragArmPose(Player player, Vec3 target, boolean rightHand,
                                        boolean leadHand, float maxYaw, float rootPitchDegrees,
                                        double gripInset) {
        float yaw = player.yBodyRot * Mth.DEG_TO_RAD;
        Vec3 playerForward = new Vec3(-Mth.sin(yaw), 0.0D, Mth.cos(yaw));
        Vec3 playerLeft = new Vec3(Mth.cos(yaw), 0.0D, Mth.sin(yaw));
        Vec3 toTarget = target.subtract(dragShoulder(player, rightHand, rootPitchDegrees));
        if (gripInset > 0.0D && toTarget.lengthSqr() > 1.0E-8D) {
            toTarget = toTarget.normalize().scale(toTarget.length() + gripInset);
        }
        float rootPitch = rootPitchDegrees * Mth.DEG_TO_RAD;
        float worldForward = (float) toTarget.dot(playerForward);
        // The root lean happens after ModelPart arm rotation. Undo it before
        // solving the model-space arm, matching RagdollDragAnimation exactly.
        float localUp = Mth.cos(rootPitch) * (float) toTarget.y
                - Mth.sin(rootPitch) * worldForward;
        float localForward = Mth.sin(rootPitch) * (float) toTarget.y
                + Mth.cos(rootPitch) * worldForward;
        float localLeft = (float) toTarget.dot(playerLeft);
        float horizontal = Mth.sqrt(localForward * localForward + localLeft * localLeft);
        float downward = Math.max(0.08F, -localUp);
        float pitch = -(float) Mth.atan2(horizontal, downward);
        return new LimbPose(Mth.clamp(pitch + (leadHand ? -0.08F : 0.04F), -1.16F, -0.28F),
                Mth.clamp(-(float) Mth.atan2(localLeft, Math.max(0.10F, localForward)), -maxYaw, maxYaw),
                leadHand ? (rightHand ? -0.05F : 0.05F) : 0.0F);
    }

    private static Vec3 dragShoulder(Player player, boolean rightHand, float rootPitchDegrees) {
        float yaw = player.yBodyRot * Mth.DEG_TO_RAD;
        Vec3 playerLeft = new Vec3(Mth.cos(yaw), 0.0D, Mth.sin(yaw));
        Vec3 playerForward = new Vec3(-Mth.sin(yaw), 0.0D, Mth.cos(yaw));
        double rootPitch = Math.toRadians(rootPitchDegrees);
        double shoulderY = Math.cos(rootPitch) * 1.38D + (rootPitchDegrees < -20.0F ? -0.08D : -0.035D);
        if (player.isCrouching()) {
            shoulderY -= 3.2D / 16.0D;
        }
        double shoulderForward = -Math.sin(rootPitch) * 1.38D;
        return player.position().add(playerLeft.scale(rightHand ? -0.3125D : 0.3125D))
                .add(playerForward.scale(shoulderForward)).add(0.0D, shoulderY, 0.0D);
    }

    private static HitboxFrame articulatedFrame(Vec3 root, Quaterniond rotation, String pose,
                                                LimbPose leftArm, LimbPose rightArm,
                                                LimbPose leftLeg, LimbPose rightLeg) {
        List<HitboxPart> parts = new ArrayList<>(6);
        appendRigid(parts, pose + "/head", root, HEAD, HEAD_HALF, rotation);
        appendRigid(parts, pose + "/torso", root, TORSO, TORSO_HALF, rotation);
        appendLimb(parts, pose + "/left_arm", root, ARM_LEFT_PIVOT, leftArm, rotation);
        appendLimb(parts, pose + "/right_arm", root, ARM_RIGHT_PIVOT, rightArm, rotation);
        appendLimb(parts, pose + "/left_leg", root, LEG_LEFT_PIVOT, leftLeg, rotation);
        appendLimb(parts, pose + "/right_leg", root, LEG_RIGHT_PIVOT, rightLeg, rotation);
        return new HitboxFrame(parts);
    }

    private static Quaterniond rootRotation(float travelYaw, float bodyYaw, float pitch, float roll) {
        // PlayerRenderer rotates model-space first and only then flips the model
        // from Y-down pixels into Y-up world coordinates. That conversion reverses
        // X/Y joint rotations, but leaves Z roll unchanged. Applying render-space
        // angles directly was the reason animated OBBs leaned the opposite way.
        return new Quaterniond().rotateY(Math.toRadians(-travelYaw - bodyYaw))
                .rotateX(Math.toRadians(-pitch)).rotateZ(Math.toRadians(roll));
    }

    private static Vec3 rootPosition(Vec3 feet, float yaw, float rootY, float backwards) {
        double radians = Math.toRadians(yaw);
        return feet.add(Math.sin(radians) * backwards, rootY, -Math.cos(radians) * backwards);
    }

    private static void appendRigid(List<HitboxPart> parts, String id, Vec3 root,
                                    Vector3d local, Vector3d half, Quaterniond rotation) {
        Vector3d offset = new Quaterniond(rotation).transform(new Vector3d(local));
        parts.add(HitboxPart.of(ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "player_pose/" + id),
                Obb.of(root.add(offset.x, offset.y, offset.z), half, rotation),
                HitboxRole.DAMAGE, HitboxRole.SOLID, HitboxRole.OCCLUSION));
    }

    private static void appendLimb(List<HitboxPart> parts, String id, Vec3 root, Vector3d pivot,
                                   LimbPose pose, Quaterniond rootRotation) {
        // The world conversion flips the model's vertical axis, so a ModelPart pitch needs the
        // opposite X sign. Y stays direct: negating it would mirror hands across the torso. This
        // mixed conversion keeps both arm boxes converging on the same visible grip point.
        Quaterniond limbRotation = new Quaterniond().rotateZ(pose.z()).rotateY(pose.y()).rotateX(-pose.x());
        Quaterniond rotation = new Quaterniond(rootRotation).mul(limbRotation);
        Vector3d localCenter = new Vector3d(pivot).add(limbRotation.transform(new Vector3d(ARM_DOWN)));
        Vector3d offset = new Quaterniond(rootRotation).transform(localCenter);
        parts.add(HitboxPart.of(ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "player_pose/" + id),
                Obb.of(root.add(offset.x, offset.y, offset.z), LIMB_HALF, rotation),
                HitboxRole.DAMAGE, HitboxRole.SOLID, HitboxRole.OCCLUSION));
    }

    private static RagdollEntity draggedBody(Player player) {
        AABB search = player.getBoundingBox().inflate(8.0);
        for (RagdollEntity body : player.level().getEntitiesOfClass(RagdollEntity.class, search,
                candidate -> candidate.isDraggedBy(player.getUUID()))) return body;
        return null;
    }

    private static Vec3 sampledPosition(Player player, HitboxSample sample) {
        if (sample.kind() != HitboxSample.Kind.RENDER) return player.position();
        float partial = sample.partialTick();
        return new Vec3(Mth.lerp(partial, player.xOld, player.getX()),
                Mth.lerp(partial, player.yOld, player.getY()),
                Mth.lerp(partial, player.zOld, player.getZ()));
    }

    /** Vanilla biped leg swing, retained while the upper body is in a drag pose. */
    private static LimbPose[] walkingLegPoses(Player player) {
        float swing = player.walkAnimation.position();
        float amount = Math.min(player.walkAnimation.speed(), 1.0F);
        float rightPitch = Mth.cos(swing * 0.6662F) * 1.4F * amount;
        float leftPitch = Mth.cos(swing * 0.6662F + Mth.PI) * 1.4F * amount;
        return new LimbPose[]{
                new LimbPose(leftPitch, -0.005F, -0.005F),
                new LimbPose(rightPitch, 0.005F, 0.005F)
        };
    }

    /** Mirrors RagdollDragAnimation.compensateHipBend for the drag OBB rig. */
    private static LimbPose[] compensateDragHipBend(LimbPose[] walkingLegs, float rootPitchDegrees) {
        // Keep the OBB legs in the same local rotation as the visible drag
        // model. PlayerRenderer's root X transform has the opposite sign to
        // a ModelPart hip rotation.
        float hipBend = rootPitchDegrees * Mth.DEG_TO_RAD;
        return new LimbPose[]{
                new LimbPose(walkingLegs[0].x() + hipBend, walkingLegs[0].y(), walkingLegs[0].z()),
                new LimbPose(walkingLegs[1].x() + hipBend, walkingLegs[1].y(), walkingLegs[1].z())
        };
    }

    private static float phase(float value, float start, float end) {
        float t = Mth.clamp((value - start) / (end - start), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }
    private static float pulse(float value, float riseStart, float riseEnd, float fallStart, float fallEnd) {
        return phase(value, riseStart, riseEnd) * (1.0F - phase(value, fallStart, fallEnd));
    }
    private static float vaultLift(float progress) {
        if (progress < 0.43F) return phase(progress, 0.0F, 0.43F);
        if (progress < 0.74F) return 1.0F;
        return 1.0F - phase(progress, 0.74F, 1.0F);
    }
    private static float mantleCollisionHeight(float progress, float lift) {
        if (progress < 0.12F) return 0.0F;
        if (progress < 0.58F) return (lift + 0.05F) * phase(progress, 0.12F, 0.58F);
        if (progress < 0.78F) return lift + 0.05F;
        return lift + 0.05F * (1.0F - phase(progress, 0.78F, 0.92F));
    }

    private record ClientTraversal(long startGameTime, int durationTicks, int type, float lift,
                                   float handReach, float handTrail, float travelYaw, int swingSide,
                                   float travelDistance, long receivedAt) {}

    private record ClientLook(float yaw, float pitch) {}

    private record LimbPose(float x, float y, float z) {
        private static final LimbPose ZERO = new LimbPose(0.0F, 0.0F, 0.0F);
    }

    private record ModelCube(float pivotX, float pivotY, float pivotZ,
                             float minX, float minY, float minZ,
                             float maxX, float maxY, float maxZ) {
        Vector3f center(Vector3f target) {
            return target.set((minX + maxX) * 0.5F, (minY + maxY) * 0.5F, (minZ + maxZ) * 0.5F);
        }

        float width() {
            return maxX - minX;
        }

        float height() {
            return maxY - minY;
        }

        float depth() {
            return maxZ - minZ;
        }
    }
}
