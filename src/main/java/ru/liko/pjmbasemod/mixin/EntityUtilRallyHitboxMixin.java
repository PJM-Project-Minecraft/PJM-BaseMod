package ru.liko.pjmbasemod.mixin;

import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.util.EntityUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.liko.pjmbasemod.common.entity.RallyEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * TaCZ обычно ищет цель только в ванильном AABB сущности. У ралли он намеренно
 * маленький, поэтому добавляем составные OBB в поиск трассы и отбрасываем ложные
 * попадания в служебную коробку.
 */
@Mixin(value = EntityUtil.class, remap = false)
public abstract class EntityUtilRallyHitboxMixin {

    private static final double RALLY_SEARCH_MARGIN = 3.0D;

    @Inject(method = "getHitResult", at = @At("HEAD"), cancellable = true)
    private static void pjmbasemod$rallyPreciseHit(Projectile bullet, Entity entity, Vec3 from, Vec3 to,
                                                   CallbackInfoReturnable<EntityKineticBullet.EntityResult> cir) {
        if (entity instanceof RallyEntity rally) {
            Vec3 hit = rally.raycastHitboxes(from, to);
            cir.setReturnValue(hit == null ? null : new EntityKineticBullet.EntityResult(rally, hit, false));
        }
    }

    @Inject(method = "findEntityOnPath", at = @At("TAIL"), cancellable = true)
    private static void pjmbasemod$addRallyHit(Projectile bullet, Vec3 from, Vec3 to,
                                               CallbackInfoReturnable<EntityKineticBullet.EntityResult> cir) {
        EntityKineticBullet.EntityResult nearest = cir.getReturnValue();
        double distance = nearest == null ? Double.POSITIVE_INFINITY : from.distanceToSqr(nearest.getHitPos());

        for (RallyEntity rally : ralliesOnPath(bullet)) {
            if (rally == bullet.getOwner()) continue;
            Vec3 hit = rally.raycastHitboxes(from, to);
            if (hit == null) continue;
            double candidateDistance = from.distanceToSqr(hit);
            if (candidateDistance < distance) {
                distance = candidateDistance;
                nearest = new EntityKineticBullet.EntityResult(rally, hit, false);
            }
        }
        if (nearest != cir.getReturnValue()) cir.setReturnValue(nearest);
    }

    @Inject(method = "findEntitiesOnPath", at = @At("TAIL"), cancellable = true)
    private static void pjmbasemod$addPiercingRallyHits(Projectile bullet, Vec3 from, Vec3 to,
                                                        CallbackInfoReturnable<List<EntityKineticBullet.EntityResult>> cir) {
        List<EntityKineticBullet.EntityResult> precise = new ArrayList<>(cir.getReturnValue());
        precise.removeIf(result -> result.getEntity() instanceof RallyEntity);
        for (RallyEntity rally : ralliesOnPath(bullet)) {
            if (rally == bullet.getOwner()) continue;
            Vec3 hit = rally.raycastHitboxes(from, to);
            if (hit != null) precise.add(new EntityKineticBullet.EntityResult(rally, hit, false));
        }
        cir.setReturnValue(precise);
    }

    private static List<RallyEntity> ralliesOnPath(Projectile bullet) {
        AABB path = bullet.getBoundingBox().expandTowards(bullet.getDeltaMovement()).inflate(RALLY_SEARCH_MARGIN);
        return bullet.level().getEntitiesOfClass(RallyEntity.class, path,
                rally -> rally.isAlive() && rally.isPickable() && !rally.isSpectator());
    }
}
