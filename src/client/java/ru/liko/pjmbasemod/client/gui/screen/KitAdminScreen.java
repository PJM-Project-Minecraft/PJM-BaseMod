package ru.liko.pjmbasemod.client.gui.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.compat.CuriosPreviewCompat;
import ru.liko.pjmbasemod.client.compat.TaczClientCompat;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.kit.KitAdminSnapshot;
import ru.liko.pjmbasemod.common.kit.KitManager;
import ru.liko.pjmbasemod.common.kit.KitPermission;
import ru.liko.pjmbasemod.common.kit.KitWeapon;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KitAdminActionPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * Редактор китов: слева роли, по центру переключатель слота, пул и карточка выбранной записи,
 * справа предпросмотр редактируемого предмета и (у оружия) белый список обвесов.
 * Кнопки «Сохранить» нет — каждое действие уходит пакетом, сервер пишет {@code kits.json}
 * и присылает свежий снапшот.
 *
 * <p>Слоты бывают трёх видов: оружие ({@code primary}/{@code sidearm}), выбираемое
 * снаряжение (броня/curios) и обязательные предметы класса. Вид слота решает,
 * какой пул рисуется и какие поля есть у карточки.</p>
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
    /** Высота предпросмотра предмета в правой колонке. */
    private static final int PREVIEW_H = 64;
    /** Градусов поворота предпросмотра на пиксель перетаскивания — как в меню игрока. */
    private static final float ROTATE_PER_PIXEL = 1f;
    /** Предел наклона: дальше модель уходит «на спину» и перестаёт читаться. */
    private static final float ROTATE_PITCH_LIMIT = 75f;
    /**
     * Глубина, на которой ванильный {@code GuiGraphics.renderItem} рисует предмет
     * ({@code translate(x + 8, y + 8, 150)}). Её же переносом гасим внутри повёрнутой системы
     * координат — иначе поворот развернул бы и этот сдвиг, и модель уехала бы из рамки.
     */
    private static final float ITEM_RENDER_Z = 150f;

    /** Слоты оружия. Слоты снаряжения приходят в снимке — их состав зависит от сборки curios. */
    private static final List<String> WEAPON_SLOTS = List.of("primary", "sidearm");

    /** Что редактирует открытая выпадашка. */
    private enum DropKind { SLOT, GUN, RANK, FIREMODE, ATTACH_RANK, AMMO_RANK }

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
    /** Прокрутка белого списка типов боеприпаса — у ПТУР их больше, чем строк в колонке. */
    private int ammoScroll;
    /** Выбор прошлого кадра — по нему сбрасываются прокрутка обвесов и ракурс при смене записи. */
    private String renderedSelection = "";

    /** Ракурс предпросмотра в градусах: горизонталь свободна, вертикаль ограничена. */
    private float previewYaw;
    private float previewPitch;
    /** Идёт вращение: жест начался левой кнопкой в рамке предпросмотра. */
    private boolean rotating;

    @Nullable private DropKind dropKind;
    @Nullable private String dropAttachmentId;
    private int dropX, dropY, dropW;
    private int dropScroll;

    private EditBox idBox;
    private EditBox nameBox;
    private EditBox itemBox;
    private EditBox permissionBox;
    /** SNBT предмета: «Из руки» заполняет его само, руками правится там же. */
    private EditBox nbtBox;
    private EditBox filterBox;
    /** Поле ключа доступа обвеса; рисуется на строке {@link #attachPermTarget}. */
    private EditBox attachPermBox;
    @Nullable private String attachPermTarget;

    public KitAdminScreen() {
        super(Component.translatable("gui.pjmbasemod.kit.admin.title"), GUI_WIDTH, GUI_HEIGHT);
    }

    @Override
    protected void init() {
        super.init();
        String prevFilter = filterBox == null ? "" : filterBox.getValue();
        idBox = smallBox(120, 64);
        nameBox = smallBox(120, 64);
        itemBox = smallBox(120, 128);
        permissionBox = smallBox(120, 64);
        nbtBox = smallBox(120, KitAdminSnapshot.MAX_NBT);
        attachPermBox = smallBox(90, 64);
        filterBox = smallBox(160, 64);
        filterBox.setValue(prevFilter);
        filterBox.setVisible(dropKind == DropKind.GUN);
        addWidget(idBox);
        addWidget(nameBox);
        addWidget(itemBox);
        addWidget(permissionBox);
        addWidget(nbtBox);
        addWidget(attachPermBox);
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

    /** Состав переключателя: два слота оружия и слоты снаряжения, присланные сервером. */
    private List<String> slots() {
        List<String> slots = new ArrayList<>(WEAPON_SLOTS);
        slots.add(KitAdminSnapshot.FIXED_SLOT);
        slots.addAll(state.gearSlots());
        return slots;
    }

    /** Открытый слот берётся у сервера: от него зависит, для какой записи присланы кандидаты. */
    private String slotName() {
        return state.slot().isBlank() ? slots().get(0) : state.slot();
    }

    /** Редактируется слот снаряжения — у него нет ни обвесов, ни режима огня, ни магазинов. */
    private boolean gearSlot() {
        return state.isGearSlot(slotName());
    }

    private boolean fixedSlot() {
        return state.isFixedSlot(slotName());
    }

    private List<KitAdminSnapshot.WeaponRow> pool() {
        return state.pool(slotName());
    }

    /**
     * Выбранная запись оружия. Своего правила выбора у клиента нет — id приходит в снимке,
     * потому что именно для этой записи сервер собрал кандидатов обвесов. В слоте снаряжения
     * пул оружия пуст по построению, поэтому здесь будет {@code null}.
     */
    @Nullable
    private KitAdminSnapshot.WeaponRow selectedRow() {
        for (KitAdminSnapshot.WeaponRow row : pool()) {
            if (row.id().equals(state.selectedId())) return row;
        }
        return null;
    }

    /** Выбранная запись снаряжения — тем же правилом, что и у оружия. */
    @Nullable
    private KitAdminSnapshot.GearRow selectedGearRow() {
        for (KitAdminSnapshot.GearRow row : state.gearPool(slotName())) {
            if (row.id().equals(state.selectedId())) return row;
        }
        return null;
    }

    @Nullable
    private KitAdminSnapshot.FixedRow selectedFixedRow() {
        for (KitAdminSnapshot.FixedRow row : state.fixed()) {
            if (row.id().equals(state.selectedId())) return row;
        }
        return null;
    }

    /** Подпись слота: у оружия — ключ мода, у снаряжения — тот же, что в меню игрока. */
    private static String slotTitle(String slot) {
        if (KitAdminSnapshot.FIXED_SLOT.equals(slot)) {
            return Component.translatable("gui.pjmbasemod.kit.slot.fixed").getString();
        }
        return WEAPON_SLOTS.contains(slot)
                ? Component.translatable("gui.pjmbasemod.kit.slot." + slot).getString()
                : KitScreen.gearSlotLabel(slot);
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

        // Сервер сменил выбранную запись — список её обвесов другой, старая прокрутка
        // бессмысленна, а накрученный ракурс принадлежал прошлому стволу.
        if (!renderedSelection.equals(state.selectedId())) {
            renderedSelection = state.selectedId();
            attachScroll = 0;
            ammoScroll = 0;
            previewYaw = 0f;
            previewPitch = 0f;
            attachPermTarget = null;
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
            PoseStack pose = g.pose();
            pose.pushPose();
            // Предпросмотр предмета пишет глубину (renderItem уводит z на +150), поэтому
            // выпадашку, которая может лечь поверх него, поднимаем над ним.
            pose.translate(0f, 0f, 300f);
            drawDropdown(g, top, mouseX, mouseY);
            pose.popPose();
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

        // Переключатель слотов — выпадашка: слотов снаряжения бывает десяток (броня плюс
        // curios сборки), и строкой вкладок они в панель шириной 560 не влезают.
        String slot = slotName();
        label(g, x, y, "gui.pjmbasemod.kit.admin.field.slot");
        dropdownButton(g, x + LABEL_W, y, w - LABEL_W, slotTitle(slot), mouseX, mouseY,
                DropKind.SLOT, null);
        y += FIELD_H + 6;

        // Поля ввода принадлежат карточке; невидимые виджеты кликов не ловят, поэтому
        // гасим их здесь, а карточка показывает только свои.
        idBox.setVisible(false);
        nameBox.setVisible(false);
        itemBox.setVisible(false);
        permissionBox.setVisible(false);
        attachPermBox.setVisible(false);

        y = drawPool(g, x, y, w, mouseX, mouseY);
        if (fixedSlot()) drawFixedCard(g, x, y, w, mouseX, mouseY);
        else if (gearSlot()) drawGearCard(g, x, y, w, mouseX, mouseY);
        else drawCard(g, x, y, w, mouseX, mouseY);
    }

    /** Строка пула: id записи и её предмет — одинаково для оружия и снаряжения. */
    private record PoolLine(String id, String title, String subtitle) {}

    private List<PoolLine> poolLines() {
        List<PoolLine> lines = new ArrayList<>();
        if (fixedSlot()) {
            for (int i = 0; i < state.fixed().size(); i++) {
                KitAdminSnapshot.FixedRow row = state.fixed().get(i);
                lines.add(new PoolLine(row.id(), "#" + (i + 1),
                        shortId(row.itemId()) + "  ×" + row.count()));
            }
        } else if (gearSlot()) {
            for (KitAdminSnapshot.GearRow row : state.gearPool(slotName())) {
                lines.add(new PoolLine(row.id(), row.id(), shortId(row.itemId())));
            }
        } else {
            for (KitAdminSnapshot.WeaponRow row : pool()) {
                lines.add(new PoolLine(row.id(), row.id(), shortId(row.gunId())));
            }
        }
        return lines;
    }

    /** Список записей пула с кнопками порядка и удаления. Возвращает Y под собой. */
    private int drawPool(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        List<PoolLine> pool = poolLines();
        int listH = WEAPON_ROWS * ROW_H;
        int maxScroll = Math.max(0, pool.size() - WEAPON_ROWS);
        weaponScroll = Mth.clamp(weaponScroll, 0, maxScroll);

        g.fill(x, y, x + w, y + listH, PjmGuiUtils.SCREEN_ROW_LOCKED);

        for (int i = 0; i < WEAPON_ROWS; i++) {
            int index = weaponScroll + i;
            if (index >= pool.size()) break;
            PoolLine row = pool.get(index);
            int ry = y + i * ROW_H;
            boolean active = row.id().equals(state.selectedId());
            boolean hovered = inRect(mouseX, mouseY, x, ry, w, ROW_H);
            g.fill(x, ry, x + w, ry + ROW_H - 1, active ? PjmGuiUtils.SCREEN_SELECT
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW));

            String label = row.title() + "  §7" + row.subtitle();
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

    private void miniButton(GuiGraphics g, int x, int y, int w, String text,
                            int mouseX, int mouseY, Runnable action) {
        boolean hovered = inRect(mouseX, mouseY, x, y, w, FIELD_H);
        g.fill(x, y, x + w, y + FIELD_H,
                hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW_LOCKED);
        g.drawCenteredString(font, text, x + w / 2, y + 3,
                hovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
        hit(x, y, w, FIELD_H, action);
    }

    /** Карточка выбранной записи: поля без ручного ввода там, где есть справочник. */
    private void drawCard(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        PjmGuiUtils.drawAccentLine(g, x, y, w);
        y += 5;

        KitAdminSnapshot.WeaponRow row = selectedRow();
        if (row == null) {
            g.drawString(font, Component.translatable("gui.pjmbasemod.kit.not_configured").getString(),
                    x, y + 4, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        String rowId = row.id();
        y = drawCardHeader(g, x, y, w, mouseX, mouseY, rowId);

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

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.permission");
        editBox(g, permissionBox, cx, y, cw, mouseX, mouseY, row.permission());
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

        drawTeams(g, x, y, w, mouseX, mouseY, rowId, row.allowedTeams());
    }

    /** Карточка выбираемого предмета. Тип боеприпаса SBW вычисляет сервер по самому оружию. */
    private void drawGearCard(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        PjmGuiUtils.drawAccentLine(g, x, y, w);
        y += 5;

        KitAdminSnapshot.GearRow row = selectedGearRow();
        if (row == null) {
            g.drawString(font, Component.translatable("gui.pjmbasemod.kit.not_configured").getString(),
                    x, y + 4, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        String rowId = row.id();
        y = drawCardHeader(g, x, y, w, mouseX, mouseY, rowId);

        int cx = x + LABEL_W;
        int cw = w - LABEL_W;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.id");
        editBox(g, idBox, cx, y, cw, mouseX, mouseY, row.id());
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.item");
        editBox(g, itemBox, cx, y, cw, mouseX, mouseY, row.itemId());
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.name");
        editBox(g, nameBox, cx, y, cw, mouseX, mouseY, row.displayName());
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.rank");
        dropdownButton(g, cx, y, cw, rankLabel(row.minRank()), mouseX, mouseY, DropKind.RANK, null);
        y += ROW_H;

        // У оружия SBW это боезапас, у прочего снаряжения — размер выдаваемого стака
        // (гранаты, аптечки): поле в JSON одно и то же, различается только подпись.
        label(g, x, y, row.ammoItemId().isBlank()
                ? "gui.pjmbasemod.kit.admin.field.count" : "gui.pjmbasemod.kit.admin.field.ammo");
        int ammo = row.ammoCount();
        miniButton(g, cx, y, 24, "−10", mouseX, mouseY, () -> setGearAmmo(rowId, ammo - 10));
        iconButton(g, cx + 27, y, "−", mouseX, mouseY, () -> setGearAmmo(rowId, ammo - 1));
        g.drawCenteredString(font, String.valueOf(ammo), cx + 68, y + 3, PjmGuiUtils.TEXT_PRIMARY);
        iconButton(g, cx + 94, y, "+", mouseX, mouseY, () -> setGearAmmo(rowId, ammo + 1));
        miniButton(g, cx + 111, y, 30, "+10", mouseX, mouseY, () -> setGearAmmo(rowId, ammo + 10));
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.permission");
        editBox(g, permissionBox, cx, y, cw, mouseX, mouseY, row.permission());
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.nbt");
        editBox(g, nbtBox, cx, y, cw, mouseX, mouseY, row.nbt());
        y += ROW_H + 4;

        drawTeams(g, x, y, w, mouseX, mouseY, rowId, row.allowedTeams());
    }

    /** Обязательный предмет класса: registry-id, размер стака и NBT. */
    private void drawFixedCard(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        PjmGuiUtils.drawAccentLine(g, x, y, w);
        y += 5;

        KitAdminSnapshot.FixedRow row = selectedFixedRow();
        if (row == null) {
            g.drawString(font, Component.translatable("gui.pjmbasemod.kit.not_configured").getString(),
                    x, y + 4, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        int number = 1;
        for (int i = 0; i < state.fixed().size(); i++) {
            if (state.fixed().get(i).id().equals(row.id())) {
                number = i + 1;
                break;
            }
        }
        y = drawCardHeader(g, x, y, w, mouseX, mouseY, row.id(), "#" + number);
        int cx = x + LABEL_W;
        int cw = w - LABEL_W;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.item");
        editBox(g, itemBox, cx, y, cw, mouseX, mouseY, row.itemId());
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.count");
        iconButton(g, cx, y, "−", mouseX, mouseY,
                () -> setFixedCount(row.id(), row.count() - 1));
        g.drawCenteredString(font, String.valueOf(row.count()), cx + 30, y + 3, PjmGuiUtils.TEXT_PRIMARY);
        iconButton(g, cx + 46, y, "+", mouseX, mouseY,
                () -> setFixedCount(row.id(), row.count() + 1));
        y += ROW_H;

        label(g, x, y, "gui.pjmbasemod.kit.admin.field.nbt");
        editBox(g, nbtBox, cx, y, cw, mouseX, mouseY, row.nbt());
    }

    /** Шапка карточки: id записи слева, «Из руки» справа. Возвращает Y под собой. */
    private int drawCardHeader(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY, String rowId) {
        return drawCardHeader(g, x, y, w, mouseX, mouseY, rowId, rowId);
    }

    private int drawCardHeader(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY,
                               String rowId, String displayId) {
        g.drawString(font, PjmGuiUtils.ellipsize(font, displayId, w - 60), x, y + 3,
                PjmGuiUtils.ACCENT, false);
        String hand = Component.translatable("gui.pjmbasemod.kit.admin.from_hand").getString();
        int handW = font.width(hand) + 10;
        boolean handHovered = inRect(mouseX, mouseY, x + w - handW, y, handW, FIELD_H);
        g.fill(x + w - handW, y, x + w, y + FIELD_H,
                handHovered ? PjmGuiUtils.BTN_AMBER_HOVER : PjmGuiUtils.BTN_AMBER);
        g.drawCenteredString(font, hand, x + w - handW / 2, y + 3, PjmGuiUtils.TEXT_PRIMARY);
        hit(x + w - handW, y, handW, FIELD_H,
                () -> send(KitAdminActionPacket.captureFromHand(state.roleId(), slotName(), rowId)));
        return y + 20;
    }

    /** Фракции — чекбоксы-чипы; пустой список означает «всем». */
    private void drawTeams(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY,
                           String rowId, List<String> allowed) {
        String teamsLabel = Component.translatable("gui.pjmbasemod.kit.admin.field.teams").getString();
        g.drawString(font, teamsLabel, x, y, PjmGuiUtils.TEXT_LABEL, false);
        if (allowed.isEmpty()) {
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
            boolean on = allowed.contains(teamId);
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

    private void setFixedCount(String rowId, int value) {
        send(KitAdminActionPacket.setField(state.roleId(), slotName(), rowId,
                "count", String.valueOf(Mth.clamp(value, 1, 64))));
    }

    private void setGearAmmo(String rowId, int value) {
        send(KitAdminActionPacket.setField(state.roleId(), slotName(), rowId,
                "ammoCount", String.valueOf(Mth.clamp(value, 0, 4096))));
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

        if (fixedSlot()) {
            drawFixedColumn(g, x, y, w);
            return;
        }
        if (gearSlot()) {
            drawGearColumn(g, top, x, y, w, mouseX, mouseY);
            return;
        }

        KitAdminSnapshot.WeaponRow weapon = selectedRow();
        // Предпросмотр — сам ствол по gunId, без обвесов: белый список это набор
        // разрешённых вариантов, а не конфигурация ствола, и «надетый» обвес врал бы админу.
        // Битый id (правка kits.json руками) даёт null — createStack его не переживёт.
        ResourceLocation gunId = weapon == null ? null : ResourceLocation.tryParse(weapon.gunId());
        y = drawPreview(g, x, y, w, gunId == null ? ItemStack.EMPTY : TaczCompat.createStack(gunId, 1));

        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.attachments").getString(),
                x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;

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

        // Звание и ключ доступа нужны только разрешённому обвесу — иначе колонки вводят в заблуждение.
        int rankW = attachment.allowed() ? 56 : 0;
        int permW = attachment.allowed() ? 50 : 0;
        g.drawString(font, PjmGuiUtils.ellipsize(font,
                        TaczClientCompat.attachmentName(attachment.id()), w - 16 - rankW - permW),
                x + 14, y + 3, attachment.allowed() ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED, false);

        String weaponId = weapon.id();
        String slot = line.slot();
        String attachmentId = attachment.id();
        hit(x, y, w - rankW - permW, ATTACH_ROW_H, () -> send(KitAdminActionPacket.toggleAttachment(
                state.roleId(), slotName(), weaponId, slot, attachmentId)));

        if (attachment.allowed()) {
            int px = x + w - rankW - permW;
            if (attachmentId.equals(attachPermTarget)) {
                editBox(g, attachPermBox, px, y, permW - 2, mouseX, mouseY, attachment.permission());
            } else {
                String label = attachment.permission().isBlank()
                        ? Component.translatable("gui.pjmbasemod.kit.admin.attach_perm").getString()
                        : attachment.permission();
                boolean permHovered = inRect(mouseX, mouseY, px, y, permW - 2, FIELD_H);
                g.fill(px, y, px + permW - 2, y + FIELD_H,
                        permHovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
                PjmGuiUtils.drawBorder(g, px, y, permW - 2, FIELD_H, PjmGuiUtils.SCREEN_BORDER);
                g.drawString(font, PjmGuiUtils.ellipsize(font, label, permW - 8), px + 3, y + 3,
                        attachment.permission().isBlank() ? PjmGuiUtils.TEXT_DIM : PjmGuiUtils.TEXT_PRIMARY,
                        false);
                hit(px, y, permW - 2, FIELD_H, () -> {
                    attachPermTarget = attachmentId;
                    setFocused(attachPermBox);
                });
            }
            dropdownButton(g, x + w - rankW, y, rankW, rankLabel(attachment.minRank()),
                    mouseX, mouseY, DropKind.ATTACH_RANK, attachmentId);
        }
    }

    /** Текущий ключ доступа обвеса в снимке; {@code null} — обвеса больше нет в белом списке. */
    @Nullable
    private String snapshotAttachmentPermission(KitAdminSnapshot.WeaponRow weapon, String attachmentId) {
        for (List<KitAdminSnapshot.AttachmentRow> list : weapon.attachments().values()) {
            for (KitAdminSnapshot.AttachmentRow row : list) {
                if (row.allowed() && row.id().equalsIgnoreCase(attachmentId)) return row.permission();
            }
        }
        return null;
    }

    private String slotLabel(String slot) {
        String key = "gui.pjmbasemod.kit.attach." + slot;
        String text = Component.translatable(key).getString();
        return text.equals(key) ? slot : text;
    }

    /**
     * Крупный предпросмотр редактируемого предмета. Тем же путём, что и в меню игрока
     * ({@code KitScreen.drawItemPreview}): {@code PoseStack} + {@code renderItem}, поэтому
     * 3D-модель TACZ и плоская иконка ванильного предмета идут одним кодом. Модель крутится
     * перетаскиванием — зона вращения регистрируется прямо здесь, той же рамкой, которой
     * предпросмотр и нарисован. Возвращает Y под собой.
     */
    private int drawPreview(GuiGraphics g, int x, int y, int w, ItemStack stack) {
        g.fill(x, y, x + w, y + PREVIEW_H, PjmGuiUtils.SCREEN_ROW_LOCKED);
        PjmGuiUtils.drawBorder(g, x, y, w, PREVIEW_H, PjmGuiUtils.SCREEN_BORDER);
        if (stack.isEmpty()) {
            g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.empty_slot").getString(),
                    x + w / 2, y + PREVIEW_H / 2 - 4, PjmGuiUtils.TEXT_MUTED);
            return y + PREVIEW_H + 6;
        }
        hit(x, y, w, PREVIEW_H, () -> rotating = true);
        if (TaczClientCompat.renderGun(g, stack, x + w / 2f, y + PREVIEW_H / 2f,
                w, PREVIEW_H, previewYaw, previewPitch)) {
            return y + PREVIEW_H + 6;
        }
        PoseStack pose = g.pose();
        pose.pushPose();
        // Глубину задаём здесь, в экранных координатах: поворот ниже развернул бы и сдвиг,
        // который renderItem делает сам, — модель уехала бы из рамки на 150·scale пикселей.
        pose.translate(x + w / 2f, y + PREVIEW_H / 2f, ITEM_RENDER_Z);
        // Ванильный рендер предмета — 16×16; масштаб от меньшей стороны рамки, чтобы
        // объёмная модель ствола не вылезала за неё.
        float scale = Math.min(w, PREVIEW_H) / 24f;
        // Z не масштабируем: renderItem уводит предмет на z+150, и общий множитель домножил бы
        // эту глубину — предпросмотр оказался бы выше подъёма выпадашки (см. renderScaled).
        pose.scale(scale, scale, 1f);
        // Наклон снаружи поворота: получается обычный «поворотный стол», а не кувыркание.
        pose.mulPose(Axis.XP.rotationDegrees(previewPitch));
        pose.mulPose(Axis.YP.rotationDegrees(previewYaw));
        pose.translate(0f, 0f, -ITEM_RENDER_Z);
        g.renderItem(stack, -8, -8);
        pose.popPose();
        return y + PREVIEW_H + 6;
    }

    /**
     * Правая колонка слота снаряжения: предпросмотр предмета, его id и — у оружия
     * SuperbWarfare — белый список типов боеприпаса со званием у каждого. Обвесов у снаряжения
     * не бывает, а вот типы патрона ведут себя ровно как обвесы, поэтому и строки те же.
     */
    private void drawGearColumn(GuiGraphics g, int top, int x, int y, int w, int mouseX, int mouseY) {
        KitAdminSnapshot.GearRow row = selectedGearRow();
        ItemStack stack = row == null ? ItemStack.EMPTY : resolvePreview(row.itemId(), 1, row.nbt());
        y = drawEquipmentPreview(g, x, y, w, stack, slotName());
        if (row == null) return;

        String name = row.displayName().isBlank()
                ? (stack.isEmpty() ? row.itemId() : stack.getHoverName().getString())
                : row.displayName();
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, name, w), x + w / 2, y,
                PjmGuiUtils.TEXT_PRIMARY);
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, row.itemId(), w), x + w / 2, y + 12,
                stack.isEmpty() ? PjmGuiUtils.TEXT_GOLD : PjmGuiUtils.TEXT_MUTED);
        if (!row.ammoItemId().isBlank()) {
            ItemStack ammo = KitManager.resolveItem(row.ammoItemId(), 1);
            String ammoName = ammo.isEmpty() ? row.ammoItemId() : ammo.getHoverName().getString();
            String line = Component.translatable("gui.pjmbasemod.kit.ammo_line",
                    ammoName, row.ammoCount()).getString();
            g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, line, w), x + w / 2, y + 24,
                    PjmGuiUtils.ACCENT);
        }

        List<KitAdminSnapshot.AttachmentRow> options = row.ammoOptions();
        if (options.isEmpty()) return;
        int listY = y + (row.ammoItemId().isBlank() ? 26 : 38);
        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.ammo_type").getString()
                .toUpperCase(Locale.ROOT), x, listY, PjmGuiUtils.TEXT_LABEL, false);
        listY += 12;

        // Тот же приём, что у списка обвесов: видимое число строк считается по остатку панели,
        // остаток отдаётся прокрутке — иначе строки уезжали бы за нижнюю кромку редактора.
        int listH = Math.max(0, top + GUI_HEIGHT - 8 - listY);
        int visible = listH / ATTACH_ROW_H;
        int maxScroll = Math.max(0, options.size() - visible);
        ammoScroll = Mth.clamp(ammoScroll, 0, maxScroll);
        for (int i = 0; i < visible; i++) {
            int index = ammoScroll + i;
            if (index >= options.size()) break;
            drawAmmoRow(g, x, listY + i * ATTACH_ROW_H, w, options.get(index), row.id(), mouseX, mouseY);
        }
        PjmGuiUtils.drawScrollbar(g, x + w - 3, listY, listH, options.size(), visible, ammoScroll);
        int limit = maxScroll;
        wheel(x, listY, w, listH, dir -> ammoScroll = Mth.clamp(ammoScroll - dir, 0, limit));
    }

    /** Строка кандидата боеприпаса: галочка белого списка, имя предмета и порог звания. */
    private void drawAmmoRow(GuiGraphics g, int x, int y, int w, KitAdminSnapshot.AttachmentRow ammo,
                             String gearId, int mouseX, int mouseY) {
        boolean hovered = inRect(mouseX, mouseY, x, y, w, ATTACH_ROW_H);
        if (hovered) g.fill(x, y, x + w, y + ATTACH_ROW_H - 1, PjmGuiUtils.SCREEN_ROW_HOVER);

        g.fill(x + 2, y + 2, x + 11, y + 11, ammo.allowed()
                ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW);
        PjmGuiUtils.drawBorder(g, x + 2, y + 2, 9, 9, PjmGuiUtils.SCREEN_BORDER);
        if (ammo.allowed()) g.drawString(font, "✔", x + 3, y + 3, PjmGuiUtils.ACCENT, false);

        int rankW = ammo.allowed() ? 56 : 0;
        ItemStack stack = KitManager.resolveItem(ammo.id(), 1);
        String name = stack.isEmpty() ? shortId(ammo.id()) : stack.getHoverName().getString();
        g.drawString(font, PjmGuiUtils.ellipsize(font, name, w - 16 - rankW), x + 14, y + 3,
                ammo.allowed() ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED, false);

        String ammoId = ammo.id();
        hit(x, y, w - rankW, ATTACH_ROW_H, () -> send(KitAdminActionPacket.toggleAmmo(
                state.roleId(), slotName(), gearId, ammoId)));
        if (ammo.allowed()) {
            dropdownButton(g, x + w - rankW, y, rankW, rankLabel(ammo.minRank()),
                    mouseX, mouseY, DropKind.AMMO_RANK, ammoId);
        }
    }

    /**
     * Предмет записи вместе с её NBT — админ видит ровно то, что выдаст сервер (имя,
     * цвет, модель зависят от компонентов). Реестры берём у мира: без них компоненты
     * со ссылками не разберутся.
     */
    private ItemStack resolvePreview(String itemId, int count, String nbt) {
        return KitManager.resolveItem(itemId, count, nbt,
                minecraft == null || minecraft.level == null ? null : minecraft.level.registryAccess());
    }

    /** Предпросмотр обязательного предмета и количества, которое получит класс. */
    private void drawFixedColumn(GuiGraphics g, int x, int y, int w) {
        KitAdminSnapshot.FixedRow row = selectedFixedRow();
        ItemStack stack = row == null ? ItemStack.EMPTY
                : resolvePreview(row.itemId(), row.count(), row.nbt());
        y = drawPreview(g, x, y, w, stack);
        if (row == null) return;

        String name = stack.isEmpty() ? row.itemId() : stack.getHoverName().getString();
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, name, w), x + w / 2, y,
                PjmGuiUtils.TEXT_PRIMARY);
        String details = row.itemId() + "  ×" + row.count();
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, details, w), x + w / 2, y + 12,
                stack.isEmpty() ? PjmGuiUtils.TEXT_GOLD : PjmGuiUtils.TEXT_MUTED);
    }

    /**
     * Предпросмотр брони/curios на кукле. Это принципиально не item-иконка:
     * WarBorn Renewed подключает GeckoLib-модель через {@code getHumanoidArmorModel}
     * и свой player render-layer, поэтому только рендер сущности показывает реальную 3D-геометрию.
     */
    private int drawEquipmentPreview(GuiGraphics g, int x, int y, int w, ItemStack stack, String slot) {
        boolean wearable = KitManager.armorSlot(slot) != null
                || (slot.startsWith(KitManager.CURIO_PREFIX) && !stack.isEmpty()
                    && "warbornrenewed".equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace()));
        if (!wearable) return drawPreview(g, x, y, w, stack);
        g.fill(x, y, x + w, y + PREVIEW_H, PjmGuiUtils.SCREEN_ROW_LOCKED);
        PjmGuiUtils.drawBorder(g, x, y, w, PREVIEW_H, PjmGuiUtils.SCREEN_BORDER);
        if (stack.isEmpty()) {
            g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.empty_slot").getString(),
                    x + w / 2, y + PREVIEW_H / 2 - 4, PjmGuiUtils.TEXT_MUTED);
            return y + PREVIEW_H + 6;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return drawPreview(g, x, y, w, stack);
        hit(x, y, w, PREVIEW_H, () -> rotating = true);

        Inventory inventory = player.getInventory();
        ItemStack[] savedArmor = inventory.armor.toArray(new ItemStack[0]);
        int hand = Mth.clamp(inventory.selected, 0, inventory.items.size() - 1);
        ItemStack savedHand = inventory.items.get(hand);
        ItemStack savedOffhand = inventory.offhand.get(0);
        float bodyRot = player.yBodyRot;
        float yRot = player.getYRot();
        float xRot = player.getXRot();
        float headRot = player.yHeadRot;
        float headRotO = player.yHeadRotO;
        CuriosPreviewCompat.Scope curios = null;
        try {
            for (int i = 0; i < inventory.armor.size(); i++) inventory.armor.set(i, ItemStack.EMPTY);
            inventory.items.set(hand, ItemStack.EMPTY);
            inventory.offhand.set(0, ItemStack.EMPTY);

            EquipmentSlot armorSlot = KitManager.armorSlot(slot);
            if (armorSlot != null) inventory.armor.set(armorSlot.getIndex(), stack);
            Map<String, ItemStack> curiosGear = new HashMap<>();
            for (String gearSlot : state.gearSlots()) {
                if (gearSlot.startsWith(KitManager.CURIO_PREFIX)) {
                    curiosGear.put(gearSlot, ItemStack.EMPTY);
                }
            }
            if (slot.startsWith(KitManager.CURIO_PREFIX)) curiosGear.put(slot, stack);
            curios = CuriosPreviewCompat.begin(player, curiosGear);

            float yaw = 180f + 20f + previewYaw;
            player.yBodyRot = yaw;
            player.setYRot(yaw);
            player.setXRot(0f);
            player.yHeadRot = yaw;
            player.yHeadRotO = yaw;
            float scale = (PREVIEW_H - 10f) / 1.8f / player.getScale();
            g.enableScissor(x, y, x + w, y + PREVIEW_H);
            InventoryScreen.renderEntityInInventory(g, x + w / 2f, y + PREVIEW_H / 2f, scale,
                    new Vector3f(0f, player.getBbHeight() / 2f, 0f),
                    new Quaternionf().rotateZ((float) Math.PI), new Quaternionf(), player);
        } catch (RuntimeException | LinkageError e) {
            Minecraft.getInstance().getEntityRenderDispatcher().setRenderShadow(true);
            Lighting.setupFor3DItems();
            Pjmbasemod.LOGGER.warn("Киты: не удалось нарисовать 3D-предпросмотр снаряжения {}", slot, e);
        } finally {
            try {
                if (curios != null) curios.close();
            } finally {
                g.disableScissor();
                NonNullList<ItemStack> armor = inventory.armor;
                for (int i = 0; i < armor.size() && i < savedArmor.length; i++) armor.set(i, savedArmor[i]);
                inventory.items.set(hand, savedHand);
                inventory.offhand.set(0, savedOffhand);
                player.yBodyRot = bodyRot;
                player.setYRot(yRot);
                player.setXRot(xRot);
                player.yHeadRot = headRot;
                player.yHeadRotO = headRotO;
            }
        }
        return y + PREVIEW_H + 6;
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
            case SLOT -> slots();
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
            case RANK, ATTACH_RANK, AMMO_RANK -> withBlankFirst(state.allRankIds());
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
        if (dropKind == DropKind.SLOT) return slotTitle(option);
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
        // Смена слота выбранной записи не требует: пул может быть и пустым.
        if (dropKind == DropKind.SLOT) {
            closeDrop();
            if (option.equals(slotName())) return;
            weaponScroll = 0;
            // Смена слота — запрос к серверу: и выбор записи, и кандидаты обвесов считает он.
            send(KitAdminActionPacket.selectWeapon(state.roleId(), option, ""));
            return;
        }

        // Цель — выбранная запись слота; какого она вида, знает сервер по самому слоту.
        // Звание есть и у оружия, и у снаряжения; ствол, режим огня и обвесы — только у оружия.
        String selected = state.selectedId();
        boolean weapon = selectedRow() != null;
        if (selected.isBlank() || dropKind == null) {
            closeDrop();
            return;
        }
        String roleId = state.roleId();
        String slot = slotName();
        switch (dropKind) {
            case SLOT -> { /* обработано выше */ }
            case GUN -> { if (weapon) send(KitAdminActionPacket.setField(roleId, slot, selected, "gunId", option)); }
            case RANK -> send(KitAdminActionPacket.setField(roleId, slot, selected, "minRank", option));
            case FIREMODE -> { if (weapon) send(KitAdminActionPacket.setField(roleId, slot, selected, "fireMode", option)); }
            case ATTACH_RANK -> { if (weapon) send(KitAdminActionPacket.setAttachmentRank(roleId, slot, selected,
                    dropAttachmentId == null ? "" : dropAttachmentId, option)); }
            case AMMO_RANK -> send(KitAdminActionPacket.setAmmoRank(roleId, slot, selected,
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

    /**
     * Вращение предпросмотра — прямое перетаскивание: ближняя к зрителю сторона модели идёт
     * за курсором. Знаки и ограничение те же, что в меню игрока ({@code KitScreen.mouseDragged}).
     * Дельты приходят уже в виртуальных пикселях — {@link PjmBaseScreen} делит их на масштаб,
     * поэтому на маленьком окне жест не становится резче.
     */
    @Override
    protected boolean mouseDraggedScaled(int mouseX, int mouseY, int button, double dragX, double dragY) {
        if (!rotating || button != 0) {
            return super.mouseDraggedScaled(mouseX, mouseY, button, dragX, dragY);
        }
        previewYaw = (previewYaw + (float) dragX * ROTATE_PER_PIXEL) % 360f;
        previewPitch = Mth.clamp(previewPitch - (float) dragY * ROTATE_PER_PIXEL,
                -ROTATE_PITCH_LIMIT, ROTATE_PITCH_LIMIT);
        return true;
    }

    @Override
    protected boolean mouseReleasedScaled(int mouseX, int mouseY, int button) {
        // Флаг снимается на любую кнопку: зоны hits срабатывают не только на ЛКМ, поэтому
        // ПКМ по рамке предпросмотра иначе оставлял бы вращение включённым навсегда, и
        // следующее перетаскивание (выделение текста в поле, тяга ползунка) уходило бы в поворот.
        rotating = false;
        return super.mouseReleasedScaled(mouseX, mouseY, button);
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
        boolean editing = idBox.isFocused() || nameBox.isFocused() || itemBox.isFocused()
                || permissionBox.isFocused() || attachPermBox.isFocused()
                || filterBox.isFocused();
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
        KitAdminSnapshot.WeaponRow weapon = selectedRow();
        // Ключ доступа обвеса: поле остаётся на строке (цель не сбрасывается — оно зеркалит
        // снимок, пока не в фокусе), уходит только фактическая правка.
        if (attachPermTarget != null && weapon != null) {
            String current = snapshotAttachmentPermission(weapon, attachPermTarget);
            String permission = KitPermission.normalize(attachPermBox.getValue());
            if (current != null && !permission.equals(current)) {
                post(KitAdminActionPacket.setAttachmentPermission(
                        state.roleId(), slotName(), weapon.id(), attachPermTarget, permission));
            }
        }
        KitAdminSnapshot.GearRow gear = selectedGearRow();
        KitAdminSnapshot.FixedRow fixed = selectedFixedRow();
        String rowId = weapon != null ? weapon.id()
                : (gear != null ? gear.id() : (fixed != null ? fixed.id() : null));
        if (rowId != null) {
            if (fixed == null) {
                String currentName = weapon != null ? weapon.displayName() : gear.displayName();
                String name = nameBox.getValue().trim();
                if (!name.equals(currentName)) {
                    post(KitAdminActionPacket.setField(
                            state.roleId(), slotName(), rowId, "displayName", name));
                }
                String currentPermission = weapon != null ? weapon.permission() : gear.permission();
                String permission = KitPermission.normalize(permissionBox.getValue());
                if (!permission.equals(currentPermission)) {
                    post(KitAdminActionPacket.setField(
                            state.roleId(), slotName(), rowId, "permission", permission));
                }
            }
            // Registry-id и NBT есть у выбираемого снаряжения и обязательных предметов.
            if (gear != null || fixed != null) {
                String itemId = itemBox.getValue().trim().toLowerCase(Locale.ROOT);
                String currentItemId = gear != null ? gear.itemId() : fixed.itemId();
                boolean itemChanged = !itemId.isBlank() && !itemId.equals(currentItemId);
                if (itemChanged) {
                    post(KitAdminActionPacket.setField(
                            state.roleId(), slotName(), rowId, "itemId", itemId));
                }
                // Смена предмета сбрасывает NBT на сервере — своё старое значение поле
                // после неё не дошлёт, иначе NBT прошлого предмета переехало бы на новый.
                String nbt = nbtBox.getValue().trim();
                String currentNbt = gear != null ? gear.nbt() : fixed.nbt();
                if (!itemChanged && !nbt.equals(currentNbt)) {
                    post(KitAdminActionPacket.setField(
                            state.roleId(), slotName(), rowId, "nbt", nbt));
                }
            }
            if (fixed == null) {
                String id = idBox.getValue().trim().toLowerCase(Locale.ROOT);
                if (!id.isBlank() && !id.equals(rowId)) {
                    post(KitAdminActionPacket.setField(
                            state.roleId(), slotName(), rowId, "id", id));
                }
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
