package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.stamina.ClientStaminaState;

/**
 * Полоса выносливости в левом нижнем углу. Полная шкала не рисуется вовсе —
 * HUD появляется только когда есть что показывать (трата или истощение).
 */
public final class StaminaHudOverlay {

    public static final LayeredDraw.Layer OVERLAY = (graphics, deltaTracker) -> render(graphics);

    private static final int X = 10;
    private static final int BOTTOM_MARGIN = 12;
    private static final int WIDTH = 90;
    private static final int HEIGHT = 6;

    private static final int COLOR_OK        = 0xFF5FA36A;
    private static final int COLOR_LOW       = 0xFFE0A83C;
    private static final int COLOR_EXHAUSTED = 0xFFB4423A;

    private StaminaHudOverlay() {}

    private static void render(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;

        int percent = ClientStaminaState.percent();
        boolean exhausted = ClientStaminaState.exhausted();
        if (percent >= 100 && !exhausted) return;

        int y = graphics.guiHeight() - BOTTOM_MARGIN - HEIGHT;
        RenderSystem.enableBlend();
        try {
            graphics.fill(X, y, X + WIDTH, y + HEIGHT, 0x99000000);
            PjmGuiUtils.drawBorder(graphics, X, y, WIDTH, HEIGHT, PjmGuiUtils.SCREEN_BORDER);
            int inner = WIDTH - 2;
            int fill = Math.max(0, Math.min(inner, inner * percent / 100));
            int color = exhausted ? COLOR_EXHAUSTED : percent <= 30 ? COLOR_LOW : COLOR_OK;
            graphics.fill(X + 1, y + 1, X + 1 + fill, y + HEIGHT - 1, color);
        } finally {
            RenderSystem.disableBlend();
        }
    }
}
