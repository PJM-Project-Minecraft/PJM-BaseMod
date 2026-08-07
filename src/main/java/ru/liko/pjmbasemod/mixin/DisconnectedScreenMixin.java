package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import ru.liko.pjmbasemod.common.menu.PjmConnectionScreen;

/**
 * Экран отключения: заголовок берём публичным {@code getTitle()}, причину — из приватных
 * {@code details}. Своего {@code render} у экрана нет, весь текст живёт в виджетах — их снимает
 * клиентский обработчик в {@code ScreenEvent.Init.Post}.
 */
@Mixin(DisconnectedScreen.class)
public abstract class DisconnectedScreenMixin implements PjmConnectionScreen {

    @Shadow
    @Final
    private DisconnectionDetails details;

    @Override
    public Component pjm$status() {
        return ((Screen) (Object) this).getTitle();
    }

    @Override
    public Component pjm$detail() {
        return this.details.reason();
    }
}
