package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ограничивает отладочное отображение хитбоксов правами оператора. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    /** Placement-режим забирает Esc/R до ванильного меню и TaCZ reload. */
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void pjm$constructionKeys(long window, int key, int scanCode, int action,
                                      int modifiers, CallbackInfo ci) {
        if (ru.liko.pjmbasemod.client.construction.PlacementController.keyPressed(key, scanCode, action)) {
            ci.cancel();
        }
    }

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
