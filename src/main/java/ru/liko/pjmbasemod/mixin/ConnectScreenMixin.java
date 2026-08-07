package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import ru.liko.pjmbasemod.common.menu.PjmConnectionScreen;

/**
 * Экран подключения к серверу: отдаём приватный статус наружу и глушим ванильную строку по
 * центру — вместо неё клиентский {@code ConnectionSkin} рисует свою, крупнее и в стиле мода.
 */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin implements PjmConnectionScreen {

    @Shadow
    private Component status;

    @Override
    public Component pjm$status() {
        return this.status;
    }

    @Redirect(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;drawCenteredString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"
            )
    )
    private void pjm$skipVanillaStatus(GuiGraphics guiGraphics, Font font, Component text, int x, int y, int color) {
        // Ничего не рисуем: статус выводит ConnectionSkin из ScreenEvent.Render.Post.
    }
}
