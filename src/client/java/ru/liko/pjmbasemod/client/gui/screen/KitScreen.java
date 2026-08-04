package ru.liko.pjmbasemod.client.gui.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.client.kit.ClientKitState;
import ru.liko.pjmbasemod.client.rank.ClientRankState;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.kit.KitSnapshot;
import ru.liko.pjmbasemod.common.kit.Loadout;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KitAdminActionPacket;
import ru.liko.pjmbasemod.common.network.packet.KitApplyPacket;
import ru.liko.pjmbasemod.common.network.packet.KitSelectRolePacket;
import ru.liko.pjmbasemod.common.role.CombatRole;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Полноэкранный экран снаряжения роли (вёрстка по образцу Battlefield): верхняя полоса
 * с классом, званием и заголовком; слева рельс слотов (класс, основное, пистолет); по центру
 * кукла игрока, подменяемая выбранным стволом; справа две карточки — сводка ствола и
 * статы с обвесами; внизу «Закрыть» и «Экипировать».
 *
 * <p>Экран намеренно наследует {@link Screen}, а не {@code PjmBaseScreen}: последний
 * центрирует и масштабирует панель фиксированного размера, что противоречит вёрстке от
 * края до края. Все координаты — экранные.</p>
 *
 * <p><b>Единый источник координат.</b> Каждая интерактивная зона описана ровно одним
 * методом, возвращающим {@link Rect}; отрисовка и хит-тест зовут этот метод, а не считают
 * координаты по отдельности. Анимационные смещения тоже живут внутри этих методов —
 * иначе клик по едущей карточке промахивался бы мимо нарисованного прямоугольника.</p>
 *
 * <p>Экран открывает сервер ({@code OpenKitPacket}) после проверки зоны базы; клиент
 * сам его не показывает, чтобы игрок не выбирал снаряжение там, где переодеться нельзя.</p>
 */
public final class KitScreen extends Screen {

    // --- Раскладка ---
    private static final int TOP_BAR_H = 44;
    private static final int BOTTOM_BAR_H = 44;
    private static final int PAD = 24;
    private static final int SECTION_HEADER_H = 22;
    private static final int CARD_H = 52;
    private static final int CARD_GAP = 6;
    private static final int ROW_H = 18;
    private static final int MAX_ROWS = 10;
    private static final int ATTACH_ROW_H = 16;
    /** Высота верхней правой карточки: иконка 32 + имя + строка патрона. */
    private static final int RIGHT_TOP_H = 72;
    /**
     * Отступ первой строки обвесов от верха нижней правой карточки. Строка «Режимы огня»
     * рисуется не у всех стволов, поэтому место под неё зарезервировано жёстко — иначе
     * отрисовка и хит-тест обвесов разъезжались бы на стволах с одним режимом.
     */
    private static final int ATTACH_ROWS_TOP = 58;
    private static final int BTN_W = 104;
    private static final int BTN_H = 22;

    /** Минимум под куклу: силуэт в один блок плюс поля. Центр забирает его первым. */
    private static final int MIN_CENTER_W = 96;
    /** Абсолютный пол боковой колонки: иконка 32 + подпись рядом. */
    private static final int MIN_COLUMN_W = 64;
    /** Рост игрока в блоках — знаменатель ограничения масштаба куклы по высоте. */
    private static final float DOLL_HEIGHT_BLOCKS = 1.8f;
    /**
     * Ширина силуэта в блоках. Игрок в виде три четверти с оружием в руках укладывается
     * примерно в один блок — по этой стороне масштаб зажимается наравне с высотой, иначе
     * на узком экране ванильный скиссор срезает плечи и руки.
     */
    private static final float DOLL_WIDTH_BLOCKS = 1.0f;
    /** Доля области, которую занимает кукла (ваниль рисует игрока примерно так же). */
    private static final float DOLL_FILL = 0.8f;
    /** Префикс ключей наведения у строк выпадашек — только они гасятся при её открытии. */
    private static final String ROW_KEY = "row:";

    // --- Анимации (миллисекунды) ---
    private static final float INTRO_MS = 150f;
    private static final float SLIDE_MS = 200f;
    private static final float SLIDE_STEP_MS = 40f;
    private static final float LIST_MS = 120f;
    private static final float CROSSFADE_MS = 120f;
    private static final float HOVER_MS = 90f;
    private static final int SLIDE_DIST = 28;

    /** Карточки рельса в порядке отображения; 0 — класс, дальше слоты оружия. */
    private static final String[] CARDS = { "role", "primary", "sidearm" };
    private static final int CARD_ROLE = 0;

    /** Прямоугольник зоны — общий тип для всех геометрических методов. */
    private record Rect(int x, int y, int w, int h) {
        int x2() { return x + w; }
        int y2() { return y + h; }
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    /** Какая карточка рельса активна. */
    private int activeCard = 1;
    /** Открыт ли список активной карточки (роли для «Класс», стволы для остальных). */
    private boolean listOpen;
    /** Открытый список обвесов: имя слота TACZ либо null. */
    @Nullable private String attachmentListSlot;
    /** Прокрутка открытого списка. */
    private int listScroll;

    /** Момент открытия экрана и момент раскрытия последнего списка — база всех анимаций. */
    private final long openedAt = Util.getMillis();
    private long listOpenedAt;
    /** Реальные миллисекунды прошлого кадра — от них считается плавность наведения. */
    private long lastFrame;
    private float frameDelta = 16f;
    /** Прогресс кроссфейда кукла↔предмет: 0 — кукла, 1 — предмет. */
    private float itemFade;
    /** Прогресс наведения по зонам: ключ зоны → 0..1. */
    private final Map<String, Float> hoverAnim = new HashMap<>();

    public KitScreen() {
        super(Component.translatable("gui.pjmbasemod.kit.title"));
    }

    // -------------------------------------------------------------------------
    // Состояние
    // -------------------------------------------------------------------------

    private KitSnapshot snapshot() {
        return ClientKitState.snapshot();
    }

    private Loadout draft() {
        return ClientKitState.draft();
    }

    /** Слот оружия, к которому относится активная карточка: карточка класса показывает основное. */
    private String activeSlotName() {
        return activeCard == 2 ? "sidearm" : "primary";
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

    /** Виден ли сейчас предмет вместо куклы: список ролей куклу не подменяет. */
    private boolean showingItem() {
        return (listOpen && activeCard != CARD_ROLE) || attachmentListSlot != null;
    }

    private void closeLists() {
        listOpen = false;
        attachmentListSlot = null;
        forgetRowHovers();
    }

    private void openList() {
        listOpenedAt = Util.getMillis();
        listScroll = 0;
        forgetRowHovers();
    }

    /**
     * Гасит прогресс наведения только у строк выпадашек: иначе строка, на которой курсор
     * стоял в момент закрытия, при следующем открытии на миг вспыхивала бы подсветкой.
     * Карточки и кнопки не трогаем — иначе подсветка под курсором мигала бы на каждом
     * открытии списка.
     */
    private void forgetRowHovers() {
        hoverAnim.keySet().removeIf(key -> key.startsWith(ROW_KEY));
    }

    // -------------------------------------------------------------------------
    // Анимации — всё считается от Util.getMillis(), а не накоплением в render
    // -------------------------------------------------------------------------

    /** Прогресс 0..1 анимации, начавшейся через {@code delay} мс после открытия экрана. */
    private float progress(float delay, float duration) {
        return Mth.clamp((Util.getMillis() - openedAt - delay) / duration, 0f, 1f);
    }

    /** Прогресс раскрытия открытого списка. */
    private float listProgress() {
        return Mth.clamp((Util.getMillis() - listOpenedAt) / LIST_MS, 0f, 1f);
    }

    /** Появление экрана целиком. */
    private float intro() {
        return progress(0f, INTRO_MS);
    }

    private static float ease(float t) {
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    /** Смещение карточки рельса при въезде слева (0 — анимация закончилась). */
    private int railSlide(int index) {
        return -Math.round((1f - ease(progress(index * SLIDE_STEP_MS, SLIDE_MS))) * SLIDE_DIST);
    }

    /** Смещение правой карточки при въезде справа. */
    private int rightSlide(int index) {
        return Math.round((1f - ease(progress(index * SLIDE_STEP_MS, SLIDE_MS))) * SLIDE_DIST);
    }

    /**
     * Плавность наведения: прогресс зоны доводится к цели за {@link #HOVER_MS} по реальному
     * времени кадра, поэтому при просадке FPS длительность не едет.
     */
    private float hover(String key, boolean hovered) {
        float step = frameDelta / HOVER_MS;
        float value = Mth.clamp(hoverAnim.getOrDefault(key, 0f) + (hovered ? step : -step), 0f, 1f);
        hoverAnim.put(key, value);
        return value;
    }

    private int rowColor(String key, boolean hovered, int base) {
        return PjmGuiUtils.lerpColor(base, PjmGuiUtils.SCREEN_ROW_HOVER, hover(key, hovered));
    }

    // -------------------------------------------------------------------------
    // Геометрия — единственный источник координат для отрисовки и хит-теста
    // -------------------------------------------------------------------------

    /**
     * Отступ от краёв. Фиксированные 24 px на узком экране съедали бы почти треть ширины
     * (четыре отступа — 96 px из 320), поэтому на маленьком разрешении он ужимается.
     */
    private int pad() { return Mth.clamp(width / 40, 8, PAD); }

    private int desiredRailW() { return Mth.clamp(Math.round(width * 0.18f), 150, 230); }

    private int desiredRightW() { return Mth.clamp(Math.round(width * 0.22f), 190, 300); }

    /**
     * Множитель ужатия боковых колонок. Полы клампов аддитивны: 150 + 190 + минимальный
     * центр не влезают уже в эффективную ширину 480 (1920×1080 при GUI scale 4 — дефолт
     * автоматического масштаба), из-за чего коробка куклы схлопывалась до 44 px и ванильный
     * скиссор срезал игроку плечи с обеих сторон. Центр забирает {@link #MIN_CENTER_W}
     * первым, колонки делят остаток пропорционально своим долям.
     */
    private float columnSqueeze() {
        int desired = desiredRailW() + desiredRightW();
        int budget = Math.max(0, width - 4 * pad() - MIN_CENTER_W);
        return desired <= budget ? 1f : (float) budget / desired;
    }

    /** Колонка после ужатия, но не уже абсолютного пола — иначе иконка и текст не влезут. */
    private int column(int desired) {
        return Math.max(MIN_COLUMN_W, Math.round(desired * columnSqueeze()));
    }

    private int railW() { return column(desiredRailW()); }

    private int rightW() { return column(desiredRightW()); }

    private int railX() { return pad(); }

    private int rightX() { return width - pad() - rightW(); }

    private int centerX1() { return railX() + railW() + pad(); }

    private int centerX2() { return rightX() - pad(); }

    private int contentY1() { return TOP_BAR_H; }

    private int contentY2() { return height - BOTTOM_BAR_H; }

    /** Крестик закрытия в верхней полосе. */
    private Rect closeIcon() {
        return new Rect(width - pad() - 20, (TOP_BAR_H - 20) / 2, 20, 20);
    }

    /** Кнопка «Редактор» — левее крестика; вызывать только при {@code canEdit()}. */
    private Rect editorButton() {
        String label = Component.translatable("gui.pjmbasemod.kit.editor").getString();
        int w = font.width(label) + 14;
        return new Rect(closeIcon().x() - 8 - w, (TOP_BAR_H - 20) / 2, w, 20);
    }

    /** Карточка рельса вместе с текущим анимационным смещением. */
    private Rect slotCard(int index) {
        int y = contentY1() + SECTION_HEADER_H + index * (CARD_H + CARD_GAP);
        return new Rect(railX() + railSlide(index), y, railW(), CARD_H);
    }

    private Rect rightTopCard() {
        return new Rect(rightX() + rightSlide(0), contentY1() + SECTION_HEADER_H, rightW(), RIGHT_TOP_H);
    }

    private Rect rightBottomCard() {
        int y = contentY1() + SECTION_HEADER_H + RIGHT_TOP_H + CARD_GAP;
        return new Rect(rightX() + rightSlide(1), y, rightW(), Math.max(40, contentY2() - y));
    }

    /**
     * Масштаб куклы в пикселях на блок. Зажимается по обеим сторонам области: ванильный
     * хелпер режет сущность скиссором по переданному прямоугольнику, поэтому на узком
     * центре ограничения только по высоте не хватает — силуэту срезает плечи.
     */
    private int dollScale(Rect box) {
        float byHeight = box.h() * DOLL_FILL / DOLL_HEIGHT_BLOCKS;
        float byWidth = box.w() * DOLL_FILL / DOLL_WIDTH_BLOCKS;
        return Math.max(1, (int) Math.min(byHeight, byWidth));
    }

    /** Область куклы: под неё же рисуется предмет во время кроссфейда. */
    private Rect dollBox() {
        int y = contentY1() + 10;
        return new Rect(centerX1(), y, Math.max(40, centerX2() - centerX1()),
                Math.max(40, contentY2() - y - 36));
    }

    private Rect applyButton() {
        return new Rect(width - pad() - BTN_W, height - BOTTOM_BAR_H + (BOTTOM_BAR_H - BTN_H) / 2, BTN_W, BTN_H);
    }

    private Rect closeButton() {
        return new Rect(pad(), height - BOTTOM_BAR_H + (BOTTOM_BAR_H - BTN_H) / 2, BTN_W, BTN_H);
    }

    /** Сколько записей в списке активной карточки. */
    private int listSize() {
        return activeCard == CARD_ROLE
                ? snapshot().roles().size()
                : snapshot().pool(activeSlotName()).size();
    }

    private int listRows() {
        return Mth.clamp(listSize(), 0, MAX_ROWS);
    }

    /** Выпадашка активной карточки — справа от неё, высота анимирована. */
    private Rect dropdown() {
        Rect card = slotCard(activeCard);
        int x = card.x2() + 4;
        int w = Math.max(120, Math.min(280, centerX2() - x));
        int full = Math.max(ROW_H, listRows() * ROW_H);
        int y = Math.min(card.y(), Math.max(contentY1(), contentY2() - full));
        return new Rect(x, y, w, Math.max(1, Math.round(full * listProgress())));
    }

    private Rect dropdownRow(int index) {
        Rect d = dropdown();
        return new Rect(d.x(), d.y() + index * ROW_H, d.w(), ROW_H);
    }

    /** Индекс строки выпадашки под курсором либо -1 — общий источник для подсветки и клика. */
    private int hoveredRow(double mx, double my) {
        if (!listOpen) return -1;
        Rect d = dropdown();
        if (!d.contains(mx, my)) return -1;
        for (int i = 0; i < listRows(); i++) {
            if (dropdownRow(i).contains(mx, my)) return i;
        }
        return -1;
    }

    /** Слоты обвесов активного ствола, у которых есть кандидаты — один список на всё. */
    private List<String> attachSlots() {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null) return List.of();
        List<String> slots = new ArrayList<>();
        for (String slot : TaczCompat.attachmentSlots(view.gunId())) {
            if (view.attachments().containsKey(slot)) slots.add(slot);
        }
        return slots;
    }

    private Rect attachRow(int index) {
        Rect card = rightBottomCard();
        return new Rect(card.x() + 8, card.y() + ATTACH_ROWS_TOP + index * ATTACH_ROW_H,
                card.w() - 16, ATTACH_ROW_H - 2);
    }

    /**
     * Сколько строк обвесов реально помещается в нижнюю карточку. Общий предел для отрисовки
     * и хит-теста: без него на низком разрешении список рисовался бы обрезанным, а кликался
     * целиком — то есть клик ниже карточки открывал бы невидимый слот.
     */
    private int visibleAttachRows() {
        Rect card = rightBottomCard();
        int fits = Math.max(0, (card.y2() - card.y() - ATTACH_ROWS_TOP) / ATTACH_ROW_H);
        return Math.min(attachSlots().size(), fits);
    }

    /** Всего строк в списке обвесов: +1 на «без обвеса» — снять надетый прицел иначе нечем. */
    private int attachListSize() {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null || attachmentListSlot == null) return 0;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentListSlot);
        return list == null ? 0 : list.size() + 1;
    }

    private int attachListRows() {
        return Math.min(MAX_ROWS, attachListSize());
    }

    /** Окно выбора обвеса — слева от правой колонки, напротив своей строки. */
    private Rect attachDropdown() {
        int index = Math.max(0, attachSlots().indexOf(attachmentListSlot));
        int full = Math.max(ROW_H, attachListRows() * ROW_H);
        int w = 240;
        int x = Math.max(centerX1(), rightX() - 6 - w);
        int y = Mth.clamp(attachRow(index).y(), contentY1(), Math.max(contentY1(), contentY2() - full));
        return new Rect(x, y, w, Math.max(1, Math.round(full * listProgress())));
    }

    private Rect attachDropdownRow(int index) {
        Rect d = attachDropdown();
        return new Rect(d.x(), d.y() + index * ROW_H, d.w(), ROW_H);
    }

    /** Есть ли хоть один выбранный ствол — иначе «Экипировать» неактивна (и рисуется, и кликается). */
    private boolean canApply() {
        return selected("primary") != null || selected("sidearm") != null;
    }

    // -------------------------------------------------------------------------
    // Рендер
    // -------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        // Реальная длительность кадра: анимации наведения и кроссфейда не зависят от FPS.
        frameDelta = lastFrame == 0L ? 16f : Mth.clamp(now - lastFrame, 0L, 100L);
        lastFrame = now;

        float alpha = intro();
        float target = showingItem() ? 1f : 0f;
        float step = frameDelta / CROSSFADE_MS;
        itemFade = target > itemFade ? Math.min(target, itemFade + step) : Math.max(target, itemFade - step);

        // Фон: затемнение от края до края, рамки окна нет — интерфейс «висит» поверх игры.
        // Альфа берётся у самой константы, чтобы перекраска палитры не разошлась с экраном.
        int scrimAlpha = Math.round((PjmGuiUtils.SCREEN_SCRIM >>> 24) * alpha);
        g.fill(0, 0, width, height, PjmGuiUtils.withAlpha(PjmGuiUtils.SCREEN_SCRIM, scrimAlpha));

        g.setColor(1f, 1f, 1f, alpha);
        drawTopBar(g, mouseX, mouseY);
        drawRail(g, mouseX, mouseY);
        drawCenter(g, mouseX, mouseY);
        drawRightColumn(g, mouseX, mouseY);
        drawBottomBar(g, mouseX, mouseY);

        // Списки поверх всего — они наезжают на центр.
        if (listOpen) drawList(g, mouseX, mouseY);
        if (attachmentListSlot != null) drawAttachList(g, mouseX, mouseY);
        g.setColor(1f, 1f, 1f, 1f);
    }

    private void drawTopBar(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(0, 0, width, TOP_BAR_H, PjmGuiUtils.SCREEN_HEADER);
        PjmGuiUtils.drawAccentLine(g, 0, TOP_BAR_H - 2, width);

        // Слева: плашка роли цветом класса + текущее звание.
        CombatRole role = CombatRole.byIdOrAlias(snapshot().roleId());
        int roleColor = role == null ? PjmGuiUtils.ACCENT : 0xFF000000 | role.color();
        g.fill(pad(), 12, pad() + 3, 32, roleColor);
        String roleName = role == null
                ? Component.translatable("gui.pjmbasemod.kit.slot.role").getString()
                : Component.translatable(role.translationKey()).getString();
        g.drawString(font, roleName.toUpperCase(Locale.ROOT), pad() + 9, 12, roleColor, false);
        g.drawString(font, ClientRankState.state().displayName(), pad() + 9, 24,
                PjmGuiUtils.TEXT_MUTED, false);

        // По центру: крупный заголовок.
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(width / 2f, 15f, 0f);
        pose.scale(1.5f, 1.5f, 1f);
        g.drawCenteredString(font, title.getString().toUpperCase(Locale.ROOT), 0, 0, PjmGuiUtils.TEXT_PRIMARY);
        pose.popPose();

        if (snapshot().canEdit()) {
            Rect r = editorButton();
            boolean hovered = r.contains(mouseX, mouseY);
            g.fill(r.x(), r.y(), r.x2(), r.y2(), rowColor("editor", hovered, PjmGuiUtils.SCREEN_ROW));
            g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.editor").getString(),
                    r.x() + r.w() / 2, r.y() + 6, hovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
        }

        Rect close = closeIcon();
        boolean closeHovered = close.contains(mouseX, mouseY);
        g.drawCenteredString(font, "✕", close.x() + close.w() / 2, close.y() + 6,
                closeHovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
    }

    private void drawRail(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.loadout_header").getString()
                .toUpperCase(Locale.ROOT), railX(), contentY1() + 8, PjmGuiUtils.TEXT_LABEL, false);

        for (int i = 0; i < CARDS.length; i++) {
            Rect r = slotCard(i);
            boolean active = i == activeCard;
            boolean hovered = r.contains(mouseX, mouseY);
            int bg = active ? PjmGuiUtils.SCREEN_SELECT
                    : rowColor("card" + i, hovered, PjmGuiUtils.SCREEN_ROW);
            g.fill(r.x(), r.y(), r.x2(), r.y2(), bg);
            if (active) g.fill(r.x(), r.y(), r.x() + 2, r.y2(), PjmGuiUtils.ACCENT);

            drawCardIcon(g, i, r.x() + 8, r.y() + 10);

            String label = Component.translatable("gui.pjmbasemod.kit.slot." + CARDS[i]).getString();
            int textX = r.x() + 48;
            int textW = r.w() - 54;
            g.drawString(font, label.toUpperCase(Locale.ROOT), textX, r.y() + 12,
                    PjmGuiUtils.TEXT_LABEL, false);
            g.drawString(font, PjmGuiUtils.ellipsize(font, cardValue(i), textW), textX, r.y() + 28,
                    PjmGuiUtils.TEXT_PRIMARY, false);
        }
    }

    /** Иконка карточки 32×32: у оружия — стек ствола, у класса — цветной квадрат роли. */
    private void drawCardIcon(GuiGraphics g, int index, int x, int y) {
        if (index == CARD_ROLE) {
            CombatRole role = CombatRole.byIdOrAlias(snapshot().roleId());
            int color = role == null ? PjmGuiUtils.ACCENT : 0xFF000000 | role.color();
            g.fill(x, y, x + 32, y + 32, PjmGuiUtils.withAlpha(color, 0x66));
            g.fill(x + 10, y + 10, x + 22, y + 22, color);
            return;
        }
        KitSnapshot.WeaponView view = selected(CARDS[index]);
        if (view == null) return;
        ItemStack icon = TaczCompat.createStack(ResourceLocation.tryParse(view.gunId()), 1);
        if (icon.isEmpty()) return;
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0f);
        pose.scale(2f, 2f, 1f);
        g.renderItem(icon, 0, 0);
        pose.popPose();
    }

    private String cardValue(int index) {
        if (index == CARD_ROLE) {
            CombatRole role = CombatRole.byIdOrAlias(snapshot().roleId());
            return role == null
                    ? Component.translatable("gui.pjmbasemod.kit.empty_slot").getString()
                    : Component.translatable(role.translationKey()).getString();
        }
        KitSnapshot.WeaponView view = selected(CARDS[index]);
        return view == null
                ? Component.translatable("gui.pjmbasemod.kit.empty_slot").getString()
                : weaponName(view);
    }

    // -------------------------------------------------------------------------
    // Центр — кукла и предмет с кроссфейдом
    // -------------------------------------------------------------------------

    private void drawCenter(GuiGraphics g, int mouseX, int mouseY) {
        Rect box = dollBox();
        KitSnapshot.WeaponView shown = hoveredOrSelected(mouseX, mouseY);
        float alpha = intro();

        // Кукла гаснет по мере проявления предмета — оба состояния рисуются одновременно
        // только во время кроссфейда, поэтому наложение длится ~120 мс и не мешает.
        if (itemFade < 0.99f && minecraft != null && minecraft.player != null) {
            // Хелпер ванильный: он привязывает середину роста к центру прямоугольника,
            // крутит корпус за курсором и сам возвращает игроку углы после отрисовки.
            g.setColor(1f, 1f, 1f, (1f - itemFade) * alpha);
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, box.x(), box.y(), box.x2(), box.y2(),
                    dollScale(box), 0.0f, mouseX, mouseY, minecraft.player);
            g.setColor(1f, 1f, 1f, alpha);
        }

        if (itemFade > 0.01f && shown != null) {
            ItemStack stack = stackOf(shown, activeSlotName());
            if (!stack.isEmpty()) {
                g.setColor(1f, 1f, 1f, itemFade * alpha);
                PoseStack pose = g.pose();
                pose.pushPose();
                // Лёгкое покачивание, чтобы 3D-модель читалась объёмной, а не плоской картинкой.
                float bob = Mth.sin((Util.getMillis() % 4000L) / 4000f * (float) Math.PI * 2f) * 2f;
                pose.translate((box.x() + box.x2()) / 2f, (box.y() + box.y2()) / 2f + bob, 0f);
                // Предмет тоже вписывается в область — на узком центре 6× вылезал бы за края.
                float itemScale = Mth.clamp(Math.min(box.w(), box.h()) / 24f, 2f, 6f);
                pose.scale(itemScale, itemScale, itemScale);
                g.renderItem(stack, -8, -8);
                pose.popPose();
                g.setColor(1f, 1f, 1f, alpha);
            }
        }

        if (shown != null) {
            int cx = (box.x() + box.x2()) / 2;
            g.drawCenteredString(font, weaponName(shown), cx, box.y2() + 8, PjmGuiUtils.TEXT_PRIMARY);
            String type = TaczCompat.gunTypeById(shown.gunId());
            if (!type.isBlank()) {
                g.drawCenteredString(font, type.toUpperCase(Locale.ROOT), cx, box.y2() + 20,
                        PjmGuiUtils.TEXT_MUTED);
            }
        }
    }

    /** Запись под курсором в открытом списке стволов, иначе выбранная в слоте. */
    @Nullable
    private KitSnapshot.WeaponView hoveredOrSelected(int mouseX, int mouseY) {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(activeSlotName());
        if (activeCard != CARD_ROLE) {
            int row = hoveredRow(mouseX, mouseY);
            if (row >= 0) {
                int index = listScroll + row;
                if (index >= 0 && index < pool.size()) return pool.get(index);
            }
        }
        return selected(activeSlotName());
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

    /** Короткое имя обвеса: путь без namespace — в узкой колонке полный id не влезает. */
    private static String shortId(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }

    // -------------------------------------------------------------------------
    // Правая колонка — сводка ствола, статы и обвесы
    // -------------------------------------------------------------------------

    private void drawRightColumn(GuiGraphics g, int mouseX, int mouseY) {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        Rect top = rightTopCard();
        Rect card = rightBottomCard();

        // Заголовок секции — симметрично рельсу, иначе полоса SECTION_HEADER_H над колонкой
        // выглядит незамеченным сдвигом. Показывает, к какому слоту относится колонка.
        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.slot." + activeSlotName())
                .getString().toUpperCase(Locale.ROOT), rightX(), contentY1() + 8,
                PjmGuiUtils.TEXT_LABEL, false);

        // Обе карточки рисуются всегда: без выбранного ствола пустая нижняя рамка читается
        // как «здесь ничего нет», а её отсутствие — как дыра в вёрстке.
        g.fill(top.x(), top.y(), top.x2(), top.y2(), PjmGuiUtils.SCREEN_ROW);
        g.fill(card.x(), card.y(), card.x2(), card.y2(), PjmGuiUtils.SCREEN_ROW);

        if (view == null) {
            g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.not_configured").getString(),
                    top.x() + top.w() / 2, top.y() + 30, PjmGuiUtils.TEXT_MUTED);
            g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.empty_slot").getString(),
                    card.x() + card.w() / 2, card.y() + 12, PjmGuiUtils.TEXT_MUTED);
            return;
        }

        // Верхняя карточка: иконка по центру, под ней имя и патрон с ёмкостью магазина.
        ItemStack icon = TaczCompat.createStack(ResourceLocation.tryParse(view.gunId()), 1);
        if (!icon.isEmpty()) {
            PoseStack pose = g.pose();
            pose.pushPose();
            pose.translate(top.x() + top.w() / 2f - 16f, top.y() + 6f, 0f);
            pose.scale(2f, 2f, 1f);
            g.renderItem(icon, 0, 0);
            pose.popPose();
        }
        int cx = top.x() + top.w() / 2;
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, weaponName(view), top.w() - 12),
                cx, top.y() + 44, PjmGuiUtils.ACCENT);
        String ammo = TaczCompat.ammoId(view.gunId());
        g.drawCenteredString(font, shortId(ammo) + " · " + TaczCompat.magazineSize(view.gunId()),
                cx, top.y() + 56, PjmGuiUtils.TEXT_MUTED);

        // Нижняя карточка: статы, затем обвесы с фиксированного отступа ATTACH_ROWS_TOP.
        int sx = card.x() + 8;
        int sw = card.w() - 16;
        drawStat(g, sx, card.y() + 8, sw, "gui.pjmbasemod.kit.stat.magazines",
                String.valueOf(view.magazines()));
        List<String> modes = TaczCompat.fireModes(view.gunId());
        if (!modes.isEmpty()) {
            drawStat(g, sx, card.y() + 22, sw, "gui.pjmbasemod.kit.stat.firemode", String.join("/", modes));
        }
        PjmGuiUtils.drawAccentLine(g, sx, card.y() + 38, sw);
        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.attachments").getString()
                .toUpperCase(Locale.ROOT), sx, card.y() + 44, PjmGuiUtils.TEXT_LABEL, false);

        List<String> slots = attachSlots();
        for (int i = 0; i < visibleAttachRows(); i++) {
            String slot = slots.get(i);
            Rect row = attachRow(i);
            boolean hovered = row.contains(mouseX, mouseY);
            g.fill(row.x(), row.y(), row.x2(), row.y2(),
                    rowColor("attach" + slot, hovered, PjmGuiUtils.SCREEN_ROW_LOCKED));
            g.drawString(font, Component.translatable("gui.pjmbasemod.kit.attach." + slot).getString(),
                    row.x() + 4, row.y() + 3, PjmGuiUtils.TEXT_DIM, false);
            String chosen = draft().attachments(activeSlotName()).get(slot);
            String value = chosen == null ? "—" : shortId(chosen);
            g.drawString(font, PjmGuiUtils.ellipsize(font, value, row.w() / 2 - 6),
                    row.x() + row.w() / 2, row.y() + 3, PjmGuiUtils.TEXT_PRIMARY, false);
        }
    }

    private void drawStat(GuiGraphics g, int x, int y, int w, String key, String value) {
        g.drawString(font, Component.translatable(key).getString(), x, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, value, x + w - font.width(value), y, PjmGuiUtils.TEXT_PRIMARY, false);
    }

    // -------------------------------------------------------------------------
    // Нижняя полоса
    // -------------------------------------------------------------------------

    private void drawBottomBar(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(0, height - BOTTOM_BAR_H, width, height, PjmGuiUtils.SCREEN_HEADER);
        PjmGuiUtils.drawAccentLine(g, 0, height - BOTTOM_BAR_H, width);

        Rect close = closeButton();
        boolean closeHovered = close.contains(mouseX, mouseY);
        g.fill(close.x(), close.y(), close.x2(), close.y2(),
                rowColor("footerClose", closeHovered, PjmGuiUtils.SCREEN_ROW));
        g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.close").getString(),
                close.x() + close.w() / 2, close.y() + 7, PjmGuiUtils.TEXT_DIM);

        Rect apply = applyButton();
        boolean enabled = canApply();
        boolean applyHovered = enabled && apply.contains(mouseX, mouseY);
        int bg = enabled
                ? rowColor("footerApply", applyHovered, PjmGuiUtils.BTN_GREEN)
                : PjmGuiUtils.BTN_DISABLED;
        g.fill(apply.x(), apply.y(), apply.x2(), apply.y2(), bg);
        if (enabled) g.fill(apply.x(), apply.y(), apply.x() + 2, apply.y2(), PjmGuiUtils.ACCENT);
        g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.equip").getString(),
                apply.x() + apply.w() / 2, apply.y() + 7,
                enabled ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED);
    }

    // -------------------------------------------------------------------------
    // Выпадающие списки
    // -------------------------------------------------------------------------

    private void drawList(GuiGraphics g, int mouseX, int mouseY) {
        Rect d = dropdown();
        g.fill(d.x(), d.y(), d.x2(), d.y2(), PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, d.x(), d.y(), d.w(), d.h(), PjmGuiUtils.SCREEN_BORDER);
        // Скиссор по анимированной высоте: строки не вылезают из ещё не раскрывшегося окна.
        g.enableScissor(d.x(), d.y(), d.x2(), d.y2());
        if (activeCard == CARD_ROLE) {
            drawRoleRows(g, mouseX, mouseY);
        } else {
            drawWeaponRows(g, mouseX, mouseY);
        }
        g.disableScissor();

        int size = listSize();
        if (size > listRows()) {
            PjmGuiUtils.drawScrollbar(g, d.x2() - 4, d.y(), d.h(), size, listRows(), listScroll);
        }
    }

    private void drawRoleRows(GuiGraphics g, int mouseX, int mouseY) {
        List<KitSnapshot.RoleView> roles = snapshot().roles();
        for (int i = 0; i < listRows(); i++) {
            int index = listScroll + i;
            if (index >= roles.size()) break;
            KitSnapshot.RoleView role = roles.get(index);
            Rect row = dropdownRow(i);
            boolean hovered = row.contains(mouseX, mouseY);
            boolean current = role.roleId().equalsIgnoreCase(snapshot().roleId());

            int base = role.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (current ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW);
            g.fill(row.x() + 1, row.y() + 1, row.x2() - 1, row.y2() - 1,
                    role.locked() ? base : rowColor(ROW_KEY + "role:" + role.roleId(), hovered, base));

            CombatRole enumRole = CombatRole.byIdOrAlias(role.roleId());
            int color = role.locked() ? PjmGuiUtils.TEXT_MUTED
                    : (enumRole == null ? PjmGuiUtils.TEXT_PRIMARY : 0xFF000000 | enumRole.color());
            String name = Component.translatable("role.pjmbasemod." + role.roleId()).getString();
            g.drawString(font, PjmGuiUtils.ellipsize(font, name, row.w() - 90), row.x() + 6, row.y() + 5,
                    color, false);

            // Справа: занятость, а у закрытой роли — причина отказа вместо неё.
            String right = role.locked() && !role.lockReason().isBlank()
                    ? Component.translatable(role.lockReason()).getString()
                    : (role.limit() < 0
                        ? role.taken() + " · " + Component.translatable("gui.pjmbasemod.kit.role.unlimited").getString()
                        : role.taken() + "/" + role.limit());
            g.drawString(font, right, row.x2() - 6 - font.width(right), row.y() + 5,
                    PjmGuiUtils.TEXT_MUTED, false);
        }
    }

    private void drawWeaponRows(GuiGraphics g, int mouseX, int mouseY) {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(activeSlotName());
        String currentId = draft().weaponId(activeSlotName());
        for (int i = 0; i < listRows(); i++) {
            int index = listScroll + i;
            if (index >= pool.size()) break;
            KitSnapshot.WeaponView view = pool.get(index);
            Rect row = dropdownRow(i);
            boolean hovered = row.contains(mouseX, mouseY);

            int base = view.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (view.id().equals(currentId) ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW);
            g.fill(row.x() + 1, row.y() + 1, row.x2() - 1, row.y2() - 1,
                    view.locked() ? base : rowColor(ROW_KEY + "gun:" + view.id(), hovered, base));

            boolean showReason = view.locked() && !view.lockReason().isBlank();
            int color = view.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY;
            g.drawString(font, PjmGuiUtils.ellipsize(font, weaponName(view),
                            showReason ? row.w() - 90 : row.w() - 12),
                    row.x() + 6, row.y() + 5, color, false);
            if (showReason) {
                String reason = Component.translatable(view.lockReason(), view.requiredRank()).getString();
                g.drawString(font, reason, row.x2() - 6 - font.width(reason), row.y() + 5,
                        PjmGuiUtils.TEXT_MUTED, false);
            }
        }
    }

    private void drawAttachList(GuiGraphics g, int mouseX, int mouseY) {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null || attachmentListSlot == null) return;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentListSlot);
        if (list == null) return;

        Rect d = attachDropdown();
        g.fill(d.x(), d.y(), d.x2(), d.y2(), PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, d.x(), d.y(), d.w(), d.h(), PjmGuiUtils.SCREEN_BORDER);
        g.enableScissor(d.x(), d.y(), d.x2(), d.y2());

        String chosen = draft().attachments(activeSlotName()).get(attachmentListSlot);
        for (int i = 0; i < attachListRows(); i++) {
            int index = listScroll + i;
            if (index >= attachListSize()) break;
            Rect row = attachDropdownRow(i);
            boolean hovered = row.contains(mouseX, mouseY);
            if (index == 0) {
                g.fill(row.x() + 1, row.y() + 1, row.x2() - 1, row.y2() - 1,
                        rowColor(ROW_KEY + "att:none", hovered,
                                chosen == null ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW));
                g.drawString(font, Component.translatable("gui.pjmbasemod.kit.no_attachment").getString(),
                        row.x() + 6, row.y() + 5, PjmGuiUtils.TEXT_DIM, false);
                continue;
            }
            KitSnapshot.AttachmentView attachment = list.get(index - 1);
            int base = attachment.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (attachment.id().equals(chosen) ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW);
            g.fill(row.x() + 1, row.y() + 1, row.x2() - 1, row.y2() - 1,
                    attachment.locked() ? base : rowColor(ROW_KEY + "att:" + attachment.id(), hovered, base));

            String name = attachment.displayName().isBlank()
                    ? shortId(attachment.id()) : attachment.displayName();
            // Заблокированной строке нужно место под причину справа — как в списке стволов,
            // иначе игрок не поймёт, почему обвес недоступен.
            boolean showReason = attachment.locked() && !attachment.lockReason().isBlank();
            g.drawString(font, PjmGuiUtils.ellipsize(font, name, showReason ? row.w() - 90 : row.w() - 12),
                    row.x() + 6, row.y() + 5,
                    attachment.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY, false);
            if (showReason) {
                String reason = Component.translatable(attachment.lockReason(),
                        attachment.requiredRank()).getString();
                g.drawString(font, reason, row.x2() - 6 - font.width(reason), row.y() + 5,
                        PjmGuiUtils.TEXT_MUTED, false);
            }
        }
        g.disableScissor();

        if (attachListSize() > attachListRows()) {
            PjmGuiUtils.drawScrollbar(g, d.x2() - 4, d.y(), d.h(),
                    attachListSize(), attachListRows(), listScroll);
        }
    }

    // -------------------------------------------------------------------------
    // Ввод
    // -------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        // Открытый список перехватывает клик первым — он нарисован поверх всего.
        if (listOpen && handleListClick(mouseX, mouseY)) return true;
        if (attachmentListSlot != null && handleAttachListClick(mouseX, mouseY)) return true;
        if (listOpen || attachmentListSlot != null) {
            closeLists();
            return true;
        }

        if (closeIcon().contains(mouseX, mouseY)) {
            onClose();
            return true;
        }
        if (snapshot().canEdit() && editorButton().contains(mouseX, mouseY)) {
            PjmUiSounds.playClick();
            PjmNetworking.sendToServer(KitAdminActionPacket.open());
            return true;
        }

        for (int i = 0; i < CARDS.length; i++) {
            if (!slotCard(i).contains(mouseX, mouseY)) continue;
            PjmUiSounds.playClick();
            activeCard = i;
            // Пустой пул выпадашку не открывает — иначе игрок получает пустую чёрную коробку.
            if (listSize() > 0) {
                listOpen = true;
                openList();
            }
            return true;
        }

        List<String> slots = attachSlots();
        for (int i = 0; i < visibleAttachRows(); i++) {
            if (!attachRow(i).contains(mouseX, mouseY)) continue;
            PjmUiSounds.playClick();
            attachmentListSlot = slots.get(i);
            openList();
            return true;
        }

        if (canApply() && applyButton().contains(mouseX, mouseY)) {
            PjmUiSounds.playClick();
            PjmNetworking.sendToServer(new KitApplyPacket(draft()));
            onClose();
            return true;
        }
        if (closeButton().contains(mouseX, mouseY)) {
            onClose();
            return true;
        }
        return false;
    }

    private boolean handleListClick(double mouseX, double mouseY) {
        int row = hoveredRow(mouseX, mouseY);
        if (row < 0) return false;
        int index = listScroll + row;
        return activeCard == CARD_ROLE ? selectRole(index) : selectWeapon(index);
    }

    /**
     * Выбор роли: клиент только шлёт пакет и закрывает список. Состав оружия не
     * перерисовывается оптимистично — сервер может отказать по лимиту или кулдауну,
     * и тогда игрок увидел бы пул роли, которую не получил. Ответный {@code KitSyncPacket}
     * обновит и роль, и пулы разом.
     */
    private boolean selectRole(int index) {
        List<KitSnapshot.RoleView> roles = snapshot().roles();
        if (index < 0 || index >= roles.size()) return false;
        KitSnapshot.RoleView role = roles.get(index);
        if (role.locked()) {
            PjmUiSounds.playDenied();
            return true;
        }
        PjmUiSounds.playClassChange();
        PjmNetworking.sendToServer(new KitSelectRolePacket(role.roleId()));
        closeLists();
        return true;
    }

    private boolean selectWeapon(int index) {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(activeSlotName());
        if (index < 0 || index >= pool.size()) return false;
        KitSnapshot.WeaponView view = pool.get(index);
        if (view.locked()) {
            PjmUiSounds.playDenied();
            return true;
        }
        PjmUiSounds.playClick();
        // Смена ствола сбрасывает обвесы слота: обвесы старого на новом бессмысленны.
        ClientKitState.setDraft(draft().withWeapon(activeSlotName(), view.id()));
        closeLists();
        return true;
    }

    private boolean handleAttachListClick(double mouseX, double mouseY) {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null || attachmentListSlot == null) return false;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentListSlot);
        if (list == null) return false;
        if (!attachDropdown().contains(mouseX, mouseY)) return false;

        for (int i = 0; i < attachListRows(); i++) {
            int index = listScroll + i;
            if (index >= attachListSize()) break;
            if (!attachDropdownRow(i).contains(mouseX, mouseY)) continue;
            if (index == 0) {
                PjmUiSounds.playClick();
                ClientKitState.setDraft(draft().withAttachment(activeSlotName(), attachmentListSlot, null));
            } else {
                KitSnapshot.AttachmentView attachment = list.get(index - 1);
                if (attachment.locked()) {
                    PjmUiSounds.playDenied();
                    return true;
                }
                PjmUiSounds.playClick();
                ClientKitState.setDraft(
                        draft().withAttachment(activeSlotName(), attachmentListSlot, attachment.id()));
            }
            closeLists();
            return true;
        }
        return false;
    }

    /**
     * Прокрутка открытого списка. Открыт всегда ровно один из двух (строка обвеса кликается
     * только когда выпадашка карточки закрыта), поэтому оба делят {@link #listScroll} —
     * иначе хвост длинного списка обвесов был бы недостижим за десятой строкой.
     */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        int size = listOpen ? listSize() : (attachmentListSlot != null ? attachListSize() : -1);
        if (size < 0) return false;
        listScroll = Mth.clamp(listScroll - (int) Math.signum(deltaY), 0, Math.max(0, size - MAX_ROWS));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
