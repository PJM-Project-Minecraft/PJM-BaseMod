package ru.liko.pjmbasemod.common.parkour;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.VaultAnimationPacket;
import ru.liko.pjmbasemod.common.stamina.StaminaService;
import ru.liko.pjmapi.api.hitbox.HitboxFrame;
import ru.liko.pjmapi.api.hitbox.HitboxPart;
import ru.liko.pjmapi.api.hitbox.HitboxRole;
import ru.liko.pjmapi.api.hitbox.HitboxSample;
import ru.liko.pjmapi.api.hitbox.Hitboxes;

/** Server-authoritative fence vault and 1.5-2 block ledge mantle. */
public final class VaultService {

    public static final int TYPE_VAULT = 0;
    public static final int TYPE_MANTLE = 1;
    public static final int VAULT_DURATION_TICKS = 22;
    public static final int MANTLE_DURATION_TICKS = 38;
    // Walls are 1.5 blocks high; a small margin clears collision without making hands float.
    private static final double CLEARANCE_HEIGHT = 1.54D;
    private static final Map<UUID, Traversal> ACTIVE = new HashMap<>();

    private VaultService() {}

    public static void tryStart(ServerPlayer player, int direction2d) {
        if (player == null || ACTIVE.containsKey(player.getUUID()) || !canMove(player)) return;

        Direction direction = horizontalDirection(direction2d);
        if (direction == null) return;
        // Сторона препятствия может быть перпендикулярна взгляду при боковом
        // движении, но не должна находиться за спиной: иначе клиент мог запустить
        // залаз/перелаз клавишей S или подделанным пакетом.
        if (isBehindPlayer(player, direction)) return;
        ServerLevel level = player.serverLevel();
        Vec3 start = player.position();
        BlockPos barrier = barrierAhead(player, direction);
        TraversalGeometry geometry = isVaultBarrier(level.getBlockState(barrier).getBlock())
                ? vaultGeometry(level, player, barrier, direction)
                : mantleGeometry(level, player, barrier, direction);
        int swingSide = player.getRandom().nextBoolean() ? 1 : -1;
        if (geometry == null || !isPathClear(level, player, start, geometry, direction, swingSide)) return;
        if (!StaminaService.trySpend(player, (float) Config.getStaminaVaultCost())) return;

        ACTIVE.put(player.getUUID(), new Traversal(level, start, geometry.end(), geometry.type(),
                geometry.durationTicks(), geometry.lift(), geometry.handReach(), geometry.handTrail(),
                direction, swingSide, 0));
        player.setShiftKeyDown(false);
        player.setSprinting(false);
        player.resetFallDistance();
        PjmNetworking.sendToTrackingAndSelf(player,
                new VaultAnimationPacket(player.getId(), level.getGameTime(),
                        geometry.durationTicks(), geometry.type(),
                        swingSide, geometry.handReach(), geometry.handTrail(), (float) geometry.lift(),
                        yawFor(direction),
                        start.x, start.y, start.z,
                        geometry.end().x, geometry.end().y, geometry.end().z,
                        geometry.grip().x, geometry.grip().y, geometry.grip().z));
    }

    /** Advances the fixed arc; called from the server player tick. */
    public static void onPlayerTick(ServerPlayer player) {
        Traversal traversal = ACTIVE.get(player.getUUID());
        if (traversal == null) return;
        if (player.serverLevel() != traversal.level()) {
            ACTIVE.remove(player.getUUID());
            return;
        }

        player.setShiftKeyDown(false);
        int step = traversal.step() + 1;
        double progress = step / (double) traversal.durationTicks();
        Vec3 point = traversal.type() == TYPE_MANTLE
                ? pointOnMantle(traversal.start(), traversal.end(), traversal.lift(), progress)
                : pointOnVault(traversal.start(), traversal.end(), progress);
        TraversalSnapshot pose = traversalSnapshot(traversal, step);
        // setPos deliberately bypasses Entity.move/collide so it does not lock
        // the player's mouse look. Validate the *rendered* six-cube pose here,
        // otherwise the vanilla upright AABB can clear a vehicle while the
        // visible body clips straight through its precise OBBs.
        if (!isAnimatedPoseClear(player.serverLevel(), player,
                PlayerAnimationHitboxes.traversalFrameAt(player, pose, point))) {
            cancelTraversal(player, traversal, player.position());
            return;
        }
        // Per-tick teleports continuously restart the acknowledgement handshake and make
        // mouse look appear locked. The client follows this validated curve locally, while
        // setPos keeps the server authoritative without sending any rotation correction.
        player.setPos(point.x, point.y, point.z);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        if (step >= traversal.durationTicks()) {
            ACTIVE.remove(player.getUUID());
            player.setDeltaMovement(Vec3.ZERO);
        } else {
            ACTIVE.put(player.getUUID(), new Traversal(traversal.level(), traversal.start(),
                    traversal.end(), traversal.type(), traversal.durationTicks(), traversal.lift(),
                    traversal.handReach(), traversal.handTrail(), traversal.direction(), traversal.swingSide(), step));
        }
    }

    private static boolean canMove(ServerPlayer player) {
        return player.onGround() && !player.isPassenger() && !player.isSpectator()
                && !player.isSwimming() && !player.isFallFlying() && !player.isSleeping();
    }

    private static boolean isBehindPlayer(ServerPlayer player, Direction direction) {
        Vec3 look = player.getLookAngle();
        double horizontalLength = Math.sqrt(look.x * look.x + look.z * look.z);
        if (horizontalLength < 1.0E-4D) return true;
        double dot = (look.x * direction.getStepX() + look.z * direction.getStepZ()) / horizontalLength;
        // 0 — строго боком. Небольшой допуск оставляет нормальным подход к грани
        // по диагонали, но блокирует направление, реально находящееся сзади.
        return dot < -0.15D;
    }

    /** Used by optional weapon integrations to reject actions during traversal. */
    public static boolean isTraversing(net.minecraft.world.entity.LivingEntity entity) {
        return entity != null && ACTIVE.containsKey(entity.getUUID());
    }

    /** Server-side pose data for precise player hitboxes during traversal. */
    public static TraversalSnapshot snapshot(net.minecraft.world.entity.player.Player player) {
        if (player == null) return null;
        Traversal traversal = ACTIVE.get(player.getUUID());
        if (traversal == null) return null;
        return traversalSnapshot(traversal, traversal.step());
    }

    private static BlockPos barrierAhead(ServerPlayer player, Direction direction) {
        return BlockPos.containing(
                player.getX() + direction.getStepX() * 0.9D,
                player.getY() + 0.1D,
                player.getZ() + direction.getStepZ() * 0.9D);
    }

    private static boolean isVaultBarrier(net.minecraft.world.level.block.Block block) {
        return block instanceof FenceBlock || block instanceof WallBlock;
    }

    private static Direction horizontalDirection(int direction2d) {
        return switch (direction2d) {
            case 0 -> Direction.SOUTH;
            case 1 -> Direction.WEST;
            case 2 -> Direction.NORTH;
            case 3 -> Direction.EAST;
            default -> null;
        };
    }

    private static float yawFor(Direction direction) {
        return switch (direction) {
            case SOUTH -> 0.0F;
            case WEST -> 90.0F;
            case NORTH -> 180.0F;
            case EAST -> -90.0F;
            default -> 0.0F;
        };
    }

    /** Uses the actual connected fence/wall collision shape instead of the block centre. */
    private static TraversalGeometry vaultGeometry(ServerLevel level, ServerPlayer player,
                                                   BlockPos barrier, Direction direction) {
        BlockState state = level.getBlockState(barrier);
        VoxelShape shape = state.getCollisionShape(level, barrier, CollisionContext.of(player));
        if (shape.isEmpty()) return null;

        AABB bounds = shape.bounds().move(barrier);
        Vec3 start = player.position();
        double halfWidth = player.getBbWidth() * 0.5D;
        double margin = 0.02D;
        double endX = start.x;
        double endZ = start.z;
        double nearFace;
        switch (direction) {
            case EAST -> {
                nearFace = bounds.minX;
                endX = bounds.maxX + halfWidth + margin;
            }
            case WEST -> {
                nearFace = bounds.maxX;
                endX = bounds.minX - halfWidth - margin;
            }
            case SOUTH -> {
                nearFace = bounds.minZ;
                endZ = bounds.maxZ + halfWidth + margin;
            }
            case NORTH -> {
                nearFace = bounds.maxZ;
                endZ = bounds.minZ - halfWidth - margin;
            }
            default -> throw new IllegalStateException("Horizontal vault direction required");
        }

        double contactDistance = direction.getAxis() == Direction.Axis.X
                ? Math.abs(nearFace - start.x) : Math.abs(nearFace - start.z);
        double trailDistance = direction.getAxis() == Direction.Axis.X
                ? Math.abs(nearFace - endX) : Math.abs(nearFace - endZ);
        float handReach = Mth.clamp((float) ((contactDistance - 0.25D) / 0.50D), 0.0F, 1.0F);
        float handTrail = Mth.clamp((float) ((trailDistance - 0.25D) / 0.50D), 0.0F, 1.0F);
        double gripX = direction.getAxis() == Direction.Axis.X ? nearFace : start.x;
        double gripZ = direction.getAxis() == Direction.Axis.Z ? nearFace : start.z;
        Vec3 grip = new Vec3(gripX, bounds.maxY, gripZ);
        return new TraversalGeometry(TYPE_VAULT, VAULT_DURATION_TICKS,
                new Vec3(endX, start.y, endZ), grip, CLEARANCE_HEIGHT, handReach, handTrail);
    }

    private static TraversalGeometry mantleGeometry(ServerLevel level, ServerPlayer player,
                                                     BlockPos barrier, Direction direction) {
        Vec3 start = player.position();
        int baseY = Mth.floor(start.y + 0.01D);
        double topY = start.y;
        boolean foundSurface = false;
        AABB topBounds = null;
        for (int y = baseY; y <= baseY + 2; y++) {
            BlockPos sample = new BlockPos(barrier.getX(), y, barrier.getZ());
            BlockState state = level.getBlockState(sample);
            VoxelShape shape = state.getCollisionShape(level, sample, CollisionContext.of(player));
            if (shape.isEmpty()) {
                if (foundSurface) break;
                continue;
            }
            double shapeBottom = y + shape.min(Direction.Axis.Y);
            if (shapeBottom > topY + 0.01D) break;
            // A door, trapdoor, fence, or other partial block may stand on a valid
            // 1.5–2 block ledge. It is an obstacle beside the landing spot, not another
            // level of the wall: the final full-player-box checks decide whether space
            // remains next to it.
            if (foundSurface && topY - start.y >= 1.25D
                    && shapeBottom >= topY - 0.001D && isPartialHorizontalShape(shape)) break;
            foundSurface = true;
            double shapeTop = y + shape.max(Direction.Axis.Y);
            if (shapeTop >= topY - 0.001D) {
                topY = Math.max(topY, shapeTop);
                topBounds = shape.bounds().move(sample);
            }
        }

        double lift = topY - start.y;
        if (!foundSurface || topBounds == null || lift < 1.25D || lift > 2.05D) return null;

        // Start by trying the centre of the opening rather than preserving the approach
        // offset. A player can fit between partial side blocks even when the original
        // shoulder position would touch one of them.
        Vec3 end = findMantleLanding(level, player, start, barrier, direction, topY, lift);
        if (end == null) return null;

        // Hands contact the top edge of the collision shape on the face nearest the player,
        // not the centre of the block.  The tangent coordinate follows the player's approach.
        double gripX = Mth.clamp(start.x, topBounds.minX + 0.12D, topBounds.maxX - 0.12D);
        double gripZ = Mth.clamp(start.z, topBounds.minZ + 0.12D, topBounds.maxZ - 0.12D);
        double nearFace;
        switch (direction) {
            case EAST -> gripX = nearFace = topBounds.minX;
            case WEST -> gripX = nearFace = topBounds.maxX;
            case SOUTH -> gripZ = nearFace = topBounds.minZ;
            case NORTH -> gripZ = nearFace = topBounds.maxZ;
            default -> throw new IllegalStateException("Horizontal mantle direction required");
        }
        double contactDistance = direction.getAxis() == Direction.Axis.X
                ? Math.abs(nearFace - start.x) : Math.abs(nearFace - start.z);
        float handReach = Mth.clamp((float) ((contactDistance - 0.28D) / 0.48D), 0.0F, 1.0F);
        return new TraversalGeometry(TYPE_MANTLE, MANTLE_DURATION_TICKS, end,
                new Vec3(gripX, topY, gripZ), lift, handReach, 1.0F);
    }

    private static boolean isPartialHorizontalShape(VoxelShape shape) {
        return shape.min(Direction.Axis.X) > 0.001D || shape.max(Direction.Axis.X) < 0.999D
                || shape.min(Direction.Axis.Z) > 0.001D || shape.max(Direction.Axis.Z) < 0.999D;
    }

    private static Vec3 findMantleLanding(ServerLevel level, ServerPlayer player, Vec3 start,
                                           BlockPos barrier, Direction direction,
                                           double topY, double lift) {
        // First prefer the lip itself. If a door, trapdoor, or other partial block occupies
        // that space, also test the full player box in the cell directly beyond the ledge.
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
                if (level.noCollision(player, landingBox) && hasLandingSupport(level, player, landingBox)
                        && isMantlePathClear(level, player, start, end, lift)) return end;
            }
        }
        return null;
    }

    private static boolean hasLandingSupport(ServerLevel level, ServerPlayer player, AABB landingBox) {
        return !level.noCollision(player, landingBox.move(0.0D, -0.05D, 0.0D));
    }

    private static boolean isMantlePathClear(ServerLevel level, ServerPlayer player,
                                             Vec3 start, Vec3 end, double lift) {
        for (int step = 1; step <= MANTLE_DURATION_TICKS; step++) {
            Vec3 point = pointOnMantle(start, end, lift, step / (double) MANTLE_DURATION_TICKS);
            if (!level.noCollision(player, player.getBoundingBox().move(point.subtract(start)))) return false;
        }
        return true;
    }

    private static boolean isPathClear(ServerLevel level, ServerPlayer player, Vec3 start,
                                       TraversalGeometry geometry, Direction direction, int swingSide) {
        for (int step = 1; step <= geometry.durationTicks(); step++) {
            double progress = step / (double) geometry.durationTicks();
            Vec3 point = geometry.type() == TYPE_MANTLE
                    ? pointOnMantle(start, geometry.end(), geometry.lift(), progress)
                    : pointOnVault(start, geometry.end(), progress);
            if (!level.noCollision(player, player.getBoundingBox().move(point.subtract(start)))) return false;
            TraversalSnapshot pose = new TraversalSnapshot(geometry.type(), geometry.durationTicks(), step,
                    (float) geometry.lift(), geometry.handReach(), geometry.handTrail(), yawFor(direction),
                    swingSide, (float) Math.sqrt(Math.pow(geometry.end().x - start.x, 2.0D)
                    + Math.pow(geometry.end().z - start.z, 2.0D)));
            if (!isAnimatedPoseClear(level, player, PlayerAnimationHitboxes.traversalFrameAt(player, pose, point))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Exact clearance against registered OBB solids. Vanilla's full-height
     * {@link ServerLevel#noCollision(Entity, AABB)} path check above remains
     * authoritative for blocks: the animated hands deliberately touch the
     * fence/ledge, so treating those contact cubes as a block collision would
     * reject every valid vault before it can start.
     */
    private static boolean isAnimatedPoseClear(ServerLevel level, ServerPlayer player, HitboxFrame pose) {
        AABB bounds = pose.bounds().orElse(null);
        if (bounds == null) return true;
        // OBB-backed vehicles/deployables intentionally return no vanilla
        // collision shape. Check their precise SOLID parts independently.
        for (Entity candidate : level.getEntities(player, bounds.inflate(0.05D), Hitboxes::isRegistered)) {
            if (Hitboxes.frame(candidate, HitboxSample.simulation())
                    .map(frame -> framesOverlapSolids(pose, frame)).orElse(false)) return false;
        }
        if (Hitboxes.hasRegisteredBlocks()) {
            BlockPos min = BlockPos.containing(bounds.minX - 1.0D, bounds.minY - 1.0D, bounds.minZ - 1.0D);
            BlockPos max = BlockPos.containing(bounds.maxX + 1.0D, bounds.maxY + 1.0D, bounds.maxZ + 1.0D);
            for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
                if (Hitboxes.frame(level, pos, HitboxSample.simulation())
                        .map(frame -> framesOverlapSolids(pose, frame)).orElse(false)) return false;
            }
        }
        return true;
    }

    private static boolean framesOverlapSolids(HitboxFrame first, HitboxFrame second) {
        for (HitboxPart moving : first.parts()) {
            if (!moving.has(HitboxRole.SOLID)) continue;
            for (HitboxPart obstacle : second.parts()) {
                if (obstacle.has(HitboxRole.SOLID)
                        && moving.box().contact(obstacle.box())
                        .map(contact -> contact.depth() > 0.015D).orElse(false)) return true;
            }
        }
        return false;
    }

    private static TraversalSnapshot traversalSnapshot(Traversal traversal, int step) {
        return new TraversalSnapshot(traversal.type(), traversal.durationTicks(), step,
                (float) traversal.lift(), traversal.handReach(), traversal.handTrail(),
                yawFor(traversal.direction()), traversal.swingSide(),
                (float) Math.sqrt(Math.pow(traversal.end().x - traversal.start().x, 2.0D)
                        + Math.pow(traversal.end().z - traversal.start().z, 2.0D)));
    }

    /** Ends the client pose immediately if a moving OBB occupies an already-approved path. */
    private static void cancelTraversal(ServerPlayer player, Traversal traversal, Vec3 safePosition) {
        ACTIVE.remove(player.getUUID());
        player.setDeltaMovement(Vec3.ZERO);
        PjmNetworking.sendToTrackingAndSelf(player,
                new VaultAnimationPacket(player.getId(), player.serverLevel().getGameTime(), 1,
                        traversal.type(), traversal.swingSide(), traversal.handReach(), traversal.handTrail(),
                        (float) traversal.lift(), yawFor(traversal.direction()),
                        safePosition.x, safePosition.y, safePosition.z,
                        safePosition.x, safePosition.y, safePosition.z,
                        safePosition.x, safePosition.y, safePosition.z));
    }

    private static Vec3 pointOnVault(Vec3 start, Vec3 end, double progress) {
        double horizontal;
        double height;
        if (progress < 0.43D) {
            // Keep the collision box vertically above the rail before moving forward.
            // Even a tiny horizontal offset while low intersects a fence or wall.
            horizontal = 0.0D;
            height = CLEARANCE_HEIGHT * smooth(progress / 0.43D);
        } else if (progress < 0.74D) {
            // Both legs travel over the rail while the body stays supported at full height.
            horizontal = smooth((progress - 0.43D) / 0.31D);
            height = CLEARANCE_HEIGHT;
        } else {
            horizontal = 1.0D;
            height = CLEARANCE_HEIGHT * (1.0D - smooth((progress - 0.74D) / 0.26D));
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
        // A one-block opening is wide enough for the player box, but only when its
        // lateral coordinate is centred before the body rises.  Moving sideways only
        // after reaching the lip made a valid hatch/shaft fail the collision preflight.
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

    public record TraversalSnapshot(int type, int durationTicks, int step, float lift,
                                    float handReach, float handTrail, float travelYaw,
                                    int swingSide, float travelDistance) {}

    private record Traversal(ServerLevel level, Vec3 start, Vec3 end, int type,
                             int durationTicks, double lift, float handReach, float handTrail,
                             Direction direction, int swingSide, int step) {}
    private record TraversalGeometry(int type, int durationTicks, Vec3 end, Vec3 grip, double lift,
                                     float handReach, float handTrail) {}
}
