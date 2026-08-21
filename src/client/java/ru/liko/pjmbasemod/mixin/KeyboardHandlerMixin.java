package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ограничивает отладочное отображение хитбоксов правами оператора. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    /** F3+B раскрывает позиции сущностей и потому доступен только операторам сервера. */
    @Inject(method = "handleDebugKeys", at = @At("HEAD"), cancellable = true)
    private void pjm$restrictHitboxDebug(int key, CallbackInfoReturnable<Boolean> cir) {
        if (key != GLFW.GLFW_KEY_B) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.player.hasPermissions(2)) return;

        minecraft.getEntityRenderDispatcher().setRenderHitBoxes(false);
        if (minecraft.player != null) {
            minecraft.player.displayClientMessage(
                    Component.translatable("message.pjmbasemod.debug.hitboxes_op_only"), true);
        }
        // true = сочетание распознано; ванильный переключатель ниже уже не выполняется.
        cir.setReturnValue(true);
    }
}
