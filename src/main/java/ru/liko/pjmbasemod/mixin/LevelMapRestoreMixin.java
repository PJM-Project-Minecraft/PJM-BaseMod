package ru.liko.pjmbasemod.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.liko.pjmbasemod.common.maprestore.MapRestoreService;

/** Единая точка захвата изменений блоков от ванилы и сторонних модов. */
@Mixin(Level.class)
public abstract class LevelMapRestoreMixin {

    @Inject(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD")
    )
    private void pjm_recordOriginalBlock(BlockPos pos, BlockState next, int flags, int recursionLeft,
                                         CallbackInfoReturnable<Boolean> cir) {
        Level level = (Level) (Object) this;
        if (!(level instanceof ServerLevel serverLevel)) return;
        BlockState previous = level.getBlockState(pos);
        if (!previous.equals(next)) MapRestoreService.recordBeforeSet(serverLevel, pos, previous);
    }
}
