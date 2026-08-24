package ru.liko.pjmbasemod.client.gui.screen;

import net.minecraft.network.chat.Component;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;

/**
 * Виртуальный полноэкранный интерфейс с общим масштабом от опорной высоты 540 px.
 * Целевой диапазон совпадает с HUD, но fit-cap имеет приоритет, если окно физически
 * меньше минимального виртуального содержимого.
 */
public abstract class PjmResolutionScaledScreen extends PjmScaledScreen {

    private final int minVirtualWidth;
    private final int minVirtualHeight;

    protected PjmResolutionScaledScreen(Component title, int minVirtualWidth, int minVirtualHeight) {
        super(title);
        if (minVirtualWidth <= 0 || minVirtualHeight <= 0) {
            throw new IllegalArgumentException("Минимальный виртуальный размер должен быть положительным");
        }
        this.minVirtualWidth = minVirtualWidth;
        this.minVirtualHeight = minVirtualHeight;
    }

    @Override
    protected final float guiScale() {
        return calculateScale(width, height, minVirtualWidth, minVirtualHeight);
    }

    static float calculateScale(int screenWidth, int screenHeight, int minVirtualWidth, int minVirtualHeight) {
        float target = PjmGuiUtils.resolutionScale(screenHeight);
        float widthFit = screenWidth / (float) minVirtualWidth;
        float heightFit = screenHeight / (float) minVirtualHeight;
        return Math.max(0.0001f, Math.min(target, Math.min(widthFit, heightFit)));
    }
}
