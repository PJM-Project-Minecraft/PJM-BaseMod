package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.network.chat.Component;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.match.ClientMatchState;
import ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket;

/**
 * Счёт матча вверху по центру: «ВСУ 280·3 · РФ 240·2 · Бой 24:15».
 * Формат строки фракции — «имя тикеты·точки»; выбывшая рисуется серым.
 */
public final class MatchHudOverlay {

    public static final LayeredDraw.Layer OVERLAY = (graphics, deltaTracker) -> render(graphics);

    private static final int PAD_X = 8;
    private static final int TOP = 4;
    private static final int HEIGHT = 14;
    private static final String SEP = " · ";
    private static final int ELIMINATED_COLOR = 0xFF6B6B6B;

    private MatchHudOverlay() {}

    private static void render(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;

        List<MatchSyncPacket.TeamLine> teams = ClientMatchState.teams();
        if (teams == null || teams.isEmpty()) return;

        Font font = mc.font;
        String phaseText = Component.translatable(phaseKey(ClientMatchState.phase())).getString()
                + " " + formatTime(ClientMatchState.secondsRemaining());

        int contentW = font.width(phaseText);
        for (MatchSyncPacket.TeamLine line : teams) {
            contentW += font.width(label(line)) + font.width(SEP);
        }
        int width = PAD_X + contentW + PAD_X;
        int x = (graphics.guiWidth() - width) / 2;

        PjmGuiUtils.pushHudScale(graphics, graphics.guiWidth() / 2f, 0);
        RenderSystem.enableBlend();
        try {
            graphics.fill(x, TOP, x + width, TOP + HEIGHT, PjmGuiUtils.SCREEN_HEADER);
            PjmGuiUtils.drawBorder(graphics, x, TOP, width, HEIGHT, PjmGuiUtils.SCREEN_BORDER);

            int textX = x + PAD_X;
            int textY = TOP + 3;
            for (MatchSyncPacket.TeamLine line : teams) {
                String label = label(line);
                int color = line.eliminated()
                        ? ELIMINATED_COLOR
                        : 0xFF000000 | (line.color() & 0xFFFFFF);
                PjmGuiUtils.drawOutlinedString(graphics, font, label, textX, textY, color);
                textX += font.width(label);
                graphics.drawString(font, SEP, textX, textY, PjmGuiUtils.TEXT_MUTED, false);
                textX += font.width(SEP);
            }
            graphics.drawString(font, phaseText, textX, textY, PjmGuiUtils.TEXT_GOLD, false);
        } finally {
            RenderSystem.disableBlend();
            graphics.pose().popPose();
        }
    }

    private static String label(MatchSyncPacket.TeamLine line) {
        return line.displayName() + " " + line.tickets() + "·" + line.points();
    }

    private static String phaseKey(String phase) {
        return "gui.pjmbasemod.match.phase." + phase.toLowerCase(Locale.ROOT);
    }

    /** «24:15» — фазы короткие, единиц крупнее минут не бывает. */
    private static String formatTime(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
