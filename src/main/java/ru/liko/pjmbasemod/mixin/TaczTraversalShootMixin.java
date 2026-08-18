package ru.liko.pjmbasemod.mixin;

import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.entity.shooter.LivingEntityShoot;
import java.util.function.Supplier;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.liko.pjmbasemod.common.parkour.VaultService;

/** Server-side authority: even a forged TaCZ shoot packet cannot fire during traversal. */
@Mixin(value = LivingEntityShoot.class, remap = false)
public abstract class TaczTraversalShootMixin {

    @Shadow @Final private LivingEntity shooter;

    @Inject(method = "shoot", at = @At("HEAD"), cancellable = true, remap = false)
    private void pjm$blockTraversalShot(Supplier<Float> pitch, Supplier<Float> yaw, long timestamp,
                                        CallbackInfoReturnable<ShootResult> cir) {
        if (VaultService.isTraversing(this.shooter)) {
            cir.setReturnValue(ShootResult.FORGE_EVENT_CANCEL);
        }
    }
}
