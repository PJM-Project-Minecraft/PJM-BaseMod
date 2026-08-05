package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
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
    // Отступ от краёв экрана: плашка центрированная, три фракции — основной режим, поэтому
    // имена фракций обрезаются по бюджету ширины, а не растягивают плашку за экран.
    private static final int SCREEN_MARGIN = 12;

    private MatchHudOverlay() {}

    private static void render(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;

        List<MatchSyncPacket.TeamLine> teams = ClientMatchState.teams();
        if (teams == null || teams.isEmpty()) return;

        Font font = mc.font;
        String phaseText = Component.translatable(phaseKey(ClientMatchState.phase())).getString()
                + " " + formatTime(ClientMatchState.secondsRemaining());

        // Бюджет по ширине текущего экрана: тикеты/точки/сепараторы/фаза не режутся,
        // под обрезку многоточием (см. fit()) попадает только имя фракции.
        int maxContentW = Math.max(60, graphics.guiWidth() - SCREEN_MARGIN * 2 - PAD_X * 2);
        int fixedW = font.width(phaseText) + font.width(SEP) * teams.size();
        for (MatchSyncPacket.TeamLine line : teams) fixedW += font.width(scoreSuffix(line));
        int nameBudget = Math.max(20, (maxContentW - fixedW) / teams.size());

        List<String> labels = new ArrayList<>(teams.size());
        int contentW = font.width(phaseText);
        for (MatchSyncPacket.TeamLine line : teams) {
            String label = fit(font, line.displayName(), nameBudget) + scoreSuffix(line);
            labels.add(label);
            contentW += font.width(label) + font.width(SEP);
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
            for (int i = 0; i < teams.size(); i++) {
                MatchSyncPacket.TeamLine line = teams.get(i);
                String label = labels.get(i);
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

    private static String scoreSuffix(MatchSyncPacket.TeamLine line) {
        return " " + line.tickets() + "·" + line.points();
    }

    /** Обрезает строку по ширине, добавляя многоточие — как {@code CapturePointHudOverlay.fit}. */
    private static String fit(Font font, String text, int maxWidth) {
        if (maxWidth <= 0 || font.width(text) <= maxWidth) return text;
        String cut = text;
        while (cut.length() > 1 && font.width(cut + "…") > maxWidth) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    private static String phaseKey(String phase) {
        return "gui.pjmbasemod.match.phase." + phase.toLowerCase(Locale.ROOT);
    }

    /** «24:15» — фазы короткие, единиц крупнее минут не бывает. */
    private static String formatTime(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
