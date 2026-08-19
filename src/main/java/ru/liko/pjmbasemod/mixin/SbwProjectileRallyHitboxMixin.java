package ru.liko.pjmbasemod.mixin;

import com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity;
import com.atsuishio.superbwarfare.world.phys.EntityResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.liko.pjmbasemod.common.entity.RallyEntity;

/** Точная геометрия ралли для пуль Superb Warfare. */
@Mixin(value = ProjectileEntity.class, remap = false)
public abstract class SbwProjectileRallyHitboxMixin {

    @Inject(method = "getHitResult", at = @At("HEAD"), cancellable = true)
    private void pjmbasemod$rallyObb(Entity entity, Vec3 from, Vec3 to,
                                     CallbackInfoReturnable<EntityResult> cir) {
        if (entity instanceof RallyEntity rally) {
            Vec3 hit = rally.raycastHitboxes(from, to);
            cir.setReturnValue(hit == null ? null : new EntityResult(rally, hit, false, false));
        }
    }
}
