package ru.liko.pjmbasemod.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.liko.pjmbasemod.common.entity.RallyEntity;

import java.util.function.Predicate;

/** Vanilla/cross-mod снаряды получают ту же OBB-проверку ралли, что и TaCZ. */
@Mixin(ProjectileUtil.class)
public abstract class ProjectileUtilRallyHitboxMixin {

    private static final double RALLY_SEARCH_MARGIN = 3.0D;

    @Inject(
            method = "getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;",
            at = @At("TAIL"), cancellable = true)
    private static void pjmbasemod$rallyObb(Entity shooter, Vec3 from, Vec3 to, AABB box,
                                            Predicate<Entity> filter, double maxDistanceSq,
                                            CallbackInfoReturnable<EntityHitResult> cir) {
        pjmbasemod$refine(shooter.level(), shooter, from, to, box, filter, maxDistanceSq, cir);
    }

    @Inject(
            method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/EntityHitResult;",
            at = @At("TAIL"), cancellable = true)
    private static void pjmbasemod$rallyObb(Level level, Entity shooter, Vec3 from, Vec3 to, AABB box,
                                            Predicate<Entity> filter, CallbackInfoReturnable<EntityHitResult> cir) {
        pjmbasemod$refine(level, shooter, from, to, box, filter, Double.MAX_VALUE, cir);
    }

    private static void pjmbasemod$refine(Level level, Entity shooter, Vec3 from, Vec3 to, AABB box,
                                          Predicate<Entity> filter, double maxDistanceSq,
                                          CallbackInfoReturnable<EntityHitResult> cir) {
        EntityHitResult result = cir.getReturnValue();
        double nearest = result == null ? Double.POSITIVE_INFINITY : from.distanceToSqr(result.getLocation());
        EntityHitResult precise = result;
        double limit = maxDistanceSq > 0.0D ? maxDistanceSq : Double.MAX_VALUE;

        for (RallyEntity rally : level.getEntitiesOfClass(RallyEntity.class, box.inflate(RALLY_SEARCH_MARGIN), filter::test)) {
            if (rally == shooter) continue;
            Vec3 hit = rally.raycastHitboxes(from, to);
            if (hit == null) continue;
            double distance = from.distanceToSqr(hit);
            if (distance <= limit && distance < nearest) {
                nearest = distance;
                precise = new EntityHitResult(rally, hit);
            }
        }
        if (precise != result) cir.setReturnValue(precise);
    }
}
