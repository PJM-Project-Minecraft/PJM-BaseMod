package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.client.stamina.ClientStaminaState;

/**
 * Сегментированная шкала выносливости над компасом. Сервер присылает целый процент рывками
 * (только при изменении), поэтому клиент сам сглаживает значение и гасит/проявляет шкалу
 * альфой — полная шкала не рисуется, но исчезает не мгновенно.
 */
public final class StaminaHudOverlay {

    public static final LayeredDraw.Layer OVERLAY = (graphics, deltaTracker) ->
            render(graphics, deltaTracker.getRealtimeDeltaTicks());

    private static final int SEGMENTS = 10;
    private static final int SEG_W = 10;
    private static final int GAP = 2;
    private static final int WIDTH = SEGMENTS * SEG_W + (SEGMENTS - 1) * GAP;
    private static final int HEIGHT = 6;
    /** Зазор над компасом: плашка азимута (13px) + отступ. */
    private static final int GAP_ABOVE_COMPASS = 16;

    private static final int TRACK      = 0x88000000;
    private static final int COLOR_OK   = 0xFF8FA88A;
    private static final int COLOR_LOW  = 0xFFFFB020;
    private static final int COLOR_EXH  = 0xFFB4423A;

    /** Сглаженный процент и текущая видимость шкалы (0..1). */
    private static float shown = 100f;
    private static float alpha;

    private StaminaHudOverlay() {}

    public static void reset() {
        shown = 100f;
        alpha = 0f;
    }

    private static void render(GuiGraphics graphics, float deltaTicks) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;

        int percent = ClientStaminaState.percent();
        boolean exhausted = ClientStaminaState.exhausted();

        // Экспоненциальное сглаживание — не зависит от fps, в отличие от фиксированного шага.
        shown = Mth.lerp(Math.min(1f, deltaTicks * 0.35f), shown, percent);
        float wantAlpha = (percent >= 100 && !exhausted) ? 0f : 1f;
        alpha = Mth.lerp(Math.min(1f, deltaTicks * 0.25f), alpha, wantAlpha);
        if (alpha < 0.02f) return;

        int width = graphics.guiWidth();
        int bottom = graphics.guiHeight();
        int x = (width - WIDTH) / 2;
        int y = HudOverlay.compassTop(bottom) - GAP_ABOVE_COMPASS - HEIGHT;

        int base = exhausted ? COLOR_EXH : shown <= 35f ? COLOR_LOW : COLOR_OK;
        // Истощение пульсирует — иначе красная полоска читается как просто «мало».
        float a = alpha;
        if (exhausted) {
            float t = (mc.player.tickCount % 20) / 20f;
            a *= 0.65f + 0.35f * Mth.cos(t * Mth.TWO_PI);
        }

        float filled = Mth.clamp(shown, 0f, 100f) / 100f * SEGMENTS;

        // Тот же масштаб и опорная точка, что у компаса — шкала всегда держится над ним.
        float cs = HudOverlay.compassScale(graphics);
        graphics.pose().pushPose();
        graphics.pose().translate(width / 2f, bottom, 0);
        graphics.pose().scale(cs, cs, 1f);
        graphics.pose().translate(-width / 2f, -bottom, 0);
        RenderSystem.enableBlend();
        try {
            for (int i = 0; i < SEGMENTS; i++) {
                int sx = x + i * (SEG_W + GAP);
                graphics.fill(sx, y, sx + SEG_W, y + HEIGHT, withAlpha(TRACK, alpha));
                float part = Mth.clamp(filled - i, 0f, 1f);
                if (part <= 0f) continue;
                int w = Math.max(1, Math.round(SEG_W * part));
                graphics.fill(sx, y, sx + w, y + HEIGHT, withAlpha(base, a));
            }
        } finally {
            RenderSystem.disableBlend();
            graphics.pose().popPose();
        }
    }

    private static int withAlpha(int argb, float factor) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Mth.clamp(factor, 0f, 1f));
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
