package ru.liko.pjmbasemod.mixin;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.liko.pjmbasemod.common.basezone.BaseZoneManager;

/**
 * Иммунитет техники SuperbWarfare внутри зоны базы.
 *
 * <p>Хук именно на HEAD {@code VehicleEntity.hurt}: SBW списывает здоровье и здоровье частей
 * (башня/колёса/двигатель) до вызова {@code super.hurt}, поэтому ванильная проверка
 * {@code isInvulnerableTo} (и, соответственно, {@code EntityInvulnerabilityCheckEvent})
 * урон уже не остановит.</p>
 *
 * <p>Конфиг {@code pjmbasemod.sbw.mixins.json} помечен {@code required=false} — без SBW
 * класс не загрузится и миксин просто не применится.</p>
 */
@Mixin(targets = "com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity", remap = false)
public abstract class SbwVehicleImmunityMixin {

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void pjm_baseZoneImmunity(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        if (self.level().isClientSide()) return;
        if (BaseZoneManager.shouldCancelVehicleDamage(self, source)) cir.setReturnValue(false);
    }
}
