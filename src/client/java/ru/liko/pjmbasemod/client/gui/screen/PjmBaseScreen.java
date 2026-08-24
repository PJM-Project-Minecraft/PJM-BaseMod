package ru.liko.pjmbasemod.client.gui.screen;

import net.minecraft.network.chat.Component;

/**
 * Базовый класс для всех GUI-экранов мода.
 *
 * Решает главную проблему: при маленьком окне (меньше GUI_WIDTH×GUI_HEIGHT + отступы)
 * панель масштабируется вниз, никогда не вылезая за края. При большом окне масштаб = 1.0
 * (не растягивается).
 *
 * Архитектура:
 *  - render() применяет PoseStack-масштаб и пробрасывает управление в renderScaled()
 *  - все mouse-методы прозрачно пересчитывают координаты в виртуальное пространство
 *  - наследники реализуют renderScaled() вместо render(), всё остальное — как обычно
 *
 * Координаты в renderScaled() и mouse-методах — виртуальные (логические пиксели),
 * то есть такие же, как если бы экран всегда был не меньше (GUI_WIDTH+padding)×(GUI_HEIGHT+padding).
 */
public abstract class PjmBaseScreen extends PjmScaledScreen {

    /** Минимальный отступ (в виртуальных пикселях) от края экрана с каждой стороны. */
    private static final int PADDING = 8;

    protected final int guiWidth;
    protected final int guiHeight;

    protected PjmBaseScreen(Component title, int guiWidth, int guiHeight) {
        super(title);
        this.guiWidth = guiWidth;
        this.guiHeight = guiHeight;
    }

    // -------------------------------------------------------------------------
    // Масштаб и виртуальные координаты
    // -------------------------------------------------------------------------

    /**
     * Масштаб: не превышает 1.0 (не растягиваем), но уменьшается если окно меньше GUI + padding.
     */
    protected float guiScale() {
        float sx = (float) width  / (guiWidth  + PADDING * 2);
        float sy = (float) height / (guiHeight + PADDING * 2);
        return Math.min(1.0f, Math.min(sx, sy));
    }

    /** Левый край панели в виртуальных координатах (центрировано). */
    protected int guiLeft() {
        return (vWidth() - guiWidth) / 2;
    }

    /** Верхний край панели в виртуальных координатах (центрировано). */
    protected int guiTop() {
        return (vHeight() - guiHeight) / 2;
    }
}
