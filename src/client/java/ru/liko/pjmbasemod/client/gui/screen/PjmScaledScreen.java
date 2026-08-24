package ru.liko.pjmbasemod.client.gui.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Общий конвейер экранов, которые рисуют содержимое в виртуальных координатах.
 *
 * <p>Класс единолично применяет масштаб к {@link GuiGraphics}, переводит координаты и
 * дельты мыши и не позволяет наследникам случайно смешать экранное и виртуальное
 * пространства. Полноэкранный фон рисуется отдельным unscaled-hook до PoseStack-масштаба.</p>
 */
public abstract class PjmScaledScreen extends Screen {

    private static final float MIN_VALID_SCALE = 0.0001f;

    protected PjmScaledScreen(Component title) {
        super(title);
    }

    /** Фактический множитель виртуального содержимого. Всегда должен быть положительным. */
    protected abstract float guiScale();

    /** Виртуальная ширина экрана в логических пикселях. */
    protected final int vWidth() {
        return (int) Math.ceil(width / resolvedScale());
    }

    /** Виртуальная высота экрана в логических пикселях. */
    protected final int vHeight() {
        return (int) Math.ceil(height / resolvedScale());
    }

    /** Экранная X-координата мыши в виртуальном пространстве. */
    protected final int vMouseX(double mouseX) {
        return (int) (mouseX / resolvedScale());
    }

    /** Экранная Y-координата мыши в виртуальном пространстве. */
    protected final int vMouseY(double mouseY) {
        return (int) (mouseY / resolvedScale());
    }

    /**
     * Фон в реальных экранных координатах. По умолчанию — ванильный blur/затемнение.
     * Экраны со своим полноэкранным фоном переопределяют этот hook, а не {@link #render}.
     */
    protected void renderUnscaledBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public final void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderUnscaledBackground(graphics, mouseX, mouseY, partialTick);

        float scale = resolvedScale();
        graphics.pose().pushPose();
        try {
            graphics.pose().scale(scale, scale, 1.0f);
            renderScaled(graphics, vMouseX(mouseX), vMouseY(mouseY), partialTick);
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public final void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Фон принадлежит renderUnscaledBackground() и рисуется ровно один раз до масштаба.
    }

    @Override
    public final boolean mouseClicked(double mouseX, double mouseY, int button) {
        return mouseClickedScaled(vMouseX(mouseX), vMouseY(mouseY), button);
    }

    @Override
    public final boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        return mouseScrolledScaled(vMouseX(mouseX), vMouseY(mouseY), deltaX, deltaY);
    }

    @Override
    public final boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        float scale = resolvedScale();
        return mouseDraggedScaled(vMouseX(mouseX), vMouseY(mouseY), button, dragX / scale, dragY / scale);
    }

    @Override
    public final boolean mouseReleased(double mouseX, double mouseY, int button) {
        return mouseReleasedScaled(vMouseX(mouseX), vMouseY(mouseY), button);
    }

    @Override
    public final void mouseMoved(double mouseX, double mouseY) {
        float scale = resolvedScale();
        mouseMovedScaled(mouseX / scale, mouseY / scale);
    }

    /** Основной рендер в виртуальных координатах. */
    protected abstract void renderScaled(GuiGraphics graphics, int mouseX, int mouseY, float partialTick);

    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        return super.mouseClicked(mouseX, mouseY, button);
    }

    protected boolean mouseScrolledScaled(int mouseX, int mouseY, double deltaX, double deltaY) {
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    protected boolean mouseDraggedScaled(int mouseX, int mouseY, int button, double dragX, double dragY) {
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    protected boolean mouseReleasedScaled(int mouseX, int mouseY, int button) {
        return super.mouseReleased(mouseX, mouseY, button);
    }

    protected void mouseMovedScaled(double mouseX, double mouseY) {
        super.mouseMoved(mouseX, mouseY);
    }

    private float resolvedScale() {
        return Math.max(MIN_VALID_SCALE, guiScale());
    }
}
