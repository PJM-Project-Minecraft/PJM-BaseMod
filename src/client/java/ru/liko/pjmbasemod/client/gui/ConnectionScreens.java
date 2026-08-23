package ru.liko.pjmbasemod.client.gui;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.gui.widget.PjmUiButton;
import ru.liko.pjmbasemod.common.allowlist.PlayerAllowlistMessages;
import ru.liko.pjmbasemod.common.allowlist.PlayerAllowlistRejection;
import ru.liko.pjmbasemod.common.menu.PjmConnectionScreen;

import java.util.ArrayList;
import java.util.List;

/**
 * Одевает три ванильных экрана подключения в стиль мода: снимает ванильный текст-виджеты,
 * меняет ванильные кнопки на {@link PjmUiButton} и дорисовывает хром поверх кадра.
 *
 * <p>Сами экраны не подменяются: {@code ConnectScreen} держит внутри поток соединения, а
 * {@code ReceivingLevelScreen} — колбэк готовности мира, копировать эту логику незачем.</p>
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT)
public final class ConnectionScreens {

    private static final int BUTTON_WIDTH = 200;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BUTTON_GAP = 4;

    /**
     * Экран, для которого уже сброшена ротация подсказок. {@code Init.Post} прилетает
     * повторно на каждый ресайз окна (тот же {@code Screen}, просто {@code repositionElements()}
     * зовёт {@code rebuildWidgets()}) — сравнение по ссылке отличает такой повтор от
     * действительно нового экрана подключения.
     */
    private static Screen tipsResetFor;

    private ConnectionScreens() {}

    /** Экран одеваем, только если миксин отдал статус (портальные переходы отдают null). */
    private static PjmConnectionScreen dressed(Screen screen) {
        if (screen instanceof PjmConnectionScreen connection && connection.pjm$status() != null) {
            return connection;
        }
        return null;
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        PjmConnectionScreen connection = dressed(screen);
        if (connection == null) return;

        if (screen != tipsResetFor) {
            tipsResetFor = screen;
            ConnectionSkin.resetTips();
        }

        List<Button> vanillaButtons = new ArrayList<>();
        for (GuiEventListener listener : List.copyOf(screen.children())) {
            if (listener instanceof StringWidget || listener instanceof MultiLineTextWidget) {
                // Заголовок и причину рисует ConnectionSkin — ванильные надписи убираем.
                event.removeListener(listener);
            } else if (listener instanceof Button button) {
                vanillaButtons.add(button);
            }
        }

        for (Button vanilla : vanillaButtons) {
            event.removeListener(vanilla);
        }

        if (PlayerAllowlistMessages.isRejection(connection.pjm$detail())) {
            event.addListener(new PjmUiButton(
                    0, 0, BUTTON_WIDTH, BUTTON_HEIGHT,
                    Component.translatableWithFallback(
                            PlayerAllowlistRejection.TELEGRAM_BUTTON_KEY,
                            "Открыть Telegram Project Minecraft"),
                    pressed -> ConfirmLinkScreen.confirmLinkNow(
                            screen, PlayerAllowlistRejection.TELEGRAM_URL)));
        }

        for (Button vanilla : vanillaButtons) {
            event.addListener(new PjmUiButton(
                    vanilla.getX(), vanilla.getY(), BUTTON_WIDTH, BUTTON_HEIGHT,
                    vanilla.getMessage(), pressed -> vanilla.onPress()));
        }
    }

    /**
     * Раскладка кнопок считается каждый кадр от текущего размера экрана: у
     * {@code DisconnectedScreen} свой {@code repositionElements}, который наши виджеты не двигает.
     */
    @SubscribeEvent
    public static void onRenderPre(ScreenEvent.Render.Pre event) {
        Screen screen = event.getScreen();
        if (dressed(screen) == null) return;

        int count = 0;
        for (GuiEventListener listener : screen.children()) {
            if (listener instanceof PjmUiButton) count++;
        }
        if (count == 0) return;

        int step = BUTTON_HEIGHT + BUTTON_GAP;
        int y = screen.height - ConnectionSkin.BUTTON_BOTTOM_MARGIN - (count - 1) * step;
        for (GuiEventListener listener : screen.children()) {
            if (listener instanceof PjmUiButton button) {
                button.setX(screen.width / 2 - BUTTON_WIDTH / 2);
                button.setY(y);
                y += step;
            }
        }
    }

    @SubscribeEvent
    public static void onRenderPost(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        PjmConnectionScreen connection = dressed(screen);
        if (connection == null) return;

        Component status = connection.pjm$status();
        ConnectionSkin.render(event.getGuiGraphics(), screen.getMinecraft().font,
                screen.width, screen.height, status, connection.pjm$detail());
    }
}
