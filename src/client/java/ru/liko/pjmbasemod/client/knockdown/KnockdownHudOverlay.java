package ru.liko.pjmbasemod.client.knockdown;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.client.input.ModKeyBindings;

/** Минимальный Squad-style HUD раненого и прогресс реанимирующего. */
public final class KnockdownHudOverlay {
    public static final LayeredDraw.Layer LAYER = (graphics, delta) -> render(graphics);

    private KnockdownHudOverlay() {}

    private static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        var self = ClientKnockdownState.self();
        var reviver = ClientKnockdownState.reviver();
        if (minecraft.player == null || minecraft.options.hideGui || (!self.active() && !reviver.active())) return;

        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        if (self.active()) {
            graphics.fill(0, 0, width, 14, 0x550E0000);
            graphics.fill(0, height - 18, width, height, 0x77160000);
            int panelWidth = Math.min(300, width - 24);
            int left = (width - panelWidth) / 2;
            int top = height - 72;
            graphics.fill(left, top, left + panelWidth, height - 22, 0xB20B0C0F);
            graphics.fill(left, top, left + panelWidth, top + 2, 0xFFE04B45);
            graphics.drawCenteredString(minecraft.font,
                    Component.translatable("hud.pjmbasemod.knockdown.downed"), width / 2, top + 7, 0xFFFFD8D5);
            String time = formatTicks(self.remainingTicks());
            graphics.drawCenteredString(minecraft.font, time, width / 2, top + 19, 0xFFFFFFFF);
            String hint;
            if (self.reviving()) {
                hint = Component.translatable("hud.pjmbasemod.knockdown.reviving_by", self.reviverName()).getString();
                progress(graphics, left + 12, top + 34, panelWidth - 24, self.reviveProgress(), 0xFF54D67B);
            } else if (self.surrenderUnlockTicks() > 0) {
                hint = Component.translatable("hud.pjmbasemod.knockdown.surrender_locked",
                        formatTicks(self.surrenderUnlockTicks())).getString();
            } else {
                hint = Component.translatable("hud.pjmbasemod.knockdown.actions",
                        ModKeyBindings.CALL_MEDIC.getTranslatedKeyMessage(),
                        ModKeyBindings.SURRENDER.getTranslatedKeyMessage()).getString();
                if (self.surrenderProgress() > 0.0F) {
                    progress(graphics, left + 12, top + 34, panelWidth - 24,
                            self.surrenderProgress(), 0xFFE04B45);
                }
            }
            graphics.drawCenteredString(minecraft.font, hint, width / 2, top + 41, 0xFFD3D5DA);
        } else if (reviver.active()) {
            int barWidth = Math.min(220, width - 40);
            int left = (width - barWidth) / 2;
            int top = height - 52;
            graphics.drawCenteredString(minecraft.font,
                    Component.translatable("hud.pjmbasemod.knockdown.revive"), width / 2, top, 0xFFE7FFF0);
            progress(graphics, left, top + 12, barWidth, reviver.progress(), 0xFF54D67B);
        }
    }

    private static void progress(GuiGraphics graphics, int x, int y, int width, float progress, int color) {
        graphics.fill(x, y, x + width, y + 5, 0xAA25282D);
        graphics.fill(x, y, x + Math.round(width * Mth.clamp(progress, 0.0F, 1.0F)), y + 5, color);
    }

    private static String formatTicks(int ticks) {
        int seconds = Math.max(0, (ticks + 19) / 20);
        return String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
