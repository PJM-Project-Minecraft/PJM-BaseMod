package ru.liko.pjmbasemod.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.menu.MenuTiming;

import java.util.Locale;

/**
 * Общий хром экранов подключения: вуаль поверх фона, лого с вордмарком, нижняя панель с версией,
 * крупный статус, indeterminate-индикатор и ротация подсказок.
 *
 * <p>Фон под всем этим рисует {@code MenuBackdrop} через миксин панорамы — здесь только надстройка.</p>
 */
public final class ConnectionSkin {

    /** Отступ нижней кнопки от низа экрана — по нему обработчик раскладывает виджеты. */
    public static final int BUTTON_BOTTOM_MARGIN = 64;

    private static final ResourceLocation LOGO =
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/icon/pjm_512x512.png");

    private static final int BAR_HEIGHT = 22;
    private static final int LOGO_SIZE = 46;

    /** Индикатор: сегмент пробегает направляющую за период. */
    private static final int TRACK_WIDTH = 200;
    private static final int TRACK_HEIGHT = 2;
    private static final long SWEEP_MS = 1_200L;

    /** Подсказки: сколько держится одна и сколько длится проявление следующей. */
    private static final long TIP_MS = 6_000L;
    private static final long TIP_FADE_MS = 600L;
    private static final int TIP_COUNT = 10;

    /**
     * Первой всегда идёт подсказка про бинды: дефолты мода конфликтуют с TACZ и SuperbWarfare,
     * и игрок, не заглянувший в настройки, половину функций просто не откроет.
     */
    private static long shownSince = 0L;

    private ConnectionSkin() {}

    /** Сбрасывает ротацию подсказок — зовётся при открытии экрана подключения. */
    public static void resetTips() {
        shownSince = Util.getMillis();
    }

    public static void render(GuiGraphics g, Font font, int width, int height,
                              Component status, @Nullable Component detail) {
        // Вуаль: фон остаётся виден, но текст читается.
        g.fill(0, 0, width, height, 0xA0000000);

        drawWordmark(g, font);
        drawBottomBar(g, font, width, height);

        int centerX = width / 2;
        int statusY = height / 2 - 40;

        g.pose().pushPose();
        g.pose().translate(centerX, statusY, 0);
        g.pose().scale(1.6f, 1.6f, 1f);
        String statusText = status.getString().toUpperCase(Locale.ROOT);
        g.drawString(font, statusText, -font.width(statusText) / 2, 0, 0xFFFFFFFF, false);
        g.pose().popPose();

        drawSweep(g, centerX - TRACK_WIDTH / 2, statusY + 26);

        if (detail != null) {
            g.drawCenteredString(font, detail, centerX, statusY + 44, 0xFFFF6B6B);
        }

        drawTip(g, font, centerX, statusY + (detail != null ? 66 : 48), width);
    }

    private static void drawWordmark(GuiGraphics g, Font font) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(LOGO, 2, 10, LOGO_SIZE, LOGO_SIZE, 0f, 0f, 512, 512, 512, 512);
        RenderSystem.disableBlend();

        int textX = 2 + LOGO_SIZE + 16;
        g.pose().pushPose();
        g.pose().translate(textX, 14, 0);
        g.pose().scale(2.0f, 2.0f, 1.0f);
        g.drawString(font, "PROJECT", 0, 0, PjmGuiUtils.ACCENT, false);
        g.drawString(font, "MINECRAFT", 0, 10, 0xFFFFFFFF, false);
        g.pose().popPose();
        g.fill(textX, 55, textX + 46, 57, PjmGuiUtils.ACCENT);
    }

    private static void drawBottomBar(GuiGraphics g, Font font, int width, int height) {
        int barY = height - BAR_HEIGHT;
        g.fill(0, barY, width, height, 0xB0000000);
        g.fill(0, barY, width, barY + 1, PjmGuiUtils.ACCENT & 0x66FFFFFF);

        String version = PjmGuiUtils.versionLabel();
        g.drawString(font, version, width - font.width(version) - 12, barY + (BAR_HEIGHT - 8) / 2, 0x99FFFFFF, false);
    }

    /** Indeterminate-индикатор: реального процента ни один из трёх экранов не даёт. */
    private static void drawSweep(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + TRACK_WIDTH, y + TRACK_HEIGHT, 0x40FFFFFF);

        long phase = Util.getMillis() % SWEEP_MS;
        int segment = TRACK_WIDTH / 4;
        int travel = TRACK_WIDTH + segment;
        int head = (int) (travel * (phase / (float) SWEEP_MS)) - segment;

        int from = Math.max(x, x + head);
        int to = Math.min(x + TRACK_WIDTH, x + head + segment);
        if (to > from) {
            g.fill(from, y, to, y + TRACK_HEIGHT, PjmGuiUtils.ACCENT);
        }
    }

    private static void drawTip(GuiGraphics g, Font font, int centerX, int y, int width) {
        long elapsed = Util.getMillis() - shownSince;

        // Первое окно — закреплённая подсказка про бинды, дальше обычная ротация.
        Component tip = elapsed < TIP_MS
                ? Component.translatable("menu.pjm.tip.keybinds")
                : Component.translatable("menu.pjm.tip." + (MenuTiming.indexAt(elapsed - TIP_MS, TIP_MS, TIP_COUNT) + 1));

        float fade = MenuTiming.fadeAt(elapsed, TIP_MS, TIP_FADE_MS);
        int alpha = (int) (0xFF * (1f - fade * 0.75f));

        String prefix = Component.translatable("menu.pjm.tip.prefix").getString();
        g.drawCenteredString(font, prefix, centerX, y, (alpha << 24) | (PjmGuiUtils.ACCENT & 0x00FFFFFF));

        int maxWidth = Math.min(width - 60, 420);
        int lineY = y + 12;
        for (net.minecraft.util.FormattedCharSequence line : font.split(tip, maxWidth)) {
            g.drawCenteredString(font, line, centerX, lineY, (alpha << 24) | 0x00D8DDE4);
            lineY += 11;
        }
    }
}
