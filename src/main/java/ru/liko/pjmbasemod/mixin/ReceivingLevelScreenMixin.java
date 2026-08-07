package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import ru.liko.pjmbasemod.common.menu.PjmConnectionScreen;

/**
 * Экран загрузки местности. Одеваем только сетевой вход в мир ({@code Reason.OTHER});
 * портальные переходы (незер, энд) — часть игрового процесса, там остаётся ваниль.
 */
@Mixin(ReceivingLevelScreen.class)
public abstract class ReceivingLevelScreenMixin implements PjmConnectionScreen {

    @Shadow
    @org.spongepowered.asm.mixin.Final
    private ReceivingLevelScreen.Reason reason;

    @Override
    public Component pjm$status() {
        return this.reason == ReceivingLevelScreen.Reason.OTHER
                ? Component.translatable("multiplayer.downloadingTerrain")
                : null;
    }

    @Redirect(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;drawCenteredString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"
            )
    )
    private void pjm$skipVanillaStatus(GuiGraphics guiGraphics, Font font, Component text, int x, int y, int color) {
        if (this.reason != ReceivingLevelScreen.Reason.OTHER) {
            guiGraphics.drawCenteredString(font, text, x, y, color);
        }
        // Для Reason.OTHER строку рисует ConnectionSkin.
    }
}
