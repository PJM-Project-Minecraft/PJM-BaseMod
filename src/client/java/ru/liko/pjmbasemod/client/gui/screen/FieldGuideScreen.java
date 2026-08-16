package ru.liko.pjmbasemod.client.gui.screen;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import javax.annotation.Nullable;
import org.lwjgl.glfw.GLFW;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;

/**
 * Полное, всегда доступное руководство для игроков. В отличие от короткой приветственной
 * карточки, оно объясняет порядок первых действий и правила каждого основного режима игры.
 */
public final class FieldGuideScreen extends PjmBaseScreen {

    private static final int PANEL_W = 560;
    private static final int PANEL_H = 370;
    private static final int HEADER_H = 48;
    private static final int SIDEBAR_W = 142;
    private static final int PAD = 14;
    /** Восемь разделов помещаются без скролла, а основной текст остаётся просторным. */
    private static final int PAGE_H = 29;
    private static final int BTN_W = 94;
    private static final int BTN_H = 22;

    private static final Page[] PAGES = {
            new Page("start"),
            new Page("controls"),
            new Page("map"),
            new Page("battle"),
            new Page("loadout"),
            new Page("squad"),
            new Page("vehicles"),
            new Page("progress")
    };

    private int pageIndex;
    @Nullable
    private final Screen returnScreen;

    public FieldGuideScreen() {
        this(null);
    }

    /**
     * @param returnScreen экран, к которому нужно вернуться после закрытия руководства;
     *                     {@code null} означает возврат в игру
     */
    public FieldGuideScreen(@Nullable Screen returnScreen) {
        super(Component.translatable("gui.pjmbasemod.guide.title"), PANEL_W, PANEL_H);
        this.returnScreen = returnScreen;
    }

    private int x() { return guiLeft(); }
    private int y() { return guiTop(); }
    private int contentX() { return x() + SIDEBAR_W + PAD * 2; }
    private int contentW() { return PANEL_W - SIDEBAR_W - PAD * 3; }
    private int pagesY() { return y() + HEADER_H + PAD; }
    private int footerY() { return y() + PANEL_H - PAD - BTN_H; }
    private int prevX() { return contentX(); }
    private int nextX() { return x() + PANEL_W - PAD - BTN_W; }

    @Override
    protected void renderScaled(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = x();
        int y = y();
        PjmGuiUtils.drawScreenPanel(graphics, x, y, PANEL_W, PANEL_H, 0, HEADER_H);
        graphics.fill(x + SIDEBAR_W, y + HEADER_H, x + SIDEBAR_W + 1, y + PANEL_H, PjmGuiUtils.SCREEN_BORDER);

        Font font = this.font;
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.guide.title"),
                x + PAD, y + 11, PjmGuiUtils.ACCENT, false);
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.guide.subtitle"),
                x + PAD, y + 27, PjmGuiUtils.TEXT_MUTED, false);

        for (int i = 0; i < PAGES.length; i++) {
            int rowY = pagesY() + i * PAGE_H;
            boolean selected = i == pageIndex;
            boolean hovered = mouseX >= x + 5 && mouseX < x + SIDEBAR_W - 5
                    && mouseY >= rowY && mouseY < rowY + PAGE_H - 3;
            if (selected || hovered) {
                graphics.fill(x + 5, rowY, x + SIDEBAR_W - 5, rowY + PAGE_H - 3,
                        selected ? 0x663A2D13 : 0x443A2D13);
            }
            if (selected) {
                graphics.fill(x + 5, rowY, x + 7, rowY + PAGE_H - 3, PjmGuiUtils.ACCENT);
            }
            String label = Component.translatable(PAGES[i].titleKey()).getString();
            graphics.drawString(font, PjmGuiUtils.ellipsize(font, label, SIDEBAR_W - 27), x + 14, rowY + 8,
                    selected ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_PRIMARY, false);
        }

        Page page = PAGES[pageIndex];
        graphics.drawString(font, Component.translatable(page.titleKey()), contentX(), y + HEADER_H + PAD,
                PjmGuiUtils.TEXT_PRIMARY, false);
        int textY = y + HEADER_H + PAD + 24;
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(
                Component.translatable(page.bodyKey()), contentW());
        for (net.minecraft.util.FormattedCharSequence line : lines) {
            graphics.drawString(font, line, contentX(), textY, PjmGuiUtils.TEXT_DIM, false);
            textY += 11;
        }

        String index = Component.translatable("gui.pjmbasemod.guide.page", pageIndex + 1, PAGES.length).getString();
        graphics.drawCenteredString(font, index, x + PANEL_W / 2, footerY() + 7, PjmGuiUtils.TEXT_MUTED);
        drawButton(graphics, prevX(), footerY(), Component.translatable("gui.pjmbasemod.guide.previous"),
                pageIndex > 0, mouseX, mouseY);
        drawButton(graphics, nextX(), footerY(), Component.translatable("gui.pjmbasemod.guide.next"),
                pageIndex < PAGES.length - 1, mouseX, mouseY);
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.guide.close_hint"),
                x + PAD, y + PANEL_H - 10, PjmGuiUtils.TEXT_MUTED, false);
    }

    private void drawButton(GuiGraphics graphics, int x, int y, Component label, boolean enabled,
                            int mouseX, int mouseY) {
        boolean hover = enabled && mouseX >= x && mouseX < x + BTN_W && mouseY >= y && mouseY < y + BTN_H;
        int color = !enabled ? 0x44303030 : hover ? PjmGuiUtils.BTN_GREEN_HOVER : PjmGuiUtils.BTN_GREEN;
        graphics.fill(x, y, x + BTN_W, y + BTN_H, color);
        PjmGuiUtils.drawBorder(graphics, x, y, BTN_W, BTN_H,
                enabled ? PjmGuiUtils.ACCENT_DIM : PjmGuiUtils.SCREEN_BORDER);
        graphics.drawCenteredString(font, label, x + BTN_W / 2, y + 7,
                enabled ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED);
    }

    @Override
    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        if (button != 0) return super.mouseClickedScaled(mouseX, mouseY, button);

        for (int i = 0; i < PAGES.length; i++) {
            int rowY = pagesY() + i * PAGE_H;
            if (mouseX >= x() + 5 && mouseX < x() + SIDEBAR_W - 5
                    && mouseY >= rowY && mouseY < rowY + PAGE_H - 3) {
                selectPage(i);
                return true;
            }
        }
        if (mouseY >= footerY() && mouseY < footerY() + BTN_H) {
            if (mouseX >= prevX() && mouseX < prevX() + BTN_W && pageIndex > 0) {
                selectPage(pageIndex - 1);
                return true;
            }
            if (mouseX >= nextX() && mouseX < nextX() + BTN_W && pageIndex < PAGES.length - 1) {
                selectPage(pageIndex + 1);
                return true;
            }
        }
        return super.mouseClickedScaled(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_LEFT && pageIndex > 0) {
            selectPage(pageIndex - 1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT && pageIndex < PAGES.length - 1) {
            selectPage(pageIndex + 1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void selectPage(int index) {
        if (pageIndex == index) return;
        pageIndex = index;
        PjmUiSounds.playClick();
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(returnScreen);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return returnScreen != null && returnScreen.isPauseScreen();
    }

    private record Page(String id) {
        String titleKey() { return "gui.pjmbasemod.guide." + id + ".title"; }
        String bodyKey() { return "gui.pjmbasemod.guide." + id + ".body"; }
    }
}
