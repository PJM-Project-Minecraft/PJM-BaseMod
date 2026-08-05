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
    // Отступ от краёв экрана. Гарантия: нарисованная ширина плашки НИКОГДА не превышает
    // guiWidth() - SCREEN_MARGIN*2 (⊆ guiWidth()) — см. распределение бюджета в render().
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

        // Распределение бюджета по приоритету, а не по прикидке "на глаз": итоговая ширина
        // обязана влезать в available при ЛЮБЫХ входных данных (число фракций, длины имён,
        // величины тикетов/точек, ширина экрана) — не только в правдоподобном случае.
        //
        // 1. Таймер фазы важнее всего — ему достаётся бюджет первым и обрезается он в
        //    последнюю очередь (fit() — no-op, пока он и так помещается).
        // 2. Остаток делится между фракциями. Неусекаемая часть строки фракции (разделитель
        //    + " тикеты·точки") в бюджет не режется — но если она не влезает целиком даже при
        //    пустом имени, фракция целиком выпадает с конца списка, а не толкает плашку за край.
        // 3. Только когда все неусекаемые части оставшихся фракций гарантированно влезли,
        //    остаток делится поровну на имена — и fit() обрежет каждое под свою долю.
        int available = Math.max(0, graphics.guiWidth() - SCREEN_MARGIN * 2 - PAD_X * 2);
        if (available <= 0) return;

        int phaseBudget = Math.min(font.width(phaseText), available);
        String phaseTextFinal = fit(font, phaseText, phaseBudget);
        int teamsBudget = available - font.width(phaseTextFinal);

        int[] fixedTeamW = new int[teams.size()];
        int fixedTotal = 0;
        for (int i = 0; i < teams.size(); i++) {
            fixedTeamW[i] = font.width(SEP) + font.width(scoreSuffix(teams.get(i)));
            fixedTotal += fixedTeamW[i];
        }
        int visibleCount = teams.size();
        while (visibleCount > 0 && fixedTotal > teamsBudget) {
            visibleCount--;
            fixedTotal -= fixedTeamW[visibleCount];
        }
        int nameBudget = visibleCount == 0 ? 0 : Math.max(0, (teamsBudget - fixedTotal) / visibleCount);

        List<String> labels = new ArrayList<>(visibleCount);
        int contentW = font.width(phaseTextFinal);
        for (int i = 0; i < visibleCount; i++) {
            String label = fit(font, teams.get(i).displayName(), nameBudget) + scoreSuffix(teams.get(i));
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
            for (int i = 0; i < visibleCount; i++) {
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
            graphics.drawString(font, phaseTextFinal, textX, textY, PjmGuiUtils.TEXT_GOLD, false);
        } finally {
            RenderSystem.disableBlend();
            graphics.pose().popPose();
        }
    }

    private static String scoreSuffix(MatchSyncPacket.TeamLine line) {
        return " " + line.tickets() + "·" + line.points();
    }

    /**
     * Обрезает строку по ширине, добавляя многоточие — приём из
     * {@code CapturePointHudOverlay.fit}. В отличие от оригинала гарантирует результат
     * {@code <= maxWidth} даже когда не влезает единственный символ с многоточием
     * (тогда возвращает "") и когда {@code maxWidth == 0} — нужно для алгебраической
     * гарантии в {@link #render}, где бюджет отдельной строки может дойти до нуля.
     */
    private static String fit(Font font, String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        String cut = text;
        while (!cut.isEmpty() && font.width(cut + "…") > maxWidth) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut.isEmpty() ? "" : cut + "…";
    }

    private static String phaseKey(String phase) {
        return "gui.pjmbasemod.match.phase." + phase.toLowerCase(Locale.ROOT);
    }

    /** «24:15» — фазы короткие, единиц крупнее минут не бывает. */
    private static String formatTime(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
