package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.common.menu.MenuBackdrop;

/**
 * Убивает ванильную панораму главного меню: вместо кубической сцены рисуется слайд-шоу мода.
 *
 * <p>{@code Screen.renderPanorama} — единственная точка вызова панорамы в 1.21.1 (её зовут
 * {@code Screen.renderBackground} при {@code level == null} и {@code ReceivingLevelScreen}
 * в ветке {@code Reason.OTHER}), поэтому одного миксина хватает на все экраны без мира:
 * настройки, список серверов, подключение, экран кика.</p>
 *
 * <p>Ванильные {@code renderBlurredBackground} и {@code renderMenuBackground} после нас
 * отрабатывают как обычно — они дают читаемость текста поверх фона.</p>
 */
@Mixin(Screen.class)
public class ScreenPanoramaMixin {

    @Inject(method = "renderPanorama", at = @At("HEAD"), cancellable = true)
    private void pjm$ownBackdrop(GuiGraphics guiGraphics, float partialTick, CallbackInfo ci) {
        Screen self = (Screen) (Object) this;
        MenuBackdrop.render(guiGraphics, self.width, self.height);
        ci.cancel();
    }
}
