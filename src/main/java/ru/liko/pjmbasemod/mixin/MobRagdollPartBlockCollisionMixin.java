package ru.liko.pjmbasemod.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Аналогично RagdollPartBlockCollisionMixin, но для трупов мобов.
 */
@Mixin(targets = "dev.leo.sableplayerragdoll.mob.block.MobRagdollPartBlock", remap = false)
public class MobRagdollPartBlockCollisionMixin {

    @Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
    private void pjm$enableMobCorpseCollision(BlockState state, BlockGetter level, BlockPos pos,
                                              CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        // A quarter-block body is below the player's normal step height.
        cir.setReturnValue(Shapes.box(0.0, 0.0, 0.0, 1.0, 0.25, 1.0));
    }
}
