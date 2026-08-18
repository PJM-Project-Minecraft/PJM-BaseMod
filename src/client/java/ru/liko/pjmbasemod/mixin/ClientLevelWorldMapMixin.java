package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.client.worldmap.WorldMapEngine;

/**
 * Queues exactly the chunks whose blocks changed on the client. This keeps map
 * colours current without rescanning unchanged chunks for their biome tint.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelWorldMapMixin {

    @Inject(method = "setBlocksDirty", at = @At("TAIL"))
    private void pjm$markWorldMapChunkDirty(BlockPos pos, BlockState oldState,
                                             BlockState newState, CallbackInfo ci) {
        WorldMapEngine.get().markChunkDirty((ClientLevel) (Object) this, pos);
    }
}
