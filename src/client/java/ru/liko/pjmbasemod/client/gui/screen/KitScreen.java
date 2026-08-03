package ru.liko.pjmbasemod.client.gui.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.client.gui.EntityPreview;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.client.kit.ClientKitState;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.kit.KitSnapshot;
import ru.liko.pjmbasemod.common.kit.Loadout;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KitApplyPacket;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;

/**
 * Экран настройки снаряжения роли. Слева рельс слотов, по центру кукла игрока —
 * она подменяется на выбранный предмет, пока открыт список, справа статы и обвесы.
 *
 * <p>Экран открывает сервер ({@code OpenKitPacket}) после проверки зоны базы; клиент
 * сам его не показывает, чтобы игрок не выбирал снаряжение там, где переодеться нельзя.</p>
 */
public final class KitScreen extends PjmBaseScreen {

    private static final int GUI_WIDTH = 560;
    private static final int GUI_HEIGHT = 320;
    private static final int HEADER_H = 34;
    private static final int FOOTER_H = 34;
    private static final int RAIL_W = 128;
    private static final int RIGHT_W = 182;
    private static final int SLOT_CARD_H = 52;
    private static final int DROPDOWN_ROW_H = 18;
    private static final int DROPDOWN_MAX_ROWS = 7;

    /** Слоты кита в порядке отображения. */
    private static final String[] SLOTS = { "primary", "sidearm" };

    /** Какой слот выбран в рельсе. */
    private int activeSlot;
    /** Открыт ли список выбора оружия для активного слота. */
    private boolean weaponListOpen;
    /** Открытый список обвесов: имя слота TACZ либо null. */
    @Nullable private String attachmentListSlot;
    /** Прокрутка открытого списка. */
    private int listScroll;
    /** Индекс строки под курсором в открытом списке; -1 — курсор вне списка. */
    private int hoveredRow = -1;

    /** Прогресс кроссфейда кукла↔предмет: 0 — кукла, 1 — предмет. */
    private float itemFade;
    private float panelFade;

    public KitScreen() {
        super(Component.translatable("gui.pjmbasemod.kit.title"), GUI_WIDTH, GUI_HEIGHT);
    }

    private KitSnapshot snapshot() {
        return ClientKitState.snapshot();
    }

    private Loadout draft() {
        return ClientKitState.draft();
    }

    private String activeSlotName() {
        return SLOTS[Mth.clamp(activeSlot, 0, SLOTS.length - 1)];
    }

    /** Запись, выбранная в черновике для слота; null — ничего не выбрано. */
    @Nullable
    private KitSnapshot.WeaponView selected(String slot) {
        String id = draft().weaponId(slot);
        for (KitSnapshot.WeaponView view : snapshot().pool(slot)) {
            if (view.id().equals(id)) return view;
        }
        return null;
    }

    /** Виден ли сейчас предмет вместо куклы. */
    private boolean showingItem() {
        return weaponListOpen || attachmentListSlot != null;
    }

    // -------------------------------------------------------------------------
    // Рендер — хедер, рельс, футер
    // -------------------------------------------------------------------------

    @Override
    protected void renderScaled(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        panelFade = Math.min(1.0f, panelFade + partialTick * 0.12f);
        float targetFade = showingItem() ? 1.0f : 0.0f;
        itemFade = Mth.lerp(Math.min(1.0f, partialTick * 0.25f), itemFade, targetFade);

        int left = guiLeft();
        int top = guiTop();

        g.fill(0, 0, vWidth(), vHeight(), PjmGuiUtils.SCREEN_SCRIM);
        PjmGuiUtils.drawScreenPanel(g, left, top, GUI_WIDTH, GUI_HEIGHT, RAIL_W, HEADER_H);

        drawHeader(g, left, top, mouseX, mouseY);
        drawRail(g, left, top, mouseX, mouseY);
        drawCenter(g, left, top, partialTick);
        drawRightCard(g, left, top, mouseX, mouseY);
        drawFooter(g, left, top, mouseX, mouseY);

        // Списки рисуются последними — они перекрывают центр.
        if (weaponListOpen) drawWeaponList(g, left, top, mouseX, mouseY);
        if (attachmentListSlot != null) drawAttachmentList(g, left, top, mouseX, mouseY);
    }

    private void drawHeader(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        String role = Component.translatable("role.pjmbasemod." + snapshot().roleId()).getString();
        g.drawString(font, role.toUpperCase(Locale.ROOT), left + 10, top + 12,
                PjmGuiUtils.ACCENT, false);

        String title = Component.translatable("gui.pjmbasemod.kit.title").getString();
        g.drawCenteredString(font, title, left + GUI_WIDTH / 2, top + 12, PjmGuiUtils.TEXT_PRIMARY);

        if (snapshot().canEdit()) {
            String edit = Component.translatable("gui.pjmbasemod.kit.editor").getString();
            int x = editorButtonX(left, edit);
            boolean hovered = inRect(mouseX, mouseY, x, top + 8, font.width(edit), 14);
            g.drawString(font, edit, x, top + 12,
                    hovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM, false);
        }

        boolean closeHovered = headerCloseHit(left, top, mouseX, mouseY);
        g.drawString(font, "X", left + GUI_WIDTH - 18, top + 12,
                closeHovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM, false);
    }

    /** Общий источник зоны крестика закрытия в хедере — рисуется в {@link #drawHeader},
     *  проверяется в {@link #mouseClickedScaled}. */
    private boolean headerCloseHit(int left, int top, int mouseX, int mouseY) {
        return inRect(mouseX, mouseY, left + GUI_WIDTH - 28, top, 28, HEADER_H);
    }

    /** Общий источник X кнопки «Редактор» — она рисуется и кликается по одной координате. */
    private int editorButtonX(int left, String label) {
        return left + GUI_WIDTH - 30 - font.width(label);
    }

    private int slotCardY(int top, int index) {
        return top + HEADER_H + 8 + index * (SLOT_CARD_H + 6);
    }

    private void drawRail(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        for (int i = 0; i < SLOTS.length; i++) {
            String slot = SLOTS[i];
            int y = slotCardY(top, i);
            int x = left + 6;
            int w = RAIL_W - 12;

            boolean active = i == activeSlot;
            boolean hovered = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + SLOT_CARD_H;
            int bg = active ? PjmGuiUtils.SCREEN_SELECT
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            g.fill(x, y, x + w, y + SLOT_CARD_H, bg);
            if (active) PjmGuiUtils.drawAccentLine(g, x, y, 2);

            String label = Component.translatable("gui.pjmbasemod.kit.slot." + slot).getString();
            g.drawString(font, label.toUpperCase(Locale.ROOT), x + 40, y + 10,
                    PjmGuiUtils.TEXT_LABEL, false);

            KitSnapshot.WeaponView view = selected(slot);
            String name = view == null
                    ? Component.translatable("gui.pjmbasemod.kit.empty_slot").getString()
                    : weaponName(view);
            g.drawString(font, ellipsize(name, w - 46), x + 40, y + 26,
                    PjmGuiUtils.TEXT_PRIMARY, false);

            if (view != null) {
                ItemStack icon = stackOf(view, slot);
                if (!icon.isEmpty()) g.renderItem(icon, x + 8, y + 16);
            }
        }
    }

    private void drawFooter(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        int y = footerY(top);
        int applyX = applyButtonX(left);
        int closeX = closeButtonX(left);

        boolean canApply = canApply();
        boolean applyHovered = canApply && inRect(mouseX, mouseY, applyX, y, 96, 20);
        g.fill(applyX, y, applyX + 96, y + 20, canApply
                ? (applyHovered ? PjmGuiUtils.BTN_GREEN_HOVER : PjmGuiUtils.BTN_GREEN)
                : PjmGuiUtils.BTN_DISABLED);
        g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.equip").getString(),
                applyX + 48, y + 6, PjmGuiUtils.TEXT_PRIMARY);

        boolean closeHovered = inRect(mouseX, mouseY, closeX, y, 96, 20);
        g.fill(closeX, y, closeX + 96, y + 20,
                closeHovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
        g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.close").getString(),
                closeX + 48, y + 6, PjmGuiUtils.TEXT_DIM);
    }

    // Общий источник координат футера — {@link #drawFooter} и хит-тест в {@link #mouseClickedScaled}
    // обязаны бить по одному и тому же прямоугольнику (кнопки 96×20).
    private int footerY(int top) { return top + GUI_HEIGHT - FOOTER_H + 7; }

    private int applyButtonX(int left) { return left + GUI_WIDTH - 106; }

    private int closeButtonX(int left) { return applyButtonX(left) - 102; }

    /** Есть ли хоть один выбранный ствол — кнопка «Экипировать» иначе неактивна (и рисуется, и кликается). */
    private boolean canApply() {
        return selected("primary") != null || selected("sidearm") != null;
    }

    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private String ellipsize(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        String cut = font.plainSubstrByWidth(text, maxWidth - font.width("…"));
        return cut + "…";
    }

    // -------------------------------------------------------------------------
    // Центр — кукла и предмет с кроссфейдом
    // -------------------------------------------------------------------------

    /** Кукла: клиентский игрок с его фракционным скином (подменяет AbstractClientPlayerMixin). */
    @Nullable
    private Entity dollEntity() {
        return Minecraft.getInstance().player;
    }

    /** Стек записи со всеми выбранными обвесами — то, что игрок увидит в руках. */
    private ItemStack stackOf(KitSnapshot.WeaponView view, String slot) {
        var level = Minecraft.getInstance().level;
        // Без мира нет доступа к реестрам — TACZ на null-lookup упадёт, поэтому выходим раньше.
        if (level == null) return ItemStack.EMPTY;
        return TaczCompat.createGun(level.registryAccess(), view.gunId(), 0, null, null,
                draft().attachments(slot), 1);
    }

    private String weaponName(KitSnapshot.WeaponView view) {
        if (!view.displayName().isBlank()) return view.displayName();
        ItemStack stack = TaczCompat.createStack(ResourceLocation.tryParse(view.gunId()), 1);
        return stack.isEmpty() ? view.gunId() : stack.getHoverName().getString();
    }

    private void drawCenter(GuiGraphics g, int left, int top, float partialTick) {
        int x1 = left + RAIL_W;
        int y1 = top + HEADER_H;
        int x2 = left + GUI_WIDTH - RIGHT_W;
        int y2 = top + GUI_HEIGHT - FOOTER_H;

        KitSnapshot.WeaponView shown = hoveredOrSelected();

        // Кукла гаснет по мере проявления предмета — оба состояния рисуются одновременно
        // только во время кроссфейда, поэтому наложение длится ~120 мс и не мешает.
        if (itemFade < 0.99f) {
            Entity doll = dollEntity();
            if (doll != null) {
                g.setColor(1f, 1f, 1f, (1f - itemFade) * panelFade);
                EntityPreview.render(g, font, doll, x1 + 20, y1 + 10, x2 - 20, y2 - 40, partialTick, 0f);
                g.setColor(1f, 1f, 1f, 1f);
            }
        }

        if (itemFade > 0.01f && shown != null) {
            ItemStack stack = stackOf(shown, activeSlotName());
            if (!stack.isEmpty()) {
                g.setColor(1f, 1f, 1f, itemFade * panelFade);
                PoseStack pose = g.pose();
                pose.pushPose();
                // Лёгкое покачивание, чтобы 3D-модель читалась объёмной, а не плоской картинкой.
                float bob = Mth.sin((Util.getMillis() % 4000L) / 4000f * (float) Math.PI * 2f) * 2f;
                pose.translate((x1 + x2) / 2f, (y1 + y2) / 2f + bob, 0f);
                pose.scale(5f, 5f, 5f);
                g.renderItem(stack, -8, -8);
                pose.popPose();
                g.setColor(1f, 1f, 1f, 1f);
            }
        }

        if (shown != null) {
            g.drawCenteredString(font, weaponName(shown), (x1 + x2) / 2, y2 - 26, PjmGuiUtils.TEXT_PRIMARY);
            String type = TaczCompat.gunTypeById(shown.gunId());
            if (!type.isBlank()) {
                g.drawCenteredString(font, type, (x1 + x2) / 2, y2 - 14, PjmGuiUtils.TEXT_MUTED);
            }
        }
    }

    /** Запись под курсором в открытом списке, иначе выбранная в слоте. */
    @Nullable
    private KitSnapshot.WeaponView hoveredOrSelected() {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(activeSlotName());
        if (weaponListOpen && hoveredRow >= 0) {
            int index = listScroll + hoveredRow;
            if (index >= 0 && index < pool.size()) return pool.get(index);
        }
        return selected(activeSlotName());
    }

    // -------------------------------------------------------------------------
    // Правая карточка — статы и обвесы
    // -------------------------------------------------------------------------

    private void drawRightCard(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        int x = left + GUI_WIDTH - RIGHT_W + 6;
        int y = top + HEADER_H + 8;
        int w = RIGHT_W - 12;

        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null) {
            g.drawString(font, Component.translatable("gui.pjmbasemod.kit.not_configured").getString(),
                    x, y, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        g.drawString(font, ellipsize(weaponName(view), w), x, y, PjmGuiUtils.ACCENT, false);
        y += 12;

        int magazineSize = TaczCompat.magazineSize(view.gunId());
        String ammo = TaczCompat.ammoId(view.gunId());
        g.drawString(font, ammo + " · " + magazineSize, x, y, PjmGuiUtils.TEXT_MUTED, false);
        y += 14;
        PjmGuiUtils.drawAccentLine(g, x, y, w);
        y += 6;

        y = drawStat(g, x, y, w, "gui.pjmbasemod.kit.stat.magazines", String.valueOf(view.magazines()));
        List<String> modes = TaczCompat.fireModes(view.gunId());
        boolean hasFireModes = !modes.isEmpty();
        if (hasFireModes) {
            y = drawStat(g, x, y, w, "gui.pjmbasemod.kit.stat.firemode", String.join("/", modes));
        }

        y += 6;
        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.attachments").getString(),
                x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;

        // Единый источник координаты первой строки обвесов — см. attachmentRowsTop().
        // Раздельная ручная сумма здесь и в handleAttachmentRowClick разъехалась бы при
        // правке вёрстки (и уже расходится при смене hasFireModes, если считать её отдельно).
        int rowY = attachmentRowsTop(top, hasFireModes);
        for (String slot : TaczCompat.attachmentSlots(view.gunId())) {
            if (!view.attachments().containsKey(slot)) continue;
            boolean hovered = inRect(mouseX, mouseY, x, rowY, w, 14);
            if (hovered) g.fill(x, rowY, x + w, rowY + 14, PjmGuiUtils.SCREEN_ROW_HOVER);
            String label = Component.translatable("gui.pjmbasemod.kit.attach." + slot).getString();
            g.drawString(font, label, x + 2, rowY + 3, PjmGuiUtils.TEXT_DIM, false);
            String chosen = draft().attachments(activeSlotName()).get(slot);
            g.drawString(font, chosen == null ? "—" : ellipsize(shortId(chosen), w / 2),
                    x + w / 2, rowY + 3, PjmGuiUtils.TEXT_PRIMARY, false);
            rowY += 16;
        }
    }

    /**
     * Y верхней строки блока обвесов правой карточки — общий источник для {@link #drawRightCard}
     * и {@link #handleAttachmentRowClick}, чтобы отрисовка и хит-тест не разъехались при правке
     * вёрстки. Зависит от {@code hasFireModes}: строка «Режимы» рисуется, только если у ствола
     * больше одного режима огня — без этого параметра оба места разошлись бы уже сейчас на
     * пистолетах без переключателя режима.
     */
    private int attachmentRowsTop(int top, boolean hasFireModes) {
        int y = top + HEADER_H + 8; // старт карточки
        y += 12; // имя ствола
        y += 14; // патрон · магазин
        y += 6;  // accent line
        y += 12; // стата «Магазинов»
        if (hasFireModes) y += 12; // стата «Режимы» (не у всех стволов)
        y += 6;  // отступ перед заголовком
        y += 12; // заголовок «Обвесы»
        return y;
    }

    private int drawStat(GuiGraphics g, int x, int y, int w, String key, String value) {
        g.drawString(font, Component.translatable(key).getString(), x, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, value, x + w - font.width(value), y, PjmGuiUtils.TEXT_PRIMARY, false);
        return y + 12;
    }

    /** Короткое имя обвеса: путь без namespace — в узкой колонке полный id не влезает. */
    private static String shortId(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }

    // -------------------------------------------------------------------------
    // Выпадающие списки
    // -------------------------------------------------------------------------

    private int dropdownX(int left) { return left + 6; }

    private int dropdownY(int top) { return slotCardY(top, activeSlot) + SLOT_CARD_H; }

    private int dropdownW() { return 240; }

    /** Общий источник координат окна выбора обвеса — {@link #drawAttachmentList} и хит-тест
     *  {@link #handleAttachmentListClick} должны рисовать и проверять клик по одному и тому же
     *  прямоугольнику. */
    private int attachmentListX(int left) { return left + GUI_WIDTH - RIGHT_W - 180; }

    private int attachmentListY(int top) { return top + HEADER_H + 40; }

    private int attachmentListW() { return 220; }

    private void drawWeaponList(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(activeSlotName());
        int x = dropdownX(left);
        int y = dropdownY(top);
        int w = dropdownW();
        int rows = Math.min(DROPDOWN_MAX_ROWS, pool.size());
        int h = Math.max(DROPDOWN_ROW_H, rows * DROPDOWN_ROW_H);

        g.fill(x, y, x + w, y + h, PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, x, y, w, h, PjmGuiUtils.SCREEN_BORDER);

        hoveredRow = -1;
        for (int i = 0; i < rows; i++) {
            int index = listScroll + i;
            if (index >= pool.size()) break;
            KitSnapshot.WeaponView view = pool.get(index);
            int rowY = y + i * DROPDOWN_ROW_H;
            boolean hovered = inRect(mouseX, mouseY, x, rowY, w, DROPDOWN_ROW_H);
            if (hovered) hoveredRow = i;

            int bg = view.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            g.fill(x + 1, rowY + 1, x + w - 1, rowY + DROPDOWN_ROW_H - 1, bg);

            int color = view.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY;
            g.drawString(font, ellipsize(weaponName(view), w - 80), x + 6, rowY + 5, color, false);

            if (view.locked() && !view.lockReason().isBlank()) {
                String reason = Component.translatable(view.lockReason(), view.requiredRank()).getString();
                g.drawString(font, reason, x + w - 6 - font.width(reason), rowY + 5,
                        PjmGuiUtils.TEXT_MUTED, false);
            }
        }

        if (pool.size() > rows) {
            PjmGuiUtils.drawScrollbar(g, x + w - 4, y, h, pool.size(), rows, listScroll);
        }
    }

    private void drawAttachmentList(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null || attachmentListSlot == null) return;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentListSlot);
        if (list == null) return;

        int x = attachmentListX(left);
        int y = attachmentListY(top);
        int w = attachmentListW();
        // +1 строка на «без обвеса» — снять уже надетый прицел иначе нечем.
        int rows = Math.min(DROPDOWN_MAX_ROWS, list.size() + 1);
        int h = rows * DROPDOWN_ROW_H;

        g.fill(x, y, x + w, y + h, PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, x, y, w, h, PjmGuiUtils.SCREEN_BORDER);

        for (int i = 0; i < rows; i++) {
            int rowY = y + i * DROPDOWN_ROW_H;
            boolean hovered = inRect(mouseX, mouseY, x, rowY, w, DROPDOWN_ROW_H);
            if (i == 0) {
                g.fill(x + 1, rowY + 1, x + w - 1, rowY + DROPDOWN_ROW_H - 1,
                        hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
                g.drawString(font, Component.translatable("gui.pjmbasemod.kit.no_attachment").getString(),
                        x + 6, rowY + 5, PjmGuiUtils.TEXT_DIM, false);
                continue;
            }
            KitSnapshot.AttachmentView attachment = list.get(i - 1);
            int bg = attachment.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            g.fill(x + 1, rowY + 1, x + w - 1, rowY + DROPDOWN_ROW_H - 1, bg);
            int color = attachment.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY;
            String name = attachment.displayName().isBlank()
                    ? shortId(attachment.id()) : attachment.displayName();
            // Заблокированной строке нужно место под причину справа — как в списке стволов,
            // иначе игрок не поймёт, почему обвес недоступен.
            boolean showReason = attachment.locked() && !attachment.lockReason().isBlank();
            g.drawString(font, ellipsize(name, showReason ? w - 76 : w - 12), x + 6, rowY + 5, color, false);
            if (showReason) {
                String reason = Component.translatable(attachment.lockReason(), attachment.requiredRank()).getString();
                g.drawString(font, reason, x + w - 6 - font.width(reason), rowY + 5,
                        PjmGuiUtils.TEXT_MUTED, false);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Обработка кликов и прокрутки
    // -------------------------------------------------------------------------

    @Override
    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        int left = guiLeft();
        int top = guiTop();

        // Список перехватывает клик первым — он нарисован поверх всего.
        if (weaponListOpen && handleWeaponListClick(left, top, mouseX, mouseY)) return true;
        if (attachmentListSlot != null && handleAttachmentListClick(left, top, mouseX, mouseY)) return true;

        // Клик мимо открытого списка просто закрывает его.
        if (weaponListOpen || attachmentListSlot != null) {
            weaponListOpen = false;
            attachmentListSlot = null;
            return true;
        }

        if (headerCloseHit(left, top, mouseX, mouseY)) {
            onClose();
            return true;
        }

        if (snapshot().canEdit()) {
            String edit = Component.translatable("gui.pjmbasemod.kit.editor").getString();
            if (inRect(mouseX, mouseY, editorButtonX(left, edit), top + 8, font.width(edit), 14)) {
                PjmUiSounds.playClick();
                PjmNetworking.sendToServer(
                        ru.liko.pjmbasemod.common.network.packet.KitAdminActionPacket.open());
                return true;
            }
        }

        for (int i = 0; i < SLOTS.length; i++) {
            if (inRect(mouseX, mouseY, left + 6, slotCardY(top, i), RAIL_W - 12, SLOT_CARD_H)) {
                PjmUiSounds.playClick();
                if (activeSlot == i) {
                    weaponListOpen = true;
                    listScroll = 0;
                } else {
                    activeSlot = i;
                }
                return true;
            }
        }

        if (handleAttachmentRowClick(left, top, mouseX, mouseY)) return true;

        int footerRowY = footerY(top);
        if (canApply() && inRect(mouseX, mouseY, applyButtonX(left), footerRowY, 96, 20)) {
            PjmUiSounds.playClick();
            PjmNetworking.sendToServer(new KitApplyPacket(draft()));
            onClose();
            return true;
        }
        if (inRect(mouseX, mouseY, closeButtonX(left), footerRowY, 96, 20)) {
            onClose();
            return true;
        }
        return false;
    }

    private boolean handleWeaponListClick(int left, int top, int mouseX, int mouseY) {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(activeSlotName());
        int x = dropdownX(left);
        int y = dropdownY(top);
        int w = dropdownW();
        int rows = Math.min(DROPDOWN_MAX_ROWS, pool.size());
        for (int i = 0; i < rows; i++) {
            int index = listScroll + i;
            if (index >= pool.size()) break;
            if (!inRect(mouseX, mouseY, x, y + i * DROPDOWN_ROW_H, w, DROPDOWN_ROW_H)) continue;
            KitSnapshot.WeaponView view = pool.get(index);
            if (view.locked()) {
                PjmUiSounds.playDenied();
                return true;
            }
            PjmUiSounds.playClick();
            // Смена ствола сбрасывает обвесы слота: обвесы старого на новом бессмысленны.
            ClientKitState.setDraft(draft().withWeapon(activeSlotName(), view.id()));
            weaponListOpen = false;
            return true;
        }
        return false;
    }

    private boolean handleAttachmentListClick(int left, int top, int mouseX, int mouseY) {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null || attachmentListSlot == null) return false;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentListSlot);
        if (list == null) return false;

        int x = attachmentListX(left);
        int y = attachmentListY(top);
        int w = attachmentListW();
        int rows = Math.min(DROPDOWN_MAX_ROWS, list.size() + 1);
        for (int i = 0; i < rows; i++) {
            if (!inRect(mouseX, mouseY, x, y + i * DROPDOWN_ROW_H, w, DROPDOWN_ROW_H)) continue;
            if (i == 0) {
                PjmUiSounds.playClick();
                ClientKitState.setDraft(draft().withAttachment(activeSlotName(), attachmentListSlot, null));
            } else {
                KitSnapshot.AttachmentView attachment = list.get(i - 1);
                if (attachment.locked()) {
                    PjmUiSounds.playDenied();
                    return true;
                }
                PjmUiSounds.playClick();
                ClientKitState.setDraft(
                        draft().withAttachment(activeSlotName(), attachmentListSlot, attachment.id()));
            }
            attachmentListSlot = null;
            return true;
        }
        return false;
    }

    /** Клик по строке слота обвеса в правой карточке открывает его список. */
    private boolean handleAttachmentRowClick(int left, int top, int mouseX, int mouseY) {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null) return false;
        int x = left + GUI_WIDTH - RIGHT_W + 6;
        int w = RIGHT_W - 12;
        boolean hasFireModes = !TaczCompat.fireModes(view.gunId()).isEmpty();
        int y = attachmentRowsTop(top, hasFireModes);
        for (String slot : TaczCompat.attachmentSlots(view.gunId())) {
            if (!view.attachments().containsKey(slot)) continue;
            if (inRect(mouseX, mouseY, x, y, w, 14)) {
                PjmUiSounds.playClick();
                attachmentListSlot = slot;
                return true;
            }
            y += 16;
        }
        return false;
    }

    @Override
    protected boolean mouseScrolledScaled(int mouseX, int mouseY, double deltaX, double deltaY) {
        if (!weaponListOpen) return false;
        int size = snapshot().pool(activeSlotName()).size();
        int max = Math.max(0, size - DROPDOWN_MAX_ROWS);
        listScroll = Mth.clamp(listScroll - (int) Math.signum(deltaY), 0, max);
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
