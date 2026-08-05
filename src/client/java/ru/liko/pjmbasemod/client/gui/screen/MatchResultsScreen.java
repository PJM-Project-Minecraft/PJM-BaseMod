package ru.liko.pjmbasemod.client.gui.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.overlay.RankHudOverlay;
import ru.liko.pjmbasemod.client.match.ClientMatchState;
import ru.liko.pjmbasemod.common.match.MatchRules;
import ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket;

import java.util.Locale;

/**
 * Итоги раунда: три страницы с автолистанием — ВАШ ПРОГРЕСС (анимация прибавления XP
 * к званию), ЛУЧШИЕ ИГРОКИ (карточки топ-3) и ИТОГИ МАТЧА (полная таблица).
 *
 * <p>Экран блокирующий, но не ставит игру на паузу ({@link #isPauseScreen} → {@code false}):
 * сервер продолжает тикать, фаза итогов идёт своим чередом. Закрывается по последней
 * странице, по Esc и при выходе фазы из RESULTS — раунд может закончить админ командой.</p>
 */
public class MatchResultsScreen extends PjmBaseScreen {

    private static final int GUI_W = 420;
    private static final int GUI_H = 240;
    private static final int PAGES = 3;

    /** Минимум на страницу: при коротком {@code match.resultsSeconds} листать быстрее бессмысленно. */
    private static final long MIN_PAGE_MS = 3_000L;
    private static final long XP_DELAY_MS = 500L;
    private static final long XP_RUN_MS = 2_500L;

    private final MatchResultsPacket results;
    private final int[] ladderMinXp;

    private int page;
    private long pageStartedAtMs = System.currentTimeMillis();

    public MatchResultsScreen(MatchResultsPacket results) {
        super(Component.translatable("gui.pjmbasemod.match.results.title"), GUI_W, GUI_H);
        this.results = results;
        this.ladderMinXp = new int[results.ladder().size()];
        for (int i = 0; i < ladderMinXp.length; i++) {
            ladderMinXp[i] = results.ladder().get(i).minXp();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private long pageDurationMs() {
        return Math.max(MIN_PAGE_MS, results.durationSeconds() * 1000L / PAGES);
    }

    @Override
    public void tick() {
        // Раунд мог кончиться досрочно (/pjm match start поверх итогов) — экран не должен висеть.
        if (!"RESULTS".equals(ClientMatchState.phase())) {
            onClose();
            return;
        }
        if (System.currentTimeMillis() - pageStartedAtMs < pageDurationMs()) return;
        advance();
    }

    private void advance() {
        if (page >= PAGES - 1) {
            onClose();
            return;
        }
        page++;
        pageStartedAtMs = System.currentTimeMillis();
    }

    @Override
    protected void renderScaled(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        String title = switch (page) {
            case 0 -> Component.translatable("gui.pjmbasemod.match.results.progress").getString();
            case 1 -> Component.translatable("gui.pjmbasemod.match.results.top").getString();
            default -> Component.translatable("gui.pjmbasemod.match.results.summary").getString();
        };
        String header = title.toUpperCase(Locale.ROOT);
        int titleX = (GUI_W - font.width(header)) / 2;
        PjmGuiUtils.drawOutlinedString(g, font, header, titleX, 10, PjmGuiUtils.TEXT_PRIMARY);
        PjmGuiUtils.drawAccentLine(g, 40, 24, GUI_W - 80);

        // Отсчёт до конца фазы слева вверху и «Пропустить» справа внизу — одинаковы на всех страницах.
        String left = formatTime(ClientMatchState.secondsRemaining());
        g.drawString(font, left, 10, 10, PjmGuiUtils.TEXT_GOLD, false);
        String skip = Component.translatable("gui.pjmbasemod.match.results.skip").getString();
        g.drawString(font, skip, GUI_W - 10 - font.width(skip), GUI_H - 16,
                PjmGuiUtils.TEXT_MUTED, false);

        switch (page) {
            case 0 -> renderProgress(g);
            case 1 -> renderTopPlayers(g);
            default -> renderSummary(g);
        }
    }

    // ------------------------------------------------------ страница 1: прогресс

    /**
     * Полоса едет от {@code xpBefore} к {@code xpBefore + xpEarned}. Звание ищется по
     * лестнице на каждом кадре — поэтому переход через порог сам меняет иконку, название
     * и акцент, а полоса начинает следующий отрезок с нуля.
     */
    private void renderProgress(GuiGraphics g) {
        long elapsed = System.currentTimeMillis() - pageStartedAtMs - XP_DELAY_MS;
        float t = results.xpEarned() <= 0 ? 1f
                : Mth.clamp(elapsed / (float) XP_RUN_MS, 0f, 1f);
        float eased = 1f - (1f - t) * (1f - t) * (1f - t);
        int shownXp = results.xpBefore() + Math.round(results.xpEarned() * eased);
        int shownGain = Math.round(results.xpEarned() * eased);

        int index = MatchRules.rankStepIndex(ladderMinXp, shownXp);
        MatchResultsPacket.RankStep step = index < 0 ? null : results.ladder().get(index);
        MatchResultsPacket.RankStep next = index >= 0 && index + 1 < results.ladder().size()
                ? results.ladder().get(index + 1) : null;

        int panelX = 40;
        int panelY = 80;
        int panelW = GUI_W - 80;
        int panelH = 52;
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, PjmGuiUtils.SCREEN_HEADER);
        PjmGuiUtils.drawBorder(g, panelX, panelY, panelW, panelH, PjmGuiUtils.SCREEN_BORDER);

        int accent = step == null ? PjmGuiUtils.ACCENT : 0xFF000000 | (step.accentColor() & 0xFFFFFF);
        if (step != null) {
            ResourceLocation icon = RankHudOverlay.icon(step.icon());
            PjmGuiUtils.drawSmoothIcon(g, icon, panelX + 10, panelY + 14, 24, 24);
        }

        String rankName = (step == null ? "" : step.displayName()).toUpperCase(Locale.ROOT);
        PjmGuiUtils.drawOutlinedString(g, font, rankName,
                panelX + 44 + (panelW - 54 - font.width(rankName)) / 2, panelY + 12, accent);

        int barX = panelX + 44;
        int barY = panelY + 28;
        int barW = panelW - 54;
        int barH = 8;
        g.fill(barX, barY, barX + barW, barY + barH, 0xC0121212);
        PjmGuiUtils.drawBorder(g, barX, barY, barW, barH, 0x66000000);

        // Доля внутри текущей ступени; у последней ступени полоса остаётся полной.
        float ratio = 1f;
        if (step != null && next != null && next.minXp() > step.minXp()) {
            ratio = Mth.clamp((shownXp - step.minXp()) / (float) (next.minXp() - step.minXp()), 0f, 1f);
        }
        g.fill(barX, barY, barX + Math.round(barW * ratio), barY + barH, accent);

        int textX = barX;
        int textY = panelY + panelH + 6;
        drawStat(g, textX, textY, shownXp, "gui.pjmbasemod.match.results.xp_current", PjmGuiUtils.TEXT_GOLD);
        drawStat(g, textX + 120, textY, shownGain, "gui.pjmbasemod.match.results.xp_earned", 0xFF6ED86A);
        int remaining = next == null ? 0 : Math.max(0, next.minXp() - shownXp);
        drawStat(g, textX + 240, textY, remaining, "gui.pjmbasemod.match.results.xp_remaining",
                PjmGuiUtils.TEXT_MUTED);
    }

    private void drawStat(GuiGraphics g, int x, int y, int value, String labelKey, int color) {
        String number = value + " EXP";
        PjmGuiUtils.drawOutlinedString(g, font, number, x, y, color);
        String label = Component.translatable(labelKey).getString().toUpperCase(Locale.ROOT);
        g.drawString(font, label, x, y + 10, PjmGuiUtils.TEXT_LABEL, false);
    }

    // ------------------------------------------------ страницы 2 и 3 (задача B6)

    private void renderTopPlayers(GuiGraphics g) {
    }

    private void renderSummary(GuiGraphics g) {
    }

    // ------------------------------------------------------------------ ввод

    @Override
    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        if (button == 0 && mouseY >= GUI_H - 20 && mouseX >= GUI_W - 80) {
            advance();
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 257 || keyCode == 32) { // Enter, Пробел — пролистать
            advance();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static String formatTime(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
