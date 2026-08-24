package ru.liko.pjmbasemod.client.gui.screen;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.overlay.RankHudOverlay;
import ru.liko.pjmbasemod.client.match.ClientMatchState;
import ru.liko.pjmbasemod.common.match.MatchLifecycleRules;
import ru.liko.pjmbasemod.common.match.MatchRules;
import ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Итоги раунда: три страницы с автолистанием — ВАШ ПРОГРЕСС (звание, анимация прибавления
 * XP и разбор своего раунда), ЛУЧШИЕ ИГРОКИ (подиум топ-3) и ИТОГИ МАТЧА (сводка по
 * фракциям и полная таблица).
 *
 * <p>Экран <b>полноэкранный</b> и потому единственный в моде, кто не наследует
 * {@link PjmBaseScreen}: тот центрирует панель фиксированного размера, а итогам нужен весь
 * экран. Вёрстка идёт прямо в {@code width}/{@code height}, контент собран в центральную
 * колонку не шире {@link #CONTENT_W}, чтобы на широких мониторах таблица не расползалась.</p>
 *
 * <p>Всё, что показано сверх пакета — место в таблице, K/D, убийства фракции, факт
 * повышения звания — считается здесь же из {@link MatchResultsPacket}. Расширять пакет
 * ради производных величин незачем.</p>
 *
 * <p>Экран блокирующий, но не ставит игру на паузу ({@link #isPauseScreen} → {@code false}):
 * сервер продолжает тикать, фаза итогов идёт своим чередом. Закрывается по последней
 * странице, по Esc и при выходе фазы из RESULTS — раунд может закончить админ командой.</p>
 */
public class MatchResultsScreen extends Screen {

    /**
     * Три страницы итогов плюс, если каталог сценариев не пуст, четвёртая — голосование за
     * следующий бой. Считается по пакету, а не константой: на сервере без сценариев
     * голосовать не за что и лишняя пустая страница только тянула бы фазу.
     */
    private final int pages;

    /** Максимальная ширина центральной колонки контента. */
    private static final int CONTENT_W = 520;
    private static final int HEADER_H = 34;
    private static final int FOOTER_H = 28;

    /** Минимум на страницу: при коротком {@code match.resultsSeconds} листать быстрее бессмысленно. */
    private static final long MIN_PAGE_MS = 3_000L;
    private static final long XP_DELAY_MS = 700L;
    private static final long XP_RUN_MS = 2_500L;
    /** Кросс-фейд между страницами: обе рисуются разом, одна гаснет, другая проявляется. */
    private static final long FADE_MS = 320L;
    /** Сдвиг страницы за время перехода: уходящая уезжает влево, входящая приезжает справа. */
    private static final float FADE_SHIFT = 30f;

    private final MatchResultsPacket results;
    private final int[] ladderMinXp;

    /** Суммарные убийства по фракциям — считаются из таблицы игроков один раз при открытии. */
    private final Map<String, Integer> teamKills = new HashMap<>();
    /** Место игрока в таблице (1-based) или 0, если он в неё не попал. */
    private int myPlace;
    private MatchResultsPacket.PlayerResult mySelf;
    /** Ступень звания до раунда — по ней видно, было ли повышение. */
    private final int stepBefore;

    private int page;
    private long pageStartedAtMs = System.currentTimeMillis();
    /** Уходящая страница на время кросс-фейда; -1 — перехода нет (первое открытие). */
    private int prevPage = -1;
    /**
     * Время начала уходящей страницы. Хранится отдельно, потому что её анимации
     * (бег XP, стаггер карточек) обязаны продолжаться с той же точки, а не стартовать заново.
     */
    private long prevPageStartedAtMs;
    /**
     * Горизонтальный сдвиг текущей рисуемой страницы. {@code enableScissor} идёт мимо
     * {@code pose()}, поэтому обрезка модели игрока обязана знать про сдвиг сама.
     */
    private int pageShiftX;
    /** Прозрачность текущей рисуемой страницы — модель игрока гасится через неё масштабом. */
    private float pageAlpha = 1f;
    /**
     * Экран уже видел фазу RESULTS в синке матча. Пока не видел — выход из фазы его не
     * закрывает: предпросмотр вёрстки ({@code /pjm debug open match_results}) открывается
     * вне раунда, а при выключенном матче клиенту вообще приходит {@code MatchSyncPacket.empty()}
     * с фазой LOBBY. Прежняя безусловная проверка закрывала такой экран в первом же тике,
     * то есть мгновенно.
     */
    private boolean sawResults;

    /** Голоса по кандидатам в порядке {@code results.candidates()}; до первого синка — нули. */
    private int[] voteCounts;
    /** id сценария, за который проголосовал сам игрок; пусто — ещё не голосовал. */
    private String myVote = "";
    public MatchResultsScreen(MatchResultsPacket results) {
        super(Component.translatable("gui.pjmbasemod.match.results.title"));
        this.results = results;
        this.pages = results.candidates().isEmpty() ? 3 : 4;
        this.voteCounts = new int[results.candidates().size()];
        this.ladderMinXp = new int[results.ladder().size()];
        for (int i = 0; i < ladderMinXp.length; i++) {
            ladderMinXp[i] = results.ladder().get(i).minXp();
        }
        this.stepBefore = MatchRules.rankStepIndex(ladderMinXp, results.xpBefore());
        for (MatchResultsPacket.PlayerResult row : results.players()) {
            teamKills.merge(row.teamId(), row.kills(), Integer::sum);
        }
    }

    @Override
    protected void init() {
        // Своя строка ищется здесь, а не в конструкторе: minecraft.player там ещё не привязан.
        UUID self = minecraft == null || minecraft.player == null ? null : minecraft.player.getUUID();
        if (self == null) return;
        for (int i = 0; i < results.players().size(); i++) {
            if (self.equals(results.players().get(i).uuid())) {
                myPlace = i + 1;
                mySelf = results.players().get(i);
                return;
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // --------------------------------------------------------------- геометрия

    private int contentW() {
        return Math.min(CONTENT_W, width - 40);
    }

    private int contentLeft() {
        return (width - contentW()) / 2;
    }

    /** Вертикальный центр области между хедером и футером. */
    private int contentMid() {
        return (HEADER_H + height - FOOTER_H) / 2;
    }

    // ------------------------------------------------------------- листание

    private long pageDurationMs() {
        return Math.max(MIN_PAGE_MS, results.durationSeconds() * 1000L / pages);
    }

    @Override
    public void tick() {
        // Раунд мог кончиться досрочно (/pjm match start поверх итогов) — экран не должен висеть.
        // Но только если раунд вообще был: см. sawResults.
        if ("RESULTS".equals(ClientMatchState.phase())) {
            sawResults = true;
        } else if (sawResults) {
            onClose();
            return;
        }
        if (System.currentTimeMillis() - pageStartedAtMs < pageDurationMs()) return;
        advance();
    }

    private void advance() {
        int nextPage = MatchLifecycleRules.nextResultsPage(page, pages);
        if (nextPage < 0) {
            onClose();
            return;
        }
        prevPage = page;
        prevPageStartedAtMs = pageStartedAtMs;
        page = nextPage;
        pageStartedAtMs = System.currentTimeMillis();
    }

    /** 0 → 1 за {@link #FADE_MS} от начала страницы, со сглаживанием краёв. */
    private float fade() {
        return smooth(Mth.clamp((System.currentTimeMillis() - pageStartedAtMs) / (float) FADE_MS, 0f, 1f));
    }

    private static float smooth(float t) {
        return t * t * (3f - 2f * t);
    }

    // ---------------------------------------------------------------- рендер

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick); // блюр + затемнение мира
        g.fill(0, 0, width, height, PjmGuiUtils.SCREEN_SCRIM);
        hoveredVote = voteAt(mouseX, mouseY);

        drawHeader(g);
        drawFooter(g, mouseX, mouseY);

        // Кросс-фейд: уходящая страница гаснет и уезжает влево, входящая приезжает справа.
        float t = fade();
        if (prevPage >= 0) {
            if (t >= 1f) {
                prevPage = -1;
            } else {
                renderPage(g, prevPage, prevPageStartedAtMs, 1f - t, -FADE_SHIFT * t);
            }
        }
        renderPage(g, page, pageStartedAtMs, t, FADE_SHIFT * (1f - t));
    }

    /**
     * Одна страница со своей прозрачностью и сдвигом. Альфа задаётся глобально через
     * {@link RenderSystem#setShaderColor} с флашем до и после: иначе её пришлось бы
     * протаскивать в каждый {@code fill}/{@code drawString} всех трёх страниц.
     * Модель игрока этой альфы не слушается (её шейдер без блендинга) — ей фейд заменён
     * масштабом, см. {@link #drawPlayerModel}.
     */
    private void renderPage(GuiGraphics g, int p, long startedAt, float alpha, float dx) {
        boolean fading = alpha < 1f;
        pageShiftX = Math.round(dx);
        pageAlpha = alpha;
        g.pose().pushPose();
        g.pose().translate(dx, 0f, 0f);
        if (fading) {
            g.flush();
            RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
        }
        switch (p) {
            case 0 -> renderProgress(g, startedAt);
            case 1 -> renderTopPlayers(g, startedAt);
            case 2 -> renderSummary(g);
            default -> renderVote(g, startedAt);
        }
        if (fading) {
            g.flush();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
        g.pose().popPose();
        pageShiftX = 0;
        pageAlpha = 1f;
    }

    /** Таймер слева, крупный заголовок страницы по центру, индикатор страниц справа. */
    private void drawHeader(GuiGraphics g) {
        g.fill(0, 0, width, HEADER_H, PjmGuiUtils.SCREEN_HEADER);
        PjmGuiUtils.drawAccentLine(g, 0, HEADER_H - 2, width);

        g.drawString(font, formatTime(ClientMatchState.secondsRemaining()), 20,
                (HEADER_H - font.lineHeight) / 2, PjmGuiUtils.TEXT_GOLD, false);

        String title = switch (page) {
            case 0 -> Component.translatable("gui.pjmbasemod.match.results.progress").getString();
            case 1 -> Component.translatable("gui.pjmbasemod.match.results.top").getString();
            case 2 -> Component.translatable("gui.pjmbasemod.match.results.summary").getString();
            default -> Component.translatable("gui.pjmbasemod.match.results.vote").getString();
        };
        drawCentered(g, title.toUpperCase(Locale.ROOT), width / 2f, 8f, 1.6f, PjmGuiUtils.TEXT_PRIMARY);

        for (int i = 0; i < pages; i++) {
            int dotX = width - 20 - (pages - i) * 12;
            g.fill(dotX, HEADER_H / 2 - 3, dotX + 8, HEADER_H / 2 + 2,
                    i == page ? PjmGuiUtils.ACCENT : 0x55FFFFFF);
        }
    }

    private void drawFooter(GuiGraphics g, int mouseX, int mouseY) {
        int top = height - FOOTER_H;
        g.fill(0, top, width, height, PjmGuiUtils.SCREEN_HEADER);
        g.fill(0, top, width, top + 1, PjmGuiUtils.SCREEN_BORDER);

        // Голосование не делает экран ловушкой: статус остаётся слева, а справа есть явное закрытие.
        if (votePage()) {
            String note = tr("gui.pjmbasemod.match.results.vote_open");
            g.drawString(font, note, 20, top + (FOOTER_H - font.lineHeight) / 2,
                    PjmGuiUtils.TEXT_MUTED, false);
        }
        String skip = Component.translatable(votePage()
                ? "gui.pjmbasemod.match.results.close" : "gui.pjmbasemod.match.results.skip").getString();
        g.drawString(font, skip, width - 20 - font.width(skip), top + (FOOTER_H - font.lineHeight) / 2,
                inSkip(mouseX, mouseY) ? PjmGuiUtils.TEXT_GOLD : PjmGuiUtils.TEXT_MUTED, false);
    }

    private boolean inSkip(int mouseX, int mouseY) {
        return mouseY >= height - FOOTER_H && mouseX >= width - 140;
    }

    // ------------------------------------------------------------ примитивы

    /** Текст по центру относительно {@code cx}, увеличенный в {@code scale} раз. */
    private void drawCentered(GuiGraphics g, String text, float cx, float y, float scale, int color) {
        g.pose().pushPose();
        g.pose().translate(cx, y, 0f);
        g.pose().scale(scale, scale, 1f);
        g.drawString(font, text, -font.width(text) / 2, 0, color, false);
        g.pose().popPose();
    }

    /** Плитка статистики: крупное значение по центру и подпись под ним. */
    private void drawTile(GuiGraphics g, int x, int y, int w, int h,
                          String value, String label, int color) {
        g.fill(x, y, x + w, y + h, PjmGuiUtils.SCREEN_ROW);
        PjmGuiUtils.drawBorder(g, x, y, w, h, PjmGuiUtils.SCREEN_BORDER);
        drawCentered(g, value, x + w / 2f, y + 12f, 1.6f, color);
        String caption = label.toUpperCase(Locale.ROOT);
        g.drawString(font, caption, x + (w - font.width(caption)) / 2, y + h - 13,
                PjmGuiUtils.TEXT_LABEL, false);
    }

    /** «Убийства / смерти» в отношение: без смертей делить не на что — показываем сами убийства. */
    private static String ratio(int kills, int deaths) {
        return String.format(Locale.ROOT, "%.2f", deaths == 0 ? (float) kills : kills / (float) deaths);
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    // ------------------------------------------------------ страница 1: прогресс

    /**
     * Полоса едет от {@code xpBefore} к {@code xpBefore + xpEarned}. Звание ищется по
     * лестнице на каждом кадре — поэтому переход через порог сам меняет иконку, название
     * и акцент, а полоса начинает следующий отрезок с нуля. Под званием — разбор своего
     * раунда плитками: то, что игрок хочет увидеть про себя, не листая общую таблицу.
     */
    private void renderProgress(GuiGraphics g, long startedAt) {
        long elapsed = System.currentTimeMillis() - startedAt - XP_DELAY_MS;
        float t = results.xpEarned() <= 0 ? 1f
                : Mth.clamp(elapsed / (float) XP_RUN_MS, 0f, 1f);
        float eased = 1f - (1f - t) * (1f - t) * (1f - t);
        int shownXp = results.xpBefore() + Math.round(results.xpEarned() * eased);
        int shownGain = Math.round(results.xpEarned() * eased);

        int index = MatchRules.rankStepIndex(ladderMinXp, shownXp);
        MatchResultsPacket.RankStep step = index < 0 ? null : results.ladder().get(index);
        MatchResultsPacket.RankStep next = index >= 0 && index + 1 < results.ladder().size()
                ? results.ladder().get(index + 1) : null;
        int accent = step == null ? PjmGuiUtils.ACCENT : 0xFF000000 | (step.accentColor() & 0xFFFFFF);

        int w = contentW();
        int x = contentLeft();
        int tileH = 46;
        int tileGap = 6;
        int blockH = 84 + 18 + tileH * 2 + tileGap;
        int y = Math.max(HEADER_H + 10, contentMid() - blockH / 2);

        // --- блок звания
        g.fill(x, y, x + w, y + 84, PjmGuiUtils.SCREEN_HEADER);
        PjmGuiUtils.drawBorder(g, x, y, w, 84, PjmGuiUtils.SCREEN_BORDER);

        if (step != null) {
            ResourceLocation icon = RankHudOverlay.icon(step.icon());
            PjmGuiUtils.drawSmoothIcon(g, icon, x + 14, y + 14, 56, 56);
        }

        int col = x + 84;
        int colW = w - 98;
        String rankName = (step == null ? "" : step.displayName()).toUpperCase(Locale.ROOT);
        g.pose().pushPose();
        g.pose().translate(col, y + 14f, 0f);
        g.pose().scale(2f, 2f, 1f);
        g.drawString(font, rankName, 0, 0, accent, false);
        g.pose().popPose();

        // Прибавка — рядом со званием, справа, чтобы её не приходилось искать глазами.
        String gain = "+" + shownGain + " EXP";
        drawCentered(g, gain, col + colW - font.width(gain) * 0.65f, y + 16f, 1.3f, 0xFF6ED86A);

        int barY = y + 44;
        int barH = 14;
        g.fill(col, barY, col + colW, barY + barH, 0xC0121212);
        PjmGuiUtils.drawBorder(g, col, barY, colW, barH, PjmGuiUtils.SCREEN_BORDER);

        // Доля внутри текущей ступени; у последней ступени полоса остаётся полной.
        float ratio = 1f;
        if (step != null && next != null && next.minXp() > step.minXp()) {
            ratio = Mth.clamp((shownXp - step.minXp()) / (float) (next.minXp() - step.minXp()), 0f, 1f);
        }
        g.fill(col, barY, col + Math.round(colW * ratio), barY + barH, accent);

        String current = shownXp + " EXP";
        g.drawString(font, current, col, barY + barH + 5, PjmGuiUtils.TEXT_GOLD, false);
        if (next != null) {
            String remaining = tr("gui.pjmbasemod.match.results.xp_remaining")
                    + ": " + Math.max(0, next.minXp() - shownXp) + " EXP";
            g.drawString(font, remaining, col + colW - font.width(remaining), barY + barH + 5,
                    PjmGuiUtils.TEXT_MUTED, false);
        }

        // Повышение — плашка поверх правого верхнего угла блока, пульсирует, пока видна.
        if (index > stepBefore) {
            String up = tr("gui.pjmbasemod.match.results.rank_up").toUpperCase(Locale.ROOT);
            int pulse = 0xFF000000 | PjmGuiUtils.lerpColor(0xFFFFB020, 0xFFFFF0C0,
                    (Mth.sin((System.currentTimeMillis() % 1000L) / 1000f * Mth.TWO_PI) + 1f) / 2f);
            int upW = font.width(up) + 12;
            g.fill(x + w - upW - 6, y - 9, x + w - 6, y + 5, 0xE0121212);
            PjmGuiUtils.drawBorder(g, x + w - upW - 6, y - 9, upW, 14, pulse);
            g.drawString(font, up, x + w - upW, y - 6, pulse, false);
        }

        // --- разбор раунда плитками
        int tilesY = y + 84 + 18;
        String header = tr("gui.pjmbasemod.match.results.your_round").toUpperCase(Locale.ROOT);
        g.drawString(font, header, x, tilesY - 14, PjmGuiUtils.TEXT_LABEL, false);
        PjmGuiUtils.drawAccentLine(g, x + font.width(header) + 8, tilesY - 11, w - font.width(header) - 8);

        int tileW = (w - tileGap * 2) / 3;
        int kills = mySelf == null ? 0 : mySelf.kills();
        int deaths = mySelf == null ? 0 : mySelf.deaths();
        drawTile(g, x, tilesY, tileW, tileH,
                mySelf == null ? "0" : String.valueOf(mySelf.score()),
                tr("gui.pjmbasemod.match.results.col_score"), PjmGuiUtils.TEXT_GOLD);
        drawTile(g, x + tileW + tileGap, tilesY, tileW, tileH,
                myPlace == 0 ? "—" : "#" + myPlace,
                tr("gui.pjmbasemod.match.results.place"), PjmGuiUtils.TEXT_PRIMARY);
        drawTile(g, x + (tileW + tileGap) * 2, tilesY, tileW, tileH,
                mySelf == null ? "0" : String.valueOf(mySelf.captures()),
                tr("gui.pjmbasemod.match.results.col_captures"), PjmGuiUtils.TEXT_PRIMARY);

        int row2 = tilesY + tileH + tileGap;
        drawTile(g, x, row2, tileW, tileH, kills + " / " + deaths,
                tr("gui.pjmbasemod.match.results.col_kd"), PjmGuiUtils.TEXT_PRIMARY);
        drawTile(g, x + tileW + tileGap, row2, tileW, tileH, ratio(kills, deaths),
                tr("gui.pjmbasemod.match.results.ratio"), PjmGuiUtils.TEXT_DIM);
        MatchResultsPacket.TeamResult myTeam = myTeam();
        drawTile(g, x + (tileW + tileGap) * 2, row2, tileW, tileH,
                myTeam == null ? "—" : myTeam.tickets() + " / " + myTeam.points(),
                tr("gui.pjmbasemod.match.results.team_tickets"),
                myTeam == null ? PjmGuiUtils.TEXT_MUTED : 0xFF000000 | (myTeam.color() & 0xFFFFFF));
    }

    private MatchResultsPacket.TeamResult myTeam() {
        if (mySelf == null) return null;
        for (MatchResultsPacket.TeamResult team : results.teams()) {
            if (team.teamId().equals(mySelf.teamId())) return team;
        }
        return null;
    }

    // ---------------------------------------------------- страница 2: подиум топ-3

    /**
     * Подиум: первое место по центру и крупнее, второе слева, третье справа, под каждой
     * карточкой ступень с номером. Модель строится из {@code RemotePlayer} по профилю, а не
     * берётся из мира: в фазе итогов игроки разбросаны по измерениям и у клиента чаще
     * всего не загружены, а карточки обязаны выглядеть одинаково независимо от этого.
     * Снаряжения на модели нет — данных о нём в пакете нет и слать их ради декорации не будем.
     */
    private void renderTopPlayers(GuiGraphics g, long startedAt) {
        int count = Math.min(3, results.players().size());
        if (count == 0) {
            drawCentered(g, tr("gui.pjmbasemod.match.results.no_players"),
                    width / 2f, contentMid() - 5f, 1.3f, PjmGuiUtils.TEXT_MUTED);
            return;
        }

        // Порядок слева направо — 2, 1, 3: место в списке → позиция на подиуме.
        int[] order = count == 1 ? new int[]{0} : count == 2 ? new int[]{1, 0} : new int[]{1, 0, 2};
        int gap = 16;
        int sideW = 118;
        int midW = 138;
        int avail = contentW();
        if (sideW * 2 + midW + gap * 2 > avail) {          // узкое окно — ужимаем карточки
            sideW = (avail - gap * 2) * 2 / 7;
            midW = avail - gap * 2 - sideW * 2;
        }

        int maxH = height - HEADER_H - FOOTER_H - 24;
        int midH = Math.min(206, maxH - 46);
        int sideH = midH - 26;
        int podiumMid = 46;
        int baseline = Math.min(contentMid() + (midH + podiumMid) / 2, height - FOOTER_H - 10);

        int totalW = sideW * 2 + midW + gap * 2;
        int cursorX = (width - totalW) / 2;
        long elapsed = System.currentTimeMillis() - startedAt;

        for (int slot = 0; slot < order.length; slot++) {
            int rank = order[slot];
            MatchResultsPacket.PlayerResult row = results.players().get(rank);
            boolean first = rank == 0;
            int cardW = first ? midW : sideW;
            int podiumH = first ? podiumMid : rank == 1 ? 30 : 22;
            int cardH = first ? midH : sideH;
            int x = cursorX;
            cursorX += cardW + gap;

            // Карточки выезжают снизу по очереди — иначе страница появляется одним рывком.
            int lift = Math.round((1f - smooth(Mth.clamp((elapsed - slot * 90L) / 260f, 0f, 1f))) * 20f);
            int podiumY = baseline - podiumH + lift;
            int y = podiumY - cardH;

            // Ступень подиума.
            int color = 0xFF000000 | (row.color() & 0xFFFFFF);
            g.fill(x, podiumY, x + cardW, podiumY + podiumH,
                    first ? PjmGuiUtils.ACCENT : PjmGuiUtils.SCREEN_ROW_HOVER);
            PjmGuiUtils.drawBorder(g, x, podiumY, cardW, podiumH, PjmGuiUtils.SCREEN_BORDER);
            drawCentered(g, String.valueOf(rank + 1), x + cardW / 2f, podiumY + podiumH / 2f - 8f,
                    2f, first ? 0xFF1A1206 : PjmGuiUtils.TEXT_PRIMARY);

            // Карточка.
            g.fill(x, y, x + cardW, y + cardH, PjmGuiUtils.SCREEN_ROW);
            PjmGuiUtils.drawBorder(g, x, y, cardW, cardH,
                    first ? PjmGuiUtils.ACCENT : PjmGuiUtils.SCREEN_BORDER);

            int footer = 58;
            drawPlayerModel(g, x, y + 6, cardW, cardH - footer - 6, row);
            g.fill(x, y + cardH - footer, x + cardW, y + cardH - footer + 1, PjmGuiUtils.SCREEN_BORDER);

            int fy = y + cardH - footer + 6;
            String name = PjmGuiUtils.ellipsize(font, row.name().toUpperCase(Locale.ROOT), cardW - 10);
            PjmGuiUtils.drawOutlinedString(g, font, name, x + (cardW - font.width(name)) / 2, fy, color);

            // Иконка звания и его название одной центрированной группой.
            String rankName = PjmGuiUtils.ellipsize(font, row.rankName(), cardW - 26);
            int groupW = 11 + font.width(rankName);
            int gx = x + (cardW - groupW) / 2;
            PjmGuiUtils.drawSmoothIcon(g, RankHudOverlay.icon(row.rankIcon()), gx, fy + 11, 9, 9);
            g.drawString(font, rankName, gx + 11, fy + 12, PjmGuiUtils.TEXT_MUTED, false);

            drawCentered(g, String.valueOf(row.score()), x + cardW / 2f, fy + 24f, 1.6f,
                    PjmGuiUtils.TEXT_GOLD);

            String line = row.kills() + "/" + row.deaths() + "  ·  " + row.captures();
            g.drawString(font, line, x + (cardW - font.width(line)) / 2, fy + 42,
                    PjmGuiUtils.TEXT_DIM, false);
        }
    }

    /**
     * Кэш моделей на время жизни экрана: карточек три, пересоздавать сущность каждый
     * кадр незачем. В мир они не добавляются — только рисуются.
     */
    private final Map<UUID, net.minecraft.client.player.RemotePlayer> models = new HashMap<>();

    private void drawPlayerModel(GuiGraphics g, int x, int y, int w, int h,
                                 MatchResultsPacket.PlayerResult row) {
        if (minecraft == null || minecraft.level == null || h <= 20) return;
        // Кросс-фейд модель не берёт (шейдер сущности без блендинга) — вместо прозрачности
        // она схлопывается в точку, иначе на уходящей странице висели бы призраки.
        if (pageAlpha <= 0.02f) return;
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
        float scale = (h - 12f) / 1.8f / model.getScale() * pageAlpha;
        // enableScissor берёт координаты как есть, мимо pose() — сдвиг страницы учитываем сами.
        g.enableScissor(x + pageShiftX, y, x + w + pageShiftX, y + h);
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

    /**
     * Победитель, карточки фракций и таблица игроков; своя строка подсвечена, а если она
     * не влезла — дублируется под таблицей, чтобы своё место не пришлось искать.
     */
    private void renderSummary(GuiGraphics g) {
        int x = contentLeft();
        int w = contentW();

        boolean draw = !results.winnerTeamId().isEmpty();
        String winner = draw ? results.winnerDisplayName()
                : tr("gui.pjmbasemod.match.results.no_winner");
        int winnerColor = draw ? 0xFF000000 | (results.winnerColor() & 0xFFFFFF)
                : PjmGuiUtils.TEXT_MUTED;

        int y = HEADER_H + 12;
        if (draw) {
            String label = tr("gui.pjmbasemod.match.results.winner_label").toUpperCase(Locale.ROOT);
            g.drawString(font, label, width / 2 - font.width(label) / 2, y, PjmGuiUtils.TEXT_LABEL, false);
            y += 12;
        }
        drawCentered(g, winner.toUpperCase(Locale.ROOT), width / 2f, y, 2f, winnerColor);
        y += 26;

        y = drawTeamCards(g, x, y, w) + 14;

        // --- шапка таблицы
        int colNum = x + 6;
        int colName = x + 42;
        int colScore = x + w - 210;
        int colKd = x + w - 150;
        int colRatio = x + w - 96;
        int colCap = x + w - 42;

        g.drawString(font, "#", colNum, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, tr("gui.pjmbasemod.match.results.col_player"), colName, y,
                PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, tr("gui.pjmbasemod.match.results.col_score"), colScore, y,
                PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, tr("gui.pjmbasemod.match.results.col_kd"), colKd, y,
                PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, tr("gui.pjmbasemod.match.results.ratio"), colRatio, y,
                PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, tr("gui.pjmbasemod.match.results.col_captures"), colCap, y,
                PjmGuiUtils.TEXT_LABEL, false);
        y += 11;
        PjmGuiUtils.drawAccentLine(g, x, y, w);
        y += 7;

        // Место под таблицу; если своя строка ниже отсечки — последнюю строку отдаём ей.
        int bottom = height - FOOTER_H - 8;
        int maxRows = Math.max(1, (bottom - y) / 12);
        int total = results.players().size();
        boolean pinSelf = myPlace > maxRows;
        int shown = Math.min(pinSelf ? maxRows - 1 : maxRows, total);

        for (int i = 0; i < shown; i++) {
            drawPlayerRow(g, results.players().get(i), i + 1, x, y, w,
                    colNum, colName, colScore, colKd, colRatio, colCap);
            y += 12;
        }

        int hidden = total - shown;
        if (pinSelf && mySelf != null) {
            g.fill(x, y, x + w, y + 1, PjmGuiUtils.SCREEN_BORDER);
            y += 2;
            drawPlayerRow(g, mySelf, myPlace, x, y, w,
                    colNum, colName, colScore, colKd, colRatio, colCap);
            hidden--;
            y += 12;
        }
        // Обрезание вниз — осознанное: скролл на экране с автолистанием только мешает,
        // прокрутить и дочитать всё равно не успеть.
        if (hidden > 0) {
            String more = tr("gui.pjmbasemod.match.results.more", hidden);
            g.drawString(font, more, colName, y, PjmGuiUtils.TEXT_MUTED, false);
        }
    }

    /** Карточки фракций в ряд: тикеты, точки и суммарные убийства. Возвращает нижний край. */
    private int drawTeamCards(GuiGraphics g, int x, int y, int w) {
        int n = results.teams().size();
        if (n == 0) return y;
        int gap = 8;
        int cardW = (w - gap * (n - 1)) / n;
        int cardH = 50;

        for (int i = 0; i < n; i++) {
            MatchResultsPacket.TeamResult team = results.teams().get(i);
            int cx = x + i * (cardW + gap);
            boolean out = team.eliminated();
            int color = out ? PjmGuiUtils.TEXT_MUTED : 0xFF000000 | (team.color() & 0xFFFFFF);
            boolean winner = team.teamId().equals(results.winnerTeamId());

            g.fill(cx, y, cx + cardW, y + cardH,
                    out ? PjmGuiUtils.SCREEN_ROW_LOCKED : PjmGuiUtils.SCREEN_ROW);
            PjmGuiUtils.drawBorder(g, cx, y, cardW, cardH,
                    winner ? PjmGuiUtils.ACCENT : PjmGuiUtils.SCREEN_BORDER);
            g.fill(cx, y, cx + cardW, y + 3, color);

            String name = PjmGuiUtils.ellipsize(font, team.displayName().toUpperCase(Locale.ROOT),
                    cardW - 10);
            g.drawString(font, name, cx + (cardW - font.width(name)) / 2, y + 9, color, false);

            if (out) {
                String dead = tr("gui.pjmbasemod.match.results.eliminated").toUpperCase(Locale.ROOT);
                g.drawString(font, dead, cx + (cardW - font.width(dead)) / 2, y + 22,
                        PjmGuiUtils.TEXT_MUTED, false);
            }

            // Три мини-стата в ряд: тикеты, точки, убийства фракции.
            int third = cardW / 3;
            drawMini(g, cx + third / 2, y + 24, String.valueOf(team.tickets()),
                    tr("gui.pjmbasemod.match.results.tickets"), out);
            drawMini(g, cx + third + third / 2, y + 24, String.valueOf(team.points()),
                    tr("gui.pjmbasemod.match.results.points"), out);
            drawMini(g, cx + third * 2 + third / 2, y + 24,
                    String.valueOf(teamKills.getOrDefault(team.teamId(), 0)),
                    tr("gui.pjmbasemod.match.results.kills"), out);
        }
        return y + cardH;
    }

    private void drawMini(GuiGraphics g, int cx, int y, String value, String label, boolean dim) {
        String v = value;
        g.drawString(font, v, cx - font.width(v) / 2, y,
                dim ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY, false);
        String caption = label.toUpperCase(Locale.ROOT);
        g.drawString(font, caption, cx - font.width(caption) / 2, y + 11,
                PjmGuiUtils.TEXT_LABEL, false);
    }

    private void drawPlayerRow(GuiGraphics g, MatchResultsPacket.PlayerResult row, int place,
                               int x, int y, int w, int colNum, int colName, int colScore,
                               int colKd, int colRatio, int colCap) {
        boolean isSelf = mySelf != null && mySelf.uuid().equals(row.uuid());
        if (isSelf) g.fill(x, y - 2, x + w, y + 10, PjmGuiUtils.SCREEN_SELECT);
        else if ((place & 1) == 0) g.fill(x, y - 2, x + w, y + 10, 0x22000000);

        int color = 0xFF000000 | (row.color() & 0xFFFFFF);
        g.drawString(font, String.valueOf(place), colNum, y, PjmGuiUtils.TEXT_MUTED, false);
        // Цветной чип фракции — по нему стороны различаются даже при похожих цветах ников.
        g.fill(colNum + 16, y - 1, colNum + 19, y + 9, color);
        PjmGuiUtils.drawSmoothIcon(g, RankHudOverlay.icon(row.rankIcon()), colName - 14, y - 1, 10, 10);
        g.drawString(font, PjmGuiUtils.ellipsize(font, row.name(), colScore - colName - 10),
                colName, y, color, false);
        g.drawString(font, String.valueOf(row.score()), colScore, y, PjmGuiUtils.TEXT_GOLD, false);
        g.drawString(font, row.kills() + "/" + row.deaths(), colKd, y, PjmGuiUtils.TEXT_DIM, false);
        g.drawString(font, ratio(row.kills(), row.deaths()), colRatio, y, PjmGuiUtils.TEXT_DIM, false);
        g.drawString(font, String.valueOf(row.captures()), colCap, y, PjmGuiUtils.TEXT_DIM, false);
    }

    // -------------------------------------------- страница 4: голосование за сценарий

    /** Сейчас открыта страница голосования — на ней автолистание останавливается. */
    private boolean votePage() {
        return pages == 4 && page == 3;
    }

    /** Счётчики голосов с сервера. Список кандидатов не меняется — сверяем только длину. */
    public void onVoteSync(ru.liko.pjmbasemod.common.network.packet.MatchVoteSyncPacket payload) {
        if (payload.votes().size() != results.candidates().size()) return;
        int[] counts = new int[payload.votes().size()];
        for (int i = 0; i < counts.length; i++) counts[i] = payload.votes().get(i);
        voteCounts = counts;
        myVote = payload.myVote();
    }

    /**
     * Карточки кандидатов в ряд: название сценария, бейдж режима и счётчик голосов полосой.
     * Клик — голос; переголосовать можно, пока идёт фаза итогов.
     */
    private void renderVote(GuiGraphics g, long startedAt) {
        java.util.List<MatchResultsPacket.ScenarioOption> options = results.candidates();
        if (options.isEmpty()) return;

        drawCentered(g, tr("gui.pjmbasemod.match.results.vote_hint"), width / 2f,
                HEADER_H + 16f, 1f, PjmGuiUtils.TEXT_MUTED);

        int total = 0;
        for (int count : voteCounts) total += count;

        for (int i = 0; i < options.size(); i++) {
            MatchResultsPacket.ScenarioOption option = options.get(i);
            Rect card = voteCardRect(i, startedAt);
            int x = card.x();
            int cy = card.y();
            int cardW = card.width();
            int cardH = card.height();
            boolean chosen = option.id().equals(myVote);
            boolean hovered = hoveredVote == i;

            g.fill(x, cy, x + cardW, cy + cardH,
                    chosen ? PjmGuiUtils.SCREEN_SELECT
                            : hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            PjmGuiUtils.drawBorder(g, x, cy, cardW, cardH,
                    chosen ? PjmGuiUtils.ACCENT : PjmGuiUtils.SCREEN_BORDER);

            // Бейдж режима: Invasion выделен акцентом — он заметно меняет правила раунда.
            boolean invasion = "invasion".equals(option.mode());
            String badge = tr(invasion ? "gui.pjmbasemod.match.mode.invasion"
                    : "gui.pjmbasemod.match.mode.aas").toUpperCase(Locale.ROOT);
            int badgeW = font.width(badge) + 10;
            g.fill(x + (cardW - badgeW) / 2, cy + 12, x + (cardW + badgeW) / 2, cy + 24,
                    invasion ? PjmGuiUtils.ACCENT : 0xC0121212);
            g.drawString(font, badge, x + (cardW - font.width(badge)) / 2, cy + 14,
                    invasion ? 0xFF1A1206 : PjmGuiUtils.TEXT_MUTED, false);

            String name = PjmGuiUtils.ellipsize(font, option.displayName().toUpperCase(Locale.ROOT),
                    cardW - 12);
            drawCentered(g, name, x + cardW / 2f, cy + 40f, 1.2f, PjmGuiUtils.TEXT_PRIMARY);

            // Полоса голосов — доля от всех поданных, а не от онлайна: онлайна клиент не знает.
            int count = i < voteCounts.length ? voteCounts[i] : 0;
            int barY = cy + cardH - 38;
            int barW = cardW - 24;
            g.fill(x + 12, barY, x + 12 + barW, barY + 10, 0xC0121212);
            if (total > 0) {
                g.fill(x + 12, barY, x + 12 + Math.round(barW * (count / (float) total)), barY + 10,
                        chosen ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
            }
            String votes = tr("gui.pjmbasemod.match.results.vote_count", count);
            g.drawString(font, votes, x + (cardW - font.width(votes)) / 2, barY + 16,
                    PjmGuiUtils.TEXT_GOLD, false);
        }
    }

    /** Индекс карточки под курсором или -1. */
    private int hoveredVote = -1;

    private int voteAt(int mouseX, int mouseY) {
        if (!votePage()) return -1;
        int virtualMouseX = mouseX - Math.round(FADE_SHIFT * (1f - fade()));
        for (int i = 0; i < results.candidates().size(); i++) {
            if (voteCardRect(i, pageStartedAtMs).contains(virtualMouseX, mouseY)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Единый источник геометрии карточки для рендера и хит-теста. Анимационный
     * сдвиг всей страницы учитывается в {@link #voteAt}, поскольку задаётся через pose().
     */
    private Rect voteCardRect(int index, long startedAt) {
        int count = results.candidates().size();
        int gap = 12;
        int cardW = (contentW() - gap * (count - 1)) / count;
        int cardH = Math.min(150, height - HEADER_H - FOOTER_H - 60);
        int x = contentLeft() + index * (cardW + gap);
        int y = contentMid() - cardH / 2;
        long elapsed = System.currentTimeMillis() - startedAt;
        int lift = Math.round((1f - smooth(Mth.clamp((elapsed - index * 90L) / 260f, 0f, 1f))) * 20f);
        return new Rect(x, y + lift, cardW, cardH);
    }

    private record Rect(int x, int y, int width, int height) {
        private boolean contains(int px, int py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }
    }

    // ------------------------------------------------------------------ ввод

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int index = voteAt((int) mouseX, (int) mouseY);
            if (index >= 0) {
                // Ответ придёт синком — локально ничего не выставляем, чтобы не рисовать
                // выбор, который сервер отверг (каталог мог перезагрузиться).
                ru.liko.pjmbasemod.common.network.PjmNetworking.sendToServer(
                        new ru.liko.pjmbasemod.common.network.packet.MatchVotePacket(
                                results.candidates().get(index).id()));
                ru.liko.pjmbasemod.client.gui.PjmUiSounds.playPress();
                return true;
            }
            if (inSkip((int) mouseX, (int) mouseY)) {
                advance();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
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
