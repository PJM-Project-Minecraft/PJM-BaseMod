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

    // ---------------------------------------------------- страница 2: топ-3

    /**
     * Три карточки по центру. Модель строится из {@link RemotePlayer} по профилю, а не
     * берётся из мира: в фазе итогов игроки разбросаны по измерениям и у клиента чаще
     * всего не загружены, а карточки обязаны выглядеть одинаково независимо от этого.
     * Снаряжения на модели нет — данных о нём в пакете нет и слать их ради декорации не будем.
     */
    private void renderTopPlayers(GuiGraphics g) {
        int count = Math.min(3, results.players().size());
        if (count == 0) {
            String empty = Component.translatable("gui.pjmbasemod.match.results.no_players").getString();
            g.drawString(font, empty, (GUI_W - font.width(empty)) / 2, GUI_H / 2,
                    PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        int cardW = 96;
        int cardH = 150;
        int gap = 12;
        int totalW = count * cardW + (count - 1) * gap;
        int startX = (GUI_W - totalW) / 2;
        int y = 44;

        for (int i = 0; i < count; i++) {
            MatchResultsPacket.PlayerResult row = results.players().get(i);
            int x = startX + i * (cardW + gap);
            int color = 0xFF000000 | (row.color() & 0xFFFFFF);

            g.fill(x, y, x + cardW, y + cardH, PjmGuiUtils.SCREEN_ROW);
            PjmGuiUtils.drawBorder(g, x, y, cardW, cardH,
                    i == 0 ? PjmGuiUtils.ACCENT : PjmGuiUtils.SCREEN_BORDER);

            drawPlayerModel(g, x, y + 6, cardW, cardH - 52, row);

            String name = PjmGuiUtils.ellipsize(font, row.name().toUpperCase(Locale.ROOT), cardW - 8);
            PjmGuiUtils.drawOutlinedString(g, font, name,
                    x + (cardW - font.width(name)) / 2, y + cardH - 40, color);

            String rank = PjmGuiUtils.ellipsize(font, row.rankName(), cardW - 8);
            g.drawString(font, rank, x + (cardW - font.width(rank)) / 2, y + cardH - 29,
                    PjmGuiUtils.TEXT_MUTED, false);

            // Иконка звания слева, счёт справа — как жетоны под именем на карточке.
            PjmGuiUtils.drawSmoothIcon(g, RankHudOverlay.icon(row.rankIcon()),
                    x + cardW / 2 - 26, y + cardH - 18, 16, 16);
            String score = String.valueOf(row.score());
            PjmGuiUtils.drawOutlinedString(g, font, score,
                    x + cardW / 2 + 6, y + cardH - 14, PjmGuiUtils.TEXT_GOLD);

            if (i == 0) {
                g.fill(x - 4, y - 4, x + 12, y + 12, PjmGuiUtils.ACCENT);
                PjmGuiUtils.drawOutlinedString(g, font, "1", x + 2, y, 0xFF000000);
            }
        }
    }

    /**
     * Кэш моделей на время жизни экрана: карточек три, пересоздавать сущность каждый
     * кадр незачем. В мир они не добавляются — только рисуются.
     */
    private final java.util.Map<java.util.UUID, net.minecraft.client.player.RemotePlayer> models =
            new java.util.HashMap<>();

    private void drawPlayerModel(GuiGraphics g, int x, int y, int w, int h,
                                 MatchResultsPacket.PlayerResult row) {
        if (minecraft == null || minecraft.level == null) return;
        net.minecraft.client.player.RemotePlayer model = models.get(row.uuid());
        if (model == null) {
            try {
                model = new net.minecraft.client.player.RemotePlayer(minecraft.level,
                        new com.mojang.authlib.GameProfile(row.uuid(), row.name()));
                models.put(row.uuid(), model);
            } catch (RuntimeException | LinkageError e) {
                ru.liko.pjmbasemod.Pjmbasemod.LOGGER.warn(
                        "Итоги матча: не удалось построить модель игрока {}", row.name(), e);
                return;
            }
        }

        float yaw = 180f;
        model.yBodyRot = yaw;
        model.setYRot(yaw);
        model.setXRot(0f);
        model.yHeadRot = yaw;
        model.yHeadRotO = yaw;
        float scale = (h - 10f) / 1.8f / model.getScale();
        g.enableScissor(x, y, x + w, y + h);
        try {
            net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventory(
                    g, x + w / 2f, y + h / 2f, scale,
                    new org.joml.Vector3f(0f, model.getBbHeight() / 2f, 0f),
                    new org.joml.Quaternionf().rotateZ((float) Math.PI),
                    new org.joml.Quaternionf(), model);
        } catch (RuntimeException | LinkageError e) {
            ru.liko.pjmbasemod.Pjmbasemod.LOGGER.warn(
                    "Итоги матча: не удалось нарисовать модель игрока {}", row.name(), e);
        } finally {
            g.disableScissor();
        }
    }

    // ------------------------------------------------- страница 3: полная таблица

    /** Победитель, счёт по фракциям и таблица игроков; своя строка подсвечена. */
    private void renderSummary(GuiGraphics g) {
        String winner = results.winnerTeamId().isEmpty()
                ? Component.translatable("gui.pjmbasemod.match.results.no_winner").getString()
                : Component.translatable("gui.pjmbasemod.match.results.winner",
                        results.winnerDisplayName()).getString();
        int winnerColor = results.winnerTeamId().isEmpty()
                ? PjmGuiUtils.TEXT_MUTED : 0xFF000000 | (results.winnerColor() & 0xFFFFFF);
        PjmGuiUtils.drawOutlinedString(g, font, winner,
                (GUI_W - font.width(winner)) / 2, 32, winnerColor);

        int y = 48;
        for (MatchResultsPacket.TeamResult team : results.teams()) {
            String line = team.displayName() + " — " + team.tickets() + " / " + team.points();
            int color = team.eliminated() ? PjmGuiUtils.TEXT_MUTED
                    : 0xFF000000 | (team.color() & 0xFFFFFF);
            g.drawString(font, line, 40, y, color, false);
            y += 10;
        }

        y += 6;
        g.drawString(font, "#", 40, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, Component.translatable("gui.pjmbasemod.match.results.col_player").getString(),
                70, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, Component.translatable("gui.pjmbasemod.match.results.col_score").getString(),
                240, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, Component.translatable("gui.pjmbasemod.match.results.col_kd").getString(),
                300, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, Component.translatable("gui.pjmbasemod.match.results.col_captures").getString(),
                350, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;

        java.util.UUID self = minecraft == null || minecraft.player == null
                ? null : minecraft.player.getUUID();
        int maxRows = (GUI_H - 20 - y) / 11;
        int shown = Math.min(maxRows, results.players().size());
        for (int i = 0; i < shown; i++) {
            MatchResultsPacket.PlayerResult row = results.players().get(i);
            boolean isSelf = self != null && self.equals(row.uuid());
            if (isSelf) g.fill(36, y - 1, GUI_W - 36, y + 9, PjmGuiUtils.SCREEN_SELECT);
            int color = 0xFF000000 | (row.color() & 0xFFFFFF);
            g.drawString(font, String.valueOf(i + 1), 40, y, PjmGuiUtils.TEXT_MUTED, false);
            PjmGuiUtils.drawSmoothIcon(g, RankHudOverlay.icon(row.rankIcon()), 56, y - 1, 9, 9);
            g.drawString(font, PjmGuiUtils.ellipsize(font, row.name(), 160), 70, y, color, false);
            g.drawString(font, String.valueOf(row.score()), 240, y, PjmGuiUtils.TEXT_GOLD, false);
            g.drawString(font, row.kills() + "/" + row.deaths(), 300, y, PjmGuiUtils.TEXT_DIM, false);
            g.drawString(font, String.valueOf(row.captures()), 350, y, PjmGuiUtils.TEXT_DIM, false);
            y += 11;
        }
        // Обрезание вниз — осознанное: скролл на экране с автолистанием только мешает,
        // прокрутить и дочитать всё равно не успеть.
        if (results.players().size() > shown) {
            String more = Component.translatable("gui.pjmbasemod.match.results.more",
                    results.players().size() - shown).getString();
            g.drawString(font, more, 70, y, PjmGuiUtils.TEXT_MUTED, false);
        }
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
