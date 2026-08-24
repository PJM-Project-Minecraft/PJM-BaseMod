package ru.liko.pjmbasemod.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.fml.ModList;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.menu.PjmPalette;

/**
 * Общие UI-константы и утилиты для всех экранов и оверлеев мода.
 * Стиль: Amber-Tactical — полупрозрачные тёмные панели + янтарный акцент.
 */
public final class PjmGuiUtils {

    // -------------------------------------------------------------------------
    // Amber-Tactical палитра
    // -------------------------------------------------------------------------

    // Стиль BF5-«glass»: тёмный сине-стальной тон делаем ПОЛУПРОЗРАЧНЫМ, чтобы сквозь
    // панель читался размытый мир (blur из renderBackground) — так уходит ощущение
    // тяжёлой чёрной коробки, а рамка/тинты приглушены до «еле заметных».
    /** Фон панели (~70% — стекло, сквозь него виден blur). */
    public static final int SCREEN_BG          = 0xB20E1319;
    /** Хедер панели (~77% — чуть плотнее корпуса для отделения). */
    public static final int SCREEN_HEADER      = 0xC40B0F14;
    /** Сайдбар (~61% — самый «стеклянный» слой). */
    public static final int SCREEN_SIDEBAR     = 0x9C0C1015;
    /** Граница панели — приглушённое тёплое золото (~23%, без «свечения»). */
    public static final int SCREEN_BORDER      = 0x3AB98A46;
    /** Скрим поверх игрового мира. */
    public static final int SCREEN_SCRIM       = 0xC005070A;

    /** Фон строки (~54%). */
    public static final int SCREEN_ROW         = 0x8A19212B;
    /** Фон строки при наведении (~65%). */
    public static final int SCREEN_ROW_HOVER   = 0xA6273340;
    /** Фон заблокированной строки (~49%). */
    public static final int SCREEN_ROW_LOCKED  = 0x7E0E1116;
    /** Выбранная строка — мягкий золотой тинт. */
    public static final int SCREEN_SELECT      = 0x4DE0A83C;

    // Акцентный янтарный — единый источник в common/menu, чтобы меню-хром из миксинов
    // и клиентское GUI не разъехались по цвету.
    public static final int ACCENT             = PjmPalette.ACCENT;
    public static final int ACCENT_DIM         = 0x77FFB020;

    // Цвета текста — тёплый офф-вайт вместо чистого белого (мягче контраст)
    public static final int TEXT_PRIMARY       = 0xFFF2ECE0;
    public static final int TEXT_DIM           = 0xFFC7CDD6;
    public static final int TEXT_MUTED         = 0xFF7F8794;
    public static final int TEXT_LABEL         = 0xFF9AA4B0;
    /** Янтарный текст (ценники, статусы). */
    public static final int TEXT_GOLD          = 0xFFFFB020;

    // Кнопки — приглушённые «военные» тона (олива/кирпич/янтарь/серый), не кислотные
    public static final int BTN_GREEN          = 0xFF37674A;
    public static final int BTN_GREEN_HOVER    = 0xFF467E5B;
    public static final int BTN_RED            = 0xFF8B3A32;
    public static final int BTN_RED_HOVER      = 0xFFA6483D;
    /** Вторичное действие (сдать, сохранить). */
    public static final int BTN_AMBER          = 0xFF4A3A16;
    public static final int BTN_AMBER_HOVER    = 0xFF6B531F;
    public static final int BTN_DISABLED       = 0xFF2A2F36;

    // -------------------------------------------------------------------------
    // Обратная совместимость (legacy aliases)
    // -------------------------------------------------------------------------
    /** @deprecated Используй {@link #SCREEN_BG}. */
    @Deprecated public static final int COLOR_BACKGROUND    = SCREEN_BG;
    /** @deprecated Используй {@link #SCREEN_BG}. */
    @Deprecated public static final int COLOR_PANEL         = SCREEN_BG;
    /** @deprecated Используй {@link #SCREEN_BORDER}. */
    @Deprecated public static final int COLOR_PANEL_BORDER  = SCREEN_BORDER;
    /** @deprecated Используй {@link #ACCENT}. */
    @Deprecated public static final int COLOR_ORANGE_ACCENT = ACCENT;
    /** @deprecated */
    @Deprecated public static final int COLOR_BLUE_ACCENT   = 0xFF3498DB;
    /** @deprecated */
    @Deprecated public static final int COLOR_RED_ACCENT    = 0xFFE74C3C;
    /** @deprecated */
    @Deprecated public static final int COLOR_GREEN_ACCENT  = 0xFF2ECC71;
    /** @deprecated Используй {@link #TEXT_PRIMARY}. */
    @Deprecated public static final int COLOR_WHITE         = TEXT_PRIMARY;
    /** @deprecated Используй {@link #TEXT_LABEL}. */
    @Deprecated public static final int COLOR_GRAY          = TEXT_LABEL;

    private PjmGuiUtils() {}

    /** Строка версии для футеров меню: реальная версия мода из метаданных NeoForge. */
    public static String versionLabel() {
        String v = ModList.get().getModContainerById(Pjmbasemod.MODID)
                .map(c -> c.getModInfo().getVersion().toString())
                .orElse("?");
        return "ver. " + Pjmbasemod.MODID.toUpperCase() + " " + v;
    }

    // -------------------------------------------------------------------------
    // Цветовые утилиты
    // -------------------------------------------------------------------------

    /** Задаёт альфа-канал цвета. */
    public static int withAlpha(int color, int alpha) {
        return (Mth.clamp(alpha, 0, 255) << 24) | (color & 0x00FFFFFF);
    }

    /** Линейная интерполяция двух ARGB-цветов. */
    public static int lerpColor(int from, int to, float t) {
        int a = lerpChannel(from, to, t, 24);
        int r = lerpChannel(from, to, t, 16);
        int g = lerpChannel(from, to, t, 8);
        int b = lerpChannel(from, to, t, 0);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int lerpChannel(int from, int to, float t, int shift) {
        int f = (from >> shift) & 0xFF;
        int v = (to   >> shift) & 0xFF;
        return Mth.clamp(Math.round(f + (v - f) * t), 0, 255);
    }

    // -------------------------------------------------------------------------
    // Масштаб HUD-оверлеев (единый для всех плашек)
    // -------------------------------------------------------------------------

    /**
     * Опорная высота логического экрана. Совпадает с тактическими меню
     * ({@code height/540f}), поэтому HUD-плашки, экраны и меню масштабируются в одном
     * ключе — «разнобоя» между ними нет.
     */
    private static final float HUD_REF_HEIGHT = 540f;
    private static final float HUD_MIN_SCALE  = 0.75f;
    private static final float HUD_MAX_SCALE  = 2.0f;

    /**
     * Единый множитель размера HUD-оверлеев от разрешения (в GUI-scaled пикселях).
     * Держит физический размер плашек согласованным на любом экране: на большом мониторе
     * не крошечные, на маленьком окне не вылезают. Клампится в разумные пределы.
     * ponytail: одна опорная высота; если понадобится юзер-настройка — вынести в Config.hud.
     */
    public static float resolutionScale(int guiHeight) {
        return Mth.clamp(guiHeight / HUD_REF_HEIGHT, HUD_MIN_SCALE, HUD_MAX_SCALE);
    }

    public static float hudScale(GuiGraphics g) {
        return resolutionScale(g.guiHeight());
    }

    /**
     * Масштабирует последующий рендер вокруг якорной точки {@code (pivotX, pivotY)} в
     * GUI-пикселях, сохраняя привязку к краю: содержимое растёт/ужимается ОТ якоря, не
     * смещая его. Внутренние координаты рисунка не меняются — оборачивай существующий код.
     * Вызвавший ОБЯЗАН потом сделать {@code g.pose().popPose()}.
     *
     * <p>Pivot — точка края, к которой привязан оверлей: top-center → {@code (w/2, 0)},
     * top-left → {@code (0, 0)}, right/top → {@code (w, 0)}, bottom-center → {@code (w/2, h)}.</p>
     */
    public static void pushHudScale(GuiGraphics g, float pivotX, float pivotY) {
        float s = hudScale(g);
        g.pose().pushPose();
        g.pose().translate(pivotX, pivotY, 0);
        g.pose().scale(s, s, 1f);
        g.pose().translate(-pivotX, -pivotY, 0);
    }

    /**
     * Scissor для отмасштабированного оверлея. {@link GuiGraphics#enableScissor} в NeoForge
     * 21.1 берёт координаты КАК ЕСТЬ и не применяет к ним {@code pose()} — поэтому внутри
     * {@link #pushHudScale} обычный scissor не совпадает с нарисованной плашкой: при
     * hudScale &lt; 1 (маленькое окно / крупный GUI Scale) область больше плашки, и blur
     * вылезает за её края, при &gt; 1 — наоборот, кромки остаются чёткими.
     * Здесь тот же масштаб вокруг того же якоря применяется к прямоугольнику вручную.
     *
     * <p>Параметры pivot должны совпадать с переданными в {@link #pushHudScale}.</p>
     */
    public static void enableHudScissor(GuiGraphics g, float pivotX, float pivotY,
                                        int x1, int y1, int x2, int y2) {
        enableScaledScissor(g, pivotX, pivotY, hudScale(g), x1, y1, x2, y2);
    }

    /** Вариант {@link #enableHudScissor} для оверлеев со своим множителем (компас). */
    public static void enableScaledScissor(GuiGraphics g, float pivotX, float pivotY, float scale,
                                           int x1, int y1, int x2, int y2) {
        g.enableScissor(
                Mth.clamp(Math.round(pivotX + (x1 - pivotX) * scale), 0, g.guiWidth()),
                Mth.clamp(Math.round(pivotY + (y1 - pivotY) * scale), 0, g.guiHeight()),
                Mth.clamp(Math.round(pivotX + (x2 - pivotX) * scale), 0, g.guiWidth()),
                Mth.clamp(Math.round(pivotY + (y2 - pivotY) * scale), 0, g.guiHeight()));
    }

    // -------------------------------------------------------------------------
    // Рисование
    // -------------------------------------------------------------------------

    /**
     * Рисует внешнюю рамку толщиной 1px вокруг прямоугольника (x,y,w,h).
     */
    public static void drawBorder(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x - 1, y - 1, x + w + 1, y,         color); // top
        g.fill(x - 1, y + h, x + w + 1, y + h + 1, color); // bottom
        g.fill(x - 1, y,     x,          y + h,     color); // left
        g.fill(x + w, y,     x + w + 1,  y + h,     color); // right
    }

    /**
     * Рисует текст с белой окантовкой в 1px (8 соседей) под цветным глифом.
     * Нужно для командно-цветных имён: тёмные цвета фракций иначе сливаются с фоном.
     * Окантовка наследует альфу текста (для fade-анимаций). Тень не рисуется.
     */
    public static void drawOutlinedString(GuiGraphics g, Font font, String text, int x, int y, int color) {
        int outline = (color & 0xFF000000) | 0x00FFFFFF; // белый с альфой текста
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx == 0 && dy == 0) continue;
                g.drawString(font, text, x + dx, y + dy, outline, false);
            }
        }
        g.drawString(font, text, x, y, color, false);
    }

    /** Вариант для {@link net.minecraft.network.chat.Component}. */
    public static void drawOutlinedString(GuiGraphics g, Font font,
                                          net.minecraft.network.chat.Component text, int x, int y, int color) {
        int outline = (color & 0xFF000000) | 0x00FFFFFF;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx == 0 && dy == 0) continue;
                g.drawString(font, text, x + dx, y + dy, outline, false);
            }
        }
        g.drawString(font, text, x, y, color, false);
    }

    /**
     * Рисует тонкую горизонтальную янтарную линию (2 px).
     * Используется как акцент-разделитель под хедером.
     */
    public static void drawAccentLine(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 2, ACCENT_DIM);
    }

    /**
     * Стрелка раскрытия той же формы, что акцентная ► главного меню: закрытая смотрит вправо,
     * открытая — вниз. Рисуется от центра (cx, cy), чтобы вставать на место текстового значка.
     *
     * @param size половина длины основания; ширина ► равна size, высота — 2 * size
     */
    public static void drawExpandArrow(GuiGraphics g, int cx, int cy, int size, boolean opened, int color) {
        for (int c = 0; c < size; c++) {
            int half = size - c;
            if (opened) {
                g.fill(cx - half, cy + c - size / 2, cx + half, cy + c + 1 - size / 2, color);
            } else {
                g.fill(cx + c - size / 2, cy - half, cx + c + 1 - size / 2, cy + half, color);
            }
        }
    }

    /**
     * Рисует стандартную панель мода (фон + рамка + хедер с акцент-линией + сайдбар).
     * Вызывать до рисования содержимого.
     *
     * @param sidebarWidth ширина левой боковой панели (0 — без сайдбара)
     * @param headerHeight высота верхней полоски (0 — без хедера)
     */
    public static void drawScreenPanel(GuiGraphics g,
                                       int x, int y, int w, int h,
                                       int sidebarWidth, int headerHeight) {
        g.fill(x, y, x + w, y + h, SCREEN_BG);
        drawBorder(g, x, y, w, h, SCREEN_BORDER);
        if (headerHeight > 0) {
            g.fill(x, y, x + w, y + headerHeight, SCREEN_HEADER);
            // Янтарная акцент-линия под хедером
            drawAccentLine(g, x, y + headerHeight - 2, w);
        }
        if (sidebarWidth > 0) {
            int sidebarTop = y + headerHeight;
            g.fill(x, sidebarTop, x + sidebarWidth, y + h, SCREEN_SIDEBAR);
        }
    }

    /**
     * Рисует иконку с билинейной фильтрацией (без пикселизации при масштабировании).
     */
    public static void drawSmoothIcon(GuiGraphics g, ResourceLocation icon,
                                      int x, int y, int w, int h, float alpha) {
        RenderSystem.enableBlend();
        RenderSystem.setShaderTexture(0, icon);
        RenderSystem.texParameter(3553, 10241, 9729); // GL_TEXTURE_MIN_FILTER = GL_LINEAR
        RenderSystem.texParameter(3553, 10240, 9729); // GL_TEXTURE_MAG_FILTER = GL_LINEAR
        g.setColor(1f, 1f, 1f, alpha);
        g.blit(icon, x, y, 0, 0, w, h, w, h);
        g.setColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
    }

    /** Удобная перегрузка без явной альфы (alpha=1.0). */
    public static void drawSmoothIcon(GuiGraphics g, ResourceLocation icon, int x, int y, int w, int h) {
        drawSmoothIcon(g, icon, x, y, w, h, 1.0f);
    }

    /**
     * Обрезает строку с «...» если она не влезает в maxWidth пикселей.
     */
    public static String ellipsize(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        String suffix = "...";
        int suffixWidth = font.width(suffix);
        String result = text;
        while (!result.isEmpty() && font.width(result) + suffixWidth > maxWidth) {
            result = result.substring(0, result.length() - 1);
        }
        return result.isEmpty() ? suffix : result + suffix;
    }

    /**
     * Рисует вертикальный скроллбар.
     *
     * @param total   общее число элементов
     * @param visible видимых элементов
     * @param scroll  текущая позиция прокрутки
     */
    public static void drawScrollbar(GuiGraphics g, int x, int y, int height, int total, int visible, int scroll) {
        if (total <= visible) return;
        int trackW = 3;
        g.fill(x, y, x + trackW, y + height, 0x33111111);
        int thumbH = Math.max(12, height * visible / total);
        int maxScroll = total - visible;
        int thumbY = y + (height - thumbH) * scroll / Math.max(1, maxScroll);
        g.fill(x, thumbY, x + trackW, thumbY + thumbH, ACCENT_DIM);
    }

    // -------------------------------------------------------------------------
    // Legacy-методы (совместимость)
    // -------------------------------------------------------------------------

    /** @deprecated Используй {@link #drawScreenPanel}. */
    @Deprecated
    public static void drawDarkPanel(GuiGraphics gg, int x, int y, int w, int h) {
        gg.fill(x, y, x + w, y + h, SCREEN_BG);
        gg.fill(x, y, x + w, y + 1, SCREEN_BORDER);
        gg.fill(x, y + h - 1, x + w, y + h, SCREEN_BORDER);
        gg.fill(x, y, x + 1, y + h, SCREEN_BORDER);
        gg.fill(x + w - 1, y, x + w, y + h, SCREEN_BORDER);
    }

    /** @deprecated Используй {@link #drawScreenPanel}. */
    @Deprecated
    public static void drawRoundedPanel(GuiGraphics gg, int x, int y, int w, int h, int color) {
        gg.fill(x + 1, y, x + w - 1, y + h, color);
        gg.fill(x, y + 1, x + w, y + h - 1, color);
    }
}
