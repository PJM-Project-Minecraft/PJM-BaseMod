package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.client.gui.overlay.InteractionAnchorOverlay;

/** До раздачи по KeyMapping отдаёт F контекстному якорю взаимодействия. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void pjm$captureInteractionKey(long window, int key, int scanCode, int action,
                                           int modifiers, CallbackInfo ci) {
        if (InteractionAnchorOverlay.handleKeyEvent(window, key, action)) {
            ci.cancel();
        }
    }
}
