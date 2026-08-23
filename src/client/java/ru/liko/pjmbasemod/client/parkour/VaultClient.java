package ru.liko.pjmbasemod.client.parkour;

import java.util.HashMap;
import java.util.Map;
import java.lang.reflect.Method;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.stamina.ClientStaminaState;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.VaultAnimationPacket;
import ru.liko.pjmbasemod.common.network.packet.VaultRequestPacket;
import ru.liko.pjmbasemod.common.parkour.PlayerAnimationHitboxes;
import ru.liko.pjmbasemod.common.parkour.VaultService;
import ru.liko.pjmbasemod.common.parkour.VaultTiming;
import ru.liko.pjmapi.api.animation.HumanoidPose;
import ru.liko.pjmapi.api.hitbox.HitboxRole;
import ru.liko.pjmapi.api.hitbox.HitboxSample;
import ru.liko.pjmapi.api.hitbox.Hitboxes;

/** Client input gate and visual state for the server-confirmed vault. */
public final class VaultClient {

    public static final int TYPE_VAULT = 0;
    public static final int TYPE_MANTLE = 1;
    private static final float MAX_HEAD_TURN_DEGREES = 89.0F;
    private static final int REQUEST_TIMEOUT_TICKS = 12;
    private static final Map<Integer, Animation> ANIMATIONS = new HashMap<>();
    /** Last look explicitly produced by the local mouse while a traversal is active. */
    private static Look localLook;
    private static float localLookAnchorYaw;
    private static PendingTraversal pendingTraversal;
    private static long awaitingTraversalUntil = Long.MIN_VALUE;

    private VaultClient() {}

    /**
     * Handles the jump press immediately after vanilla updates the key mapping, before the
     * next player-input tick can turn it into an ordinary jump.  This keeps the server-side
     * player grounded when the vault request arrives, including in an integrated server.
     */
    public static void onKeyInput(Minecraft mc, int keyCode, int scanCode, int action) {
        if (action != InputConstants.PRESS || !mc.options.keyJump.matches(keyCode, scanCode)) return;
        Direction direction = traversalDirection(mc);
        if (mc.screen != null || pendingTraversal != null || direction == null || !canRequest(mc.player, direction)) return;

        // This press belongs to the vault, not to a normal jump underneath the fence.
        mc.options.keyJump.setDown(false);
        mc.options.keyJump.consumeClick();
        int holsterTicks = TaczTraversalBridge.holster(mc.player);
        if (holsterTicks > 0) {
            pendingTraversal = new PendingTraversal(mc.level.getGameTime(), direction, holsterTicks);
            return;
        }
        requestTraversal(direction);
    }

    /** Converts forward/strafe input into a world-space barrier normal, independently of view. */
    private static Direction movementDirection(Minecraft mc) {
        if (mc.player == null) return null;
        double forward = (mc.options.keyUp.isDown() ? 1.0D : 0.0D)
                - (mc.options.keyDown.isDown() ? 1.0D : 0.0D);
        double left = (mc.options.keyLeft.isDown() ? 1.0D : 0.0D)
                - (mc.options.keyRight.isDown() ? 1.0D : 0.0D);
        if (forward == 0.0D && left == 0.0D) return null;

        double yaw = Math.toRadians(mc.player.getYRot());
        double moveX = -Math.sin(yaw) * forward + Math.cos(yaw) * left;
        double moveZ = Math.cos(yaw) * forward + Math.sin(yaw) * left;
        if (Math.abs(moveX) >= Math.abs(moveZ)) {
            return moveX >= 0.0D ? Direction.EAST : Direction.WEST;
        }
        return moveZ >= 0.0D ? Direction.SOUTH : Direction.NORTH;
    }

    /**
     * Prefer the direction in which vanilla movement is currently travelling, but if it no
     * longer contains a valid obstacle (for example, on the exact collision tick), use the
     * obstacle physically touching the player.  This keeps a side-step vault on the fence,
     * rather than on empty space in front of the camera.
     */
    private static Direction traversalDirection(Minecraft mc) {
        // S — обычный отход от препятствия. Начинать оттуда анимацию означало бы
        // перелезать спиной; боковое движение (A/D) по-прежнему разрешено.
        if (isMovingBackward(mc)) return null;
        Direction inputDirection = movementDirection(mc);
        if (inputDirection != null && canRequest(mc.player, inputDirection)) return inputDirection;
        if (mc.player == null || !mc.player.horizontalCollision) return null;
        Direction closest = null;
        double closestDistance = Double.MAX_VALUE;
        for (Direction candidate : Direction.Plane.HORIZONTAL) {
            if (!canRequest(mc.player, candidate)) continue;
            BlockPos barrier = BlockPos.containing(
                    mc.player.getX() + candidate.getStepX() * 0.9D,
                    mc.player.getY() + 0.1D,
                    mc.player.getZ() + candidate.getStepZ() * 0.9D);
            double distance = candidate.getAxis() == Direction.Axis.X
                    ? Math.abs((barrier.getX() + 0.5D) - mc.player.getX())
                    : Math.abs((barrier.getZ() + 0.5D) - mc.player.getZ());
            if (distance < closestDistance) {
                closest = candidate;
                closestDistance = distance;
            }
        }
        return closest;
    }

    private static boolean isMovingBackward(Minecraft mc) {
        return mc.options.keyDown.isDown() && !mc.options.keyUp.isDown();
    }

    public static void startAnimation(VaultAnimationPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int duration = Math.max(1, packet.durationTicks());
        int remaining = VaultTiming.remainingTicks(
                packet.startGameTime(), mc.level.getGameTime(), duration);
        int side = packet.swingSide() < 0 ? -1 : 1;
        float handReach = Mth.clamp(packet.handReach(), 0.0F, 1.0F);
        float handTrail = Mth.clamp(packet.handTrail(), 0.0F, 1.0F);
        int movementType = packet.movementType() == TYPE_MANTLE ? TYPE_MANTLE : TYPE_VAULT;
        Vec3 start = new Vec3(packet.startX(), packet.startY(), packet.startZ());
        Vec3 end = new Vec3(packet.endX(), packet.endY(), packet.endZ());
        Vec3 grip = new Vec3(packet.gripX(), packet.gripY(), packet.gripZ());
        ANIMATIONS.put(packet.entityId(),
                new Animation(mc.level.getGameTime() + remaining, duration, movementType, side,
                        handReach, handTrail, Math.max(0.0F, packet.lift()), packet.travelYaw(),
                        start, end, grip));
        PlayerAnimationHitboxes.beginClientTraversal(packet, mc.level.getGameTime());
        TaczTraversalBridge.holster(packet.entityId());
        if (mc.player != null && packet.entityId() == mc.player.getId()) {
            awaitingTraversalUntil = Long.MIN_VALUE;
            localLook = new Look(mc.player.getYRot(), mc.player.getXRot());
            localLookAnchorYaw = mc.player.getYRot();
            PlayerAnimationHitboxes.rememberClientLook(packet.entityId(), localLook.yaw(), localLook.pitch());
        }
    }

    /** Called immediately after mouse input; this is the only source of local camera rotation. */
    public static void rememberMouseLook(LocalPlayer player) {
        if (player != null && ANIMATIONS.containsKey(player.getId())) {
            float yawOffset = Mth.clamp(Mth.wrapDegrees(player.getYRot() - localLookAnchorYaw),
                    -MAX_HEAD_TURN_DEGREES, MAX_HEAD_TURN_DEGREES);
            localLook = new Look(localLookAnchorYaw + yawOffset, player.getXRot());
            PlayerAnimationHitboxes.rememberClientLook(player.getId(), localLook.yaw(), localLook.pitch());
        }
    }

    public static float traversalLookYaw(LocalPlayer player) {
        return localLook == null ? player.getYRot() : localLook.yaw();
    }

    public static float traversalLookPitch(LocalPlayer player) {
        return localLook == null ? player.getXRot() : localLook.pitch();
    }

    /** True from the first put-away frame until the traversal has either begun or been rejected. */
    public static boolean blocksWeaponUse(LocalPlayer player) {
        return player != null && (pendingTraversal != null
                || awaitingTraversalUntil != Long.MIN_VALUE
                || ANIMATIONS.containsKey(player.getId()));
    }

    /** Traversal uses a full-height collision path, so crouch input is not permitted. */
    public static boolean blocksCrouching(LocalPlayer player) {
        return blocksWeaponUse(player);
    }

    /** Follows the server-approved curve locally without replacing mouse-controlled rotation. */
    public static void onClientTick(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        long gameTime = mc.level.getGameTime();
        if (pendingTraversal != null && gameTime - pendingTraversal.startTick() >= pendingTraversal.durationTicks()) {
            requestTraversal(pendingTraversal.direction());
            pendingTraversal = null;
            awaitingTraversalUntil = gameTime + REQUEST_TIMEOUT_TICKS;
        }
        if (awaitingTraversalUntil != Long.MIN_VALUE && gameTime >= awaitingTraversalUntil) {
            awaitingTraversalUntil = Long.MIN_VALUE;
            TaczTraversalBridge.draw(player);
        }
        ANIMATIONS.entrySet().removeIf(entry -> {
            if (entry.getKey() == player.getId() || gameTime < entry.getValue().endTick()) return false;
            TaczTraversalBridge.draw(entry.getKey());
            return true;
        });
        Animation animation = ANIMATIONS.get(player.getId());
        if (animation == null) return;

        long remaining = animation.endTick() - mc.level.getGameTime();
        if (remaining <= 0L) {
            player.setPos(animation.end().x, animation.end().y, animation.end().z);
            player.setDeltaMovement(Vec3.ZERO);
            ANIMATIONS.remove(player.getId());
            localLook = null;
            localLookAnchorYaw = 0.0F;
            TaczTraversalBridge.draw(player);
            return;
        }

        double progress = Mth.clamp(
                1.0D - remaining / (double) animation.durationTicks(), 0.0D, 1.0D);
        Vec3 point = animation.movementType() == TYPE_MANTLE
                ? pointOnMantle(animation.start(), animation.end(), animation.lift(), progress)
                : pointOnVault(animation.start(), animation.end(), progress);
        player.setPos(point.x, point.y, point.z);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    private static void requestTraversal(Direction direction) {
        PjmNetworking.sendToServer(new VaultRequestPacket(direction.get2DDataValue()));
    }

    /** Returns -1 when no vault animation is active for this entity. */
    public static float animationProgress(int entityId) {
        return animationProgress(entityId, 0.0F);
    }

    /** Render-interpolated progress; partialTick keeps the short vault fluid above 20 FPS. */
    public static float animationProgress(int entityId, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return -1.0F;
        Animation animation = ANIMATIONS.get(entityId);
        if (animation == null) return -1.0F;
        float remaining = animation.endTick() - (mc.level.getGameTime() + Mth.clamp(partialTick, 0.0F, 1.0F));
        if (remaining <= 0.0F) {
            // Only the client tick clears state: render cleanup could skip the
            // local end-of-traversal callback that restores the held item.
            return -1.0F;
        }
        return Mth.clamp(1.0F - remaining / (float) animation.durationTicks(), 0.0F, 1.0F);
    }

    /** Smooth zero-to-one-to-zero envelope shared by the whole-body and limb poses. */
    public static float animationStrength(int entityId) {
        float progress = animationProgress(entityId);
        return progress < 0.0F ? 0.0F : Mth.sin(progress * (float) Math.PI);
    }

    /** -1 or 1: the side chosen by the server for the leg swing. */
    public static int animationSwingSide(int entityId) {
        Animation animation = ANIMATIONS.get(entityId);
        return animation == null ? 1 : animation.swingSide();
    }

    /** Normalized distance from the shoulder line to the contacted barrier face. */
    public static float animationHandReach(int entityId) {
        Animation animation = ANIMATIONS.get(entityId);
        return animation == null ? 0.0F : animation.handReach();
    }

    /** Normalized distance from the landing shoulder line back to the planted hand. */
    public static float animationHandTrail(int entityId) {
        Animation animation = ANIMATIONS.get(entityId);
        return animation == null ? 0.0F : animation.handTrail();
    }

    public static boolean isMantling(int entityId) {
        Animation animation = ANIMATIONS.get(entityId);
        return animation != null && animation.movementType() == TYPE_MANTLE;
    }

    public static boolean isAnimating(int entityId) {
        return animationProgress(entityId) >= 0.0F;
    }

    public static float animationLift(int entityId) {
        Animation animation = ANIMATIONS.get(entityId);
        return animation == null ? 0.0F : animation.lift();
    }

    public static float animationTravelYaw(int entityId) {
        Animation animation = ANIMATIONS.get(entityId);
        return animation == null ? 0.0F : animation.travelYaw();
    }

    /** The sole render pose for a traversal; OBBs and the camera use the same rig. */
    public static HumanoidPose animationPose(net.minecraft.world.entity.player.Player player, float partialTick) {
        Animation animation = ANIMATIONS.get(player.getId());
        float progress = animationProgress(player.getId(), partialTick);
        if (animation == null || progress < 0.0F) return null;
        return PlayerAnimationHitboxes.traversalPose(player,
                new VaultService.TraversalSnapshot(animation.movementType(), animation.durationTicks(),
                        Math.round(progress * animation.durationTicks()), animation.lift(), animation.handReach(),
                        animation.handTrail(), animation.travelYaw(), animation.swingSide(),
                        (float) animation.start().distanceTo(animation.end())), progress);
    }

    /** Arm pitch at first contact, derived from the actual ledge height and face distance. */
    public static float mantleReachPitch(int entityId) {
        Animation animation = ANIMATIONS.get(entityId);
        if (animation == null) return -1.6F;
        float height = Mth.clamp((animation.lift() - 1.25F) / 0.80F, 0.0F, 1.0F);
        return -1.52F - 1.05F * height - 0.14F * animation.handReach();
    }

    /** Render-root vertical correction shared by the third-person model and first-person camera. */
    public static float visualRootYOffset(int entityId, float progress) {
        Animation animation = ANIMATIONS.get(entityId);
        if (animation == null) return 0.0F;
        if (animation.movementType() == TYPE_VAULT) {
            float drive = pulse(progress, 0.10F, 0.31F, 0.48F, 0.68F);
            float landing = pulse(progress, 0.72F, 0.82F, 0.90F, 1.0F);
            return -1.14F * vaultCollisionLift(progress) - 0.04F * drive + 0.05F * landing;
        }
        float collisionHeight = mantleCollisionHeight(progress, animation.lift());
        // The hips stop below the lip for the pull and knee plant, then rise only during
        // the final stand.  Horizontal compensation below keeps this lowered rig outside.
        float kneelingHeight = Math.max(0.0F, animation.lift() - 0.55F);
        float visualHeight = kneelingHeight * phase(progress, 0.12F, 0.50F)
                + 0.55F * phase(progress, 0.78F, 0.97F);
        return -Math.max(0.0F, collisionHeight - visualHeight);
    }

    /** Keeps the lowered kneeling rig on the near side of the ledge until it stands. */
    public static float visualBackwardOffset(int entityId, float progress) {
        Animation animation = ANIMATIONS.get(entityId);
        if (animation == null || animation.movementType() != TYPE_MANTLE) return 0.0F;
        float crossed = progress < 0.58F ? 0.0F
                : progress < 0.78F ? phase(progress, 0.58F, 0.78F) : 1.0F;
        float standRelease = 1.0F - phase(progress, 0.78F, 0.97F);
        float horizontalDistance = (float) Math.sqrt(
                Math.pow(animation.end().x - animation.start().x, 2.0D)
                        + Math.pow(animation.end().z - animation.start().z, 2.0D));
        return horizontalDistance * crossed * standRelease;
    }

    public static float bodyPitchDegrees(int entityId, float progress) {
        if (isMantling(entityId)) {
            float pull = pulse(progress, 0.18F, 0.34F, 0.54F, 0.70F);
            float kneel = pulse(progress, 0.48F, 0.62F, 0.82F, 0.96F);
            return -11.0F * pull - 16.0F * kneel;
        }
        float plant = pulse(progress, 0.0F, 0.18F, 0.52F, 0.72F);
        float drive = pulse(progress, 0.10F, 0.31F, 0.48F, 0.68F);
        float cross = pulse(progress, 0.34F, 0.53F, 0.72F, 0.90F);
        float landing = pulse(progress, 0.72F, 0.82F, 0.90F, 1.0F);
        return -9.0F * plant - 7.0F * drive - 5.0F * cross + 4.0F * landing;
    }

    public static float bodyYawDegrees(int entityId, float progress) {
        float side = animationSwingSide(entityId);
        if (isMantling(entityId)) {
            float knee = pulse(progress, 0.42F, 0.58F, 0.80F, 0.94F);
            return side * 3.0F * knee;
        }
        float plant = pulse(progress, 0.0F, 0.18F, 0.52F, 0.72F);
        float cross = pulse(progress, 0.34F, 0.53F, 0.72F, 0.90F);
        float landing = pulse(progress, 0.72F, 0.82F, 0.90F, 1.0F);
        return side * (-7.0F * plant - 5.0F * cross + 3.0F * landing);
    }

    public static float bodyRollDegrees(int entityId, float progress) {
        float side = animationSwingSide(entityId);
        if (isMantling(entityId)) {
            float knee = pulse(progress, 0.42F, 0.58F, 0.80F, 0.94F);
            return side * 4.0F * knee;
        }
        float plant = pulse(progress, 0.0F, 0.18F, 0.52F, 0.72F);
        float drive = pulse(progress, 0.10F, 0.31F, 0.48F, 0.68F);
        float cross = pulse(progress, 0.34F, 0.53F, 0.72F, 0.90F);
        float landing = pulse(progress, 0.72F, 0.82F, 0.90F, 1.0F);
        return side * (12.0F * plant + 11.0F * drive + 20.0F * cross - 5.0F * landing);
    }

    /** Smooth feet position used only by the local first-person camera. */
    public static Vec3 cameraFeetPosition(int entityId, float partialTick) {
        Animation animation = ANIMATIONS.get(entityId);
        if (animation == null) return null;
        float progress = animationProgress(entityId, partialTick);
        if (progress < 0.0F) return null;
        return animation.movementType() == TYPE_MANTLE
                ? pointOnMantle(animation.start(), animation.end(), animation.lift(), progress)
                : pointOnVault(animation.start(), animation.end(), progress);
    }

    /** Camera anchor matching the same translated root that renders the animated head. */
    public static Vec3 animatedHeadPosition(LocalPlayer player, float partialTick) {
        float progress = animationProgress(player.getId(), partialTick);
        if (progress < 0.0F) return null;
        Vec3 feet = cameraFeetPosition(player.getId(), partialTick);
        if (feet == null) return null;
        double interpolatedFeetY = player.getPosition(partialTick).y;
        double eyeOffset = player.getEyePosition(partialTick).y - interpolatedFeetY;
        double pitch = Math.toRadians(bodyPitchDegrees(player.getId(), progress));
        double yaw = Math.toRadians(bodyYawDegrees(player.getId(), progress));
        double roll = Math.toRadians(bodyRollDegrees(player.getId(), progress));

        // Same rotation order as PlayerRendererVaultMixin: local Y, then X, then Z on the
        // pose stack means the head vector is evaluated as Y * X * Z.
        double localX = -Math.sin(roll) * eyeOffset;
        double localY = Math.cos(pitch) * Math.cos(roll) * eyeOffset;
        double localZ = Math.sin(pitch) * Math.cos(roll) * eyeOffset;
        double rotatedX = Math.cos(yaw) * localX + Math.sin(yaw) * localZ;
        double rotatedZ = -Math.sin(yaw) * localX + Math.cos(yaw) * localZ
                + visualBackwardOffset(player.getId(), progress);

        float bodyYaw = animationTravelYaw(player.getId());
        double bodyRadians = Math.toRadians(bodyYaw);
        double rightX = -Math.cos(bodyRadians);
        double rightZ = -Math.sin(bodyRadians);
        double backX = Math.sin(bodyRadians);
        double backZ = -Math.cos(bodyRadians);
        return new Vec3(feet.x + rotatedX * rightX + rotatedZ * backX,
                feet.y + localY + visualRootYOffset(player.getId(), progress),
                feet.z + rotatedX * rightZ + rotatedZ * backZ);
    }

    /** Camera transforms bypass vanilla's first-person collision, so clip the animated head manually. */
    public static Vec3 clipAnimatedCamera(LocalPlayer player, Vec3 vanillaEye, Vec3 animatedHead,
                                          float partialTick) {
        Vec3 movement = animatedHead.subtract(vanillaEye);
        double length = movement.length();
        if (length <= 1.0E-5D) return animatedHead;
        double fraction = 1.0D;
        for (int x = -1; x <= 1; x += 2) {
            for (int y = -1; y <= 1; y += 2) {
                for (int z = -1; z <= 1; z += 2) {
                    Vec3 offset = new Vec3(x * 0.06D, y * 0.06D, z * 0.06D);
                    HitResult hit = player.level().clip(new net.minecraft.world.level.ClipContext(
                            vanillaEye.add(offset), animatedHead.add(offset),
                            net.minecraft.world.level.ClipContext.Block.VISUAL,
                            net.minecraft.world.level.ClipContext.Fluid.NONE, player));
                    if (hit.getType() == HitResult.Type.MISS) continue;
                    fraction = Math.min(fraction, Math.max(0.0D,
                            vanillaEye.add(offset).distanceTo(hit.getLocation()) / length - 0.03D / length));
                }
            }
        }
        // A vehicle/deployable's precise SOLID OBB does not participate in
        // vanilla Camera collision. Trace each corner of the same small camera
        // volume against the registry, so an animated head stops before every
        // model OBB instead of entering a wheel, hull, rally prop or corpse.
        HitboxSample sample = HitboxSample.render(Mth.clamp(partialTick, 0.0F, 1.0F));
        for (int x = -1; x <= 1; x += 2) {
            for (int y = -1; y <= 1; y += 2) {
                for (int z = -1; z <= 1; z += 2) {
                    Vec3 offset = new Vec3(x * 0.06D, y * 0.06D, z * 0.06D);
                    var hit = Hitboxes.raycast(player.level(), player, vanillaEye.add(offset), animatedHead.add(offset),
                            HitboxRole.SOLID, candidate -> !candidate.isSpectator(), sample);
                    if (hit.isEmpty()) continue;
                    fraction = Math.min(fraction, Math.max(0.0D,
                            hit.get().fraction() - 0.035D / length));
                }
            }
        }
        return vanillaEye.add(movement.scale(fraction));
    }

    private static boolean canRequest(LocalPlayer player, Direction direction) {
        if (player == null || ClientStaminaState.exhausted() || !player.onGround()
                || !player.horizontalCollision || player.isPassenger() || player.isSwimming()) return false;
        BlockPos barrier = BlockPos.containing(
                player.getX() + direction.getStepX() * 0.9D,
                player.getY() + 0.1D,
                player.getZ() + direction.getStepZ() * 0.9D);
        if (isVaultBarrier(player.level().getBlockState(barrier).getBlock())) {
            return hasClearVaultPath(player, barrier, direction);
        }
        return hasClearMantlePath(player, barrier, direction);
    }

    private static boolean isVaultBarrier(net.minecraft.world.level.block.Block block) {
        return block instanceof FenceBlock || block instanceof WallBlock;
    }

    /**
     * Do the same conservative collision preflight as the server.  On failure we leave the
     * jump binding untouched, so pressing Space performs a normal vanilla jump instead.
     */
    private static boolean hasClearVaultPath(LocalPlayer player, BlockPos barrier, Direction direction) {
        Vec3 start = player.position();
        Vec3 end = landingPoint(player, barrier, direction);
        if (end == null) return false;
        for (int step = 1; step <= 22; step++) {
            Vec3 point = pointOnVault(start, end, step / 22.0D);
            if (!player.level().noCollision(player, player.getBoundingBox().move(point.subtract(start)))) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasClearMantlePath(LocalPlayer player, BlockPos barrier,
                                              Direction direction) {
        Vec3 start = player.position();
        Vec3 end = mantleLandingPoint(player, barrier, direction);
        if (end == null) return false;
        double lift = end.y - start.y;
        for (int step = 1; step <= 38; step++) {
            Vec3 point = pointOnMantle(start, end, lift, step / 38.0D);
            if (!player.level().noCollision(player,
                    player.getBoundingBox().move(point.subtract(start)))) return false;
        }
        return true;
    }

    private static Vec3 mantleLandingPoint(LocalPlayer player, BlockPos barrier,
                                           Direction direction) {
        Vec3 start = player.position();
        int baseY = Mth.floor(start.y + 0.01D);
        double topY = start.y;
        boolean foundSurface = false;
        for (int y = baseY; y <= baseY + 2; y++) {
            BlockPos sample = new BlockPos(barrier.getX(), y, barrier.getZ());
            BlockState state = player.level().getBlockState(sample);
            VoxelShape shape = state.getCollisionShape(
                    player.level(), sample, CollisionContext.of(player));
            if (shape.isEmpty()) {
                if (foundSurface) break;
                continue;
            }
            double shapeBottom = y + shape.min(Direction.Axis.Y);
            if (shapeBottom > topY + 0.01D) break;
            if (foundSurface && topY - start.y >= 1.25D
                    && shapeBottom >= topY - 0.001D && isPartialHorizontalShape(shape)) break;
            foundSurface = true;
            topY = Math.max(topY, y + shape.max(Direction.Axis.Y));
        }

        double lift = topY - start.y;
        if (!foundSurface || lift < 1.25D || lift > 2.05D) return null;
        return findMantleLanding(player, start, barrier, direction, topY, lift);
    }

    private static boolean isPartialHorizontalShape(VoxelShape shape) {
        return shape.min(Direction.Axis.X) > 0.001D || shape.max(Direction.Axis.X) < 0.999D
                || shape.min(Direction.Axis.Z) > 0.001D || shape.max(Direction.Axis.Z) < 0.999D;
    }

    private static Vec3 findMantleLanding(LocalPlayer player, Vec3 start, BlockPos barrier,
                                           Direction direction, double topY, double lift) {
        double[] forwardOffsets = {0.0D, -0.10D, 0.10D, -0.20D, 0.20D, -0.30D, 0.30D,
                0.40D, 0.50D, 0.60D, 0.70D, 0.80D, 0.90D};
        double[] lateralOffsets = {0.0D, -0.10D, 0.10D, -0.20D, 0.20D, -0.30D, 0.30D};
        for (double forwardOffset : forwardOffsets) {
            for (double lateralOffset : lateralOffsets) {
                Vec3 end = direction.getAxis() == Direction.Axis.X
                        ? new Vec3(barrier.getX() + 0.5D + direction.getStepX() * forwardOffset,
                                topY, barrier.getZ() + 0.5D + lateralOffset)
                        : new Vec3(barrier.getX() + 0.5D + lateralOffset,
                                topY, barrier.getZ() + 0.5D + direction.getStepZ() * forwardOffset);
                AABB landingBox = player.getBoundingBox().move(end.subtract(start));
                if (player.level().noCollision(player, landingBox) && hasLandingSupport(player, landingBox)
                        && isMantlePathClear(player, start, end, lift)) return end;
            }
        }
        return null;
    }

    private static boolean hasLandingSupport(LocalPlayer player, AABB landingBox) {
        return !player.level().noCollision(player, landingBox.move(0.0D, -0.05D, 0.0D));
    }

    private static boolean isMantlePathClear(LocalPlayer player, Vec3 start, Vec3 end, double lift) {
        for (int step = 1; step <= 38; step++) {
            Vec3 point = pointOnMantle(start, end, lift, step / 38.0D);
            if (!player.level().noCollision(player,
                    player.getBoundingBox().move(point.subtract(start)))) return false;
        }
        return true;
    }

    /** Nearest point whose player box is just beyond the real fence/wall collision shape. */
    private static Vec3 landingPoint(LocalPlayer player, BlockPos barrier, Direction direction) {
        BlockState state = player.level().getBlockState(barrier);
        VoxelShape shape = state.getCollisionShape(player.level(), barrier, CollisionContext.of(player));
        if (shape.isEmpty()) return null;

        AABB bounds = shape.bounds().move(barrier);
        Vec3 start = player.position();
        double halfWidth = player.getBbWidth() * 0.5D;
        double margin = 0.02D;
        return switch (direction) {
            case EAST -> new Vec3(bounds.maxX + halfWidth + margin, start.y, start.z);
            case WEST -> new Vec3(bounds.minX - halfWidth - margin, start.y, start.z);
            case SOUTH -> new Vec3(start.x, start.y, bounds.maxZ + halfWidth + margin);
            case NORTH -> new Vec3(start.x, start.y, bounds.minZ - halfWidth - margin);
            default -> null;
        };
    }

    private static Vec3 pointOnVault(Vec3 start, Vec3 end, double progress) {
        double horizontal;
        double height;
        if (progress < 0.43D) {
            horizontal = 0.0D;
            height = 1.54D * smooth(progress / 0.43D);
        } else if (progress < 0.74D) {
            horizontal = smooth((progress - 0.43D) / 0.31D);
            height = 1.54D;
        } else {
            horizontal = 1.0D;
            height = 1.54D * (1.0D - smooth((progress - 0.74D) / 0.26D));
        }
        return new Vec3(
                start.x + (end.x - start.x) * horizontal,
                start.y + height,
                start.z + (end.z - start.z) * horizontal);
    }

    private static Vec3 pointOnMantle(Vec3 start, Vec3 end, double lift, double progress) {
        double horizontal;
        double height;
        if (progress < 0.12D) {
            horizontal = 0.0D;
            height = 0.0D;
        } else if (progress < 0.58D) {
            horizontal = 0.0D;
            height = (lift + 0.05D) * smooth((progress - 0.12D) / 0.46D);
        } else if (progress < 0.78D) {
            horizontal = smooth((progress - 0.58D) / 0.20D);
            height = lift + 0.05D;
        } else {
            horizontal = 1.0D;
            height = lift + 0.05D * (1.0D - smooth((progress - 0.78D) / 0.14D));
        }
        // Keep the local preview on the exact same hatch-safe path validated by the server.
        double alignment = smooth(Math.min(1.0D, progress / 0.12D));
        boolean travelsAlongX = Math.abs(end.x - start.x) >= Math.abs(end.z - start.z);
        double x = start.x + (end.x - start.x) * (travelsAlongX ? horizontal : alignment);
        double z = start.z + (end.z - start.z) * (travelsAlongX ? alignment : horizontal);
        return new Vec3(x, start.y + height, z);
    }

    private static double smooth(double value) {
        double clamped = Math.max(0.0D, Math.min(1.0D, value));
        return clamped * clamped * (3.0D - 2.0D * clamped);
    }

    private static float phase(float progress, float start, float end) {
        float value = Mth.clamp((progress - start) / (end - start), 0.0F, 1.0F);
        return value * value * (3.0F - 2.0F * value);
    }

    private static float pulse(float progress, float riseStart, float riseEnd,
                               float fallStart, float fallEnd) {
        return phase(progress, riseStart, riseEnd) * (1.0F - phase(progress, fallStart, fallEnd));
    }

    private static float vaultCollisionLift(float progress) {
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

    /**
     * Optional TaCZ bridge kept inside the always-loaded vault class.
     *
     * The additional compat class was correctly packaged but could still be
     * rejected by NeoForge's module class loader on the first keyboard event.
     * Reflection keeps the animation optional without a direct class link that
     * can abort the traversal input path.
     */
    private static final class TaczTraversalBridge {
        private static final String CLASS_NAME = "com.tacz.guns.client.event.TraversalWeaponAnimation";
        private static final Bridge BRIDGE = load();
        private static boolean invocationFailed;

        private TaczTraversalBridge() {}

        static int holster(LocalPlayer player) {
            Object result = invoke(BRIDGE == null ? null : BRIDGE.holsterPlayer(), player);
            return result instanceof Integer ticks ? Math.max(0, ticks) : 0;
        }

        static void holster(int entityId) {
            invoke(BRIDGE == null ? null : BRIDGE.holsterEntity(), entityId);
        }

        static void draw(LocalPlayer player) {
            invoke(BRIDGE == null ? null : BRIDGE.drawPlayer(), player);
        }

        static void draw(int entityId) {
            invoke(BRIDGE == null ? null : BRIDGE.drawEntity(), entityId);
        }

        private static Bridge load() {
            try {
                Class<?> type = Class.forName(CLASS_NAME);
                return new Bridge(
                        type.getMethod("holster", LocalPlayer.class),
                        type.getMethod("holster", int.class),
                        type.getMethod("draw", LocalPlayer.class),
                        type.getMethod("draw", int.class));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                Pjmbasemod.LOGGER.warn(
                        "TaCZ не содержит PJM-анимацию перелаза: убирание оружия отключено, сам перелаз продолжит работать.");
                return null;
            }
        }

        private static Object invoke(Method method, Object argument) {
            if (method == null || invocationFailed) return null;
            try {
                return method.invoke(null, argument);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                invocationFailed = true;
                Pjmbasemod.LOGGER.warn(
                        "PJM-анимация перелаза TaCZ несовместима: отключаю её до перезапуска клиента.", error);
                return null;
            }
        }

        private record Bridge(Method holsterPlayer, Method holsterEntity, Method drawPlayer, Method drawEntity) {}
    }

    private record Animation(long endTick, int durationTicks, int movementType, int swingSide,
                             float handReach, float handTrail, float lift, float travelYaw,
                             Vec3 start, Vec3 end, Vec3 grip) {}
    private record Look(float yaw, float pitch) {}
    private record PendingTraversal(long startTick, Direction direction, int durationTicks) {}
}
