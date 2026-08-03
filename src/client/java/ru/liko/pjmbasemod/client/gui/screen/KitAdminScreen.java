package ru.liko.pjmbasemod.client.gui.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.kit.KitAdminSnapshot;
import ru.liko.pjmbasemod.common.kit.KitWeapon;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KitAdminActionPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Редактор китов: слева роли, по центру пул слота и карточка выбранной записи,
 * справа белый список обвесов. Кнопки «Сохранить» нет — каждое действие уходит пакетом,
 * сервер пишет {@code kits.json} и присылает свежий снапшот.
 *
 * <p><b>Единый источник координат.</b> Экран не считает геометрию дважды: интерактивные
 * зоны регистрируются прямо в момент отрисовки ({@link #hit}, {@link #wheel}), а обработчики
 * ввода только перебирают уже зарегистрированные прямоугольники. Разъехаться отрисовке
 * и хит-тесту в такой схеме физически негде — они буквально одна и та же строка кода.</p>
 */
public final class KitAdminScreen extends PjmBaseScreen {

    private static final int GUI_WIDTH = 560;
    private static final int GUI_HEIGHT = 320;
    private static final int HEADER_H = 34;
    private static final int RAIL_W = 128;
    private static final int RIGHT_W = 200;

    /** Высота строки списка записей и строки поля карточки. */
    private static final int ROW_H = 16;
    /** Высота самого контрола внутри строки (рамка поля, кнопка). */
    private static final int FIELD_H = 14;
    /** Ширина колонки подписей в карточке записи. */
    private static final int LABEL_W = 68;
    /** Сколько записей пула видно без прокрутки. */
    private static final int WEAPON_ROWS = 4;
    private static final int DROP_ROW_H = 14;
    private static final int DROP_MAX_ROWS = 8;
    private static final int ATTACH_ROW_H = 14;
    private static final int ROLE_ROW_H = 18;

    private static final String[] SLOTS = { "primary", "sidearm" };

    /** Что редактирует открытая выпадашка. */
    private enum DropKind { GUN, RANK, FIREMODE, ATTACH_RANK }

    /** Присланное сервером состояние. Статическое — снапшот приходит и до создания экрана. */
    private static KitAdminSnapshot state = KitAdminSnapshot.empty();

    /** Экран не открыт — открыть; открыт — обновить данными. Кнопки «Сохранить» нет. */
    public static void openOrUpdate(KitAdminSnapshot snapshot) {
        state = snapshot == null ? KitAdminSnapshot.empty() : snapshot;
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.screen instanceof KitAdminScreen)) {
            minecraft.setScreen(new KitAdminScreen());
        }
    }

    /** Зона клика, зарегистрированная отрисовкой. */
    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(int mx, int my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    /** Зона прокрутки; в действие уходит направление колеса (+1 вверх). */
    private record Wheel(int x, int y, int w, int h, IntConsumer action) {
        boolean contains(int mx, int my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private final List<Hit> hits = new ArrayList<>();
    private final List<Hit> overlayHits = new ArrayList<>();
    private final List<Wheel> wheels = new ArrayList<>();
    /** Идёт отрисовка выпадашки — зоны уходят в {@link #overlayHits}. */
    private boolean drawingDropdown;
    /** Зона крестика: по ней правка полей отбрасывается, а не отправляется. */
    @Nullable private Hit closeHit;

    private int weaponScroll;
    private int attachScroll;
    /** Выбор прошлого кадра — по нему сбрасывается прокрутка обвесов при смене записи. */
    private String renderedSelection = "";

    @Nullable private DropKind dropKind;
    @Nullable private String dropAttachmentId;
    private int dropX, dropY, dropW;
    private int dropScroll;

    private EditBox idBox;
    private EditBox nameBox;
    private EditBox filterBox;

    public KitAdminScreen() {
        super(Component.translatable("gui.pjmbasemod.kit.admin.title"), GUI_WIDTH, GUI_HEIGHT);
    }

    @Override
    protected void init() {
        super.init();
        String prevFilter = filterBox == null ? "" : filterBox.getValue();
        idBox = smallBox(120, 64);
        nameBox = smallBox(120, 64);
        filterBox = smallBox(160, 64);
        filterBox.setValue(prevFilter);
        filterBox.setVisible(dropKind == DropKind.GUN);
        addWidget(idBox);
        addWidget(nameBox);
        addWidget(filterBox);
    }

    private EditBox smallBox(int width, int maxLength) {
        EditBox box = new EditBox(this.font, 0, 0, width, FIELD_H, Component.empty());
        box.setMaxLength(maxLength);
        box.setBordered(false);
        box.setTextColor(PjmGuiUtils.TEXT_PRIMARY);
        return box;
    }

    // -------------------------------------------------------------------------
    // Состояние
    // -------------------------------------------------------------------------

    /** Открытый слот берётся у сервера: от него зависит, для какой записи присланы кандидаты. */
    private String slotName() {
        return state.slot().isBlank() ? SLOTS[0] : state.slot();
    }

    private List<KitAdminSnapshot.WeaponRow> pool() {
        return state.pool(slotName());
    }

    /**
     * Выбранная запись. Своего правила выбора у клиента нет — id приходит в снимке, потому что
     * именно для этой записи сервер собрал кандидатов обвесов.
     */
    @Nullable
    private KitAdminSnapshot.WeaponRow selectedRow() {
        for (KitAdminSnapshot.WeaponRow row : pool()) {
            if (row.id().equals(state.selectedId())) return row;
        }
        return null;
    }

    private void send(KitAdminActionPacket packet) {
        PjmUiSounds.playClick();
        post(packet);
    }

    /**
     * Единственная точка отправки: здесь в пакет штампуется текущий выбор админа. Кнопки
     * {@code ↑}/{@code ↓}/{@code ✕} нацелены на свою строку списка, и без отдельного поля
     * сервер принял бы цель действия за новый выбор.
     */
    private void post(KitAdminActionPacket packet) {
        PjmNetworking.sendToServer(packet.withSelection(state.selectedId()));
    }

    // -------------------------------------------------------------------------
    // Регистрация зон — единственный источник координат
    // -------------------------------------------------------------------------

    /** Зоны, нарисованные выпадашкой, копятся отдельно — они перехватывают клик первыми. */
    private Hit hit(int x, int y, int w, int h, Runnable action) {
        Hit created = new Hit(x, y, w, h, action);
        (drawingDropdown ? overlayHits : hits).add(created);
        return created;
    }

    private void wheel(int x, int y, int w, int h, IntConsumer action) {
        wheels.add(new Wheel(x, y, w, h, action));
    }

    private static boolean inRect(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // -------------------------------------------------------------------------
    // Рендер
    // -------------------------------------------------------------------------

    @Override
    protected void renderScaled(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        hits.clear();
        overlayHits.clear();
        wheels.clear();

        // Сервер сменил выбранную запись — список её обвесов другой, старая прокрутка бессмысленна.
        if (!renderedSelection.equals(state.selectedId())) {
            renderedSelection = state.selectedId();
            attachScroll = 0;
        }

        int left = guiLeft();
        int top = guiTop();

        g.fill(0, 0, vWidth(), vHeight(), PjmGuiUtils.SCREEN_SCRIM);
        PjmGuiUtils.drawScreenPanel(g, left, top, GUI_WIDTH, GUI_HEIGHT, RAIL_W, HEADER_H);

        drawHeader(g, left, top, mouseX, mouseY);
        drawRail(g, left, top, mouseX, mouseY);
        drawCenter(g, left, top, mouseX, mouseY);
        drawAttachments(g, left, top, mouseX, mouseY);

        if (dropKind != null) {
            drawingDropdown = true;
            drawDropdown(g, top, mouseX, mouseY);
            drawingDropdown = false;
        }
    }

    private void drawHeader(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        String title = Component.translatable("gui.pjmbasemod.kit.admin.title").getString();
        g.drawCenteredString(font, title, left + GUI_WIDTH / 2, top + 12, PjmGuiUtils.TEXT_PRIMARY);

        String role = state.roleId().isBlank() ? "—" : roleName(state.roleId());
        g.drawString(font, role.toUpperCase(Locale.ROOT), left + 10, top + 12, PjmGuiUtils.ACCENT, false);

        boolean hovered = inRect(mouseX, mouseY, left + GUI_WIDTH - 28, top, 28, HEADER_H);
        g.drawString(font, "X", left + GUI_WIDTH - 18, top + 12,
                hovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM, false);
        closeHit = hit(left + GUI_WIDTH - 28, top, 28, HEADER_H, this::onClose);
    }

    private String roleName(String roleId) {
        return Component.translatable("role.pjmbasemod." + roleId).getString();
    }

    private void drawRail(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        int x = left + 6;
        int w = RAIL_W - 12;
        int y = top + HEADER_H + 8;
        for (String roleId : state.roles()) {
            boolean active = roleId.equals(state.roleId());
            boolean hovered = inRect(mouseX, mouseY, x, y, w, ROLE_ROW_H);
            g.fill(x, y, x + w, y + ROLE_ROW_H, active ? PjmGuiUtils.SCREEN_SELECT
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW));
            if (active) PjmGuiUtils.drawAccentLine(g, x, y, 2);
            g.drawString(font, PjmGuiUtils.ellipsize(font, roleName(roleId), w - 12), x + 8, y + 5,
                    active ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_DIM, false);

            String target = roleId;
            hit(x, y, w, ROLE_ROW_H, () -> {
                if (target.equals(state.roleId())) return;
                weaponScroll = 0;
                send(KitAdminActionPacket.selectRole(target, slotName()));
            });
            y += ROLE_ROW_H + 4;
        }
    }

    // -------------------------------------------------------------------------
    // Центральная колонка: переключатель слота, пул, карточка записи
    // -------------------------------------------------------------------------

    private void drawCenter(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        int x = left + RAIL_W + 6;
        int w = GUI_WIDTH - RAIL_W - RIGHT_W - 12;
        int y = top + HEADER_H + 8;

        // Переключатель «Основное / Пистолет».
        int tabW = (w - 4) / 2;
        for (int i = 0; i < SLOTS.length; i++) {
            int tx = x + i * (tabW + 4);
            String slot = SLOTS[i];
            boolean active = slot.equals(slotName());
            boolean hovered = inRect(mouseX, mouseY, tx, y, tabW, FIELD_H);
            g.fill(tx, y, tx + tabW, y + FIELD_H, active ? PjmGuiUtils.SCREEN_SELECT
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW));
            g.drawCenteredString(font,
                    Component.translatable("gui.pjmbasemod.kit.slot." + slot).getString(),
                    tx + tabW / 2, y + 3, active ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_DIM);
            // Смена слота — запрос к серверу: кандидаты обвесов приходят только для выбранной записи.
            hit(tx, y, tabW, FIELD_H, () -> {
                if (active) return;
                weaponScroll = 0;
                send(KitAdminActionPacket.selectWeapon(state.roleId(), slot, ""));
            });
        }
        y += FIELD_H + 6;

        y = drawPool(g, x, y, w, mouseX, mouseY);
        drawCard(g, x, y, w, mouseX, mouseY);
    }

    /** Список записей пула с кнопками порядка и удаления. Возвращает Y под собой. */
    private int drawPool(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        List<KitAdminSnapshot.WeaponRow> pool = pool();
        int listH = WEAPON_ROWS * ROW_H;
        int maxScroll = Math.max(0, pool.size() - WEAPON_ROWS);
        weaponScroll = Mth.clamp(weaponScroll, 0, maxScroll);

        g.fill(x, y, x + w, y + listH, PjmGuiUtils.SCREEN_ROW_LOCKED);
        KitAdminSnapshot.WeaponRow selected = selectedRow();

        for (int i = 0; i < WEAPON_ROWS; i++) {
            int index = weaponScroll + i;
            if (index >= pool.size()) break;
            KitAdminSnapshot.WeaponRow row = pool.get(index);
            int ry = y + i * ROW_H;
            boolean active = selected != null && selected.id().equals(row.id());
            boolean hovered = inRect(mouseX, mouseY, x, ry, w, ROW_H);
            g.fill(x, ry, x + w, ry + ROW_H - 1, active ? PjmGuiUtils.SCREEN_SELECT
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW));

            String label = row.id() + "  §7" + shortId(row.gunId());
            g.drawString(font, PjmGuiUtils.ellipsize(font, label, w - 52), x + 4, ry + 4,
                    PjmGuiUtils.TEXT_PRIMARY, false);

            String rowId = row.id();
            hit(x, ry, w - 48, ROW_H,
                    () -> send(KitAdminActionPacket.selectWeapon(state.roleId(), slotName(), rowId)));
            iconButton(g, x + w - 48, ry + 1, "↑", mouseX, mouseY,
                    () -> send(KitAdminActionPacket.moveWeapon(state.roleId(), slotName(), rowId, -1)));
            iconButton(g, x + w - 32, ry + 1, "↓", mouseX, mouseY,
                    () -> send(KitAdminActionPacket.moveWeapon(state.roleId(), slotName(), rowId, 1)));
            iconButton(g, x + w - 16, ry + 1, "✕", mouseX, mouseY,
                    () -> send(KitAdminActionPacket.removeWeapon(state.roleId(), slotName(), rowId)));
        }

        if (pool.isEmpty()) {
            g.drawCenteredString(font,
                    Component.translatable("gui.pjmbasemod.kit.admin.empty_pool").getString(),
                    x + w / 2, y + listH / 2 - 4, PjmGuiUtils.TEXT_MUTED);
        }
        PjmGuiUtils.drawScrollbar(g, x + w - 3, y, listH, pool.size(), WEAPON_ROWS, weaponScroll);
        int limit = maxScroll;
        wheel(x, y, w, listH, dir -> weaponScroll = Mth.clamp(weaponScroll - dir, 0, limit));
        y += listH + 4;

        // Кнопка «Добавить».
        boolean addHovered = inRect(mouseX, mouseY, x, y, w, FIELD_H);
        g.fill(x, y, x + w, y + FIELD_H, addHovered ? PjmGuiUtils.BTN_GREEN_HOVER : PjmGuiUtils.BTN_GREEN);
        g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.admin.add").getString(),
                x + w / 2, y + 3, PjmGuiUtils.TEXT_PRIMARY);
        hit(x, y, w, FIELD_H, () -> send(KitAdminActionPacket.addWeapon(state.roleId(), slotName())));
        return y + FIELD_H + 8;
    }

    private void iconButton(GuiGraphics g, int x, int y, String glyph, int mouseX, int mouseY, Runnable action) {
        boolean hovered = inRect(mouseX, mouseY, x, y, 14, 14);
        g.fill(x, y, x + 14, y + 14, hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW_LOCKED);
        g.drawCenteredString(font, glyph, x + 7, y + 3, hovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
        hit(x, y, 14, 14, action);
    }

    /** Карточка выбранной записи: поля без ручного ввода там, где есть справочник. */
    private void drawCard(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        PjmGuiUtils.drawAccentLine(g, x, y, w);
        y += 5;

        KitAdminSnapshot.WeaponRow row = selectedRow();
        if (row == null) {
            // Полей нет — виджеты ввода не должны ловить клики по своим прошлым координатам.
            idBox.setVisible(false);
            nameBox.setVisible(false);
            g.drawString(font, Component.translatable("gui.pjmbasemod.kit.not_configured").getString(),
                    x, y + 4, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        // Заголовок карточки: id записи слева, «Из руки» справа.
        g.drawString(font, PjmGuiUtils.ellipsize(font, row.id(), w - 60), x, y + 3,
                PjmGuiUtils.ACCENT, false);
        String hand = Component.translatable("gui.pjmbasemod.kit.admin.from_hand").getString();
        int handW = font.width(hand) + 10;
        boolean handHovered = inRect(mouseX, mouseY, x + w - handW, y, handW, FIELD_H);
        g.fill(x + w - handW, y, x + w, y + FIELD_H,
                handHovered ? PjmGuiUtils.BTN_AMBER_HOVER : PjmGuiUtils.BTN_AMBER);
        g.drawCenteredString(font, hand, x + w - handW / 2, y + 3, PjmGuiUtils.TEXT_PRIMARY);
        String rowId = row.id();
        hit(x + w - handW, y, handW, FIELD_H,
                () -> send(KitAdminActionPacket.captureFromHand(state.roleId(), slotName(), rowId)));
        y += 20;

        int cx = x + LABEL_W;
        int cw = w - LABEL_W;

        // id и название — свободный ввод, шлётся при потере фокуса и по Enter.
        label(g, x, y, "gui.pjmbasemod.kit.admin.field.id");
        editBox(g, idBox, cx, y, cw, mouseX, mouseY, row.id());
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.name");
        editBox(g, nameBox, cx, y, cw, mouseX, mouseY, row.displayName());
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.gun");
        dropdownButton(g, cx, y, cw, shortId(row.gunId()), mouseX, mouseY, DropKind.GUN, null);
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.rank");
        dropdownButton(g, cx, y, cw, rankLabel(row.minRank()), mouseX, mouseY, DropKind.RANK, null);
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.firemode");
        dropdownButton(g, cx, y, cw, fireModeLabel(row.fireMode()), mouseX, mouseY, DropKind.FIREMODE, null);
        y += ROW_H;

        // Магазины — только кнопками, чтобы не проверять ввод числа.
        label(g, x, y, "gui.pjmbasemod.kit.admin.field.magazines");
        int magazines = row.magazines();
        iconButton(g, cx, y, "−", mouseX, mouseY, () -> setMagazines(rowId, magazines - 1));
        g.drawCenteredString(font, String.valueOf(magazines), cx + 30, y + 3, PjmGuiUtils.TEXT_PRIMARY);
        iconButton(g, cx + 46, y, "+", mouseX, mouseY, () -> setMagazines(rowId, magazines + 1));
        y += ROW_H + 4;

        // Фракции — чекбоксы-чипы; пустой список означает «всем».
        String teamsLabel = Component.translatable("gui.pjmbasemod.kit.admin.field.teams").getString();
        g.drawString(font, teamsLabel, x, y, PjmGuiUtils.TEXT_LABEL, false);
        if (row.allowedTeams().isEmpty()) {
            String all = Component.translatable("gui.pjmbasemod.kit.admin.teams_all").getString();
            g.drawString(font, all, x + font.width(teamsLabel) + 6, y, PjmGuiUtils.TEXT_MUTED, false);
        }
        y += 11;

        int chipX = x;
        for (String teamId : state.allTeamIds()) {
            int chipW = font.width(teamId) + 12;
            if (chipX + chipW > x + w) {
                chipX = x;
                y += 14;
            }
            boolean on = row.allowedTeams().contains(teamId);
            boolean hovered = inRect(mouseX, mouseY, chipX, y, chipW, 12);
            g.fill(chipX, y, chipX + chipW, y + 12, on ? PjmGuiUtils.SCREEN_SELECT
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW));
            g.drawString(font, teamId, chipX + 6, y + 2,
                    on ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED, false);
            String target = teamId;
            hit(chipX, y, chipW, 12, () -> send(KitAdminActionPacket.setField(
                    state.roleId(), slotName(), rowId, "teams", target)));
            chipX += chipW + 4;
        }
    }

    private void setMagazines(String weaponId, int value) {
        int clamped = Mth.clamp(value, 0, KitWeapon.MAX_MAGAZINES);
        send(KitAdminActionPacket.setField(state.roleId(), slotName(), weaponId,
                "magazines", String.valueOf(clamped)));
    }

    private void label(GuiGraphics g, int x, int y, String key) {
        g.drawString(font, Component.translatable(key).getString(), x, y + 3, PjmGuiUtils.TEXT_LABEL, false);
    }

    /**
     * Поле свободного ввода. Пока в фокусе — текст принадлежит админу, иначе зеркалит серверное
     * значение: так правка не «залипает» после ответа сервера и не требует ручной синхронизации.
     */
    private void editBox(GuiGraphics g, EditBox box, int x, int y, int w, int mouseX, int mouseY, String value) {
        if (!box.isFocused()) box.setValue(value);
        box.setVisible(true);
        g.fill(x, y, x + w, y + FIELD_H, PjmGuiUtils.SCREEN_ROW);
        PjmGuiUtils.drawBorder(g, x, y, w, FIELD_H, box.isFocused()
                ? PjmGuiUtils.ACCENT_DIM : PjmGuiUtils.SCREEN_BORDER);
        box.setX(x + 4);
        box.setY(y + 3);
        box.setWidth(w - 8);
        box.render(g, mouseX, mouseY, 0);
    }

    /**
     * Кнопка-выпадашка. Якорь списка берётся у того же прямоугольника, который нарисован
     * и зарегистрирован как зона клика, — второй раз координаты нигде не считаются.
     */
    private void dropdownButton(GuiGraphics g, int x, int y, int w, String value,
                                int mouseX, int mouseY, DropKind kind, @Nullable String attachmentId) {
        boolean hovered = inRect(mouseX, mouseY, x, y, w, FIELD_H);
        g.fill(x, y, x + w, y + FIELD_H, hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
        PjmGuiUtils.drawBorder(g, x, y, w, FIELD_H, PjmGuiUtils.SCREEN_BORDER);
        g.drawString(font, PjmGuiUtils.ellipsize(font, value, w - 14), x + 4, y + 3,
                PjmGuiUtils.TEXT_PRIMARY, false);
        g.drawString(font, "▾", x + w - 9, y + 3, PjmGuiUtils.TEXT_DIM, false);
        hit(x, y, w, FIELD_H, () -> openDrop(kind, attachmentId, x, y + FIELD_H, Math.max(w, 130)));
    }

    // -------------------------------------------------------------------------
    // Правая колонка — белый список обвесов
    // -------------------------------------------------------------------------

    /** Строка правой колонки: заголовок слота ({@code row == null}) либо кандидат. */
    private record AttachLine(String slot, @Nullable KitAdminSnapshot.AttachmentRow row) {}

    private void drawAttachments(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        int x = left + GUI_WIDTH - RIGHT_W + 6;
        int w = RIGHT_W - 12;
        int y = top + HEADER_H + 8;

        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.attachments").getString(),
                x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;

        KitAdminSnapshot.WeaponRow weapon = selectedRow();
        List<AttachLine> lines = new ArrayList<>();
        if (weapon != null) {
            weapon.attachments().forEach((slot, candidates) -> {
                lines.add(new AttachLine(slot, null));
                for (KitAdminSnapshot.AttachmentRow candidate : candidates) {
                    lines.add(new AttachLine(slot, candidate));
                }
            });
        }

        int listH = top + GUI_HEIGHT - 8 - y;
        int visible = listH / ATTACH_ROW_H;
        int maxScroll = Math.max(0, lines.size() - visible);
        attachScroll = Mth.clamp(attachScroll, 0, maxScroll);

        for (int i = 0; i < visible; i++) {
            int index = attachScroll + i;
            if (index >= lines.size()) break;
            AttachLine line = lines.get(index);
            int ry = y + i * ATTACH_ROW_H;
            if (line.row() == null) {
                g.drawString(font, slotLabel(line.slot()).toUpperCase(Locale.ROOT), x, ry + 3,
                        PjmGuiUtils.ACCENT, false);
                continue;
            }
            drawAttachmentRow(g, x, ry, w, line, weapon, mouseX, mouseY);
        }

        PjmGuiUtils.drawScrollbar(g, x + w - 3, y, listH, lines.size(), visible, attachScroll);
        int limit = maxScroll;
        wheel(x, y, w, listH, dir -> attachScroll = Mth.clamp(attachScroll - dir, 0, limit));
    }

    private void drawAttachmentRow(GuiGraphics g, int x, int y, int w, AttachLine line,
                                   KitAdminSnapshot.WeaponRow weapon, int mouseX, int mouseY) {
        KitAdminSnapshot.AttachmentRow attachment = line.row();
        boolean hovered = inRect(mouseX, mouseY, x, y, w, ATTACH_ROW_H);
        if (hovered) g.fill(x, y, x + w, y + ATTACH_ROW_H - 1, PjmGuiUtils.SCREEN_ROW_HOVER);

        // Чекбокс белого списка.
        g.fill(x + 2, y + 2, x + 11, y + 11, attachment.allowed()
                ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW);
        PjmGuiUtils.drawBorder(g, x + 2, y + 2, 9, 9, PjmGuiUtils.SCREEN_BORDER);
        if (attachment.allowed()) {
            g.drawString(font, "✔", x + 3, y + 3, PjmGuiUtils.ACCENT, false);
        }

        // Звание нужно только разрешённому обвесу — иначе колонка вводит в заблуждение.
        int rankW = attachment.allowed() ? 56 : 0;
        g.drawString(font, PjmGuiUtils.ellipsize(font, shortId(attachment.id()), w - 16 - rankW),
                x + 14, y + 3, attachment.allowed() ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED, false);

        String weaponId = weapon.id();
        String slot = line.slot();
        String attachmentId = attachment.id();
        hit(x, y, w - rankW, ATTACH_ROW_H, () -> send(KitAdminActionPacket.toggleAttachment(
                state.roleId(), slotName(), weaponId, slot, attachmentId)));

        if (attachment.allowed()) {
            dropdownButton(g, x + w - rankW, y, rankW, rankLabel(attachment.minRank()),
                    mouseX, mouseY, DropKind.ATTACH_RANK, attachmentId);
        }
    }

    private String slotLabel(String slot) {
        String key = "gui.pjmbasemod.kit.attach." + slot;
        String text = Component.translatable(key).getString();
        return text.equals(key) ? slot : text;
    }

    // -------------------------------------------------------------------------
    // Выпадашка
    // -------------------------------------------------------------------------

    private void openDrop(DropKind kind, @Nullable String attachmentId, int x, int y, int w) {
        PjmUiSounds.playClick();
        dropKind = kind;
        dropAttachmentId = attachmentId;
        dropX = x;
        dropY = y;
        dropW = w;
        dropScroll = 0;
        filterBox.setValue("");
        filterBox.setVisible(kind == DropKind.GUN);
        if (kind == DropKind.GUN) setFocused(filterBox);
    }

    private void closeDrop() {
        dropKind = null;
        dropAttachmentId = null;
        filterBox.setVisible(false);
        setFocused(null);
    }

    private List<String> dropOptions() {
        KitAdminSnapshot.WeaponRow row = selectedRow();
        return switch (dropKind) {
            case GUN -> {
                String filter = filterBox.getValue().trim().toLowerCase(Locale.ROOT);
                if (filter.isEmpty()) yield state.allGunIds();
                List<String> filtered = new ArrayList<>();
                for (String gunId : state.allGunIds()) {
                    if (gunId.toLowerCase(Locale.ROOT).contains(filter)) filtered.add(gunId);
                }
                yield filtered;
            }
            // Пустая строка первой — «без ограничения» / «по умолчанию»: снять уже
            // выставленное значение иначе нечем.
            case RANK, ATTACH_RANK -> withBlankFirst(state.allRankIds());
            case FIREMODE -> withBlankFirst(row == null ? List.of() : TaczCompat.fireModes(row.gunId()));
        };
    }

    private static List<String> withBlankFirst(List<String> values) {
        List<String> result = new ArrayList<>(values.size() + 1);
        result.add("");
        result.addAll(values);
        return result;
    }

    /** Пустое звание в записи означает «без ограничения» — так и показываем. */
    private String rankLabel(String rankId) {
        return rankId.isBlank()
                ? Component.translatable("gui.pjmbasemod.kit.admin.no_rank_limit").getString()
                : rankId;
    }

    /** Пустой режим огня — дефолт ствола. */
    private String fireModeLabel(String fireMode) {
        return fireMode.isBlank()
                ? Component.translatable("gui.pjmbasemod.kit.admin.default").getString()
                : fireMode;
    }

    private String optionLabel(String option) {
        if (dropKind == DropKind.GUN) return shortId(option);
        if (dropKind == DropKind.FIREMODE) return fireModeLabel(option);
        return rankLabel(option);
    }

    private void drawDropdown(GuiGraphics g, int top, int mouseX, int mouseY) {
        List<String> options = dropOptions();
        boolean filtered = dropKind == DropKind.GUN;
        // Строка фильтра выше строки списка: иначе прямоугольник EditBox залезал бы
        // на первый вариант и перехватывал клик по нему.
        int filterH = filtered ? DROP_ROW_H + 4 : 0;
        int visible = Math.min(DROP_MAX_ROWS, Math.max(1, options.size()));
        int h = visible * DROP_ROW_H + filterH;
        int x = dropX;
        // Список не должен уезжать за нижнюю кромку панели.
        int y = Math.min(dropY, top + GUI_HEIGHT - h - 2);
        int w = dropW;

        g.fill(x, y, x + w, y + h, PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, x, y, w, h, PjmGuiUtils.ACCENT_DIM);

        int rowsTop = y + filterH;
        if (filtered) {
            g.fill(x + 1, y + 1, x + w - 1, y + filterH - 1, PjmGuiUtils.SCREEN_ROW);
            filterBox.setX(x + 4);
            filterBox.setY(y + 4);
            filterBox.setWidth(w - 8);
            filterBox.render(g, mouseX, mouseY, 0);
            if (filterBox.getValue().isEmpty() && !filterBox.isFocused()) {
                g.drawString(font, Component.translatable("gui.pjmbasemod.kit.admin.filter").getString(),
                        x + 4, y + 4, PjmGuiUtils.TEXT_MUTED, false);
            }
        }

        int maxScroll = Math.max(0, options.size() - visible);
        dropScroll = Mth.clamp(dropScroll, 0, maxScroll);
        for (int i = 0; i < visible; i++) {
            int index = dropScroll + i;
            if (index >= options.size()) break;
            String option = options.get(index);
            int ry = rowsTop + i * DROP_ROW_H;
            boolean hovered = inRect(mouseX, mouseY, x, ry, w, DROP_ROW_H);
            g.fill(x + 1, ry, x + w - 1, ry + DROP_ROW_H - 1,
                    hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            g.drawString(font, PjmGuiUtils.ellipsize(font, optionLabel(option), w - 10), x + 4, ry + 3,
                    PjmGuiUtils.TEXT_PRIMARY, false);
            hit(x, ry, w, DROP_ROW_H, () -> applyDropdown(option));
        }

        PjmGuiUtils.drawScrollbar(g, x + w - 4, rowsTop, visible * DROP_ROW_H,
                options.size(), visible, dropScroll);
        int limit = maxScroll;
        wheel(x, y, w, h, dir -> dropScroll = Mth.clamp(dropScroll - dir, 0, limit));
    }

    private void applyDropdown(String option) {
        KitAdminSnapshot.WeaponRow row = selectedRow();
        if (row == null || dropKind == null) {
            closeDrop();
            return;
        }
        String roleId = state.roleId();
        String slot = slotName();
        switch (dropKind) {
            case GUN -> send(KitAdminActionPacket.setField(roleId, slot, row.id(), "gunId", option));
            case RANK -> send(KitAdminActionPacket.setField(roleId, slot, row.id(), "minRank", option));
            case FIREMODE -> send(KitAdminActionPacket.setField(roleId, slot, row.id(), "fireMode", option));
            case ATTACH_RANK -> send(KitAdminActionPacket.setAttachmentRank(roleId, slot, row.id(),
                    dropAttachmentId == null ? "" : dropAttachmentId, option));
        }
        closeDrop();
    }

    // -------------------------------------------------------------------------
    // Ввод
    // -------------------------------------------------------------------------

    @Override
    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        if (dropKind != null) {
            // Клик по строке фильтра отдаём виджету — иначе список закрывался бы при попытке набрать текст.
            if (dropKind == DropKind.GUN && filterBox.isMouseOver(mouseX, mouseY)) {
                return super.mouseClickedScaled(mouseX, mouseY, button);
            }
            for (Hit hit : overlayHits) {
                if (hit.contains(mouseX, mouseY)) {
                    hit.action().run();
                    return true;
                }
            }
            closeDrop();
            return true;
        }

        for (Hit hit : hits) {
            if (!hit.contains(mouseX, mouseY)) continue;
            // Закрытие — отказ от правки: коммит здесь заставил бы сервер прислать снапшот,
            // а тот заново открыл бы только что закрытый редактор.
            if (hit == closeHit) setFocused(null); else commitBoxes();
            hit.action().run();
            return true;
        }
        // Правка уходит до передачи клика виджетам — иначе переход фокуса в соседнее поле
        // молча терял бы набранное.
        commitBoxes();
        return super.mouseClickedScaled(mouseX, mouseY, button);
    }

    @Override
    protected boolean mouseScrolledScaled(int mouseX, int mouseY, double deltaX, double deltaY) {
        int dir = (int) Math.signum(deltaY);
        if (dir == 0) return false;
        // С конца: зона, нарисованная позже, лежит выше — открытая выпадашка перебивает список под ней.
        for (int i = wheels.size() - 1; i >= 0; i--) {
            Wheel zone = wheels.get(i);
            if (zone.contains(mouseX, mouseY)) {
                zone.action().accept(dir);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean editing = idBox.isFocused() || nameBox.isFocused() || filterBox.isFocused();
        if (keyCode == 257 || keyCode == 335) { // Enter / NumpadEnter
            if (editing) {
                commitBoxes();
                return true;
            }
        }
        if (keyCode == 256) { // ESC
            if (dropKind != null) {
                closeDrop();
                return true;
            }
            if (editing) {
                commitBoxes();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /**
     * Отправляет правки полей ввода и снимает фокус. Шлёт только то, что отличается от
     * серверного значения: незанятое поле зеркалит запись, поэтому лишних пакетов не будет.
     * Название уходит раньше id — переименование меняет ключ, по которому сервер ищет запись.
     * Выбор после переименования не двигаем: занятый id сервер отклонит, а при успехе новый
     * {@code selectedId} придёт в ответном снимке.
     */
    private void commitBoxes() {
        KitAdminSnapshot.WeaponRow row = selectedRow();
        if (row != null) {
            String name = nameBox.getValue().trim();
            if (!name.equals(row.displayName())) {
                post(KitAdminActionPacket.setField(
                        state.roleId(), slotName(), row.id(), "displayName", name));
            }
            String id = idBox.getValue().trim().toLowerCase(Locale.ROOT);
            if (!id.isBlank() && !id.equals(row.id())) {
                post(KitAdminActionPacket.setField(
                        state.roleId(), slotName(), row.id(), "id", id));
            }
        }
        setFocused(null);
    }

    /** Короткое имя: путь без namespace — полный id в узкие колонки не влезает. */
    private static String shortId(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
