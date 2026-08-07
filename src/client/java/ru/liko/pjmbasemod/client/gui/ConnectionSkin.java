package ru.liko.pjmbasemod.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.menu.MenuTiming;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Общий хром экранов подключения: вуаль поверх фона, лого с вордмарком, нижняя панель с версией,
 * крупный статус, indeterminate-индикатор и ротация подсказок.
 *
 * <p>Фон под всем этим рисует {@code MenuBackdrop} через миксин панорамы — здесь только надстройка.</p>
 *
 * <p>Вся анимация считается от одного якоря — {@link #shownSince}, момента открытия экрана.
 * Отдельных таймеров нет: появление хрома, дыхание статуса, бегунок и смена подсказок берут время
 * из него либо из общих часов, поэтому ничто не рассинхронизируется между кадрами.</p>
 */
public final class ConnectionSkin {

    /** Отступ нижней кнопки от низа экрана — по нему обработчик раскладывает виджеты. */
    public static final int BUTTON_BOTTOM_MARGIN = 64;

    private static final ResourceLocation LOGO =
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/icon/pjm_512x512.png");

    private static final int BAR_HEIGHT = 22;
    private static final int LOGO_SIZE = 46;

    /** Появление хрома при открытии экрана: короткое, чтобы не тормозить переход в игру. */
    private static final long ENTER_MS = 260L;
    /** На сколько пикселей блоки «доезжают» до места за время появления. */
    private static final int ENTER_SHIFT = 6;

    /** Дыхание статуса: медленное, чтобы читалось как «идёт работа», а не мигание. */
    private static final long PULSE_MS = 2_400L;

    /** Индикатор: сегмент с хвостом пробегает направляющую за период. */
    private static final int TRACK_WIDTH = 200;
    private static final int TRACK_HEIGHT = 2;
    private static final int SWEEP_SEGMENT = 56;
    private static final int SWEEP_SLICES = 8;
    private static final long SWEEP_MS = 1_600L;

    /** Подсказки: сколько держится одна и сколько длится переход в следующую. */
    private static final long TIP_MS = 6_000L;
    private static final long TIP_FADE_MS = 1_200L;
    private static final int TIP_COUNT = 10;

    /**
     * Момент открытия экрана. Первой всегда идёт подсказка про бинды: дефолты мода конфликтуют
     * с TACZ и SuperbWarfare, и игрок, не заглянувший в настройки, половину функций не откроет.
     */
    private static long shownSince = 0L;

    private ConnectionSkin() {}

    /** Перезапускает анимации и ротацию подсказок — зовётся при открытии экрана подключения. */
    public static void resetTips() {
        shownSince = Util.getMillis();
    }

    public static void render(GuiGraphics g, Font font, int width, int height,
                              Component status, @Nullable Component detail) {
        long elapsed = Util.getMillis() - shownSince;
        float enter = easeOutCubic(clamp01(elapsed / (float) ENTER_MS));
        if (enter <= 0f) return;

        // Вуаль: фон остаётся виден, но текст читается. Фон уже гасят blur/panorama-заглушка
        // (renderBlurredBackground/renderMenuBackground) — здесь только лёгкая добивка контраста,
        // иначе поверх нашей вуали ложились бы ещё и кнопки, читаясь как задизейбленные.
        g.fill(0, 0, width, height, withAlpha(0x50000000, enter));

        drawWordmark(g, font, enter);
        drawBottomBar(g, font, width, height, enter);

        int centerX = width / 2;
        int statusY = height / 2 - 40;

        // Центральный блок доезжает снизу. Сдвиг задаём матрицей, а не целым числом в координатах:
        // на дробных долях пикселя ход плавный, а с округлением до int получился бы скачок
        // по пикселю за кадр — то же, из-за чего убрано движение у подсказок.
        g.pose().pushPose();
        g.pose().translate(0f, (1f - enter) * ENTER_SHIFT, 0f);

        drawStatus(g, font, centerX, statusY, status, enter);
        drawSweep(g, centerX - TRACK_WIDTH / 2, statusY + 26, enter);

        // Причина отключения (бан с датой/ссылкой на апелляцию) бывает длиннее одной строки —
        // переносим по словам, как ваниль делала через MultiLineTextWidget, иначе текст обрезается
        // по краям экрана. Подсказку сдвигаем на фактическую высоту блока, не на константу.
        int tipY = statusY + 48;
        if (detail != null) {
            int detailY = statusY + 44;
            List<FormattedCharSequence> lines = font.split(detail, textWidth(width));
            for (FormattedCharSequence line : lines) {
                g.drawCenteredString(font, line, centerX, detailY, withAlpha(0xFFFF6B6B, enter));
                detailY += 11;
            }
            tipY = statusY + 44 + 22 + Math.max(0, lines.size() - 1) * 11;
        }

        drawTip(g, font, centerX, tipY, width, elapsed, enter);
        g.pose().popPose();
    }

    private static void drawStatus(GuiGraphics g, Font font, int centerX, int y,
                                   Component status, float enter) {
        // Дыхание: статус не мигает, а плавно набирает и отдаёт яркость — экран не выглядит
        // подвисшим, даже когда строка статуса не меняется минутами.
        float phase = (Util.getMillis() % PULSE_MS) / (float) PULSE_MS;
        float pulse = 0.86f + 0.14f * (float) ((1.0 + Math.cos(2 * Math.PI * phase)) / 2.0);

        String text = status.getString().toUpperCase(Locale.ROOT);
        g.pose().pushPose();
        g.pose().translate(centerX, y, 0);
        g.pose().scale(1.6f, 1.6f, 1f);
        g.drawString(font, text, -font.width(text) / 2, 0, withAlpha(0xFFFFFFFF, enter * pulse), false);
        g.pose().popPose();
    }

    private static void drawWordmark(GuiGraphics g, Font font, float enter) {
        // Шапка подъезжает слева — то же движение, что у пунктов главного меню. Сдвиг живёт
        // в матрице, чтобы ход был на дробных долях пикселя, а не рывками по целому.
        g.pose().pushPose();
        g.pose().translate(-(1f - enter) * ENTER_SHIFT * 2, 0f, 0f);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.setColor(1f, 1f, 1f, enter);
        g.blit(LOGO, 2, 10, LOGO_SIZE, LOGO_SIZE, 0f, 0f, 512, 512, 512, 512);
        g.setColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();

        int textX = 2 + LOGO_SIZE + 16;
        g.pose().pushPose();
        g.pose().translate(textX, 14, 0);
        g.pose().scale(2.0f, 2.0f, 1.0f);
        g.drawString(font, "PROJECT", 0, 0, withAlpha(PjmGuiUtils.ACCENT, enter), false);
        g.drawString(font, "MINECRAFT", 0, 10, withAlpha(0xFFFFFFFF, enter), false);
        g.pose().popPose();
        // Акцент-черта прочерчивается слева направо, а не проявляется целиком.
        g.fill(textX, 55, textX + Math.round(46 * enter), 57, withAlpha(PjmGuiUtils.ACCENT, enter));
        g.pose().popPose();
    }

    /** Версия мода не меняется во время работы клиента — лукап по мод-листу считаем один раз. */
    private static String versionLabelCache;

    private static void drawBottomBar(GuiGraphics g, Font font, int width, int height, float enter) {
        int barY = height - BAR_HEIGHT;
        g.fill(0, barY, width, height, withAlpha(0xB0000000, enter));
        g.fill(0, barY, width, barY + 1, withAlpha(PjmGuiUtils.ACCENT & 0x66FFFFFF, enter));

        if (versionLabelCache == null) {
            versionLabelCache = PjmGuiUtils.versionLabel();
        }
        g.drawString(font, versionLabelCache, width - font.width(versionLabelCache) - 12,
                barY + (BAR_HEIGHT - 8) / 2, withAlpha(0x99FFFFFF, enter), false);
    }

    /**
     * Indeterminate-индикатор: реального процента ни один из трёх экранов не даёт.
     * Голова сегмента идёт с замедлением у краёв направляющей и тянет за собой затухающий хвост.
     */
    private static void drawSweep(GuiGraphics g, int x, int y, float enter) {
        g.fill(x, y, x + TRACK_WIDTH, y + TRACK_HEIGHT, withAlpha(0x40FFFFFF, enter));

        float phase = (Util.getMillis() % SWEEP_MS) / (float) SWEEP_MS;
        int travel = TRACK_WIDTH + SWEEP_SEGMENT;
        int head = Math.round(travel * easeInOutSine(phase)) - SWEEP_SEGMENT;

        int slice = SWEEP_SEGMENT / SWEEP_SLICES;
        for (int i = 0; i < SWEEP_SLICES; i++) {
            // Ближе к голове — ярче: хвост растворяется в направляющей.
            float weight = (i + 1) / (float) SWEEP_SLICES;
            int from = Math.max(x, x + head + i * slice);
            int to = Math.min(x + TRACK_WIDTH, x + head + (i + 1) * slice);
            if (to <= from) continue;
            g.fill(from, y, to, y + TRACK_HEIGHT, withAlpha(PjmGuiUtils.ACCENT, enter * weight * weight));
        }
    }

    /** Текст-префикс подсказки статичен в пределах языка — переводим один раз, а не каждый кадр. */
    private static String tipPrefixCache;

    /**
     * Разбивка подсказок на строки. Ключ кэша — только индекс подсказки; при смене языка или
     * ширины кэш сбрасывается целиком, иначе после смены языка в настройках подсказки остались бы
     * на прежнем до перезапуска клиента.
     */
    private static final Map<Integer, List<FormattedCharSequence>> TIP_LINES = new HashMap<>();
    private static int cachedTipWidth = -1;
    private static String cachedTipLanguage = "";

    private static void drawTip(GuiGraphics g, Font font, int centerX, int y, int width,
                                long elapsed, float enter) {
        // Первое окно — закреплённая подсказка про бинды (ключ -1), дальше обычная ротация.
        boolean keybinds = elapsed < TIP_MS;
        int key = keybinds ? -1 : MenuTiming.indexAt(elapsed - TIP_MS, TIP_MS, TIP_COUNT);
        float fade = MenuTiming.fadeAt(elapsed, TIP_MS, TIP_FADE_MS);

        int maxWidth = textWidth(width);
        String language = Minecraft.getInstance().getLanguageManager().getSelected();
        if (maxWidth != cachedTipWidth || !language.equals(cachedTipLanguage)) {
            TIP_LINES.clear();
            tipPrefixCache = null;
            cachedTipWidth = maxWidth;
            cachedTipLanguage = language;
        }

        if (tipPrefixCache == null) {
            tipPrefixCache = Component.translatable("menu.pjm.tip.prefix").getString();
        }
        g.drawCenteredString(font, tipPrefixCache, centerX, y,
                withAlpha(PjmGuiUtils.ACCENT, enter));

        // Переход последовательный: подсказка гасне́т до нуля, меняется, проявляется — без
        // наложения двух текстов в одной точке (в середине кросс-фейда оба читались кашей)
        // и без сдвига по вертикали. Двигать текст на несколько пикселей нельзя: строки рисуются
        // по целым координатам, и вместо плавного хода выходит скачок по пикселю за кадр.
        // Обе половины перехода идут по smoothstep: линейная альфа выдаёт момент старта и
        // остановки, и переход читается резким даже при большой длительности.
        if (fade < 0.5f) {
            drawTipLines(g, font, centerX, y + 12, key,
                    enter * MenuTiming.smooth(1f - fade * 2f), maxWidth);
        } else {
            drawTipLines(g, font, centerX, y + 12, nextKey(key),
                    enter * MenuTiming.smooth((fade - 0.5f) * 2f), maxWidth);
        }
    }

    /** Какая подсказка идёт следом: за закреплённой (-1) — первая из ротации, дальше по кругу. */
    private static int nextKey(int key) {
        return key < 0 ? 0 : (key + 1) % TIP_COUNT;
    }

    private static void drawTipLines(GuiGraphics g, Font font, int centerX, int y,
                                     int key, float alpha, int maxWidth) {
        if (alpha <= 0f) return;
        List<FormattedCharSequence> lines = TIP_LINES.computeIfAbsent(key, k -> {
            Component tip = k < 0
                    ? Component.translatable("menu.pjm.tip.keybinds")
                    : Component.translatable("menu.pjm.tip." + (k + 1));
            return font.split(tip, maxWidth);
        });

        int lineY = y;
        for (FormattedCharSequence line : lines) {
            g.drawCenteredString(font, line, centerX, lineY, withAlpha(0xFFD8DDE4, alpha));
            lineY += 11;
        }
    }

    private static int textWidth(int screenWidth) {
        return Math.min(screenWidth - 60, 420);
    }

    private static int withAlpha(int argb, float factor) {
        int base = (argb >>> 24) & 0xFF;
        int alpha = Math.round(base * clamp01(factor));
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    /** Появление: быстро стартует, мягко доезжает. */
    private static float easeOutCubic(float t) {
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    /** Бегунок: замедляется у краёв направляющей, разгоняется в середине. */
    private static float easeInOutSine(float t) {
        return (float) (-(Math.cos(Math.PI * t) - 1) / 2);
    }
}
