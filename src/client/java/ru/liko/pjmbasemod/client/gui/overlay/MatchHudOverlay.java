package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import ru.liko.pjmbasemod.client.capturepoint.ClientCapturePointState;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmOptionalIcons;
import ru.liko.pjmbasemod.client.match.ClientMatchState;
import ru.liko.pjmbasemod.common.capturepoint.CapturePoint;
import ru.liko.pjmbasemod.common.match.MatchRules;
import ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket;

/**
 * Боевой HUD матча вверху по центру в духе Battlefield V — одна горизонтальная
 * линия вместо вертикальной колонки:
 *
 * <pre>
 *  ▓▓▓▓░░ 115 ▪   26:20   ▪ 270 ░░▓▓▓▓     — своя фракция слева, таймер, враги справа
 *          (A)◆(B)(C)◆(D)                  — маркеры точек: круг — свои, ромб — врага
 * </pre>
 *
 * <p>Полосы тикетов красятся цветом фракции и утекают от центра к краю экрана:
 * яркий сегмент — остаток, тёмный — потраченное. Числа и таймер — контурным
 * текстом без подложек, HUD парит над игрой. В лобби тикетов ещё нет — блоки
 * фракций сжимаются до иконки с именем.</p>
 *
 * <p>Маркер точки: свои точки — круг, вражеские — ромб (форма читается быстрее
 * цвета), незахваченные — белый круг. Вокруг маркера — дуга прогресса: захват
 * нейтральной растёт цветом захватчика, нейтрализация показывает утекающий
 * контроль цветом владельца. Оспариваемая пульсирует белым, а точка, внутри
 * которой стоит игрок, дублируется крупным маркером под рядом.</p>
 *
 * <p>HUD не рисуется в фазе RESULTS — там его место занимает экран итогов.</p>
 */
public final class MatchHudOverlay {

    public static final LayeredDraw.Layer OVERLAY = (graphics, deltaTracker) -> render(graphics);

    private static final int TOP = 6;
    private static final int LINE_H = 14;
    private static final int GAP = 8;

    private static final int ICON = 12;
    private static final int BAR_H = 4;
    private static final int NAME_MAX_W = 60;

    /** Ячейка точки: маркер + дуга прогресса радиусом {@code BOX/2 - 1} вокруг. */
    private static final int BOX = 20;
    private static final int BOX_GAP = 4;
    private static final int CIRCLE_R = 8;
    private static final int DIAMOND_R = 8;
    /** Во сколько раз крупнее маркер точки, в которой стоит игрок. */
    private static final float HERE_SCALE = 1.7f;

    private static final int NEUTRAL = 0xFF9B9B9B;
    /** Незахваченная точка — почти белая, буква на ней тёмная (как в Battlefield). */
    private static final int NEUTRAL_FILL = 0xE8E6EAEE;
    private static final int NEUTRAL_LETTER = 0xFF171A1F;
    private static final int ELIMINATED_COLOR = 0xFF6B6B6B;

    private MatchHudOverlay() {}

    /**
     * Текст с чёрной обводкой в 1px (8 соседей). Общий
     * {@link PjmGuiUtils#drawOutlinedString} окантовывает белым — он для тёмных
     * командных цветов поверх тёмных панелей; на HUD же фоном бывает светлое небо,
     * и белый текст в белой обводке пропадает целиком.
     */
    private static void hudText(GuiGraphics g, Font font, String text, int x, int y, int color) {
        int outline = (color & 0xFF000000);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx != 0 || dy != 0) g.drawString(font, text, x + dx, y + dy, outline, false);
            }
        }
        g.drawString(font, text, x, y, color, false);
    }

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

        // Своя фракция слева от таймера, противники справа — как в Battlefield.
        // Без своей команды (спектейтор) слева встаёт первая присланная.
        MatchSyncPacket.TeamLine own = null;
        List<MatchSyncPacket.TeamLine> enemies = new ArrayList<>(teams.size());
        for (MatchSyncPacket.TeamLine line : teams) {
            if (own == null && (myTeamId.isEmpty() || myTeamId.equals(line.teamId()))) own = line;
            else enemies.add(line);
        }

        // В лобби тикетов ещё нет (пул обнулён на границе раунда) — полосы там пусты
        // и только сбивают с толку: блоки фракций сжимаются до иконки с именем.
        boolean showBars = !"LOBBY".equals(phase);
        List<CapturePoint> points = visiblePoints(mc);
        // Лобби без дедлайна (сервер ждёт match.minPlayers) присылает нулевой остаток —
        // «Лобби 0:00» читается как сломанный таймер, поэтому подписываем ожидание словом.
        boolean waiting = !showBars && ClientMatchState.secondsRemaining() <= 0;
        String timer = waiting
                ? Component.translatable("gui.pjmbasemod.match.phase.lobby_waiting").getString()
                : Component.translatable(phaseKey(phase)).getString()
                        + " " + formatTime(ClientMatchState.secondsRemaining());

        // ---- ширины блоков: два врага делят правое плечо, полосы короче
        int barW = enemies.size() > 1 ? 56 : 90;
        int timerW = font.width(timer);
        int ownW = blockWidth(font, own, showBars, barW);
        int rightW = 0;
        for (MatchSyncPacket.TeamLine line : enemies) rightW += GAP + blockWidth(font, line, showBars, barW);
        int lineW = ownW + GAP + timerW + rightW;
        int pointsW = points.isEmpty() ? 0 : points.size() * BOX + (points.size() - 1) * BOX_GAP;
        int maxW = Math.max(lineW, pointsW);

        // Кламп множителя под фактическую ширину — гарантия maxW * scale <= guiWidth
        // при любом числе точек и длине имён (тот же приём, что у компаса).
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

            // Таймер по центру, контурным текстом без подложки.
            hudText(g, font, timer, centerX - timerW / 2, y + (LINE_H - 8) / 2, 0xFFFFFFFF);

            // Своя фракция: полоса ← число ← иконка, прижато к таймеру справа.
            if (own != null) {
                drawTeamBlock(g, font, centerX - timerW / 2 - GAP, y, own, showBars, barW, true);
            }
            // Противники: иконка → число → полоса, слева направо от таймера.
            int ex = centerX + timerW / 2 + (timerW % 2);
            for (MatchSyncPacket.TeamLine line : enemies) {
                ex += GAP;
                drawTeamBlock(g, font, ex, y, line, showBars, barW, false);
                ex += blockWidth(font, line, showBars, barW);
            }
            y += LINE_H + 4;

            // Ряд маркеров точек захвата
            int here = -1;
            if (!points.isEmpty()) {
                int px = centerX - pointsW / 2;
                for (int i = 0; i < points.size(); i++) {
                    CapturePoint point = points.get(i);
                    if (CapturePoint.contains(point.vertices(), mc.player.getBlockX(), mc.player.getBlockZ())) {
                        here = i;
                    }
                    drawPointMarker(g, font, px, y, point, i, teams, myTeamId);
                    px += BOX + BOX_GAP;
                }
                y += BOX + 4;
            }

            // Точка, внутри которой стоит игрок, дублируется крупным маркером под рядом.
            // Это единственный подробный статус захвата: отдельная выезжающая плашка
            // намеренно не используется, чтобы HUD оставался собранным по центру.
            if (here >= 0) {
                int size = Math.round(BOX * HERE_SCALE);
                g.pose().pushPose();
                g.pose().translate(centerX, y, 0);
                g.pose().scale(HERE_SCALE, HERE_SCALE, 1f);
                drawPointMarker(g, font, -BOX / 2, 0, points.get(here), here, teams, myTeamId);
                g.pose().popPose();
                y += size + 4;
                y = drawCurrentPointStatus(g, font, centerX, y, points.get(here), teams);
            }

            drawSubline(g, font, centerX, y);
        } finally {
            RenderSystem.disableBlend();
            g.pose().popPose();
        }
    }

    /** Ширина блока фракции: в бою — полоса + число + иконка, в лобби — иконка + имя. */
    private static int blockWidth(Font font, MatchSyncPacket.TeamLine line, boolean showBars, int barW) {
        if (line == null) return 0;
        if (!showBars) {
            return ICON + 4 + font.width(PjmGuiUtils.ellipsize(font, line.displayName(), NAME_MAX_W));
        }
        return barW + 5 + font.width(String.valueOf(line.tickets())) + 5 + ICON;
    }

    /**
     * Блок фракции одной строкой. {@code mirrored} — свой блок слева от таймера:
     * его содержимое зеркально (полоса у края экрана, иконка у таймера), а {@code x}
     * — правая кромка блока; у врага {@code x} — левая.
     *
     * <p>Полоса красится цветом фракции: яркий сегмент — остаток тикетов, тёмный —
     * потраченное. Остаток прижат к центру экрана и утекает к краю — обе стороны
     * «тают» наружу, отставание видно по длине яркого сегмента.</p>
     */
    private static void drawTeamBlock(GuiGraphics g, Font font, int x, int y,
                                      MatchSyncPacket.TeamLine line, boolean showBars,
                                      int barW, boolean mirrored) {
        int color = line.eliminated() ? ELIMINATED_COLOR : 0xFF000000 | (line.color() & 0xFFFFFF);
        int w = blockWidth(font, line, showBars, barW);
        int left = mirrored ? x - w : x;

        if (!showBars) {
            drawTeamIcon(g, left, y, line, color);
            String name = PjmGuiUtils.ellipsize(font, line.displayName(), NAME_MAX_W);
            // Цвет команды осветляется: тёмно-синий/бордовый на 8px шрифте нечитаем
            // даже в чёрной обводке. Насыщенность цвета остаётся на иконке и полосе.
            hudText(g, font, name, left + ICON + 4, y + (LINE_H - 8) / 2,
                    PjmGuiUtils.lerpColor(color, 0xFFFFFFFF, 0.45f));
            return;
        }

        String value = String.valueOf(line.tickets());
        int barX = mirrored ? left : left + w - barW;
        int numX = mirrored ? left + barW + 5 : barX - 5 - font.width(value);
        int iconX = mirrored ? left + w - ICON : left;

        drawTeamIcon(g, iconX, y, line, color);
        hudText(g, font, value, numX, y + (LINE_H - 8) / 2,
                line.eliminated() ? PjmGuiUtils.TEXT_DIM : 0xFFFFFFFF);

        int barY = y + (LINE_H - BAR_H) / 2;
        g.fill(barX, barY, barX + barW, barY + BAR_H, PjmGuiUtils.lerpColor(color, 0xFF000000, 0.65f));
        int start = Math.max(1, line.startTickets());
        float ratio = Mth.clamp(line.tickets() / (float) start, 0f, 1f);
        int fill = Math.round(barW * ratio);
        if (fill > 0 && !line.eliminated()) {
            // Остаток прижат к центру экрана: у своего блока — правый конец полосы.
            if (mirrored) g.fill(barX + barW - fill, barY, barX + barW, barY + BAR_H, color);
            else g.fill(barX, barY, barX + fill, barY + BAR_H, color);
        }
    }

    private static void drawTeamIcon(GuiGraphics g, int x, int y, MatchSyncPacket.TeamLine line, int color) {
        int iconY = y + (LINE_H - ICON) / 2;
        ResourceLocation icon = PjmOptionalIcons.teamIcon(line.teamId());
        if (icon != null) {
            PjmGuiUtils.drawSmoothIcon(g, icon, x, iconY, ICON, ICON,
                    line.eliminated() ? 0.45f : 1.0f);
        } else {
            g.fill(x, iconY, x + ICON, iconY + ICON, PjmGuiUtils.withAlpha(color, 0xCC));
            PjmGuiUtils.drawBorder(g, x, iconY, ICON, ICON, 0x66000000);
        }
    }

    /**
     * Строка под HUD: роль в штурме, секундомер захвата и свой счёт раунда.
     * Название сценария здесь намеренно не повторяется: режим уже выбран до раунда,
     * а в бою эта подпись только загромождала центральную ось.
     *
     * <p>Роль рисуется только в Invasion и только своя — в AAS ролей нет, а чужая роль
     * выводится из того, кто чем владеет, и подписи не требует.</p>
     */
    private static void drawSubline(GuiGraphics g, Font font, int centerX, int y) {
        String role = ClientMatchState.myRole();
        var captureHud = ClientCapturePointState.hud();

        List<String> parts = new ArrayList<>(2);
        if (!role.isEmpty()) {
            parts.add(Component.translatable("attacker".equals(role)
                    ? "gui.pjmbasemod.match.role.attacker"
                    : "gui.pjmbasemod.match.role.defender").getString().toUpperCase(Locale.ROOT));
        }
        if (captureHud != null && (captureHud.neutralizing() || captureHud.capturing())) {
            parts.add(formatStopwatch(captureHud.captureElapsedSeconds()));
        }
        if (parts.isEmpty()) return;

        String line = String.join("  ·  ", parts);
        // Роль — самое важное в строке, поэтому вся строка окрашивается ею: атака золотом,
        // оборона нейтрально-серым. Без роли строка просто приглушённая.
        int color = role.isEmpty() ? 0xFFE3E7EC
                : "attacker".equals(role) ? PjmGuiUtils.TEXT_GOLD : 0xFFE3E7EC;
        hudText(g, font, line, centerX - font.width(line) / 2, y, color);
    }

    /** Подпись активной точки под увеличенным маркером, строго по центральной оси HUD. */
    private static int drawCurrentPointStatus(GuiGraphics g, Font font, int centerX, int y,
                                              CapturePoint point, List<MatchSyncPacket.TeamLine> teams) {
        String name = point.displayName().strip();
        if (name.isEmpty()) name = point.id();
        name = PjmGuiUtils.ellipsize(font, name, 160);
        hudText(g, font, name, centerX - font.width(name) / 2, y, 0xFFFFFFFF);

        String status;
        int color;
        if (point.contested()) {
            status = "ОСПАРИВАЕТСЯ";
            color = 0xFFFFFFFF;
        } else if (!point.captureTeamId().isEmpty() && point.progressPercent() > 0) {
            boolean neutralizing = !point.ownerTeamId().isEmpty()
                    && !point.captureTeamId().equals(point.ownerTeamId());
            status = (neutralizing ? "НЕЙТРАЛИЗАЦИЯ " : "ЗАХВАТ ")
                    + Math.round(point.progressPercent()) + "%";
            color = neutralizing
                    ? 0xFF000000 | (point.ownerColor() & 0xFFFFFF)
                    : teamColor(teams, point.captureTeamId());
        } else if (point.ownerTeamId().isEmpty()) {
            status = "НЕЙТРАЛЬНАЯ";
            color = NEUTRAL_FILL;
        } else {
            status = "ПОД КОНТРОЛЕМ";
            color = 0xFF000000 | (point.ownerColor() & 0xFFFFFF);
        }
        hudText(g, font, status, centerX - font.width(status) / 2, y + font.lineHeight + 1, color);
        return y + font.lineHeight * 2 + 5;
    }

    /**
     * Маркер точки в духе Battlefield: своя — круг цветом фракции, вражеская — ромб,
     * незахваченная — белый круг; внутри буква (на белом — тёмная, на цветном —
     * светлая с контуром). Вокруг — дуга прогресса: нейтрализация рисует утекающий
     * контроль цветом владельца, захват нейтральной — растущий цветом захватчика.
     * Оспариваемая пульсирует белой обводкой.
     */
    private static void drawPointMarker(GuiGraphics g, Font font, int x, int y, CapturePoint point,
                                        int index, List<MatchSyncPacket.TeamLine> teams,
                                        String myTeamId) {
        int cx = x + BOX / 2;
        int cy = y + BOX / 2;
        boolean neutral = point.ownerTeamId().isEmpty();
        boolean mine = !neutral && point.ownerTeamId().equals(myTeamId);
        int owner = neutral ? NEUTRAL : 0xFF000000 | (point.ownerColor() & 0xFFFFFF);

        int outline = point.contested()
                ? PjmGuiUtils.lerpColor(0x60FFFFFF, 0xFFFFFFFF,
                        0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 250.0))
                : 0x99000000;

        if (neutral || mine) {
            fillCircle(g, cx, cy, CIRCLE_R, neutral ? NEUTRAL_FILL : PjmGuiUtils.withAlpha(owner, 0xF0));
            drawRing(g, cx, cy, CIRCLE_R, 1f, outline);
        } else {
            fillDiamond(g, cx, cy, DIAMOND_R, PjmGuiUtils.withAlpha(owner, 0xF0), outline);
        }

        // Дуга прогресса снаружи, в 2px — тонкую съедает масштаб HUD. Нейтрализация
        // рисует остаток контроля цветом владельца, захват — прогресс цветом захватчика.
        if (!point.captureTeamId().isEmpty() && point.progressPercent() > 0) {
            boolean neutralizing = !neutral && !point.captureTeamId().equals(point.ownerTeamId());
            int ringColor = neutralizing ? owner : teamColor(teams, point.captureTeamId());
            float fraction = point.progressPercent() / 100f;
            drawRing(g, cx, cy, BOX / 2 - 1, fraction, ringColor);
            drawRing(g, cx, cy, BOX / 2, fraction, ringColor);
        }

        // Первая буква имени точки; безымянная падает на латинскую по порядку.
        String name = point.displayName().strip();
        String letter = name.isEmpty() ? MatchRules.pointLetter(index)
                : name.substring(0, 1).toUpperCase(Locale.ROOT);
        if (letter.isEmpty()) return;
        int letterX = cx - font.width(letter) / 2;
        // На белом круге буква тёмная и без обводки, на цветном — белая в чёрной.
        // У глифов ванильного шрифта видимая область на пиксель выше lineHeight:
        // без этой поправки символ смотрится прижатым к верхней половине маркера.
        int letterY = cy - font.lineHeight / 2 + 1;
        if (neutral) g.drawString(font, letter, letterX, letterY, NEUTRAL_LETTER, false);
        else hudText(g, font, letter, letterX, letterY, 0xFFFFFFFF);
    }

    /** Цвет фракции по id из строк матча; неизвестная — белым. */
    private static int teamColor(List<MatchSyncPacket.TeamLine> teams, String teamId) {
        for (MatchSyncPacket.TeamLine line : teams) {
            if (teamId.equals(line.teamId())) return 0xFF000000 | (line.color() & 0xFFFFFF);
        }
        return 0xFFFFFFFF;
    }

    /** Залитый круг горизонтальными строками — своего примитива у GuiGraphics нет. */
    private static void fillCircle(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int half = (int) Math.floor(Math.sqrt((double) r * r - (double) dy * dy));
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
    }

    /** Ромб (повёрнутый квадрат) с обводкой по крайним пикселям строк. */
    private static void fillDiamond(GuiGraphics g, int cx, int cy, int r, int color, int outline) {
        for (int dy = -r; dy <= r; dy++) {
            int half = r - Math.abs(dy);
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
            g.fill(cx - half, cy + dy, cx - half + 1, cy + dy + 1, outline);
            g.fill(cx + half, cy + dy, cx + half + 1, cy + dy + 1, outline);
        }
    }

    /**
     * Дуга-кольцо толщиной ~1px: от 12 часов по часовой на долю {@code fraction}
     * полного оборота, точками по окружности с шагом 3°.
     */
    private static void drawRing(GuiGraphics g, int cx, int cy, int r, float fraction, int color) {
        // GuiGraphics.fill() asks the managed GUI buffer to flush after every pixel.
        // A few capture points consequently issued hundreds of tiny buffer operations per frame.
        // Keep the same 1px visual ring but append all its quads to one GUI buffer.
        VertexConsumer vertices = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f matrix = g.pose().last().pose();
        int steps = Math.round(Mth.clamp(fraction, 0f, 1f) * 120f);
        for (int i = 0; i < steps; i++) {
            double rad = Math.toRadians(i * 3 - 90);
            int px = cx + (int) Math.round(Math.cos(rad) * r);
            int py = cy + (int) Math.round(Math.sin(rad) * r);
            addGuiPixel(vertices, matrix, px, py, color);
        }
    }

    private static void addGuiPixel(VertexConsumer vertices, Matrix4f matrix, int x, int y, int color) {
        vertices.addVertex(matrix, x, y, 0.0F).setColor(color);
        vertices.addVertex(matrix, x, y + 1, 0.0F).setColor(color);
        vertices.addVertex(matrix, x + 1, y + 1, 0.0F).setColor(color);
        vertices.addVertex(matrix, x + 1, y, 0.0F).setColor(color);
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

    private static String phaseKey(String phase) {
        return "gui.pjmbasemod.match.phase." + phase.toLowerCase(Locale.ROOT);
    }

    /** «24:15» — фазы короткие, единиц крупнее минут не бывает. */
    private static String formatTime(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    /** Секундомер текущей стадии захвата: всегда две цифры минут и секунд. */
    private static String formatStopwatch(int seconds) {
        int safeSeconds = Math.max(0, seconds);
        return String.format(Locale.ROOT, "%02d:%02d", safeSeconds / 60, safeSeconds % 60);
    }
}
