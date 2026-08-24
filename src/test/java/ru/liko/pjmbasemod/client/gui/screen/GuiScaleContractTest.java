package ru.liko.pjmbasemod.client.gui.screen;

import org.junit.jupiter.api.Test;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuiScaleContractTest {

    @Test
    void resolutionScaleUsesTheShared540pRange() {
        assertEquals(0.75f, PjmGuiUtils.resolutionScale(270));
        assertEquals(1.0f, PjmGuiUtils.resolutionScale(540));
        assertEquals(2.0f, PjmGuiUtils.resolutionScale(1080));
        assertEquals(2.0f, PjmGuiUtils.resolutionScale(2160));
    }

    @Test
    void resolutionScreenFitsContentEvenBelowTheTargetMinimum() {
        assertEquals(0.5f, PjmResolutionScaledScreen.calculateScale(160, 270, 320, 540));
        assertEquals(1.0f, PjmResolutionScaledScreen.calculateScale(960, 540, 320, 540));
        assertEquals(2.0f, PjmResolutionScaledScreen.calculateScale(1920, 1080, 320, 540));
        assertEquals(1.5f, PjmResolutionScaledScreen.calculateScale(480, 1080, 320, 540));
    }

    @Test
    void scaledScreenTransformsEveryMouseEventAndDragDelta() {
        MouseProbeScreen screen = new MouseProbeScreen();

        screen.mouseClicked(20, 30, 1);
        assertEquals("click:10,15,1", screen.lastEvent);

        screen.mouseReleased(24, 34, 2);
        assertEquals("release:12,17,2", screen.lastEvent);

        screen.mouseDragged(28, 38, 0, 6, 8);
        assertEquals("drag:14,19,0,3.0,4.0", screen.lastEvent);

        screen.mouseScrolled(32, 42, 1.5, -2.5);
        assertEquals("scroll:16,21,1.5,-2.5", screen.lastEvent);

        screen.mouseMoved(36, 46);
        assertEquals("move:18.0,23.0", screen.lastEvent);
    }

    private static final class MouseProbeScreen extends PjmScaledScreen {
        private String lastEvent;

        private MouseProbeScreen() {
            super(Component.empty());
        }

        @Override
        protected float guiScale() {
            return 2f;
        }

        @Override
        protected void renderScaled(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        }

        @Override
        protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
            lastEvent = "click:" + mouseX + "," + mouseY + "," + button;
            return true;
        }

        @Override
        protected boolean mouseReleasedScaled(int mouseX, int mouseY, int button) {
            lastEvent = "release:" + mouseX + "," + mouseY + "," + button;
            return true;
        }

        @Override
        protected boolean mouseDraggedScaled(int mouseX, int mouseY, int button, double dragX, double dragY) {
            lastEvent = "drag:" + mouseX + "," + mouseY + "," + button + "," + dragX + "," + dragY;
            return true;
        }

        @Override
        protected boolean mouseScrolledScaled(int mouseX, int mouseY, double deltaX, double deltaY) {
            lastEvent = "scroll:" + mouseX + "," + mouseY + "," + deltaX + "," + deltaY;
            return true;
        }

        @Override
        protected void mouseMovedScaled(double mouseX, double mouseY) {
            lastEvent = "move:" + mouseX + "," + mouseY;
        }
    }
}
