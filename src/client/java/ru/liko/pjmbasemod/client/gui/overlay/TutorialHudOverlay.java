package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.network.chat.Component;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.tutorial.ClientTutorialState;
import ru.liko.pjmbasemod.common.tutorial.TutorialStep;

/**
 * Плашка обучения слева сверху: номер шага, что делать и дистанция до цели.
 * Не рисуется у тех, кто обучение прошёл или пропустил.
 */
public final class TutorialHudOverlay {

    public static final LayeredDraw.Layer OVERLAY = (graphics, deltaTracker) -> render(graphics);

    private static final int X = 8;
    /**
     * Ниже {@code FactionOrderHudOverlay} (y 45..75), чтобы не накладываться. Работает только
     * при одинаковом масштабе: соседние лево-верхние оверлеи рисуются внутри
     * {@link PjmGuiUtils#pushHudScale}, поэтому и эта плашка обязана — иначе на 1440p/4K
     * плашка приказа растягивается вниз и снова накрывает обучение.
     */
    private static final int Y = 80;
    private static final int WIDTH = 150;
    private static final int PAD = 5;
    private static final int LINE = 10;

    private TutorialHudOverlay() {}

    private static void render(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        TutorialStep step = ClientTutorialState.step();
        if (step == null) return;

        String header = Component.translatable("gui.pjmbasemod.tutorial.hud.header",
                step.ordinal() + 1, TutorialStep.DONE_INDEX).getString();
        String title = Component.translatable(step.titleKey()).getString();
        String desc = Component.translatable(step.descKey()).getString();

        // Описание переносится по ширине плашки — длинные строки локализации не обрезаются.
        var lines = mc.font.split(Component.literal(desc), WIDTH - PAD * 2);
        String distance = distanceLine(mc);
        int height = PAD + LINE + LINE + lines.size() * LINE + (distance == null ? 0 : LINE) + PAD;

        // Масштаб от разрешения вокруг лев-верх угла — как у соседних плашек этого угла.
        PjmGuiUtils.pushHudScale(graphics, 0, 0);
        RenderSystem.enableBlend();
        try {
            graphics.fill(X, Y, X + WIDTH, Y + height, 0xB0000000);
            PjmGuiUtils.drawBorder(graphics, X, Y, WIDTH, height, PjmGuiUtils.SCREEN_BORDER);

            int y = Y + PAD;
            graphics.drawString(mc.font, header, X + PAD, y, PjmGuiUtils.ACCENT, false);
            y += LINE;
            graphics.drawString(mc.font, "▶ " + title, X + PAD, y, PjmGuiUtils.TEXT_PRIMARY, false);
            y += LINE;
            for (var line : lines) {
                graphics.drawString(mc.font, line, X + PAD, y, PjmGuiUtils.TEXT_DIM, false);
                y += LINE;
            }
            if (distance != null) {
                graphics.drawString(mc.font, distance, X + PAD, y, PjmGuiUtils.ACCENT, false);
            }
        } finally {
            RenderSystem.disableBlend();
            graphics.pose().popPose();
        }
    }

    /** Строка дистанции до цели или null, если цели нет либо она в другом измерении. */
    private static String distanceLine(Minecraft mc) {
        if (!ClientTutorialState.hasTarget() || mc.player == null) return null;
        String dim = mc.player.level().dimension().location().toString();
        if (!dim.equals(ClientTutorialState.targetDim())) return null;
        double dx = ClientTutorialState.targetX() - mc.player.getX();
        double dz = ClientTutorialState.targetZ() - mc.player.getZ();
        int meters = (int) Math.sqrt(dx * dx + dz * dz);
        return Component.translatable("gui.pjmbasemod.tutorial.hud.distance", meters).getString();
    }
}
