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
 * Боевая лента матча вверху по центру: иконка и имя своей фракции, полоса своих
 * тикетов, коробки точек захвата с буквами в цвете владельца, полосы тикетов
 * противников, таймер фазы.
 *
 * <p>Своя полоса зелёная и заливается слева направо, вражеские красные и заливаются
 * справа налево — зеркальность даёт «перетягивание каната» вместо двух одинаковых
 * шкал. Цвет фракции живёт на имени и на подложке иконки, а не на полосе: полоса
 * должна читаться как «свои/чужие» мгновенно, независимо от того, какие цвета
 * команд выставил админ.</p>
 *
 * <p>Лента не рисуется в фазе RESULTS — там её место занимает экран итогов.</p>
 */
public final class MatchHudOverlay {

    public static final LayeredDraw.Layer OVERLAY = (graphics, deltaTracker) -> render(graphics);

    private static final int TOP = 4;
    private static final int HEIGHT = 20;
    private static final int PAD_X = 8;
    private static final int GAP = 6;

    private static final int ICON = 16;
    private static final int BAR_W = 90;
    private static final int BAR_H = 12;
    private static final int BOX = 14;
    private static final int BOX_GAP = 2;
    private static final int NAME_MAX_W = 70;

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

        // В фазе итогов ленту заменяет MatchResultsScreen — рисовать обе разом незачем.
        String phase = ClientMatchState.phase();
        if ("RESULTS".equals(phase)) return;

        Font font = mc.font;
        String myTeamId = ClientMatchState.myTeamId();

        MatchSyncPacket.TeamLine own = null;
        List<MatchSyncPacket.TeamLine> others = new ArrayList<>();
        for (MatchSyncPacket.TeamLine line : teams) {
            if (own == null && !myTeamId.isEmpty() && myTeamId.equals(line.teamId())) own = line;
            else others.add(line);
        }

        // В лобби тикетов ещё нет (пул обнулён на границе раунда) — полосы там пусты
        // и только сбивают с толку.
        boolean showBars = !"LOBBY".equals(phase);
        List<CapturePoint> points = visiblePoints(mc);
        // Лобби без дедлайна (сервер ждёт match.minPlayers) присылает нулевой остаток —
        // «Лобби 0:00» читается как сломанный таймер, поэтому подписываем ожидание словом.
        boolean waiting = !showBars && ClientMatchState.secondsRemaining() <= 0;
        String timer = waiting
                ? Component.translatable("gui.pjmbasemod.match.phase.lobby_waiting").getString()
                : Component.translatable(phaseKey(phase)).getString()
                        + " " + formatTime(ClientMatchState.secondsRemaining());

        // ---- ширина ленты
        int width = PAD_X * 2;
        if (own != null) {
            width += ICON + 4 + nameWidth(font, own) + GAP;
            if (showBars) width += BAR_W + GAP;
        }
        if (!points.isEmpty()) {
            width += points.size() * BOX + (points.size() - 1) * BOX_GAP + GAP;
        }
        for (MatchSyncPacket.TeamLine line : others) {
            width += ICON + 4 + nameWidth(font, line) + 4;
            if (showBars) width += BAR_W;
            width += GAP;
        }
        width += font.width(timer);

        int x = (g.guiWidth() - width) / 2;
        int y = TOP;

        // Кламп множителя под фактическую ширину — алгебраическая гарантия
        // width * scale <= guiWidth при любом числе фракций и длине имён. Тот же приём,
        // что у компаса (HudOverlay.compassScale): PjmGuiUtils.hudScale считается только
        // от guiHeight() и на высоком узком окне растянул бы ленту за края.
        float pivotX = g.guiWidth() / 2f;
        float scale = Math.min(PjmGuiUtils.hudScale(g), g.guiWidth() / (float) Math.max(1, width));
        g.pose().pushPose();
        g.pose().translate(pivotX, 0, 0);
        g.pose().scale(scale, scale, 1f);
        g.pose().translate(-pivotX, 0, 0);
        RenderSystem.enableBlend();
        try {
            g.fill(x, y, x + width, y + HEIGHT, STRIP_BG);
            PjmGuiUtils.drawBorder(g, x, y, width, HEIGHT, PjmGuiUtils.SCREEN_BORDER);

            int cx = x + PAD_X;
            if (own != null) {
                cx = drawTeamTag(g, font, cx, y, own);
                cx += GAP;
                if (showBars) {
                    drawBar(g, font, cx, y + (HEIGHT - BAR_H) / 2, own, BAR_OWN, false);
                    cx += BAR_W + GAP;
                }
            }
            if (!points.isEmpty()) {
                for (int i = 0; i < points.size(); i++) {
                    drawPointBox(g, font, cx, y + (HEIGHT - BOX) / 2, points.get(i), i);
                    cx += BOX + BOX_GAP;
                }
                cx += GAP - BOX_GAP;
            }
            for (MatchSyncPacket.TeamLine line : others) {
                cx = drawTeamTag(g, font, cx, y, line);
                cx += 4;
                if (showBars) {
                    drawBar(g, font, cx, y + (HEIGHT - BAR_H) / 2, line, BAR_ENEMY, true);
                    cx += BAR_W;
                }
                cx += GAP;
            }
            g.drawString(font, timer, cx, y + (HEIGHT - 8) / 2, PjmGuiUtils.TEXT_GOLD, false);
            drawSubline(g, font, x, y + HEIGHT + 2, width);
        } finally {
            RenderSystem.disableBlend();
            g.pose().popPose();
        }
    }

    /**
     * Строка под лентой: сценарий, роль в штурме и свой счёт раунда. Отдельной строкой, а не
     * в самой ленте: лента и так упирается в ширину экрана при трёх фракциях, а эти три
     * величины читаются реже таймера и полос.
     *
     * <p>Роль рисуется только в Invasion и только своя — в AAS ролей нет, а чужая роль
     * выводится из того, кто чем владеет, и подписи не требует.</p>
     */
    private static void drawSubline(GuiGraphics g, Font font, int x, int y, int stripWidth) {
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
        int lineX = x + (stripWidth - font.width(line)) / 2;
        // Роль — самое важное в строке, поэтому вся строка окрашивается ею: атака золотом,
        // оборона нейтрально-серым. Без роли строка просто приглушённая.
        int color = role.isEmpty() ? PjmGuiUtils.TEXT_DIM
                : "attacker".equals(role) ? PjmGuiUtils.TEXT_GOLD : NEUTRAL;
        g.fill(lineX - 4, y - 1, lineX + font.width(line) + 4, y + 10, STRIP_BG);
        g.drawString(font, line, lineX, y + 1, color, false);
    }

    /** Иконка фракции (или квадрат её цветом) плюс имя. @return x после блока. */
    private static int drawTeamTag(GuiGraphics g, Font font, int x, int y, MatchSyncPacket.TeamLine line) {
        int iconY = y + (HEIGHT - ICON) / 2;
        int color = line.eliminated() ? ELIMINATED_COLOR : 0xFF000000 | (line.color() & 0xFFFFFF);
        ResourceLocation icon = PjmOptionalIcons.teamIcon(line.teamId());
        if (icon != null) {
            PjmGuiUtils.drawSmoothIcon(g, icon, x, iconY, ICON, ICON,
                    line.eliminated() ? 0.45f : 1.0f);
        } else {
            g.fill(x, iconY, x + ICON, iconY + ICON, PjmGuiUtils.withAlpha(color, 0xCC));
            PjmGuiUtils.drawBorder(g, x, iconY, ICON, ICON, BAR_BORDER);
        }
        String name = PjmGuiUtils.ellipsize(font, line.displayName(), NAME_MAX_W);
        PjmGuiUtils.drawOutlinedString(g, font, name, x + ICON + 4, y + (HEIGHT - 8) / 2, color);
        return x + ICON + 4 + font.width(name);
    }

    /**
     * Полоса тикетов с числом по центру. {@code mirrored} — заливка справа налево:
     * так вражеская полоса «наступает» навстречу своей.
     */
    private static void drawBar(GuiGraphics g, Font font, int x, int y,
                                MatchSyncPacket.TeamLine line, int fillColor, boolean mirrored) {
        g.fill(x, y, x + BAR_W, y + BAR_H, BAR_TRACK);
        PjmGuiUtils.drawBorder(g, x, y, BAR_W, BAR_H, BAR_BORDER);

        int start = Math.max(1, line.startTickets());
        float ratio = Mth.clamp(line.tickets() / (float) start, 0f, 1f);
        int fill = Math.round(BAR_W * ratio);
        int color = line.eliminated() ? ELIMINATED_COLOR : fillColor;
        if (fill > 0) {
            if (mirrored) g.fill(x + BAR_W - fill, y, x + BAR_W, y + BAR_H, color);
            else g.fill(x, y, x + fill, y + BAR_H, color);
        }

        String value = String.valueOf(line.tickets());
        PjmGuiUtils.drawOutlinedString(g, font, value,
                x + (BAR_W - font.width(value)) / 2, y + (BAR_H - 8) / 2 + 1,
                PjmGuiUtils.TEXT_PRIMARY);
    }

    /** Коробка точки: фон — цвет владельца, буква по индексу, оспариваемая пульсирует. */
    private static void drawPointBox(GuiGraphics g, Font font, int x, int y, CapturePoint point, int index) {
        int owner = point.ownerTeamId().isEmpty() ? NEUTRAL : 0xFF000000 | (point.ownerColor() & 0xFFFFFF);
        g.fill(x, y, x + BOX, y + BOX, PjmGuiUtils.withAlpha(owner, 0xD0));

        int border = BAR_BORDER;
        if (point.contested()) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 250.0);
            border = PjmGuiUtils.lerpColor(0xFF000000, 0xFFFFFFFF, pulse);
        }
        PjmGuiUtils.drawBorder(g, x, y, BOX, BOX, border);

        String letter = MatchRules.pointLetter(index);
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
