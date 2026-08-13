package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.client.capturepoint.ClientCapturePointState;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmOptionalIcons;
import ru.liko.pjmbasemod.client.match.ClientMatchState;
import ru.liko.pjmbasemod.common.capturepoint.CapturePoint;
import ru.liko.pjmbasemod.common.match.MatchRules;
import ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket;

/**
 * Боевой HUD матча вверху по центру — компактная вертикальная композиция вместо
 * одной ленты на пол-экрана:
 *
 * <pre>
 *        ┌ Бой 17:58 ┐          — пилюля таймера фазы
 *      [A][B][C][D][E]          — точки захвата в цвете владельца
 *   ▪ ЧВК   ▓▓▓▓▓▓░░  800      — своя фракция первой, зелёная полоса
 *   ▪ ВСРФ  ▓▓▓░░░░░  799      — противники красными полосами
 * </pre>
 *
 * <p>Число тикетов стоит справа от полосы, а не поверх неё — на ленте цифры
 * тонули в заливке. Полосы одной ширины и выровнены в колонку, так отставание
 * читается одним взглядом. Цвет фракции живёт на имени и иконке, полоса —
 * только «свои/чужие», независимо от того, какие цвета команд выставил админ.</p>
 *
 * <p>HUD не рисуется в фазе RESULTS — там его место занимает экран итогов.</p>
 */
public final class MatchHudOverlay {

    public static final LayeredDraw.Layer OVERLAY = (graphics, deltaTracker) -> render(graphics);

    private static final int TOP = 4;

    private static final int TIMER_H = 14;
    private static final int TIMER_PAD_X = 8;

    private static final int BOX = 14;
    private static final int BOX_GAP = 2;

    private static final int PAD_X = 6;
    private static final int PAD_Y = 4;
    private static final int ROW_H = 12;
    private static final int ICON = 10;
    private static final int BAR_W = 70;
    private static final int BAR_H = 5;
    private static final int NAME_MAX_W = 60;

    /** Полоса своих тикетов — оливково-зелёная, вражеская — приглушённо-красная. */
    private static final int BAR_OWN = 0xFF6E8C3A;
    private static final int BAR_ENEMY = 0xFF8C2F2F;
    private static final int BAR_TRACK = 0xC0121212;
    private static final int BAR_BORDER = 0x66000000;

    private static final int NEUTRAL = 0xFF9B9B9B;
    private static final int ELIMINATED_COLOR = 0xFF6B6B6B;
    private static final int STRIP_BG = 0xB80B0F14;

    private MatchHudOverlay() {}

    private static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.screen != null) return;

        List<MatchSyncPacket.TeamLine> teams = ClientMatchState.teams();
        if (teams == null || teams.isEmpty()) return;

        // В фазе итогов HUD заменяет MatchResultsScreen — рисовать оба разом незачем.
        String phase = ClientMatchState.phase();
        if ("RESULTS".equals(phase)) return;

        Font font = mc.font;
        String myTeamId = ClientMatchState.myTeamId();

        // Своя фракция первой строкой — глаз ищет свою полосу в фиксированном месте.
        List<MatchSyncPacket.TeamLine> rows = rows(teams, myTeamId);
        MatchSyncPacket.TeamLine own = null;
        for (MatchSyncPacket.TeamLine line : rows) {
            if (!myTeamId.isEmpty() && myTeamId.equals(line.teamId())) { own = line; break; }
        }

        // В лобби тикетов ещё нет (пул обнулён на границе раунда) — полосы там пусты
        // и только сбивают с толку: строки фракций сжимаются до иконки с именем.
        boolean showBars = !"LOBBY".equals(phase);
        List<CapturePoint> points = visiblePoints(mc);
        // Лобби без дедлайна (сервер ждёт match.minPlayers) присылает нулевой остаток —
        // «Лобби 0:00» читается как сломанный таймер, поэтому подписываем ожидание словом.
        boolean waiting = !showBars && ClientMatchState.secondsRemaining() <= 0;
        String timer = waiting
                ? Component.translatable("gui.pjmbasemod.match.phase.lobby_waiting").getString()
                : Component.translatable(phaseKey(phase)).getString()
                        + " " + formatTime(ClientMatchState.secondsRemaining());

        // ---- ширины блоков
        int nameW = 0;
        int numW = 0;
        for (MatchSyncPacket.TeamLine line : rows) {
            nameW = Math.max(nameW, nameWidth(font, line));
            numW = Math.max(numW, font.width(String.valueOf(line.tickets())));
        }
        int rowW = ICON + 4 + nameW + (showBars ? 6 + BAR_W + 6 + numW : 0);
        int panelW = PAD_X * 2 + rowW;
        int panelH = PAD_Y * 2 + rows.size() * ROW_H;
        int pointsW = points.isEmpty() ? 0 : points.size() * BOX + (points.size() - 1) * BOX_GAP;
        int timerW = font.width(timer) + TIMER_PAD_X * 2;
        int maxW = Math.max(panelW, Math.max(pointsW, timerW));

        // Кламп множителя под фактическую ширину — гарантия maxW * scale <= guiWidth
        // при любом числе точек и длине имён. Тот же приём, что у компаса
        // (HudOverlay.compassScale): PjmGuiUtils.hudScale считается только от
        // guiHeight() и на высоком узком окне растянул бы HUD за края.
        float pivotX = g.guiWidth() / 2f;
        float scale = Math.min(PjmGuiUtils.hudScale(g), g.guiWidth() / (float) Math.max(1, maxW));
        g.pose().pushPose();
        g.pose().translate(pivotX, 0, 0);
        g.pose().scale(scale, scale, 1f);
        g.pose().translate(-pivotX, 0, 0);
        RenderSystem.enableBlend();
        try {
            int centerX = g.guiWidth() / 2;
            int y = TOP;

            // Пилюля таймера
            int tx = centerX - timerW / 2;
            g.fill(tx, y, tx + timerW, y + TIMER_H, STRIP_BG);
            PjmGuiUtils.drawBorder(g, tx, y, timerW, TIMER_H, PjmGuiUtils.SCREEN_BORDER);
            g.drawString(font, timer, centerX - font.width(timer) / 2,
                    y + (TIMER_H - 8) / 2 + 1, PjmGuiUtils.TEXT_GOLD, false);
            y += TIMER_H + 3;

            // Ряд точек захвата
            if (!points.isEmpty()) {
                int px = centerX - pointsW / 2;
                for (int i = 0; i < points.size(); i++) {
                    drawPointBox(g, font, px, y, points.get(i), i);
                    px += BOX + BOX_GAP;
                }
                y += BOX + 3;
            }

            // Панель фракций
            int panelX = centerX - panelW / 2;
            g.fill(panelX, y, panelX + panelW, y + panelH, STRIP_BG);
            PjmGuiUtils.drawBorder(g, panelX, y, panelW, panelH, PjmGuiUtils.SCREEN_BORDER);
            int rowY = y + PAD_Y;
            for (MatchSyncPacket.TeamLine line : rows) {
                drawTeamRow(g, font, panelX + PAD_X, rowY, line, line == own, showBars, nameW, rowW);
                rowY += ROW_H;
            }
            y += panelH + 2;

            drawSubline(g, font, centerX, y);
        } finally {
            RenderSystem.disableBlend();
            g.pose().popPose();
        }
    }

    /** Порядок строк: своя фракция первой, остальные — как прислал сервер. */
    private static List<MatchSyncPacket.TeamLine> rows(List<MatchSyncPacket.TeamLine> teams, String myTeamId) {
        if (myTeamId.isEmpty()) return teams;
        List<MatchSyncPacket.TeamLine> ordered = new ArrayList<>(teams.size());
        for (MatchSyncPacket.TeamLine line : teams) {
            if (myTeamId.equals(line.teamId())) ordered.add(0, line);
            else ordered.add(line);
        }
        return ordered;
    }

    /**
     * Строка фракции: иконка, имя цветом команды, тонкая полоса тикетов и число
     * справа от неё. Полоса заливается слева направо у всех — в колонке
     * выровненных полос отставание видно без зеркальности.
     */
    private static void drawTeamRow(GuiGraphics g, Font font, int x, int y,
                                    MatchSyncPacket.TeamLine line, boolean own,
                                    boolean showBars, int nameW, int rowW) {
        int color = line.eliminated() ? ELIMINATED_COLOR : 0xFF000000 | (line.color() & 0xFFFFFF);
        int iconY = y + (ROW_H - ICON) / 2;
        ResourceLocation icon = PjmOptionalIcons.teamIcon(line.teamId());
        if (icon != null) {
            PjmGuiUtils.drawSmoothIcon(g, icon, x, iconY, ICON, ICON,
                    line.eliminated() ? 0.45f : 1.0f);
        } else {
            g.fill(x, iconY, x + ICON, iconY + ICON, PjmGuiUtils.withAlpha(color, 0xCC));
            PjmGuiUtils.drawBorder(g, x, iconY, ICON, ICON, BAR_BORDER);
        }
        String name = PjmGuiUtils.ellipsize(font, line.displayName(), NAME_MAX_W);
        g.drawString(font, name, x + ICON + 4, y + (ROW_H - 8) / 2 + 1, color, false);
        if (!showBars) return;

        int barX = x + ICON + 4 + nameW + 6;
        int barY = y + (ROW_H - BAR_H) / 2;
        g.fill(barX, barY, barX + BAR_W, barY + BAR_H, BAR_TRACK);
        PjmGuiUtils.drawBorder(g, barX, barY, BAR_W, BAR_H, BAR_BORDER);
        int start = Math.max(1, line.startTickets());
        float ratio = Mth.clamp(line.tickets() / (float) start, 0f, 1f);
        int fill = Math.round(BAR_W * ratio);
        if (fill > 0) {
            int fillColor = line.eliminated() ? ELIMINATED_COLOR : own ? BAR_OWN : BAR_ENEMY;
            g.fill(barX, barY, barX + fill, barY + BAR_H, fillColor);
        }

        String value = String.valueOf(line.tickets());
        g.drawString(font, value, x + rowW - font.width(value),
                y + (ROW_H - 8) / 2 + 1,
                line.eliminated() ? PjmGuiUtils.TEXT_DIM : PjmGuiUtils.TEXT_PRIMARY, false);
    }

    /**
     * Строка под HUD: сценарий, роль в штурме и свой счёт раунда. Отдельной строкой:
     * эти три величины читаются реже таймера и полос.
     *
     * <p>Роль рисуется только в Invasion и только своя — в AAS ролей нет, а чужая роль
     * выводится из того, кто чем владеет, и подписи не требует.</p>
     */
    private static void drawSubline(GuiGraphics g, Font font, int centerX, int y) {
        String scenario = ClientMatchState.scenarioName();
        String role = ClientMatchState.myRole();
        int score = ClientMatchState.myScore();

        List<String> parts = new ArrayList<>(3);
        if (!role.isEmpty()) {
            parts.add(Component.translatable("attacker".equals(role)
                    ? "gui.pjmbasemod.match.role.attacker"
                    : "gui.pjmbasemod.match.role.defender").getString().toUpperCase(Locale.ROOT));
        }
        if (!scenario.isEmpty()) parts.add(scenario);
        if (score != 0) {
            parts.add(Component.translatable("gui.pjmbasemod.match.score", score).getString());
        }
        if (parts.isEmpty()) return;

        String line = String.join("  ·  ", parts);
        int lineX = centerX - font.width(line) / 2;
        // Роль — самое важное в строке, поэтому вся строка окрашивается ею: атака золотом,
        // оборона нейтрально-серым. Без роли строка просто приглушённая.
        int color = role.isEmpty() ? PjmGuiUtils.TEXT_DIM
                : "attacker".equals(role) ? PjmGuiUtils.TEXT_GOLD : NEUTRAL;
        g.fill(lineX - 4, y - 1, lineX + font.width(line) + 4, y + 10, STRIP_BG);
        g.drawString(font, line, lineX, y + 1, color, false);
    }

    /** Коробка точки: фон — цвет владельца, первая буква имени, оспариваемая пульсирует. */
    private static void drawPointBox(GuiGraphics g, Font font, int x, int y, CapturePoint point, int index) {
        int owner = point.ownerTeamId().isEmpty() ? NEUTRAL : 0xFF000000 | (point.ownerColor() & 0xFFFFFF);
        g.fill(x, y, x + BOX, y + BOX, PjmGuiUtils.withAlpha(owner, 0xD0));

        int border = BAR_BORDER;
        if (point.contested()) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 250.0);
            border = PjmGuiUtils.lerpColor(0xFF000000, 0xFFFFFFFF, pulse);
        }
        PjmGuiUtils.drawBorder(g, x, y, BOX, BOX, border);

        // Первая буква имени точки; безымянная падает на латинскую по порядку.
        String name = point.displayName().strip();
        String letter = name.isEmpty() ? MatchRules.pointLetter(index)
                : name.substring(0, 1).toUpperCase(Locale.ROOT);
        if (letter.isEmpty()) return;
        PjmGuiUtils.drawOutlinedString(g, font, letter,
                x + (BOX - font.width(letter)) / 2, y + (BOX - 8) / 2,
                PjmGuiUtils.TEXT_PRIMARY);
    }

    /**
     * Точки текущего измерения, отсортированные по {@code order} — от этого порядка
     * зависит буква, поэтому он обязан быть детерминированным: при равном
     * {@code order} тай-брейк по id, иначе метки перескакивали бы между точками.
     */
    private static List<CapturePoint> visiblePoints(Minecraft mc) {
        List<CapturePoint> all = ClientCapturePointState.points();
        if (all == null || all.isEmpty()) return List.of();
        String dim = mc.level.dimension().location().toString();
        List<CapturePoint> result = new ArrayList<>();
        for (CapturePoint point : all) {
            if (dim.equals(point.dimension())) result.add(point);
        }
        // Явный type witness: без него вывод типов не дотягивает цепочку до thenComparing.
        result.sort(Comparator.<CapturePoint>comparingInt(CapturePoint::order)
                .thenComparing(CapturePoint::id));
        return result;
    }

    private static int nameWidth(Font font, MatchSyncPacket.TeamLine line) {
        return font.width(PjmGuiUtils.ellipsize(font, line.displayName(), NAME_MAX_W));
    }

    private static String phaseKey(String phase) {
        return "gui.pjmbasemod.match.phase." + phase.toLowerCase(Locale.ROOT);
    }

    /** «24:15» — фазы короткие, единиц крупнее минут не бывает. */
    private static String formatTime(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
