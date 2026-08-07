package ru.liko.pjmbasemod.client.gui.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.Util;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.gui.EntityPreview;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.client.match.ClientMatchState;
import ru.liko.pjmbasemod.common.compat.SbwVehicleStats;
import ru.liko.pjmbasemod.common.garage.GarageFilter;
import ru.liko.pjmbasemod.common.garage.GarageSnapshot;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.CraftVehiclePacket;
import ru.liko.pjmbasemod.common.network.packet.RecycleVehiclePacket;
import ru.liko.pjmbasemod.common.network.packet.SpawnVehiclePacket;
import ru.liko.pjmbasemod.common.network.packet.StoreVehiclePacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * GUI виртуального гаража: три вкладки — «Сборка» (каталог), «Гараж» (сохранённые экземпляры)
 * и «В поле» (техника фракции, уже выехавшая в мир).
 *
 * <p>Вёрстка по образцу {@link KitScreen}: верхняя полоса → рельс слева, 3D-превью по центру,
 * карточка ТТХ справа → нижняя полоса с очередью и кнопками действий. В отличие от кит-меню
 * экран остаётся <b>панелью</b> на {@link PjmBaseScreen}, а не идёт от края до края.</p>
 *
 * <p><b>Клик по карточке рельса — выбор, а не действие.</b> Действие всегда одно и живёт в
 * нижней полосе: так кнопка не зависит от того, попал ли курсор в строку списка.</p>
 *
 * <p><b>Единый источник координат.</b> Каждая интерактивная зона описана ровно одним методом,
 * возвращающим {@link Rect}; и рендер, и хит-тест зовут этот метод.</p>
 */
public class GarageScreen extends PjmBaseScreen {

    private static final int GUI_WIDTH = 600;
    private static final int GUI_HEIGHT = 340;
    private static final int HEADER_HEIGHT = 26;
    private static final int FOOTER_HEIGHT = 34;
    private static final int RAIL_WIDTH = 152;
    private static final int CARD_WIDTH = 178;
    private static final int PAD = 6;

    private static final int SEGMENT_HEIGHT = 18;
    private static final int SEARCH_HEIGHT = 16;
    private static final int CHIP_HEIGHT = 14;
    private static final int ROW_HEIGHT = 30;
    private static final int STAT_ROW_H = 11;
    private static final int BTN_HEIGHT = 22;

    private static final ResourceLocation LOCK_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            Pjmbasemod.MODID, "textures/icon/lock.png");

    /** Полный оборот превью укладывается в 360 px перетаскивания. */
    private static final float ROTATE_PER_PIXEL = 1f;

    private static final int TAB_CRAFT = 0;
    private static final int TAB_GARAGE = 1;
    private static final int TAB_FIELD = 2;

    private GarageSnapshot snapshot;
    /** Момент получения снимка — от него локально отсчитывается остаток сборки. */
    private long snapshotAtMs;
    private int tab = TAB_CRAFT;
    private int scroll;

    private String search = "";
    private boolean searchFocused;
    private String category = GarageFilter.ALL;
    /** Выбранная позиция на каждой вкладке — по ключу, чтобы переживать обновление снимка. */
    private final String[] selectedKey = {"", "", ""};

    /** Ручной поворот превью; пока игрок не тянул мышью, модель крутится сама. */
    private float manualSpin;
    private boolean manualSpinActive;

    // Меню выбора техники для возврата в гараж (оверлей поверх экрана).
    @Nullable
    private java.util.List<ru.liko.pjmbasemod.common.network.packet.StoreOptionsPacket.Option> storeOptions;
    private int storeScroll;
    private static final int STORE_MENU_WIDTH = 240;
    private static final int STORE_ROW_HEIGHT = 22;
    private static final int STORE_MENU_HEADER = 24;
    private static final int STORE_MENU_VISIBLE_ROWS = 8;

    // Меню выбора точки спавна (оверлей поверх экрана, переиспользует раскладку store-меню).
    @Nullable
    private java.util.List<ru.liko.pjmbasemod.common.network.packet.SpawnPointOptionsPacket.PointOption> spawnOptions;
    @Nullable
    private java.util.UUID spawnInstanceId;
    private int spawnScroll;

    /**
     * Строка рельса. Ровно одно из полей {@code def}/{@code inst}/{@code field} не {@code null} —
     * по нему карточка справа понимает, что показывать.
     */
    private record Row(String key, String name, ItemStack icon, int count,
                       @Nullable GarageSnapshot.DefEntry def,
                       @Nullable GarageSnapshot.InstanceEntry inst,
                       @Nullable GarageSnapshot.FieldEntry field) {

        boolean locked() {
            if (def != null) return !def.roleAllowed() || !def.rankAllowed();
            if (inst != null) return !inst.roleAllowed() || !inst.rankAllowed();
            return false;
        }

        String entityType() {
            if (def != null) return def.entityType();
            if (inst != null) return inst.entityType();
            return field == null ? "" : field.entityType();
        }

        @Nullable
        CompoundTag nbt() {
            if (def != null) return def.previewNbt();
            if (inst != null) return inst.entityNbt();
            return null;
        }
    }

    public GarageScreen(GarageSnapshot snapshot) {
        super(Component.translatable("gui.pjmbasemod.garage.title"), GUI_WIDTH, GUI_HEIGHT);
        this.snapshot = snapshot;
        this.snapshotAtMs = Util.getMillis();
    }

    /** Открыть экран (вызывается из обработчика пакета). */
    public static void open(GarageSnapshot snapshot) {
        Minecraft.getInstance().setScreen(new GarageScreen(snapshot));
    }

    /** Обновить данные, если экран сейчас открыт. */
    public void updateSnapshot(GarageSnapshot snapshot) {
        this.snapshot = snapshot;
        this.snapshotAtMs = Util.getMillis();
        clampScroll();
    }

    public boolean isShowing() {
        return Minecraft.getInstance().screen == this;
    }

    @Override
    protected void init() {
        super.init();
        clampScroll();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---------------------------------------------------------------- данные строк

    /** Экземпляры гаража, схлопнутые по типу техники (порядок каталога сохраняется). */
    private List<Row> garageRows() {
        Map<String, List<GarageSnapshot.InstanceEntry>> byDef = new LinkedHashMap<>();
        for (GarageSnapshot.InstanceEntry inst : snapshot.instances()) {
            byDef.computeIfAbsent(inst.defId() + "|" + inst.displayName(), k -> new ArrayList<>()).add(inst);
        }
        List<Row> rows = new ArrayList<>(byDef.size());
        for (List<GarageSnapshot.InstanceEntry> group : byDef.values()) {
            GarageSnapshot.InstanceEntry first = group.get(0);
            rows.add(new Row("inst:" + first.defId() + "|" + first.displayName(), first.displayName(),
                    iconFor(first.defId()), group.size(), null, first, null));
        }
        return rows;
    }

    /** Все строки текущей вкладки — уже отфильтрованные поиском и категорией. */
    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        if (tab == TAB_CRAFT) {
            for (GarageSnapshot.DefEntry def : snapshot.definitions()) {
                if (!GarageFilter.matches(def.displayName(), def.category(), search, category)) continue;
                rows.add(new Row("def:" + def.id(), def.displayName(), iconStack(def.iconItem()), 1,
                        def, null, null));
            }
            return rows;
        }
        if (tab == TAB_GARAGE) {
            for (Row row : garageRows()) {
                if (!GarageFilter.matches(row.name(), categoryOf(row.inst().defId()), search, category)) continue;
                rows.add(row);
            }
            return rows;
        }
        for (GarageSnapshot.FieldEntry entry : snapshot.field()) {
            if (!GarageFilter.matches(entry.displayName(), categoryOf(entry.defId()), search, category)) continue;
            rows.add(new Row("field:" + entry.entityId(), entry.displayName(),
                    iconFor(entry.defId()), 1, null, null, entry));
        }
        return rows;
    }

    /** Чипы категорий строятся по каталогу — он один и тот же для всех вкладок. */
    private List<String> categories() {
        List<String> raw = new ArrayList<>(snapshot.definitions().size());
        for (GarageSnapshot.DefEntry def : snapshot.definitions()) {
            raw.add(def.category());
        }
        return GarageFilter.categories(raw);
    }

    /** Категория позиции по id определения — экземпляры и техника в поле её не носят. */
    private String categoryOf(String defId) {
        for (GarageSnapshot.DefEntry def : snapshot.definitions()) {
            if (def.id().equals(defId)) return def.category();
        }
        return "";
    }

    /** Иконка по id определения; определения нет в каталоге — ванильная вагонетка. */
    private ItemStack iconFor(String defId) {
        for (GarageSnapshot.DefEntry def : snapshot.definitions()) {
            if (def.id().equals(defId)) return iconStack(def.iconItem());
        }
        return new ItemStack(Items.MINECART);
    }

    private static ItemStack iconStack(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        Item item = id == null ? null : BuiltInRegistries.ITEM.get(id);
        return item == null || item == Items.AIR ? new ItemStack(Items.MINECART) : new ItemStack(item);
    }

    @Nullable
    private Row selected() {
        List<Row> rows = rows();
        if (rows.isEmpty()) return null;
        for (Row row : rows) {
            if (row.key().equals(selectedKey[tab])) return row;
        }
        // Выбранное отфильтровали или оно исчезло из снимка — выбираем первое видимое.
        selectedKey[tab] = rows.get(0).key();
        return rows.get(0);
    }

    // ---------------------------------------------------------------- геометрия

    /** Прямоугольник в виртуальных координатах с проверкой попадания мыши. */
    private record Rect(int x, int y, int w, int h) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private int contentTop()    { return guiTop() + HEADER_HEIGHT + PAD; }
    private int contentBottom() { return guiTop() + GUI_HEIGHT - FOOTER_HEIGHT - PAD; }
    private int railLeft()      { return guiLeft() + PAD; }
    private int centerLeft()    { return railLeft() + RAIL_WIDTH + PAD; }
    private int cardLeft()      { return guiLeft() + GUI_WIDTH - CARD_WIDTH - PAD; }
    private int centerRight()   { return cardLeft() - PAD; }

    private Rect closeRect() {
        return new Rect(guiLeft() + GUI_WIDTH - 26, guiTop(), 26, HEADER_HEIGHT);
    }

    private Rect segmentRect(int index) {
        int w = RAIL_WIDTH / 3;
        return new Rect(railLeft() + index * w, contentTop(), w - 1, SEGMENT_HEIGHT);
    }

    private Rect searchRect() {
        return new Rect(railLeft(), contentTop() + SEGMENT_HEIGHT + 4, RAIL_WIDTH, SEARCH_HEIGHT);
    }

    /** Чипы категорий переносятся по строкам; «Все» всегда первый. */
    private List<Rect> chipRects(List<String> chips) {
        List<Rect> rects = new ArrayList<>(chips.size() + 1);
        int x = railLeft();
        int y = searchRect().y() + SEARCH_HEIGHT + 4;
        for (int i = 0; i <= chips.size(); i++) {
            String label = i == 0 ? allChipLabel() : chips.get(i - 1);
            int w = font.width(label) + 10;
            if (x + w > railLeft() + RAIL_WIDTH && x > railLeft()) {
                x = railLeft();
                y += CHIP_HEIGHT + 2;
            }
            rects.add(new Rect(x, y, w, CHIP_HEIGHT));
            x += w + 3;
        }
        return rects;
    }

    private String allChipLabel() {
        return Component.translatable("gui.pjmbasemod.garage.filter_all").getString();
    }

    private int listTop() {
        List<Rect> chips = chipRects(categories());
        Rect last = chips.get(chips.size() - 1);
        return last.y() + CHIP_HEIGHT + 5;
    }

    private Rect rowRect(int visibleIndex) {
        return new Rect(railLeft(), listTop() + visibleIndex * ROW_HEIGHT, RAIL_WIDTH, ROW_HEIGHT - 2);
    }

    private int rowsVisible() {
        return Math.max(1, (contentBottom() - listTop()) / ROW_HEIGHT);
    }

    /** Кнопки нижней полосы — справа налево, состав зависит от вкладки. */
    private Rect footerButton(int indexFromRight, int width) {
        int right = guiLeft() + GUI_WIDTH - PAD;
        int x = right - width;
        for (int i = 0; i < indexFromRight; i++) {
            x -= footerButtonWidth(i) + 4;
        }
        return new Rect(x, guiTop() + GUI_HEIGHT - FOOTER_HEIGHT + (FOOTER_HEIGHT - BTN_HEIGHT) / 2,
                width, BTN_HEIGHT);
    }

    private int footerButtonWidth(int indexFromRight) {
        if (tab == TAB_GARAGE) {
            return switch (indexFromRight) {
                case 0 -> 96;   // Выпустить
                case 1 -> 112;  // Спрятать в гараж
                default -> 96;  // Утилизировать
            };
        }
        return 112; // Собрать
    }

    private Rect craftButtonRect()   { return footerButton(0, footerButtonWidth(0)); }
    private Rect spawnButtonRect()   { return footerButton(0, footerButtonWidth(0)); }
    private Rect storeButtonRect()   { return footerButton(1, footerButtonWidth(1)); }
    private Rect recycleButtonRect() { return footerButton(2, footerButtonWidth(2)); }

    private void clampScroll() {
        int max = Math.max(0, rows().size() - rowsVisible());
        scroll = Mth.clamp(scroll, 0, max);
    }

    private void switchTab(int newTab) {
        if (tab == newTab) return;
        tab = newTab;
        scroll = 0;
    }

    // ---------------------------------------------------------------- ввод

    @Override
    protected boolean mouseScrolledScaled(int mouseX, int mouseY, double scrollX, double scrollY) {
        if (spawnMenuOpen()) {
            if (scrollY != 0) {
                int max = Math.max(0, spawnOptions.size() - spawnMenuRows());
                spawnScroll = Mth.clamp(spawnScroll - (int) Math.signum(scrollY), 0, max);
            }
            return true;
        }
        if (storeMenuOpen()) {
            if (scrollY != 0) {
                int max = Math.max(0, storeOptions.size() - storeMenuRows());
                storeScroll = Mth.clamp(storeScroll - (int) Math.signum(scrollY), 0, max);
            }
            return true;
        }
        if (scrollY != 0) {
            scroll -= (int) Math.signum(scrollY);
            clampScroll();
            return true;
        }
        return super.mouseScrolledScaled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (spawnMenuOpen() && keyCode == 256) {
            PjmUiSounds.playClick();
            closeSpawnMenu();
            return true;
        }
        if (storeMenuOpen() && keyCode == 256) {
            PjmUiSounds.playClick();
            closeStoreMenu();
            return true;
        }
        if (searchFocused) {
            // Esc снимает фокус с поиска, а не закрывает экран — иначе набор текста стоил бы окна.
            if (keyCode == 256) {
                searchFocused = false;
                return true;
            }
            if (keyCode == 259) { // backspace
                if (!search.isEmpty()) {
                    search = search.substring(0, search.length() - 1);
                    scroll = 0;
                }
                return true;
            }
            if (keyCode == 257 || keyCode == 335) { // enter
                searchFocused = false;
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (searchFocused && codePoint >= ' ') {
            search += codePoint;
            scroll = 0;
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        if (button != 0) return super.mouseClickedScaled(mouseX, mouseY, button);

        if (spawnMenuOpen()) return handleSpawnMenuClick(mouseX, mouseY);
        if (storeMenuOpen()) return handleStoreMenuClick(mouseX, mouseY);

        if (closeRect().contains(mouseX, mouseY)) {
            PjmUiSounds.playClick();
            this.onClose();
            return true;
        }

        for (int i = 0; i < 3; i++) {
            if (segmentRect(i).contains(mouseX, mouseY)) {
                PjmUiSounds.playClick();
                switchTab(i);
                return true;
            }
        }

        searchFocused = searchRect().contains(mouseX, mouseY);
        if (searchFocused) {
            PjmUiSounds.playClick();
            return true;
        }

        List<String> chips = categories();
        List<Rect> chipRects = chipRects(chips);
        for (int i = 0; i < chipRects.size(); i++) {
            if (chipRects.get(i).contains(mouseX, mouseY)) {
                PjmUiSounds.playClick();
                category = i == 0 ? GarageFilter.ALL : chips.get(i - 1);
                scroll = 0;
                clampScroll();
                return true;
            }
        }

        List<Row> rows = rows();
        for (int i = 0; i < rowsVisible() && scroll + i < rows.size(); i++) {
            if (rowRect(i).contains(mouseX, mouseY)) {
                PjmUiSounds.playClick();
                selectedKey[tab] = rows.get(scroll + i).key();
                return true;
            }
        }

        return handleFooterClick(mouseX, mouseY);
    }

    private boolean handleFooterClick(int mouseX, int mouseY) {
        Row row = selected();
        if (tab == TAB_CRAFT) {
            if (craftButtonRect().contains(mouseX, mouseY) && canCraft(row)) {
                PjmUiSounds.playClick();
                PjmNetworking.sendToServer(new CraftVehiclePacket(row.def().id()));
                return true;
            }
            return true;
        }
        if (tab == TAB_GARAGE) {
            if (spawnButtonRect().contains(mouseX, mouseY) && canSpawn(row)) {
                PjmUiSounds.playClick();
                PjmNetworking.sendToServer(new SpawnVehiclePacket(row.inst().instanceId()));
                return true;
            }
            if (storeButtonRect().contains(mouseX, mouseY) && snapshot.canStore()) {
                PjmUiSounds.playClick();
                PjmNetworking.sendToServer(StoreVehiclePacket.INSTANCE);
                return true;
            }
            if (recycleButtonRect().contains(mouseX, mouseY) && canRecycle(row)) {
                PjmUiSounds.playClick();
                PjmNetworking.sendToServer(new RecycleVehiclePacket(row.inst().instanceId()));
                return true;
            }
        }
        return true;
    }

    @Override
    protected boolean mouseDraggedScaled(int mouseX, int mouseY, int button, double dragX, double dragY) {
        if (button == 0 && !spawnMenuOpen() && !storeMenuOpen()
                && mouseX >= centerLeft() && mouseX <= centerRight()
                && mouseY >= contentTop() && mouseY <= contentBottom()) {
            if (!manualSpinActive) {
                manualSpinActive = true;
                manualSpin = autoSpin();
            }
            manualSpin += (float) dragX * ROTATE_PER_PIXEL;
            return true;
        }
        return super.mouseDraggedScaled(mouseX, mouseY, button, dragX, dragY);
    }

    private static float autoSpin() {
        return (Util.getMillis() % 12000L) / 12000.0F * 360.0F;
    }

    private boolean canCraft(@Nullable Row row) {
        return row != null && row.def() != null && snapshot.canCraft()
                && row.def().affordable() && row.def().roleAllowed() && row.def().rankAllowed();
    }

    private boolean canSpawn(@Nullable Row row) {
        return row != null && row.inst() != null && snapshot.canSpawn()
                && row.inst().roleAllowed() && row.inst().rankAllowed();
    }

    private boolean canRecycle(@Nullable Row row) {
        return row != null && row.inst() != null && snapshot.canStore()
                && row.inst().roleAllowed() && row.inst().rankAllowed();
    }

    // ---------------------------------------------------------------- рендер

    @Override
    protected void renderScaled(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = guiLeft();
        int top = guiTop();

        PjmGuiUtils.drawScreenPanel(graphics, left, top, GUI_WIDTH, GUI_HEIGHT, RAIL_WIDTH + PAD * 2, HEADER_HEIGHT);

        // Модальное меню: контент гаража не рисуем вовсе, иначе 3D-превью просвечивает
        // поверх меню через depth-буфер.
        if (storeMenuOpen() || spawnMenuOpen()) {
            if (storeMenuOpen()) renderStoreMenu(graphics, mouseX, mouseY);
            if (spawnMenuOpen()) renderSpawnMenu(graphics, mouseX, mouseY);
            return;
        }

        drawHeader(graphics, mouseX, mouseY);
        drawRail(graphics, mouseX, mouseY);

        Row row = selected();
        drawPreview(graphics, row, partialTick);
        drawCard(graphics, row);
        drawFooter(graphics, row, mouseX, mouseY);
    }

    private void drawHeader(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = guiLeft();
        int top = guiTop();

        graphics.drawString(font, getTitle(), left + 8, top + 9, PjmGuiUtils.TEXT_PRIMARY, false);
        int x = left + 8 + font.width(getTitle().getString()) + 6;
        if (!snapshot.garageLabel().isEmpty()) {
            String label = "· " + snapshot.garageLabel();
            graphics.drawString(font, label, x, top + 9, PjmGuiUtils.ACCENT, false);
        }

        // Тикеты своей фракции берём из состояния матча — по сети ради них ничего не гоняем.
        String tickets = myTickets();
        String slots = Component.translatable("gui.pjmbasemod.garage.header_slots",
                craftsInQueue(), snapshot.assemblySlots()).getString();
        int right = left + GUI_WIDTH - 30;
        graphics.drawString(font, slots, right - font.width(slots), top + 9, PjmGuiUtils.TEXT_DIM, false);
        if (!tickets.isEmpty()) {
            right -= font.width(slots) + 12;
            graphics.drawString(font, tickets, right - font.width(tickets), top + 9, PjmGuiUtils.TEXT_GOLD, false);
        }

        boolean hoverClose = closeRect().contains(mouseX, mouseY);
        graphics.drawString(font, "✕", left + GUI_WIDTH - 16, top + 9,
                hoverClose ? 0xFFD06060 : 0xFFB05050, false);
    }

    /** Тикеты своей фракции строкой или "" — вне матча их показывать нечего. */
    private String myTickets() {
        String myTeam = ClientMatchState.myTeamId();
        if (myTeam == null || myTeam.isBlank()) return "";
        for (var line : ClientMatchState.teams()) {
            if (myTeam.equals(line.teamId())) {
                return Component.translatable("gui.pjmbasemod.garage.header_tickets", line.tickets()).getString();
            }
        }
        return "";
    }

    private int craftsInQueue() {
        int crafts = 0;
        for (GarageSnapshot.QueueEntry entry : snapshot.queue()) {
            if (!entry.repair()) crafts++;
        }
        return crafts;
    }

    private void drawRail(GuiGraphics graphics, int mouseX, int mouseY) {
        String[] labels = {
                Component.translatable("gui.pjmbasemod.garage.tab.craft").getString(),
                Component.translatable("gui.pjmbasemod.garage.tab.garage").getString(),
                Component.translatable("gui.pjmbasemod.garage.tab.field").getString()};
        for (int i = 0; i < labels.length; i++) {
            Rect r = segmentRect(i);
            boolean active = tab == i;
            boolean hovered = r.contains(mouseX, mouseY);
            graphics.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(),
                    active ? PjmGuiUtils.SCREEN_SELECT : hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            if (active) {
                graphics.fill(r.x(), r.y() + r.h() - 2, r.x() + r.w(), r.y() + r.h(), PjmGuiUtils.ACCENT);
            }
            graphics.drawCenteredString(font, PjmGuiUtils.ellipsize(font, labels[i], r.w() - 4),
                    r.x() + r.w() / 2, r.y() + 5, active ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
        }

        Rect s = searchRect();
        graphics.fill(s.x(), s.y(), s.x() + s.w(), s.y() + s.h(), PjmGuiUtils.SCREEN_ROW);
        if (searchFocused) {
            PjmGuiUtils.drawBorder(graphics, s.x(), s.y(), s.w(), s.h(), PjmGuiUtils.ACCENT_DIM);
        }
        String shown = search.isEmpty() && !searchFocused
                ? Component.translatable("gui.pjmbasemod.garage.search_hint").getString()
                : search + (searchFocused && (Util.getMillis() / 500L) % 2 == 0 ? "_" : "");
        graphics.drawString(font, PjmGuiUtils.ellipsize(font, shown, s.w() - 8), s.x() + 4, s.y() + 4,
                search.isEmpty() && !searchFocused ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY, false);

        List<String> chips = categories();
        List<Rect> chipRects = chipRects(chips);
        for (int i = 0; i < chipRects.size(); i++) {
            Rect r = chipRects.get(i);
            String label = i == 0 ? allChipLabel() : chips.get(i - 1);
            boolean active = i == 0 ? category.isBlank() : chips.get(i - 1).equalsIgnoreCase(category);
            boolean hovered = r.contains(mouseX, mouseY);
            graphics.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(),
                    active ? PjmGuiUtils.SCREEN_SELECT : hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            graphics.drawCenteredString(font, label, r.x() + r.w() / 2, r.y() + 3,
                    active ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
        }

        List<Row> rows = rows();
        if (rows.isEmpty()) {
            graphics.drawCenteredString(font, emptyListText(), railLeft() + RAIL_WIDTH / 2,
                    listTop() + 16, PjmGuiUtils.TEXT_MUTED);
            return;
        }
        clampScroll();
        for (int i = 0; i < rowsVisible() && scroll + i < rows.size(); i++) {
            drawRow(graphics, rows.get(scroll + i), rowRect(i), mouseX, mouseY);
        }
        PjmGuiUtils.drawScrollbar(graphics, railLeft() + RAIL_WIDTH - 3, listTop(),
                rowsVisible() * ROW_HEIGHT - 2, rows.size(), rowsVisible(), scroll);
    }

    private Component emptyListText() {
        return switch (tab) {
            case TAB_GARAGE -> Component.translatable("gui.pjmbasemod.garage.empty_garage");
            case TAB_FIELD -> Component.translatable("gui.pjmbasemod.garage.empty_field");
            default -> Component.translatable("gui.pjmbasemod.garage.empty_catalog");
        };
    }

    private void drawRow(GuiGraphics graphics, Row row, Rect r, int mouseX, int mouseY) {
        boolean active = row.key().equals(selectedKey[tab]);
        boolean hovered = r.contains(mouseX, mouseY);
        int bg = row.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                : active ? PjmGuiUtils.SCREEN_SELECT
                : hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW;
        graphics.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), bg);
        if (active) {
            graphics.fill(r.x(), r.y(), r.x() + 2, r.y() + r.h(), PjmGuiUtils.ACCENT);
        }

        graphics.renderItem(row.icon(), r.x() + 5, r.y() + 6);

        int textX = r.x() + 26;
        int textW = r.w() - 30;
        String name = PjmGuiUtils.ellipsize(font, row.name(), textW - (row.count() > 1 ? 20 : 0));
        graphics.drawString(font, name, textX, r.y() + 4,
                row.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY, false);
        if (row.count() > 1) {
            graphics.drawString(font, "×" + row.count(), textX + font.width(name) + 4, r.y() + 4,
                    PjmGuiUtils.TEXT_GOLD, false);
        }

        graphics.drawString(font, PjmGuiUtils.ellipsize(font, rowSubtitle(row), textW), textX, r.y() + 15,
                PjmGuiUtils.TEXT_LABEL, false);
        if (row.locked()) {
            graphics.blit(LOCK_TEXTURE, r.x() + r.w() - 13, r.y() + 4, 0, 0, 9, 9, 16, 16);
        }
    }

    /** Вторая строка карточки рельса: чем позиция отличается от соседних на этой вкладке. */
    private String rowSubtitle(Row row) {
        if (row.def() != null) {
            GarageSnapshot.DefEntry def = row.def();
            if (def.pendingCount() > 0) {
                return Component.translatable("gui.pjmbasemod.garage.row_assembling",
                        formatSeconds(remainingSeconds(def))).getString();
            }
            return def.ticketCost() > 0
                    ? Component.translatable("gui.pjmbasemod.garage.ticket_cost", def.ticketCost()).getString()
                    : Component.translatable("gui.pjmbasemod.garage.free").getString();
        }
        if (row.field() != null) {
            GarageSnapshot.FieldEntry entry = row.field();
            if (!entry.occupantName().isEmpty()) return entry.occupantName();
            return Component.translatable("gui.pjmbasemod.garage.field_empty_crew").getString();
        }
        return Component.translatable("gui.pjmbasemod.garage.row_ready").getString();
    }

    private void drawPreview(GuiGraphics graphics, @Nullable Row row, float partialTick) {
        int x1 = centerLeft();
        int x2 = centerRight();
        int y1 = contentTop();
        int y2 = contentBottom();
        graphics.fill(x1, y1, x2, y2, PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(graphics, x1, y1, x2 - x1, y2 - y1, PjmGuiUtils.SCREEN_BORDER);

        if (row == null || row.entityType().isBlank()) return;
        Entity entity = EntityPreview.byType(row.entityType(), row.nbt(), previewKey(row));
        if (entity == null) {
            graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.garage.no_preview"),
                    (x1 + x2) / 2, (y1 + y2) / 2, PjmGuiUtils.TEXT_MUTED);
            return;
        }
        EntityPreview.render(graphics, font, entity, x1 + 2, y1 + 2, x2 - 2, y2 - 2, partialTick,
                manualSpinActive ? manualSpin : autoSpin(), guiScale());
    }

    /** Ключ кеша превью: NBT входит в него, иначе повреждённая машина рисовалась бы целой. */
    private String previewKey(Row row) {
        CompoundTag nbt = row.nbt();
        return row.key() + ":" + (nbt == null ? 0 : nbt.hashCode());
    }

    private void drawCard(GuiGraphics graphics, @Nullable Row row) {
        int x = cardLeft();
        int y = contentTop();
        int w = CARD_WIDTH;
        int h = contentBottom() - contentTop();
        graphics.fill(x, y, x + w, y + h, PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(graphics, x, y, w, h, PjmGuiUtils.SCREEN_BORDER);
        if (row == null) return;

        graphics.drawString(font, PjmGuiUtils.ellipsize(font, row.name(), w - 12), x + 6, y + 6,
                PjmGuiUtils.ACCENT, false);
        PjmGuiUtils.drawAccentLine(graphics, x + 6, y + 17, w - 12);

        int line = y + 24;
        SbwVehicleStats.Stats stats = statsOf(row);

        // ПР: у экземпляра и техники в поле — реальное, в каталоге — только максимум.
        float health = row.field() != null ? row.field().health() : stats == null ? -1F : stats.health();
        float maxHealth = row.field() != null ? row.field().maxHealth() : stats == null ? -1F : stats.maxHealth();
        if (maxHealth > 0) {
            line = drawStatBar(graphics, x, line, w,
                    Component.translatable("gui.pjmbasemod.garage.stat_health").getString(),
                    health < 0 ? maxHealth : health, maxHealth);
        }

        if (stats != null) {
            if (!stats.vehicleClass().isEmpty()) {
                line = drawStatRow(graphics, x, line, w,
                        Component.translatable("gui.pjmbasemod.garage.stat_class").getString(),
                        stats.vehicleClass());
            }
            if (stats.seats() > 0) {
                String seats = stats.gunnerSeats() > 0
                        ? stats.seats() + " (" + Component.translatable("gui.pjmbasemod.garage.stat_gunners",
                                stats.gunnerSeats()).getString() + ")"
                        : String.valueOf(stats.seats());
                line = drawStatRow(graphics, x, line, w,
                        Component.translatable("gui.pjmbasemod.garage.stat_seats").getString(), seats);
            }
            if (stats.maxSpeedKmh() >= 0) {
                line = drawStatRow(graphics, x, line, w,
                        Component.translatable("gui.pjmbasemod.garage.stat_speed").getString(),
                        Component.translatable("gui.pjmbasemod.garage.speed_value",
                                Math.round(stats.maxSpeedKmh())).getString());
            }
            if (!stats.engine().isEmpty()) {
                line = drawStatRow(graphics, x, line, w,
                        Component.translatable("gui.pjmbasemod.garage.stat_engine").getString(), stats.engine());
            }
            if (stats.maxEnergy() > 0) {
                line = drawStatRow(graphics, x, line, w,
                        Component.translatable("gui.pjmbasemod.garage.stat_energy").getString(),
                        String.valueOf(stats.maxEnergy()));
            }
            for (String weapon : stats.weapons()) {
                line = drawStatRow(graphics, x, line, w,
                        Component.translatable("gui.pjmbasemod.garage.stat_weapon").getString(), weapon);
            }
        }

        if (row.def() != null) {
            GarageSnapshot.DefEntry def = row.def();
            line += 3;
            if (def.ticketCost() > 0) {
                line = drawStatRow(graphics, x, line, w,
                        Component.translatable("gui.pjmbasemod.garage.stat_cost").getString(),
                        String.valueOf(def.ticketCost()), def.affordable() ? PjmGuiUtils.TEXT_PRIMARY : 0xFFFF5555);
            }
            if (def.assemblyTime() > 0) {
                line = drawStatRow(graphics, x, line, w,
                        Component.translatable("gui.pjmbasemod.garage.stat_assembly").getString(),
                        formatSeconds(def.assemblyTime()));
            }
            if (def.pendingCount() > 0) {
                line = drawStatRow(graphics, x, line, w,
                        Component.translatable("gui.pjmbasemod.garage.stat_in_queue").getString(),
                        formatSeconds(remainingSeconds(def))
                                + (def.pendingCount() > 1 ? " ×" + def.pendingCount() : ""),
                        PjmGuiUtils.TEXT_GOLD);
            }
        }

        if (row.field() != null) {
            GarageSnapshot.FieldEntry entry = row.field();
            line += 3;
            line = drawStatRow(graphics, x, line, w,
                    Component.translatable("gui.pjmbasemod.garage.stat_crew").getString(),
                    entry.occupantName().isEmpty()
                            ? Component.translatable("gui.pjmbasemod.garage.field_empty_crew").getString()
                            : entry.occupantName());
            line = drawStatRow(graphics, x, line, w,
                    Component.translatable("gui.pjmbasemod.garage.stat_position").getString(),
                    entry.x() + " " + entry.y() + " " + entry.z());
            String distance = distanceTo(entry);
            if (!distance.isEmpty()) {
                line = drawStatRow(graphics, x, line, w,
                        Component.translatable("gui.pjmbasemod.garage.stat_distance").getString(), distance);
            }
        }

        // Требования — последними: они объясняют, почему кнопка внизу серая.
        String required = lockReason(row);
        if (!required.isEmpty()) {
            graphics.blit(LOCK_TEXTURE, x + 6, y + h - 14, 0, 0, 9, 9, 16, 16);
            graphics.drawString(font, PjmGuiUtils.ellipsize(font, required, w - 24), x + 18, y + h - 13,
                    PjmGuiUtils.TEXT_GOLD, false);
        }
    }

    /** Расстояние до техники в поле; "" — она в другом измерении, число было бы бессмысленным. */
    private String distanceTo(GarageSnapshot.FieldEntry entry) {
        var player = Minecraft.getInstance().player;
        if (player == null || player.level() == null) return "";
        if (!player.level().dimension().location().toString().equals(entry.dimensionId())) {
            return Component.translatable("gui.pjmbasemod.garage.other_dimension").getString();
        }
        double dx = player.getX() - entry.x();
        double dz = player.getZ() - entry.z();
        return Math.round(Math.sqrt(dx * dx + dz * dz)) + " м";
    }

    @Nullable
    private SbwVehicleStats.Stats statsOf(Row row) {
        if (row.entityType().isBlank()) return null;
        Entity entity = EntityPreview.byType(row.entityType(), row.nbt(), previewKey(row));
        return entity == null ? null : SbwVehicleStats.of(entity);
    }

    private String lockReason(Row row) {
        boolean roleLocked;
        boolean rankLocked;
        List<String> roles;
        String rankName;
        if (row.def() != null) {
            roleLocked = !row.def().roleAllowed();
            rankLocked = row.def().roleAllowed() && !row.def().rankAllowed();
            roles = row.def().allowedRoles();
            rankName = row.def().requiredRankName();
        } else if (row.inst() != null) {
            roleLocked = !row.inst().roleAllowed();
            rankLocked = row.inst().roleAllowed() && !row.inst().rankAllowed();
            roles = row.inst().allowedRoles();
            rankName = row.inst().requiredRankName();
        } else {
            return "";
        }
        if (roleLocked) {
            return Component.translatable("gui.pjmbasemod.role.required", roleNames(roles)).getString();
        }
        if (rankLocked) {
            return Component.translatable("gui.pjmbasemod.rank.required", rankName).getString();
        }
        return "";
    }

    private int drawStatRow(GuiGraphics graphics, int x, int y, int w, String label, String value) {
        return drawStatRow(graphics, x, y, w, label, value, PjmGuiUtils.TEXT_PRIMARY);
    }

    private int drawStatRow(GuiGraphics graphics, int x, int y, int w, String label, String value, int valueColor) {
        graphics.drawString(font, label, x + 6, y, PjmGuiUtils.TEXT_LABEL, false);
        String shown = PjmGuiUtils.ellipsize(font, value, w - 16 - font.width(label));
        graphics.drawString(font, shown, x + w - 6 - font.width(shown), y, valueColor, false);
        return y + STAT_ROW_H;
    }

    /** Строка ТТХ со шкалой: сама строка и есть шкала, отдельной полосы под ней нет. */
    private int drawStatBar(GuiGraphics graphics, int x, int y, int w, String label, float value, float max) {
        int barX = x + 6;
        int barW = w - 12;
        graphics.fill(barX, y - 1, barX + barW, y + 9, PjmGuiUtils.SCREEN_ROW);
        float ratio = max <= 0 ? 0F : Mth.clamp(value / max, 0F, 1F);
        int fill = Math.round(barW * ratio);
        int color = ratio > 0.66F ? 0x8837674A : ratio > 0.33F ? 0x88806020 : 0x888B3A32;
        graphics.fill(barX, y - 1, barX + fill, y + 9, color);
        graphics.drawString(font, label, barX + 3, y, PjmGuiUtils.TEXT_LABEL, false);
        // Процент, а не «500/500»: абсолютные цифры прочности без знания баланса ни о чём не говорят.
        String text = Math.round(ratio * 100F) + "%";
        graphics.drawString(font, text, barX + barW - 3 - font.width(text), y, PjmGuiUtils.TEXT_PRIMARY, false);
        return y + STAT_ROW_H + 2;
    }

    private void drawFooter(GuiGraphics graphics, @Nullable Row row, int mouseX, int mouseY) {
        int left = guiLeft();
        int y = guiTop() + GUI_HEIGHT - FOOTER_HEIGHT;
        graphics.fill(left, y, left + GUI_WIDTH, guiTop() + GUI_HEIGHT, PjmGuiUtils.SCREEN_HEADER);
        PjmGuiUtils.drawAccentLine(graphics, left, y, GUI_WIDTH);

        drawQueueStrip(graphics, left + 8, y + 6, queueWidth());

        if (tab == TAB_CRAFT) {
            drawButton(graphics, craftButtonRect(), canCraft(row),
                    Component.translatable("gui.pjmbasemod.garage.craft_action").getString(),
                    PjmGuiUtils.BTN_GREEN, PjmGuiUtils.BTN_GREEN_HOVER, mouseX, mouseY);
        } else if (tab == TAB_GARAGE) {
            drawButton(graphics, spawnButtonRect(), canSpawn(row),
                    Component.translatable("gui.pjmbasemod.garage.spawn_action").getString(),
                    PjmGuiUtils.BTN_GREEN, PjmGuiUtils.BTN_GREEN_HOVER, mouseX, mouseY);
            drawButton(graphics, storeButtonRect(), snapshot.canStore(),
                    Component.translatable("gui.pjmbasemod.garage.store_button").getString(),
                    PjmGuiUtils.BTN_AMBER, PjmGuiUtils.BTN_AMBER_HOVER, mouseX, mouseY);
            drawButton(graphics, recycleButtonRect(), canRecycle(row),
                    Component.translatable("gui.pjmbasemod.garage.recycle_action").getString(),
                    PjmGuiUtils.BTN_RED, PjmGuiUtils.BTN_RED_HOVER, mouseX, mouseY);
        }
    }

    /** Сколько места в нижней полосе остаётся очереди слева от кнопок вкладки. */
    private int queueWidth() {
        int used = 16;
        int buttons = tab == TAB_GARAGE ? 3 : tab == TAB_CRAFT ? 1 : 0;
        for (int i = 0; i < buttons; i++) {
            used += footerButtonWidth(i) + 4;
        }
        return GUI_WIDTH - used;
    }

    private void drawQueueStrip(GuiGraphics graphics, int x, int y, int width) {
        List<GarageSnapshot.QueueEntry> queue = snapshot.queue();
        if (queue.isEmpty() || width < 60) return;

        String title = Component.translatable("gui.pjmbasemod.garage.queue_short").getString();
        graphics.drawString(font, title, x, y + 4, PjmGuiUtils.ACCENT, false);
        int cursor = x + font.width(title) + 6;
        int right = x + width;

        int shown = 0;
        for (GarageSnapshot.QueueEntry entry : queue) {
            int barW = 74;
            if (cursor + barW > right) break;
            int remaining = remainingSeconds(entry);
            graphics.fill(cursor, y, cursor + barW, y + 14, PjmGuiUtils.SCREEN_ROW);
            if (entry.totalSeconds() > 0) {
                float done = 1F - Mth.clamp((float) remaining / entry.totalSeconds(), 0F, 1F);
                graphics.fill(cursor, y, cursor + Math.round(barW * done), y + 14,
                        entry.repair() ? 0x886FD3D8 : PjmGuiUtils.ACCENT_DIM);
            }
            graphics.drawString(font, PjmGuiUtils.ellipsize(font, entry.displayName(), barW - 6),
                    cursor + 3, y + 1, entry.repair() ? 0xFF6FD3D8 : PjmGuiUtils.TEXT_PRIMARY, false);
            graphics.drawString(font, formatSeconds(remaining), cursor + 3, y + 8,
                    PjmGuiUtils.TEXT_DIM, false);
            cursor += barW + 4;
            shown++;
        }
        if (shown < queue.size() && cursor + 24 <= right) {
            graphics.drawString(font, "+" + (queue.size() - shown), cursor, y + 4,
                    PjmGuiUtils.TEXT_MUTED, false);
        }
    }

    private void drawButton(GuiGraphics graphics, Rect r, boolean enabled, String text,
                            int normal, int hover, int mouseX, int mouseY) {
        boolean hovered = r.contains(mouseX, mouseY);
        int bg = enabled ? (hovered ? hover : normal) : PjmGuiUtils.BTN_DISABLED;
        graphics.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), bg);
        graphics.drawCenteredString(font, PjmGuiUtils.ellipsize(font, text, r.w() - 8),
                r.x() + r.w() / 2, r.y() + (r.h() - 8) / 2,
                enabled ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED);
    }

    // ---------------------------------------------------------------- время

    /** Остаток сборки, докрученный локально между синхронизациями со сервером. */
    private int remainingSeconds(GarageSnapshot.DefEntry def) {
        long elapsed = (Util.getMillis() - snapshotAtMs) / 1000L;
        return (int) Math.max(0L, def.pendingSeconds() - elapsed);
    }

    /** Остаток записи очереди (сборка/ремонт), докрученный локально. */
    private int remainingSeconds(GarageSnapshot.QueueEntry entry) {
        long elapsed = (Util.getMillis() - snapshotAtMs) / 1000L;
        return (int) Math.max(0L, entry.remainingSeconds() - elapsed);
    }

    /** Длительность в компактном виде: "1ч 5м", "5м 30с", "45с". */
    private static String formatSeconds(int seconds) {
        if (seconds >= 3600) {
            int minutes = (seconds % 3600) / 60;
            return (seconds / 3600) + "ч" + (minutes > 0 ? " " + minutes + "м" : "");
        }
        if (seconds >= 60) {
            int rest = seconds % 60;
            return (seconds / 60) + "м" + (rest > 0 ? " " + rest + "с" : "");
        }
        return seconds + "с";
    }

    private String roleNames(List<String> roleIds) {
        List<String> names = new ArrayList<>();
        for (String roleId : roleIds) {
            names.add(Component.translatable("role.pjmbasemod." + roleId).getString());
        }
        return String.join(", ", names);
    }

    // ---------------------------------------------------------------- меню выбора точки спавна

    /** Открывает оверлей-меню выбора точки спавна. */
    public void showSpawnOptions(java.util.UUID instanceId,
            java.util.List<ru.liko.pjmbasemod.common.network.packet.SpawnPointOptionsPacket.PointOption> options) {
        this.spawnInstanceId = instanceId;
        this.spawnOptions = options;
        this.spawnScroll = 0;
    }

    private boolean spawnMenuOpen() {
        return spawnOptions != null && !spawnOptions.isEmpty();
    }

    private void closeSpawnMenu() {
        spawnOptions = null;
        spawnInstanceId = null;
        spawnScroll = 0;
    }

    private int spawnMenuRows() {
        return spawnOptions == null ? 0 : Math.min(STORE_MENU_VISIBLE_ROWS, spawnOptions.size());
    }

    private int spawnMenuHeight() {
        return STORE_MENU_HEADER + spawnMenuRows() * STORE_ROW_HEIGHT + 6;
    }

    private int spawnMenuTop() { return (vHeight() - spawnMenuHeight()) / 2; }

    private void renderSpawnMenu(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(0, 0, vWidth(), vHeight(), 0xB0000000);

        int left = storeMenuLeft();
        int top = spawnMenuTop();
        int w = STORE_MENU_WIDTH;
        int h = spawnMenuHeight();

        PjmGuiUtils.drawScreenPanel(graphics, left, top, w, h, 0, STORE_MENU_HEADER);
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.garage.spawn_select_title"),
                left + 8, top + 8, PjmGuiUtils.TEXT_PRIMARY, false);
        boolean hoverClose = mouseX >= left + w - 22 && mouseX <= left + w && mouseY >= top && mouseY <= top + STORE_MENU_HEADER;
        graphics.drawString(font, "✕", left + w - 16, top + 8, hoverClose ? 0xFFD06060 : 0xFFB05050, false);

        int rows = spawnMenuRows();
        int y = top + STORE_MENU_HEADER + 3;
        for (int i = spawnScroll; i < spawnOptions.size() && i < spawnScroll + rows; i++) {
            var option = spawnOptions.get(i);
            boolean hovered = option.free() && mouseX >= left + 4 && mouseX <= left + w - 4
                    && mouseY >= y && mouseY <= y + STORE_ROW_HEIGHT - 2;
            int bg = !option.free() ? PjmGuiUtils.SCREEN_ROW_LOCKED : hovered ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW;
            graphics.fill(left + 4, y, left + w - 4, y + STORE_ROW_HEIGHT - 2, bg);
            String suffix = option.free() ? "" : " — "
                    + Component.translatable("gui.pjmbasemod.garage.spawn_point_busy").getString();
            String name = PjmGuiUtils.ellipsize(font, option.label() + suffix, w - 16);
            int color = option.free() ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED;
            graphics.drawString(font, name, left + 10, y + 6, color, false);
            y += STORE_ROW_HEIGHT;
        }

        if (spawnOptions.size() > rows) {
            String more = "▾ " + spawnOptions.size();
            graphics.drawString(font, more, left + w - 4 - font.width(more), top + h - 10, PjmGuiUtils.TEXT_LABEL, false);
        }
    }

    private boolean handleSpawnMenuClick(double mouseX, double mouseY) {
        int left = storeMenuLeft();
        int top = spawnMenuTop();
        int w = STORE_MENU_WIDTH;

        if (mouseX >= left + w - 22 && mouseX <= left + w && mouseY >= top && mouseY <= top + STORE_MENU_HEADER) {
            PjmUiSounds.playClick();
            closeSpawnMenu();
            return true;
        }

        int rows = spawnMenuRows();
        int y = top + STORE_MENU_HEADER + 3;
        for (int i = spawnScroll; i < spawnOptions.size() && i < spawnScroll + rows; i++) {
            if (mouseX >= left + 4 && mouseX <= left + w - 4 && mouseY >= y && mouseY <= y + STORE_ROW_HEIGHT - 2) {
                var option = spawnOptions.get(i);
                if (!option.free()) {
                    return true; // занятая точка — клик игнорируется
                }
                PjmUiSounds.playClick();
                java.util.UUID instanceId = spawnInstanceId;
                if (instanceId != null) {
                    PjmNetworking.sendToServer(
                            new ru.liko.pjmbasemod.common.network.packet.SpawnAtPointPacket(instanceId, option.index()));
                }
                closeSpawnMenu();
                return true;
            }
            y += STORE_ROW_HEIGHT;
        }
        return true;
    }

    // ---------------------------------------------------------------- меню выбора техники для сдачи

    /** Открывает оверлей-меню выбора техники для возврата в гараж. */
    public void showStoreOptions(java.util.List<ru.liko.pjmbasemod.common.network.packet.StoreOptionsPacket.Option> options) {
        this.storeOptions = options;
        this.storeScroll = 0;
    }

    private boolean storeMenuOpen() {
        return storeOptions != null && !storeOptions.isEmpty();
    }

    private void closeStoreMenu() {
        storeOptions = null;
        storeScroll = 0;
    }

    private int storeMenuRows() {
        return storeOptions == null ? 0 : Math.min(STORE_MENU_VISIBLE_ROWS, storeOptions.size());
    }

    private int storeMenuLeft() { return (vWidth() - STORE_MENU_WIDTH) / 2; }

    private int storeMenuHeight() {
        return STORE_MENU_HEADER + storeMenuRows() * STORE_ROW_HEIGHT + 6;
    }

    private int storeMenuTop() { return (vHeight() - storeMenuHeight()) / 2; }

    private void renderStoreMenu(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(0, 0, vWidth(), vHeight(), 0xB0000000);

        int left = storeMenuLeft();
        int top = storeMenuTop();
        int w = STORE_MENU_WIDTH;
        int h = storeMenuHeight();

        PjmGuiUtils.drawScreenPanel(graphics, left, top, w, h, 0, STORE_MENU_HEADER);
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.garage.store_select_title"),
                left + 8, top + 8, PjmGuiUtils.TEXT_PRIMARY, false);
        boolean hoverClose = mouseX >= left + w - 22 && mouseX <= left + w && mouseY >= top && mouseY <= top + STORE_MENU_HEADER;
        graphics.drawString(font, "✕", left + w - 16, top + 8, hoverClose ? 0xFFD06060 : 0xFFB05050, false);

        int rows = storeMenuRows();
        int y = top + STORE_MENU_HEADER + 3;
        for (int i = storeScroll; i < storeOptions.size() && i < storeScroll + rows; i++) {
            var option = storeOptions.get(i);
            boolean hovered = mouseX >= left + 4 && mouseX <= left + w - 4
                    && mouseY >= y && mouseY <= y + STORE_ROW_HEIGHT - 2;
            graphics.fill(left + 4, y, left + w - 4, y + STORE_ROW_HEIGHT - 2, hovered ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW);
            String name = PjmGuiUtils.ellipsize(font, option.displayName(), w - 16);
            graphics.drawString(font, name, left + 10, y + 6, PjmGuiUtils.TEXT_PRIMARY, false);
            y += STORE_ROW_HEIGHT;
        }

        if (storeOptions.size() > rows) {
            String more = "▾ " + storeOptions.size();
            graphics.drawString(font, more, left + w - 4 - font.width(more), top + h - 10, PjmGuiUtils.TEXT_LABEL, false);
        }
    }

    private boolean handleStoreMenuClick(double mouseX, double mouseY) {
        int left = storeMenuLeft();
        int top = storeMenuTop();
        int w = STORE_MENU_WIDTH;
        int h = storeMenuHeight();

        if (mouseX >= left + w - 22 && mouseX <= left + w && mouseY >= top && mouseY <= top + STORE_MENU_HEADER) {
            PjmUiSounds.playClick();
            closeStoreMenu();
            return true;
        }

        int rows = storeMenuRows();
        int y = top + STORE_MENU_HEADER + 3;
        for (int i = storeScroll; i < storeOptions.size() && i < storeScroll + rows; i++) {
            if (mouseX >= left + 4 && mouseX <= left + w - 4 && mouseY >= y && mouseY <= y + STORE_ROW_HEIGHT - 2) {
                var option = storeOptions.get(i);
                PjmUiSounds.playClick();
                PjmNetworking.sendToServer(
                        new ru.liko.pjmbasemod.common.network.packet.StoreSelectedPacket(option.entityId()));
                closeStoreMenu();
                return true;
            }
            y += STORE_ROW_HEIGHT;
        }

        // Клик вне меню — закрыть
        if (mouseX < left || mouseX > left + w || mouseY < top || mouseY > top + h) {
            PjmUiSounds.playClick();
            closeStoreMenu();
        }
        return true;
    }
}
