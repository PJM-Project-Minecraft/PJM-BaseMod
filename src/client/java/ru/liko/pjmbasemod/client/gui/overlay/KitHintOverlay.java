package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.network.chat.Component;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.input.ModKeyBindings;
import ru.liko.pjmbasemod.client.kit.ClientKitState;

/**
 * Контекстная подсказка открытия выбора снаряжения. Показывается только на своей базе,
 * чтобы HUD не обещал действие там, где сервер всё равно отклонит запрос.
 */
public final class KitHintOverlay {
    public static final LayeredDraw.Layer OVERLAY = (graphics, deltaTracker) -> render(graphics);

    private static final int HEIGHT = 18;
    private static final int GAP_ABOVE_COMPASS = 37;

    private KitHintOverlay() {
    }

    private static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null || minecraft.options.hideGui
                || !ClientKitState.menuAvailable()) {
            return;
        }

        Component key = ModKeyBindings.OPEN_KIT.getTranslatedKeyMessage();
        Component label = Component.translatable("overlay.pjmbasemod.kit_hint");
        int keyWidth = minecraft.font.width(key) + 10;
        int labelWidth = minecraft.font.width(label);
        int width = keyWidth + labelWidth + 13;
        int centerX = graphics.guiWidth() / 2;
        int x = centerX - width / 2;
        int y = HudOverlay.compassTop(graphics.guiHeight()) - GAP_ABOVE_COMPASS - HEIGHT;

        PjmGuiUtils.pushHudScale(graphics, centerX, graphics.guiHeight());
        RenderSystem.enableBlend();
        try {
            graphics.fill(x, y, x + width, y + HEIGHT, 0xB80B0F14);
            graphics.fill(x, y + HEIGHT - 1, x + width, y + HEIGHT, PjmGuiUtils.ACCENT_DIM);

            // Отдельный бейдж делает управляющую клавишу заметной даже при беглом взгляде.
            graphics.fill(x + 3, y + 3, x + 3 + keyWidth, y + HEIGHT - 3, 0xD94A3A16);
            graphics.drawCenteredString(minecraft.font, key,
                    x + 3 + keyWidth / 2, y + 5, PjmGuiUtils.TEXT_GOLD);
            graphics.drawString(minecraft.font, label,
                    x + keyWidth + 9, y + 5, PjmGuiUtils.TEXT_PRIMARY, false);
        } finally {
            RenderSystem.disableBlend();
            graphics.pose().popPose();
        }
    }

}
