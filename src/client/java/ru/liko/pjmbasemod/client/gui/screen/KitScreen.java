package ru.liko.pjmbasemod.client.gui.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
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
import ru.liko.pjmbasemod.client.kit.ClientKitState;
import ru.liko.pjmbasemod.client.rank.ClientRankState;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.kit.KitManager;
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
 * с классом, званием и заголовком; слева прокручиваемый рельс слотов (класс, основное,
 * пистолет и по карточке на каждый слот снаряжения из снимка); по центру кукла игрока,
 * подменяемая выбранным стволом или предметом; справа две карточки — сводка и статы с
 * обвесами (у снаряжения обвесов нет, там только описание); внизу «Закрыть» и «Экипировать».
 *
 * <p>Состав рельса динамический — его строит {@link #cards()}, и от него зависят и вся
 * геометрия, и хит-тест. Класс, выбранный в списке, — <b>черновик</b>: сервер отвечает
 * пулами выбранной роли, но назначает её только по «Экипировать», поэтому расхождение
 * с назначенной ролью помечается на карточке и подсказкой у кнопки.</p>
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
    /** Высота полосы при достатке места; фактическую даёт {@link #barH()}. */
    private static final int BAR_H = 44;
    private static final int PAD = 24;
    private static final int SECTION_HEADER_H = 22;
    /** Высота карточки рельса при достатке места; фактическую даёт {@link #cardH()}. */
    private static final int CARD_H = 52;
    private static final int CARD_GAP = 6;
    private static final int ROW_H = 18;
    private static final int MAX_ROWS = 10;
    private static final int ATTACH_ROW_H = 16;
    /** Высота верхней правой карточки при достатке места; фактическую даёт {@link #rightTopH()}. */
    private static final int RIGHT_TOP_H = 72;
    /** Отступ первой строки блока ТТХ от верха нижней правой карточки. */
    private static final int STATS_TOP = 8;
    /**
     * Высота строки ТТХ: строка шрифта плюс по 2 px полей — шкала рисуется фоном самой строки,
     * а не отдельной полосой под ней. Отдельная полоса стоила бы ещё 4 px на каждой из семи
     * строк, а список обвесов ниже и так упирается в низ карточки на мелком разрешении.
     */
    private static final int STAT_ROW_H = 12;
    private static final int BTN_W = 104;
    private static final int BTN_H = 22;
    /** Высота строки шрифта — от неё считаются вертикальные минимумы. */
    private static final int LINE_H = 8;

    /** Минимум под куклу: силуэт в один блок плюс поля. Центр забирает его первым. */
    private static final int MIN_CENTER_W = 96;
    /** Абсолютный пол боковой колонки: иконка 32 + подпись рядом. */
    private static final int MIN_COLUMN_W = 64;
    /**
     * Абсолютный пол полосы: две строки шрифта (роль и звание) по 8 px с зазором 2 = 18,
     * по 3 px полей сверху и снизу = 24, плюс 2 px акцентной линии. Ниже текст полосы
     * перестаёт помещаться.
     */
    private static final int MIN_BAR_H = 26;
    /**
     * Минимально приемлемая высота содержимого между полосами. Взята по самой требовательной
     * колонке — обе дают одно и то же число: рельс — заголовок 22 + три карточки по
     * {@link #MIN_CARD_H} с зазорами; правая колонка — заголовок 22 + {@link #MIN_RIGHT_TOP_H}
     * + зазор + 40 под статы. Полосы уступают, пока содержимому не хватает этого минимума.
     */
    private static final int MIN_CONTENT_H = 112;
    /** Пол карточки рельса: две строки текста 18 + 4 поля; иконка ужимается вместе с ней. */
    private static final int MIN_CARD_H = 26;
    /** Пол верхней правой карточки: две строки снизу (24) + место под ужатую иконку. */
    private static final int MIN_RIGHT_TOP_H = 44;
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
    /**
     * Разворот куклы в градусах поверх положения «лицом к камере» (ваниль рисует анфас при
     * {@code yBodyRot = 180}). Поза статичная: за курсором фигура не следует, {@code xRot} = 0,
     * голова смотрит туда же, куда корпус — иначе при курсоре выше куклы ванильный
     * {@code renderEntityInInventoryFollowsMouse} заваливал фигуру на 30° и выносил голову
     * из области.
     */
    private static final float DOLL_YAW = 25f;
    /**
     * Градусов поворота предпросмотра ствола на пиксель перетаскивания: полный оборот
     * укладывается в 360 px — примерно треть ширины окна, жест не выматывает руку.
     */
    private static final float ROTATE_PER_PIXEL = 1f;
    /** Предел наклона: дальше модель уходит «на спину» и перестаёт читаться. */
    private static final float ROTATE_PITCH_LIMIT = 75f;
    /**
     * Глубина, на которой ванильный {@code GuiGraphics.renderItem} рисует предмет
     * ({@code translate(x + 8, y + 8, 150)}). Нужна дважды: этой же величиной предпросмотр
     * поднимается в экранных координатах, а сдвиг самого {@code renderItem} гасится
     * обратным переносом уже внутри повёрнутой системы координат — иначе поворот развернул бы
     * и его, и модель уехала бы из области на 150·масштаб пикселей.
     */
    private static final float ITEM_RENDER_Z = 150f;
    /** Префикс ключей наведения у строк выпадашек — только они гасятся при её открытии. */
    private static final String ROW_KEY = "row:";
    /**
     * Альфа затемнения поверх ванильного блюра. Своя, а не {@code SCREEN_SCRIM >>> 24} (0xC0):
     * та константа рассчитана на экраны, где под панелью нет блюра, и поверх размытого мира
     * она делает фон почти чёрным. Правим локально — константа общая для всех экранов.
     */
    private static final int SCRIM_ALPHA = 0x80;
    /** Минимальная «Размытость фона меню», при которой ваниль вообще применяет блюр. */
    private static final int BLUR_MIN = 1;

    // --- Анимации (миллисекунды) ---
    private static final float INTRO_MS = 150f;
    private static final float SLIDE_MS = 200f;
    private static final float SLIDE_STEP_MS = 40f;
    private static final float LIST_MS = 120f;
    private static final float CROSSFADE_MS = 120f;
    private static final float HOVER_MS = 90f;
    private static final int SLIDE_DIST = 28;

    /** Вид карточки рельса: от него зависят и список, и правая колонка. */
    private enum CardKind { ROLE, WEAPON, GEAR }

    /**
     * Карточка рельса: вид плюс id слота ({@code "primary"}/{@code "sidearm"} у оружия,
     * {@code "helmet"}/{@code "curio:back"}/… у снаряжения). Состав рельса динамический —
     * его строит {@link #cards()}, и им же питаются отрисовка и хит-тест.
     */
    private record Card(CardKind kind, String slot) {}

    /**
     * Что показывается по центру вместо куклы: предмет, две подписи под ним и ключ показанного
     * ({@code gunId} у ствола, {@code itemId} у снаряжения). Ключ нужен ровно затем, чтобы
     * накрученный ракурс сбрасывался при смене ствола, а не переезжал на следующий.
     */
    /** {@code gearSlot != null} — предмет имеет wearable-renderer и показывается на 3D-кукле. */
    private record Preview(ItemStack stack, String name, String subtitle, String key,
                           @Nullable String gearSlot) {
        boolean equipment() { return gearSlot != null; }
    }

    /** Строка блока ТТХ: ключ подписи, число и доля шкалы (отрицательная — шкалы нет). */
    private record Stat(String key, String value, float fill) {}

    /**
     * Максимумы ТТХ по всему ганпаку — знаменатели шкал. Хардкод разъехался бы с любым другим
     * ганпаком, поэтому считается по {@link TaczCompat#allGunIds()}.
     */
    private record StatMax(float damage, float rpm, float range, float recoil, float spread) {}

    /**
     * Сохранённая на время одного вызова рендера экипировка живого игрока. Кукла — это сам
     * {@code LocalPlayer} (иначе он потеряет свой скин), поэтому предпросмотр выбранного
     * делается подменой стеков в клиентском инвентаре. Возврат обязателен и живёт в
     * {@code finally}: иначе исключение в рендере оставило бы игрока в чужой броне.
     */
    private record Equipment(ItemStack[] armor, ItemStack mainHand, int handIndex, ItemStack offHand) {}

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
    /** Прокрутка рельса в карточках; читать только через {@link #railScroll()}. */
    private int railScroll;
    /**
     * Роль, назначенная сервером на момент открытия экрана. Захватывается один раз в поле:
     * {@code init()} перезапускается при смене размера окна, и захват там принял бы за
     * назначенную роль черновика, из-за чего пометка расхождения исчезала бы после ресайза.
     * Снимок к этому моменту уже в {@link ClientKitState} — {@code ClientPacketHandlersImpl}
     * зовёт {@code update()} до конструктора экрана.
     */
    private final String assignedRole = ClientKitState.snapshot().roleId();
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
    /**
     * Надевать ли на куклу выбранное в черновике. Гасится навсегда, если рендер подменённой
     * экипировки бросил исключение (чаще всего это сторонний рендерер ствола в третьем лице):
     * экран продолжает работать с живой экипировкой игрока, как до предпросмотра.
     */
    private boolean previewEquipment = true;

    /** Ракурс предпросмотра ствола в градусах: горизонталь свободна, вертикаль ограничена. */
    private float previewYaw;
    private float previewPitch;
    /** Ключ предмета, для которого накручен ракурс, — по его смене ракурс и сбрасывается. */
    private String previewKey = "";
    /** Идёт вращение: жест начался левой кнопкой внутри {@link #dollBox()} на видимом предмете. */
    private boolean rotating;

    /**
     * Максимумы ТТХ ганпака. Считаются один раз за сессию: внутри одного захода в мир состав
     * ганпака не меняется, а перебор всех стволов ради шкалы каждый кадр — лишняя работа.
     * Пустой ганпак не кешируется (мод мог ещё не прислать индекс) и даёт нули, на которых
     * {@link #share} просто не рисует шкалу — деления на ноль нет ни на одном пути.
     */
    @Nullable private static StatMax statMax;
    private static final StatMax NO_STAT_MAX = new StatMax(0f, 0f, 0f, 0f, 0f);

    public KitScreen() {
        super(Component.translatable("gui.pjmbasemod.kit.title"));
    }

    /**
     * Максимумы ганпака пересчитываются на каждое открытие экрана: игрок мог перезайти на
     * другой сервер с другим ганпаком, а кеш «на сессию» показывал бы шкалы от прошлого.
     * Перебор нескольких десятков стволов раз на открытие меню незаметен.
     */
    @Override
    protected void init() {
        super.init();
        statMax = null;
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

    /**
     * Состав рельса кадра: класс, два слота оружия, затем слоты снаряжения в порядке,
     * пришедшем от сервера (броня сверху вниз, дальше curios по алфавиту). Единственный
     * источник состава — им питаются и отрисовка, и хит-тест, и вся геометрия рельса.
     */
    private List<Card> cards() {
        List<Card> list = new ArrayList<>(3 + snapshot().gear().size());
        list.add(new Card(CardKind.ROLE, "role"));
        list.add(new Card(CardKind.WEAPON, "primary"));
        list.add(new Card(CardKind.WEAPON, "sidearm"));
        for (String slot : snapshot().gear().keySet()) {
            list.add(new Card(CardKind.GEAR, slot));
        }
        return list;
    }

    /** Карточка по индексу; индекс зажимается — состав меняется на каждом синке снимка. */
    private Card card(int index) {
        List<Card> list = cards();
        return list.get(Mth.clamp(index, 0, list.size() - 1));
    }

    /**
     * Индекс активной карточки, зажатый по фактическому составу рельса. Читать только через
     * него: снимок роли-предпросмотра может прийти с меньшим числом слотов снаряжения, и
     * сырое поле тогда указывало бы за конец — геометрия считала бы одну карточку,
     * а содержимое бралось бы у другой.
     */
    private int activeCard() {
        return Mth.clamp(activeCard, 0, cards().size() - 1);
    }

    private CardKind activeKind() {
        return card(activeCard()).kind();
    }

    /**
     * Слот оружия активной карточки либо {@code null}, когда активна карточка снаряжения.
     * Карточка класса показывает справа основное оружие — так было и до слотов снаряжения.
     * Этот {@code null} — единственный гейт, отсекающий пути обвесов от снаряжения: без него
     * активный слот снаряжения выдавал бы себя за основной ствол и клик по строке обвеса
     * менял бы обвесы основного, пока открыто снаряжение.
     */
    @Nullable
    private String activeWeaponSlot() {
        Card card = card(activeCard());
        return switch (card.kind()) {
            case ROLE -> "primary";
            case WEAPON -> card.slot();
            case GEAR -> null;
        };
    }

    /** Пул снаряжения слота; неизвестный слот — пустой список. */
    private List<KitSnapshot.GearView> gearPool(String slot) {
        return snapshot().gear().getOrDefault(slot, List.of());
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

    /** Запись снаряжения, выбранная в черновике для слота; null — пустой выбор (законный). */
    @Nullable
    private KitSnapshot.GearView selectedGear(String slot) {
        String id = draft().gearId(slot);
        if (id.isEmpty()) return null;
        for (KitSnapshot.GearView view : gearPool(slot)) {
            if (view.id().equals(id)) return view;
        }
        return null;
    }

    /**
     * Роль черновика отличается от назначенной. Выбор класса — только предпросмотр: сервер
     * присылает пулы выбранной роли, но саму роль назначает уже по «Экипировать».
     */
    private boolean roleChanged() {
        return !snapshot().roleId().equalsIgnoreCase(assignedRole);
    }

    /** Виден ли сейчас предмет вместо куклы: список ролей куклу не подменяет. */
    private boolean showingItem() {
        return (listOpen && activeKind() != CardKind.ROLE) || attachmentListSlot != null;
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

    /**
     * Фактическая высота верхней и нижней полос (они одинаковы). Фиксированные 44 + 44
     * аддитивны так же, как были полы колонок: на эффективной высоте 180 (1280×720 при
     * GUI scale 4) хром съедал половину экрана и коробка куклы схлопывалась до 46 px.
     * Содержимое забирает {@link #MIN_CONTENT_H} первым, полосы делят остаток поровну
     * и не ужимаются ниже {@link #MIN_BAR_H}.
     */
    private int barH() {
        return Mth.clamp((height - MIN_CONTENT_H) / 2, MIN_BAR_H, BAR_H);
    }

    /** Вертикальный центр элемента высотой {@code h} в полосе — полоса переменная. */
    private int barCenterY(int h) {
        return Math.max(0, (barH() - h) / 2);
    }

    private int contentY1() { return barH(); }

    private int contentY2() { return height - barH(); }

    /** Крестик закрытия в верхней полосе. */
    private Rect closeIcon() {
        return new Rect(width - pad() - 20, barCenterY(20), 20, 20);
    }

    /** Кнопка «Редактор» — левее крестика; вызывать только при {@code canEdit()}. */
    private Rect editorButton() {
        String label = Component.translatable("gui.pjmbasemod.kit.editor").getString();
        int w = font.width(label) + 14;
        return new Rect(closeIcon().x() - 8 - w, barCenterY(20), w, 20);
    }

    /** Верх области карточек рельса — под заголовком секции. */
    private int railTop() {
        return contentY1() + SECTION_HEADER_H;
    }

    /**
     * Фактическая высота карточки рельса: карточки делят область поровну, но не ужимаются
     * ниже {@link #MIN_CARD_H}. Со слотами снаряжения их бывает 9 и больше, и на низком
     * разрешении в область они уже не влезают — остаток даёт прокрутка ({@link #visibleCards()}).
     */
    private int cardH() {
        int count = cards().size();
        int avail = contentY2() - railTop() - CARD_GAP * (count - 1);
        return Mth.clamp(avail / count, MIN_CARD_H, CARD_H);
    }

    /**
     * Сколько карточек помещается в рельс целиком — общий предел отрисовки и хит-теста.
     * Карточка, уехавшая за край, не рисуется и не кликается ровно потому, что оба цикла
     * бегут по одному диапазону {@code railScroll()} … {@code + visibleCards()}.
     */
    private int visibleCards() {
        // Последней карточке зазор снизу не нужен, поэтому он добавляется к бюджету.
        int fits = (contentY2() - railTop() + CARD_GAP) / (cardH() + CARD_GAP);
        return Mth.clamp(fits, 0, cards().size());
    }

    private int maxRailScroll() {
        return Math.max(0, cards().size() - visibleCards());
    }

    /** Прокрутка рельса, зажатая по фактическому составу: снимок мог прийти короче. */
    private int railScroll() {
        return Mth.clamp(railScroll, 0, maxRailScroll());
    }

    /** Размер иконки карточки: ужимается вместе с карточкой, чтобы не вылезать за её края. */
    private int cardIconSize() {
        return Math.min(32, Math.max(8, cardH() - 8));
    }

    /** Карточка рельса вместе с текущим анимационным смещением. */
    private Rect slotCard(int index) {
        int row = index - railScroll();
        int y = railTop() + row * (cardH() + CARD_GAP);
        return new Rect(railX() + railSlide(row), y, railW(), cardH());
    }

    /** Фактическая высота верхней правой карточки: половина колонки, остальное — статам. */
    private int rightTopH() {
        int avail = contentY2() - contentY1() - SECTION_HEADER_H - CARD_GAP;
        return Mth.clamp(avail / 2, MIN_RIGHT_TOP_H, RIGHT_TOP_H);
    }

    private Rect rightTopCard() {
        return new Rect(rightX() + rightSlide(0), contentY1() + SECTION_HEADER_H, rightW(), rightTopH());
    }

    private Rect rightBottomCard() {
        int y = contentY1() + SECTION_HEADER_H + rightTopH() + CARD_GAP;
        return new Rect(rightX() + rightSlide(1), y, rightW(), Math.max(0, contentY2() - y));
    }

    /**
     * Масштаб куклы в пикселях на блок. Зажимается по обеим сторонам области: отрисовка
     * режет сущность скиссором по {@link #dollBox()}, поэтому на узком центре ограничения
     * только по высоте не хватает — силуэту срезает плечи.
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

    /** Высота кнопок нижней полосы: не выше самой полосы за вычетом полей. */
    private int btnH() {
        return Mth.clamp(barH() - 4, LINE_H + 4, BTN_H);
    }

    private Rect applyButton() {
        return new Rect(width - pad() - BTN_W, height - barH() + barCenterY(btnH()), BTN_W, btnH());
    }

    private Rect closeButton() {
        return new Rect(pad(), height - barH() + barCenterY(btnH()), BTN_W, btnH());
    }

    /** Сколько записей в списке активной карточки. */
    private int listSize() {
        Card card = card(activeCard());
        return switch (card.kind()) {
            case ROLE -> snapshot().roles().size();
            case WEAPON -> snapshot().pool(card.slot()).size();
            // +1 на «Без предмета»: пустой выбор законен, снять выбранное иначе нечем —
            // тот же сдвиг индекса на единицу, что и в списке обвесов.
            case GEAR -> gearPool(card.slot()).size() + 1;
        };
    }

    private int listRows() {
        return Mth.clamp(listSize(), 0, MAX_ROWS);
    }

    /**
     * Выпадашка активной карточки — справа от неё, высота анимирована. Верх зажимается
     * с обеих сторон: при прокрутке рельса {@code card.y()} уезжает выше {@link #contentY1()},
     * и зажим только снизу выпустил бы список на верхнюю полосу.
     */
    private Rect dropdown() {
        Rect card = slotCard(activeCard());
        int x = card.x2() + 4;
        int w = Math.max(120, Math.min(280, centerX2() - x));
        int full = Math.max(ROW_H, listRows() * ROW_H);
        int y = Mth.clamp(card.y(), contentY1(), Math.max(contentY1(), contentY2() - full));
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

    /**
     * Слоты обвесов активного ствола, у которых есть кандидаты — один список на всё.
     * У карточки снаряжения ствола нет: пустой список гасит и отрисовку строк
     * ({@link #visibleAttachRows()}), и их хит-тест — обе бегут по нему.
     */
    private List<String> attachSlots() {
        String slot = activeWeaponSlot();
        if (slot == null) return List.of();
        KitSnapshot.WeaponView view = selected(slot);
        if (view == null) return List.of();
        List<String> slots = new ArrayList<>();
        for (String attachSlot : TaczCompat.attachmentSlots(view.gunId())) {
            if (view.attachments().containsKey(attachSlot)) slots.add(attachSlot);
        }
        return slots;
    }

    /**
     * Отступ первой строки обвесов от верха нижней правой карточки: под блоком ТТХ, акцентной
     * линией и заголовком «Обвесы». Число строк ТТХ плавает (у ствола с одним режимом огня
     * строки режимов нет), поэтому считается оно тем же {@link #stats(KitSnapshot.WeaponView)},
     * которым блок и рисуется — разъехаться отрисовке и хит-тесту здесь физически негде.
     *
     * <p>Хвост {@code +20}: 4 px до акцентной линии, сама линия и строка заголовка (8 px),
     * 6 px до первой строки — ровно то, что рисует {@link #drawRightColumn}.</p>
     */
    private int attachRowsTop() {
        String slot = activeWeaponSlot();
        KitSnapshot.WeaponView view = slot == null ? null : selected(slot);
        int rows = view == null ? 0 : stats(view).size();
        return STATS_TOP + rows * STAT_ROW_H + 20;
    }

    private Rect attachRow(int index) {
        Rect card = rightBottomCard();
        return new Rect(card.x() + 8, card.y() + attachRowsTop() + index * ATTACH_ROW_H,
                card.w() - 16, ATTACH_ROW_H - 2);
    }

    /**
     * Сколько строк обвесов реально помещается в нижнюю карточку. Общий предел для отрисовки
     * и хит-теста: без него на низком разрешении список рисовался бы обрезанным, а кликался
     * целиком — то есть клик ниже карточки открывал бы невидимый слот.
     */
    private int visibleAttachRows() {
        Rect card = rightBottomCard();
        int fits = Math.max(0, (card.y2() - card.y() - attachRowsTop()) / ATTACH_ROW_H);
        return Math.min(attachSlots().size(), fits);
    }

    /** Всего строк в списке обвесов: +1 на «без обвеса» — снять надетый прицел иначе нечем. */
    private int attachListSize() {
        String slot = activeWeaponSlot();
        if (slot == null || attachmentListSlot == null) return 0;
        KitSnapshot.WeaponView view = selected(slot);
        if (view == null) return 0;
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

    /**
     * Есть ли что применять — иначе «Экипировать» неактивна (и рисуется, и кликается).
     * Смотрим на кит, а не на выбор: «Без предмета» в единственном слоте снаряжения — законное
     * состояние, и по выбору кнопка бы погасла, заперев игрока (снять шлем и получить
     * фиксированную часть кита стало бы нечем). Пустой кит сервер и так не выдаёт.
     */
    private boolean canApply() {
        return roleChanged() || !snapshot().primary().isEmpty() || !snapshot().sidearm().isEmpty()
                || !snapshot().gear().isEmpty();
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
        // Предмет считаем один раз за кадр: он же решает, гасить ли куклу. Без проверки на null
        // центр пустел бы на «Без предмета» и на пустом слоте — кукла уже погашена, показать нечего.
        Preview shown = preview(mouseX, mouseY);
        // Показали другой предмет — накрученный ракурс сбрасывается: новый ствол должен
        // встать в базовое положение, а не унаследовать угол предыдущего.
        String key = shown == null ? "" : shown.key();
        if (!key.equals(previewKey)) {
            previewKey = key;
            previewYaw = 0f;
            previewPitch = 0f;
        }
        float target = showingItem() && shown != null && !shown.stack().isEmpty() ? 1f : 0f;
        float step = frameDelta / CROSSFADE_MS;
        itemFade = target > itemFade ? Math.min(target, itemFade + step) : Math.max(target, itemFade - step);

        // Размытие мира за экраном. Зовём именно renderBlurredBackground, а не renderBackground:
        // последний помимо блюра блитит на весь экран текстуру фона меню
        // (INWORLD_MENU_BACKGROUND), а поверх живой игры это лишний слой поверх размытия.
        renderBlurredBackground(partialTick);

        // Фон: затемнение от края до края, рамки окна нет — интерфейс «висит» поверх игры.
        // Цвет берётся у палитры, альфа — своя (см. SCRIM_ALPHA): поверх блюра общая
        // альфа константы делает фон почти чёрным. Но блюр игрок может выключить в настройках
        // (GameRenderer.processBlurEffect — no-op при размытости < 1), и тогда за экраном резкая
        // игра: там нужна полная альфа палитры, иначе экран станет прозрачнее прежнего.
        boolean blurred = minecraft != null && minecraft.options.getMenuBackgroundBlurriness() >= BLUR_MIN;
        int scrimAlpha = Math.round((blurred ? SCRIM_ALPHA : PjmGuiUtils.SCREEN_SCRIM >>> 24) * alpha);
        g.fill(0, 0, width, height, PjmGuiUtils.withAlpha(PjmGuiUtils.SCREEN_SCRIM, scrimAlpha));

        g.setColor(1f, 1f, 1f, alpha);
        drawTopBar(g, mouseX, mouseY);
        drawRail(g, mouseX, mouseY);
        drawCenter(g, shown);
        drawRightColumn(g, mouseX, mouseY);
        drawBottomBar(g, mouseX, mouseY);

        // Списки поверх всего — они наезжают на центр.
        if (listOpen) drawList(g, mouseX, mouseY);
        if (attachmentListSlot != null) drawAttachList(g, mouseX, mouseY);
        g.setColor(1f, 1f, 1f, 1f);
    }

    private void drawTopBar(GuiGraphics g, int mouseX, int mouseY) {
        int bar = barH();
        g.fill(0, 0, width, bar, PjmGuiUtils.SCREEN_HEADER);
        PjmGuiUtils.drawAccentLine(g, 0, bar - 2, width);

        // Слева: плашка роли цветом класса + текущее звание. Блок из двух строк центрируется
        // по фактической высоте полосы — при её сжатии литерал уехал бы на акцентную линию.
        int block = LINE_H * 2 + 2;
        int blockY = barCenterY(block);
        CombatRole role = CombatRole.byIdOrAlias(snapshot().roleId());
        int roleColor = role == null ? PjmGuiUtils.ACCENT : 0xFF000000 | role.color();
        g.fill(pad(), blockY, pad() + 3, blockY + block, roleColor);
        String roleName = role == null
                ? Component.translatable("gui.pjmbasemod.kit.slot.role").getString()
                : Component.translatable(role.translationKey()).getString();
        g.drawString(font, roleName.toUpperCase(Locale.ROOT), pad() + 9, blockY, roleColor, false);
        g.drawString(font, ClientRankState.state().displayName(), pad() + 9, blockY + LINE_H + 2,
                PjmGuiUtils.TEXT_MUTED, false);

        // По центру: крупный заголовок — после scale(1.5) он высотой 12 px.
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(width / 2f, barCenterY(Math.round(LINE_H * 1.5f)), 0f);
        pose.scale(1.5f, 1.5f, 1f);
        g.drawCenteredString(font, title.getString().toUpperCase(Locale.ROOT), 0, 0, PjmGuiUtils.TEXT_PRIMARY);
        pose.popPose();

        if (snapshot().canEdit()) {
            Rect r = editorButton();
            boolean hovered = r.contains(mouseX, mouseY);
            g.fill(r.x(), r.y(), r.x2(), r.y2(), rowColor("editor", hovered, PjmGuiUtils.SCREEN_ROW));
            g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.editor").getString(),
                    r.x() + r.w() / 2, r.y() + (r.h() - LINE_H) / 2,
                    hovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
        }

        Rect close = closeIcon();
        boolean closeHovered = close.contains(mouseX, mouseY);
        g.drawCenteredString(font, "✕", close.x() + close.w() / 2, close.y() + (close.h() - LINE_H) / 2,
                closeHovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
    }

    private void drawRail(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.loadout_header").getString()
                .toUpperCase(Locale.ROOT), railX(), contentY1() + 8, PjmGuiUtils.TEXT_LABEL, false);

        List<Card> cards = cards();
        int first = railScroll();
        int visible = visibleCards();
        for (int i = first; i < first + visible; i++) {
            Card card = cards.get(i);
            Rect r = slotCard(i);
            boolean active = i == activeCard();
            boolean hovered = r.contains(mouseX, mouseY);
            int bg = active ? PjmGuiUtils.SCREEN_SELECT
                    : rowColor("card" + i, hovered, PjmGuiUtils.SCREEN_ROW);
            g.fill(r.x(), r.y(), r.x2(), r.y2(), bg);
            if (active) g.fill(r.x(), r.y(), r.x() + 2, r.y2(), PjmGuiUtils.ACCENT);

            // Расхождение черновика роли: полоса у правого края видна при любой ширине
            // карточки, текстовая пометка ниже — только если для неё есть место.
            boolean draftRole = card.kind() == CardKind.ROLE && roleChanged();
            if (draftRole) g.fill(r.x2() - 2, r.y(), r.x2(), r.y2(), PjmGuiUtils.ACCENT);

            // Иконка и обе строки центрируются по фактической высоте карточки: при её
            // сжатии литералы +10/+12/+28 вылезли бы за нижний край.
            int icon = cardIconSize();
            drawCardIcon(g, card, r.x() + 8, r.y() + (r.h() - icon) / 2, icon);

            int textX = r.x() + icon + 16;
            int textW = r.w() - (icon + 22);
            int mid = r.y() + r.h() / 2;

            String mark = draftRole
                    ? Component.translatable("gui.pjmbasemod.kit.role.draft").getString() : "";
            int markW = mark.isEmpty() ? 0 : font.width(mark) + 6;
            if (markW > 0 && markW < textW) {
                g.drawString(font, mark, r.x2() - 6 - font.width(mark), mid - LINE_H - 1,
                        PjmGuiUtils.ACCENT, false);
            } else {
                markW = 0;
            }

            g.drawString(font, PjmGuiUtils.ellipsize(font, cardLabel(card).toUpperCase(Locale.ROOT),
                    Math.max(0, textW - markW)), textX, mid - LINE_H - 1, PjmGuiUtils.TEXT_LABEL, false);
            g.drawString(font, PjmGuiUtils.ellipsize(font, cardValue(card), textW), textX, mid + 1,
                    PjmGuiUtils.TEXT_PRIMARY, false);
        }

        // Скроллбар в зазоре между рельсом и центром (pad() >= 8, ширина полосы 3).
        if (cards.size() > visible) {
            PjmGuiUtils.drawScrollbar(g, railX() + railW() + 1, railTop(),
                    contentY2() - railTop(), cards.size(), visible, first);
        }
    }

    /** Подпись карточки: у оружия и класса — ключ слота, у снаряжения — имя слота. */
    private String cardLabel(Card card) {
        return card.kind() == CardKind.GEAR
                ? gearSlotLabel(card.slot())
                : Component.translatable("gui.pjmbasemod.kit.slot." + card.slot()).getString();
    }

    /**
     * Подпись слота снаряжения. У брони — свои ключи мода; у curios осмысленного ключа
     * нет, поэтому берётся ключ самого Curios, а если и его в ресурспаке не оказалось —
     * голый id слота: иначе неизвестный слот сборки рисовался бы пустой строкой.
     *
     * <p>Не приватный: тот же список слотов показывает редактор ({@code KitAdminScreen}),
     * и вторая копия правила подписи разъехалась бы с этой.</p>
     */
    static String gearSlotLabel(String slot) {
        if (slot.startsWith(KitManager.CURIO_PREFIX)) {
            String id = slot.substring(KitManager.CURIO_PREFIX.length());
            String key = "curios.identifier." + id;
            return I18n.exists(key) ? I18n.get(key) : id;
        }
        String key = "gui.pjmbasemod.kit.gear." + slot;
        return I18n.exists(key) ? I18n.get(key) : slot;
    }

    /** Иконка карточки: у оружия и снаряжения — сам предмет, у класса — цветной квадрат роли. */
    private void drawCardIcon(GuiGraphics g, Card card, int x, int y, int size) {
        if (card.kind() == CardKind.ROLE) {
            CombatRole role = CombatRole.byIdOrAlias(snapshot().roleId());
            int color = role == null ? PjmGuiUtils.ACCENT : 0xFF000000 | role.color();
            g.fill(x, y, x + size, y + size, PjmGuiUtils.withAlpha(color, 0x66));
            int inset = Math.max(1, size / 3);
            g.fill(x + inset, y + inset, x + size - inset, y + size - inset, color);
            return;
        }
        ItemStack icon = card.kind() == CardKind.GEAR
                ? gearStack(selectedGear(card.slot()))
                : weaponStack(selected(card.slot()));
        if (icon.isEmpty()) return;
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0f);
        pose.scale(size / 16f, size / 16f, 1f); // ванильный рендер предмета — 16×16
        g.renderItem(icon, 0, 0);
        pose.popPose();
    }

    private String cardValue(Card card) {
        String value = switch (card.kind()) {
            case ROLE -> {
                CombatRole role = CombatRole.byIdOrAlias(snapshot().roleId());
                yield role == null ? null : Component.translatable(role.translationKey()).getString();
            }
            case WEAPON -> {
                KitSnapshot.WeaponView view = selected(card.slot());
                yield view == null ? null : weaponName(view);
            }
            case GEAR -> {
                KitSnapshot.GearView view = selectedGear(card.slot());
                yield view == null ? null : gearName(view);
            }
        };
        return value == null
                ? Component.translatable("gui.pjmbasemod.kit.empty_slot").getString()
                : value;
    }

    /** Стек-иконка ствола без обвесов — для карточек и сводки. */
    private static ItemStack weaponStack(@Nullable KitSnapshot.WeaponView view) {
        return view == null ? ItemStack.EMPTY
                : TaczCompat.createStack(ResourceLocation.tryParse(view.gunId()), 1);
    }

    /** Предмет записи снаряжения — той же сборкой, какой его выдаст сервер. */
    private static ItemStack gearStack(@Nullable KitSnapshot.GearView view) {
        return view == null ? ItemStack.EMPTY : KitManager.resolveItem(view.itemId(), 1);
    }

    private static String gearName(KitSnapshot.GearView view) {
        if (!view.displayName().isBlank()) return view.displayName();
        ItemStack stack = gearStack(view);
        return stack.isEmpty() ? view.itemId() : stack.getHoverName().getString();
    }

    // -------------------------------------------------------------------------
    // Центр — кукла и предмет с кроссфейдом
    // -------------------------------------------------------------------------

    private void drawCenter(GuiGraphics g, @Nullable Preview shown) {
        Rect box = dollBox();
        float alpha = intro();
        boolean equipment = shown != null && shown.equipment();

        // Кукла гаснет по мере проявления предмета — оба состояния рисуются одновременно
        // только во время кроссфейда, поэтому наложение длится ~120 мс и не мешает.
        // Снаряжение не подменяем item-иконкой: оно показывается на кукле, чтобы
        // WarBorn/GeckoLib вызвал свой родной 3D armor renderer.
        if ((itemFade < 0.99f || equipment) && minecraft != null && minecraft.player != null) {
            g.setColor(1f, 1f, 1f, (equipment ? 1f : 1f - itemFade) * alpha);
            drawDoll(g, box, minecraft.player, equipment ? shown : null);
            g.setColor(1f, 1f, 1f, alpha);
        }

        if (!equipment && itemFade > 0.01f && shown != null && !shown.stack().isEmpty()) {
            g.setColor(1f, 1f, 1f, itemFade * alpha);
            drawItemPreview(g, box, shown.stack());
            g.setColor(1f, 1f, 1f, alpha);
        }

        if (shown != null) {
            int cx = (box.x() + box.x2()) / 2;
            g.drawCenteredString(font, shown.name(), cx, box.y2() + 8, PjmGuiUtils.TEXT_PRIMARY);
            if (!shown.subtitle().isBlank()) {
                g.drawCenteredString(font, shown.subtitle(), cx, box.y2() + 20, PjmGuiUtils.TEXT_MUTED);
            }
        }
    }

    /**
     * Предмет по центру области, повёрнутый накрученным ракурсом. Заменил прежнее «лёгкое
     * покачивание»: два одновременных движения читались как дёрганье, а крутить модель
     * заказчик просил руками.
     *
     * <p><b>Порядок преобразований важен.</b> {@code renderItem} сам делает
     * {@code translate(x + 8, y + 8, 150)} — уже <i>после</i> нашего поворота, в повёрнутой
     * системе координат. Оставь его как есть — и на 90° модель уехала бы вбок на
     * {@code 150 · масштаб} пикселей. Поэтому глубина задаётся здесь, в экранных координатах,
     * а сдвиг {@code renderItem} гасится обратным переносом уже за поворотом: сумма ровно ноль,
     * модель остаётся в центре области на той же глубине 150, что и обычная иконка предмета.</p>
     *
     * <p>Z не масштабируется намеренно. Проекция GUI ортогональная, глубина на вид не влияет,
     * зато общий множитель домножил бы и 150 — предпросмотр всплыл бы над всем экраном.
     * Так же поступает и редактор ({@code KitAdminScreen.drawPreview}).</p>
     */
    private void drawItemPreview(GuiGraphics g, Rect box, ItemStack stack) {
        if (TaczClientCompat.renderGun(g, stack,
                (box.x() + box.x2()) / 2f, (box.y() + box.y2()) / 2f,
                box.w(), box.h(), previewYaw, previewPitch)) {
            return;
        }
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate((box.x() + box.x2()) / 2f, (box.y() + box.y2()) / 2f, ITEM_RENDER_Z);
        // Предмет вписывается в область — на узком центре 6× вылезал бы за края.
        float itemScale = Mth.clamp(Math.min(box.w(), box.h()) / 24f, 2f, 6f);
        pose.scale(itemScale, itemScale, 1f);
        // Наклон снаружи поворота: получается обычный «поворотный стол», а не кувыркание.
        pose.mulPose(Axis.XP.rotationDegrees(previewPitch));
        pose.mulPose(Axis.YP.rotationDegrees(previewYaw));
        pose.translate(0f, 0f, -ITEM_RENDER_Z);
        g.renderItem(stack, -8, -8);
        pose.popPose();
    }

    /**
     * Кукла в статичной позе с надетым выбором черновика.
     *
     * <p>Зовётся не {@code renderEntityInInventoryFollowsMouse}, а нижележащий ванильный
     * {@code renderEntityInInventory}: первый крутит корпус и голову за курсором и наклоняет
     * фигуру на {@code atan((cy - mouseY)/40) * 20°} — при курсоре выше куклы это до 30°
     * завала, из-за чего голова уходила за верх области, а фигура «проваливалась» вниз.
     * Здесь углы фиксированы, {@code xRot} = 0, наклона нет вовсе.</p>
     *
     * <p>Точка {@code (x, y)} у этого хелпера — не прямоугольник, а <b>центр</b> фигуры:
     * матрица строится как {@code translate(x, y) · scale(s, s, -s) · translate(0, bbHeight/2, 0)
     * · rotateZ(π)}, поэтому макушка встаёт в {@code y - s·bbHeight/2}, а подошвы — в
     * {@code y + s·bbHeight/2}. Отсюда и берётся {@link #DOLL_HEIGHT_BLOCKS} = 1.8 в
     * {@link #dollScale(Rect)}: полная высота фигуры равна {@code 1.8·s ≤ DOLL_FILL · box.h}.</p>
     *
     * <p>Углы игрока и подменённые стеки возвращаются в {@code finally} — иначе исключение
     * стороннего рендерера оставило бы живого игрока в чужой броне и с чужим стволом в руке.</p>
     */
    private void drawDoll(GuiGraphics g, Rect box, LocalPlayer player, @Nullable Preview override) {
        float bodyRot = player.yBodyRot;
        float yRot = player.getYRot();
        float xRot = player.getXRot();
        float headRot = player.yHeadRot;
        float headRotO = player.yHeadRotO;
        // Снимок экипировки снимается ДО try и ничего не мутирует, а сама подмена идёт уже
        // внутри — иначе исключение на середине подмены (сборка ствола уходит в чужой код TACZ)
        // оставило бы игрока в чужой броне: finally не вошёл бы вовсе.
        Equipment saved = previewEquipment ? snapshotEquipment(player) : null;
        CuriosPreviewCompat.Scope curios = null;
        // Скиссор — как в ванильном хелпере: длинная модель ствола в руке не должна вылезать
        // на рельс и правую колонку.
        g.enableScissor(box.x(), box.y(), box.x2(), box.y2());
        try {
            if (saved != null) {
                equipPreview(player, override);
                curios = CuriosPreviewCompat.begin(player, previewCurios(override));
            }
            // На снаряжении drag вращает всю куклу; у ствола тот же угол
            // применяется непосредственно к item-модели в drawItemPreview.
            float previewBodyYaw = 180f + DOLL_YAW + (override == null ? 0f : previewYaw);
            player.yBodyRot = previewBodyYaw;
            player.setYRot(previewBodyYaw);
            player.setXRot(0f);
            player.yHeadRot = player.getYRot();
            player.yHeadRotO = player.getYRot();
            // Масштаб делится на getScale() ровно как в ванили: размер в пикселях не должен
            // зависеть от атрибута масштаба сущности.
            float entityScale = player.getScale();
            InventoryScreen.renderEntityInInventory(g,
                    (box.x() + box.x2()) / 2f, (box.y() + box.y2()) / 2f,
                    dollScale(box) / entityScale,
                    new Vector3f(0f, player.getBbHeight() / 2f, 0f),
                    new Quaternionf().rotateZ((float) Math.PI),
                    // Ориентация камеры: единичный кватернион — то же, что даёт ваниль при
                    // курсоре на уровне центра куклы. null сюда пускать нельзя: тогда
                    // диспетчер оставит ориентацию мировой камеры.
                    new Quaternionf(), player);
        } catch (RuntimeException | LinkageError e) {
            // Предпросмотр гасим один раз и продолжаем рисовать живую экипировку. Если и она
            // не рисуется — это уже не наша подмена, пусть падает штатно, а не молча каждый кадр.
            // LinkageError ловим наравне с RuntimeException: у рендерера чужого мода типовой
            // отказ — NoSuchMethodError/NoClassDefFoundError, а не исключение.
            if (!previewEquipment) throw e;
            previewEquipment = false;
            // Ванильный хелпер выключает тени сущностей и настраивает свет без try/finally,
            // поэтому после броска они остались бы выключенными для всего мира. Матрицу так
            // не починить — испорченным окажется этот один кадр, дальше рисуем уже без подмены.
            Minecraft.getInstance().getEntityRenderDispatcher().setRenderShadow(true);
            Lighting.setupFor3DItems();
            Pjmbasemod.LOGGER.warn("Киты: предпросмотр снаряжения на кукле отключён — рендер бросил исключение", e);
        } finally {
            try {
                if (curios != null) curios.close();
            } finally {
                if (saved != null) restoreEquipment(player, saved);
                player.yBodyRot = bodyRot;
                player.setYRot(yRot);
                player.setXRot(xRot);
                player.yHeadRot = headRot;
                player.yHeadRotO = headRotO;
                g.disableScissor();
            }
        }
    }

    /**
     * Надевает на живого игрока выбор черновика — ровно на один вызов рендера, с возвратом
     * через {@link #restoreEquipment}. Пишем прямо в списки клиентского инвентаря, а не через
     * {@code setItemSlot}: тот дёргает хуки смены экипировки, а нам нужна чистая подмена
     * ссылок на один кадр. На сервер это не уходит — инвентарь клиента authoritative-копией
     * не является, сервер его перезаписывает своим содержимым.
     *
     * <p>Трогаются только те слоты брони, которыми управляет кит: слот, которого в снимке нет,
     * остаётся как есть — там снаряжение игроку выдаёт фиксированная часть кита, и очистка
     * показывала бы куклу раздетой там, где на деле будет броня.</p>
     */
    private Equipment snapshotEquipment(LocalPlayer player) {
        Inventory inventory = player.getInventory();
        int hand = Mth.clamp(inventory.selected, 0, inventory.items.size() - 1);
        return new Equipment(inventory.armor.toArray(new ItemStack[0]),
                inventory.items.get(hand), hand, inventory.offhand.get(0));
    }

    private void equipPreview(LocalPlayer player, @Nullable Preview override) {
        NonNullList<ItemStack> armor = player.getInventory().armor;
        NonNullList<ItemStack> items = player.getInventory().items;
        int hand = Mth.clamp(player.getInventory().selected, 0, items.size() - 1);

        for (String slot : snapshot().gear().keySet()) {
            EquipmentSlot armorSlot = KitManager.armorSlot(slot);
            if (armorSlot == null) continue;   // curios ванильный рендер игрока и так не рисует
            ItemStack stack = override != null && slot.equals(override.gearSlot())
                    ? override.stack() : gearStack(selectedGear(slot));
            armor.set(armorSlot.getIndex(), stack);
        }
        KitSnapshot.WeaponView primary = selected("primary");
        items.set(hand, primary == null ? ItemStack.EMPTY : stackOf(primary, "primary"));
        // Левая рука чистится: иначе кукла показывала бы смесь выбранного и того, что игрок
        // держит сейчас, — а обещан предпросмотр именно выбранного.
        player.getInventory().offhand.set(0, ItemStack.EMPTY);
    }

    /** Черновик curios для родных render-layer'ов; наведённая строка временно заменяет выбор. */
    private Map<String, ItemStack> previewCurios(@Nullable Preview override) {
        Map<String, ItemStack> result = new HashMap<>();
        for (String slot : snapshot().gear().keySet()) {
            if (slot.startsWith(KitManager.CURIO_PREFIX)) {
                result.put(slot, gearStack(selectedGear(slot)));
            }
        }
        if (override != null && override.gearSlot().startsWith(KitManager.CURIO_PREFIX)) {
            result.put(override.gearSlot(), override.stack());
        }
        return result;
    }

    private static void restoreEquipment(LocalPlayer player, Equipment saved) {
        NonNullList<ItemStack> armor = player.getInventory().armor;
        for (int i = 0; i < armor.size() && i < saved.armor().length; i++) {
            armor.set(i, saved.armor()[i]);
        }
        player.getInventory().items.set(saved.handIndex(), saved.mainHand());
        player.getInventory().offhand.set(0, saved.offHand());
    }

    /**
     * Что показать по центру: запись под курсором в открытом списке, иначе выбранная в слоте.
     * Один метод на все три вида карточки — центр не должен знать, ствол это или снаряжение.
     */
    @Nullable
    private Preview preview(int mouseX, int mouseY) {
        Card card = card(activeCard());
        if (card.kind() == CardKind.GEAR) {
            List<KitSnapshot.GearView> pool = gearPool(card.slot());
            int row = hoveredRow(mouseX, mouseY);
            if (row >= 0) {
                int index = listScroll + row;
                // Строка 0 — «Без предмета»: показывать нечего, центр остаётся куклой (см. render).
                if (index == 0) return null;
                if (index - 1 < pool.size()) return gearPreview(pool.get(index - 1));
            }
            KitSnapshot.GearView chosen = selectedGear(card.slot());
            return chosen == null ? null : gearPreview(chosen);
        }

        String slot = activeWeaponSlot();
        if (slot == null) return null;
        KitSnapshot.WeaponView view = null;
        // На карточке класса под курсором роль, а не ствол — наведение там не читаем.
        if (card.kind() == CardKind.WEAPON) {
            List<KitSnapshot.WeaponView> pool = snapshot().pool(slot);
            // Во время вращения наведение не читаем: выпадашка лежит внутри области предпросмотра,
            // и жест, уведённый влево, иначе подменял бы ствол под курсором и сбрасывал ракурс.
            int row = rotating ? -1 : hoveredRow(mouseX, mouseY);
            if (row >= 0) {
                int index = listScroll + row;
                if (index >= 0 && index < pool.size()) view = pool.get(index);
            }
        }
        if (view == null) view = selected(slot);
        if (view == null) return null;
        return new Preview(stackOf(view, slot), weaponName(view),
                TaczCompat.gunTypeById(view.gunId()).toUpperCase(Locale.ROOT), view.gunId(), null);
    }

    private static Preview gearPreview(KitSnapshot.GearView view) {
        ItemStack stack = gearStack(view);
        String previewSlot = rendersOnDoll(view.slotId(), stack) ? view.slotId() : null;
        return new Preview(stack, gearName(view),
                gearSlotLabel(view.slotId()).toUpperCase(Locale.ROOT), view.itemId(), previewSlot);
    }

    /** Броня рисуется ванильным armor-layer; curios WarBorn — собственным player-layer мода. */
    private static boolean rendersOnDoll(String slot, ItemStack stack) {
        if (KitManager.armorSlot(slot) != null) return true;
        return slot.startsWith(KitManager.CURIO_PREFIX) && !stack.isEmpty()
                && "warbornrenewed".equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace());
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
        Card active = card(activeCard());
        String slot = activeWeaponSlot();
        Rect top = rightTopCard();
        Rect card = rightBottomCard();

        // Заголовок секции — симметрично рельсу, иначе полоса SECTION_HEADER_H над колонкой
        // выглядит незамеченным сдвигом. Показывает, к какому слоту относится колонка.
        String header = slot == null
                ? gearSlotLabel(active.slot())
                : Component.translatable("gui.pjmbasemod.kit.slot." + slot).getString();
        g.drawString(font, PjmGuiUtils.ellipsize(font, header.toUpperCase(Locale.ROOT), rightW()),
                rightX(), contentY1() + 8, PjmGuiUtils.TEXT_LABEL, false);

        // Обе карточки рисуются всегда: без выбранного ствола пустая нижняя рамка читается
        // как «здесь ничего нет», а её отсутствие — как дыра в вёрстке.
        g.fill(top.x(), top.y(), top.x2(), top.y2(), PjmGuiUtils.SCREEN_ROW);
        if (card.h() > 0) g.fill(card.x(), card.y(), card.x2(), card.y2(), PjmGuiUtils.SCREEN_ROW);

        if (slot == null) {
            drawGearColumn(g, active.slot(), top, card);
            return;
        }

        KitSnapshot.WeaponView view = selected(slot);
        if (view == null) {
            g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.not_configured").getString(),
                    top.x() + top.w() / 2, top.y() + (top.h() - LINE_H) / 2, PjmGuiUtils.TEXT_MUTED);
            if (card.h() >= LINE_H + 8) {
                g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.empty_slot").getString(),
                        card.x() + card.w() / 2, card.y() + 12, PjmGuiUtils.TEXT_MUTED);
            }
            return;
        }

        // Верхняя карточка: имя и патрон прижаты к низу, иконка занимает всё, что осталось
        // сверху — так блок переживает сжатие карточки без наползания строк друг на друга.
        int iconSize = Math.min(32, Math.max(0, top.h() - 30));
        ItemStack icon = TaczCompat.createStack(ResourceLocation.tryParse(view.gunId()), 1);
        if (!icon.isEmpty() && iconSize > 0) {
            PoseStack pose = g.pose();
            pose.pushPose();
            pose.translate(top.x() + top.w() / 2f - iconSize / 2f, top.y() + 4f, 0f);
            pose.scale(iconSize / 16f, iconSize / 16f, 1f);
            g.renderItem(icon, 0, 0);
            pose.popPose();
        }
        int cx = top.x() + top.w() / 2;
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, weaponName(view), top.w() - 12),
                cx, top.y2() - 24, PjmGuiUtils.ACCENT);
        // Было «308 · 20» — сырой хвост id патрона и голое число без единицы. Теперь имя
        // патрона так, как его зовёт сам ганпак, и ёмкость магазина с подписью.
        String rounds = Component.translatable("gui.pjmbasemod.kit.stat.rounds",
                TaczCompat.magazineSize(view.gunId())).getString();
        // Ганпак может не знать ни патрона, ни ствола — тогда имени нет, и разделитель повис бы
        // в начале строки («· 0 патр.»).
        String ammo = ammoName(view.gunId());
        String ammoLine = ammo.isEmpty() ? rounds : ammo + " · " + rounds;
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, ammoLine, top.w() - 12),
                cx, top.y2() - 12, PjmGuiUtils.TEXT_MUTED);

        if (card.h() <= 0) return;
        // Нижняя карточка: блок ТТХ, затем обвесы с отступа attachRowsTop(). Содержимое
        // скиссорится по карточке — на низкой высоте ТТХ иначе легли бы на нижнюю полосу.
        g.enableScissor(card.x(), card.y(), card.x2(), card.y2());
        int sx = card.x() + 8;
        int sw = card.w() - 16;
        List<Stat> stats = stats(view);
        for (int i = 0; i < stats.size(); i++) {
            drawStat(g, sx, card.y() + STATS_TOP + i * STAT_ROW_H, sw, stats.get(i));
        }
        // Заголовок отсчитывается назад от attachRowsTop(), а не считается заново: иначе
        // блок ТТХ и список обвесов разъехались бы при любой правке одного из двух мест.
        int rowsTop = card.y() + attachRowsTop();
        PjmGuiUtils.drawAccentLine(g, sx, rowsTop - 18, sw);
        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.attachments").getString()
                .toUpperCase(Locale.ROOT), sx, rowsTop - 14, PjmGuiUtils.TEXT_LABEL, false);

        List<String> slots = attachSlots();
        for (int i = 0; i < visibleAttachRows(); i++) {
            String attachSlot = slots.get(i);
            Rect row = attachRow(i);
            boolean hovered = row.contains(mouseX, mouseY);
            g.fill(row.x(), row.y(), row.x2(), row.y2(),
                    rowColor("attach" + attachSlot, hovered, PjmGuiUtils.SCREEN_ROW_LOCKED));
            g.drawString(font, Component.translatable("gui.pjmbasemod.kit.attach." + attachSlot).getString(),
                    row.x() + 4, row.y() + 3, PjmGuiUtils.TEXT_DIM, false);
            String chosen = draft().attachments(slot).get(attachSlot);
            String value = chosen == null ? "—" : attachmentName(view, attachSlot, chosen);
            g.drawString(font, PjmGuiUtils.ellipsize(font, value, row.w() / 2 - 6),
                    row.x() + row.w() / 2, row.y() + 3, PjmGuiUtils.TEXT_PRIMARY, false);
        }
        g.disableScissor();
    }

    /**
     * Правая колонка слота снаряжения: предмет и его описание. Обвесов у снаряжения нет,
     * поэтому здесь нет ни строк слотов, ни кликабельных зон — только текст.
     */
    private void drawGearColumn(GuiGraphics g, String slot, Rect top, Rect card) {
        KitSnapshot.GearView view = selectedGear(slot);
        if (view == null) {
            g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.empty_slot").getString(),
                    top.x() + top.w() / 2, top.y() + (top.h() - LINE_H) / 2, PjmGuiUtils.TEXT_MUTED);
            return;
        }

        // Раскладка та же, что у карточки ствола: иконка сверху, две строки прижаты к низу.
        int iconSize = Math.min(32, Math.max(0, top.h() - 30));
        ItemStack icon = gearStack(view);
        if (!icon.isEmpty() && iconSize > 0) {
            PoseStack pose = g.pose();
            pose.pushPose();
            pose.translate(top.x() + top.w() / 2f - iconSize / 2f, top.y() + 4f, 0f);
            pose.scale(iconSize / 16f, iconSize / 16f, 1f);
            g.renderItem(icon, 0, 0);
            pose.popPose();
        }
        int cx = top.x() + top.w() / 2;
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, gearName(view), top.w() - 12),
                cx, top.y2() - 24, PjmGuiUtils.ACCENT);
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, gearSlotLabel(slot), top.w() - 12),
                cx, top.y2() - 12, PjmGuiUtils.TEXT_MUTED);

        if (card.h() <= 0) return;
        g.enableScissor(card.x(), card.y(), card.x2(), card.y2());
        int sw = card.w() - 16;
        g.drawString(font, PjmGuiUtils.ellipsize(font, shortId(view.itemId()), sw),
                card.x() + 8, card.y() + 8, PjmGuiUtils.TEXT_DIM, false);
        if (view.locked() && !view.lockReason().isBlank()) {
            String reason = Component.translatable(view.lockReason(), view.requiredRank()).getString();
            g.drawString(font, PjmGuiUtils.ellipsize(font, reason, sw),
                    card.x() + 8, card.y() + 22, PjmGuiUtils.TEXT_MUTED, false);
        }
        g.disableScissor();
    }

    /** Явное имя из kits.json имеет приоритет; пустое берётся из локализованного индекса TACZ. */
    private static String attachmentName(KitSnapshot.WeaponView weapon, String slot, String id) {
        List<KitSnapshot.AttachmentView> candidates = weapon.attachments().get(slot);
        if (candidates != null) {
            for (KitSnapshot.AttachmentView candidate : candidates) {
                if (candidate.id().equals(id) && !candidate.displayName().isBlank()) {
                    return candidate.displayName();
                }
            }
        }
        return TaczClientCompat.attachmentName(id);
    }

    /**
     * Строка ТТХ: подпись слева, число справа, шкала — фоном строки. Абсолютное число игроку
     * мало что говорит («отдача 0.66» — это много или мало?), поэтому рядом с ним всегда идёт
     * доля от максимума по ганпаку. Подпись обрезается по месту, оставшемуся от числа: колонка
     * ужимается до 64 px, и без этого «Скорострельность» налезла бы на «600».
     */
    private void drawStat(GuiGraphics g, int x, int y, int w, Stat stat) {
        if (stat.fill() >= 0f) {
            g.fill(x, y - 2, x + w, y + LINE_H + 2, PjmGuiUtils.SCREEN_ROW_LOCKED);
            int filled = Math.round(w * stat.fill());
            if (filled > 0) {
                g.fill(x, y - 2, x + filled, y + LINE_H + 2,
                        PjmGuiUtils.withAlpha(PjmGuiUtils.ACCENT, 0x44));
            }
        }
        String value = stat.value();
        String label = Component.translatable("gui.pjmbasemod.kit.stat." + stat.key()).getString();
        g.drawString(font, PjmGuiUtils.ellipsize(font, label, w - font.width(value) - 6),
                x, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, value, x + w - font.width(value), y, PjmGuiUtils.TEXT_PRIMARY, false);
    }

    /**
     * Блок ТТХ ствола — единственный источник и для отрисовки, и для отступа списка обвесов
     * ({@link #attachRowsTop()}). Порядок: сначала то, что решает выбор оружия (урон,
     * скорострельность, дальность), затем цена этого выбора (отдача, разброс), затем
     * хозяйственное (магазины, режимы огня).
     *
     * <p>Шкалы у первых пяти строк; у магазинов и режимов огня шкалы нет — сравнивать там
     * нечего. Строка режимов пропускается, если ганпак их не объявил.</p>
     *
     * <p><b>Место под обвесы резервируется первым.</b> Блок ТТХ — справка, а строки обвесов —
     * единственное, что в этой карточке кликается, и на эффективных 534×300 (1600×900 при
     * GUI scale 3) полный блок из семи строк выдавил бы их за низ карточки целиком. Поэтому
     * не влезающие строки ТТХ отбрасываются с хвоста — сначала уходят режимы огня и магазины,
     * то есть наименее важное, — а список обвесов остаётся достижимым.</p>
     */
    private List<Stat> stats(KitSnapshot.WeaponView view) {
        String gunId = view.gunId();
        StatMax max = statMax();
        List<Stat> list = new ArrayList<>(7);

        float damage = TaczCompat.bulletDamage(gunId);
        int pellets = Math.max(1, TaczCompat.pelletCount(gunId));
        // Дробовику пишем «7 × 8». Отдельная строка «дробин» стоила бы 12 px, а само число
        // вне связки с уроном не значит ничего. Шкала считается по одиночной пуле, а не по
        // залпу: залп дробовика (64×8 у SPAS-12 штатного ганпака) на порядок больше любой
        // винтовки, и по нему полоса у всего остального схлопывалась бы в пару пикселей.
        list.add(new Stat("damage", pellets > 1 ? number(damage) + " × " + pellets : number(damage),
                share(damage, max.damage())));

        int rpm = TaczCompat.roundsPerMinute(gunId);
        list.add(new Stat("rpm", String.valueOf(rpm), share(rpm, max.rpm())));

        float range = TaczCompat.effectiveRange(gunId);
        list.add(new Stat("range", Component.translatable("gui.pjmbasemod.kit.stat.meters",
                Math.round(range)).getString(), share(range, max.range())));

        float recoil = TaczCompat.recoil(gunId);
        list.add(new Stat("recoil", number(recoil), share(recoil, max.recoil())));

        float spread = TaczCompat.spread(gunId);
        list.add(new Stat("spread", number(spread), share(spread, max.spread())));

        list.add(new Stat("magazines", String.valueOf(view.magazines()), -1f));

        List<String> modes = TaczCompat.fireModes(gunId);
        if (!modes.isEmpty()) list.add(new Stat("firemode", String.join("/", modes), -1f));

        // Резерв под заголовок «Обвесы» (20 px, см. attachRowsTop) и все строки слотов.
        int reserve = 20 + attachSlots().size() * ATTACH_ROW_H;
        int fits = Math.max(0, (rightBottomCard().h() - STATS_TOP - reserve) / STAT_ROW_H);
        return fits >= list.size() ? list : list.subList(0, fits);
    }

    /** Доля шкалы; максимум не посчитан (нет TACZ, пустой ганпак) — шкалы нет вовсе. */
    private static float share(float value, float max) {
        return max <= 0f ? -1f : Mth.clamp(value / max, 0f, 1f);
    }

    /** Число без хвоста {@code .0}: урон 9 читается лучше, чем 9.0, а 7.5 округлять нельзя. */
    private static String number(float value) {
        return value == Math.round(value)
                ? String.valueOf(Math.round(value))
                : String.format(Locale.ROOT, "%.2f", value);
    }

    private static StatMax statMax() {
        if (statMax != null) return statMax;
        List<String> ids = TaczCompat.allGunIds();
        // Ганпак мог ещё не приехать — нули не кешируем, иначе шкал не будет до перезахода.
        if (ids.isEmpty()) return NO_STAT_MAX;
        float damage = 0f, rpm = 0f, range = 0f, recoil = 0f, spread = 0f;
        for (String gunId : ids) {
            damage = Math.max(damage, TaczCompat.bulletDamage(gunId));
            rpm = Math.max(rpm, TaczCompat.roundsPerMinute(gunId));
            range = Math.max(range, TaczCompat.effectiveRange(gunId));
            recoil = Math.max(recoil, TaczCompat.recoil(gunId));
            spread = Math.max(spread, TaczCompat.spread(gunId));
        }
        statMax = new StatMax(damage, rpm, range, recoil, spread);
        return statMax;
    }

    /**
     * Человекочитаемое имя патрона ствола. Берётся тем же путём, что и имя ствола в
     * {@link #weaponName}: ванильное имя предмета патрона TACZ — это ровно
     * {@code Component.translatable(ClientAmmoIndex.getName())} ({@code AmmoItem.getName}),
     * поэтому отдельный мост к клиентскому индексу здесь не нужен, а {@code common}-слой
     * не тянет client-only класс.
     *
     * <p>Коды форматирования из ганпака снимаются: имена патронов там раскрашены (§b),
     * а цвет строки задаёт палитра экрана, и обрезка по ширине могла бы разорвать код пополам.
     * Ганпак патрона не знает — фоллбэк на короткий id, как было до правки.</p>
     */
    private static String ammoName(String gunId) {
        String ammoId = TaczCompat.ammoId(gunId);
        if (ammoId.isEmpty()) return "";
        ItemStack stack = TaczCompat.createStack(ResourceLocation.tryParse(ammoId), 1);
        String name = stack.isEmpty() ? null : ChatFormatting.stripFormatting(stack.getHoverName().getString());
        return name == null || name.isBlank() ? shortId(ammoId) : name;
    }

    // -------------------------------------------------------------------------
    // Нижняя полоса
    // -------------------------------------------------------------------------

    private void drawBottomBar(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(0, height - barH(), width, height, PjmGuiUtils.SCREEN_HEADER);
        PjmGuiUtils.drawAccentLine(g, 0, height - barH(), width);

        Rect close = closeButton();
        boolean closeHovered = close.contains(mouseX, mouseY);
        g.fill(close.x(), close.y(), close.x2(), close.y2(),
                rowColor("footerClose", closeHovered, PjmGuiUtils.SCREEN_ROW));
        g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.close").getString(),
                close.x() + close.w() / 2, close.y() + (close.h() - LINE_H) / 2, PjmGuiUtils.TEXT_DIM);

        Rect apply = applyButton();
        boolean enabled = canApply();
        boolean applyHovered = enabled && apply.contains(mouseX, mouseY);
        int bg = enabled
                ? rowColor("footerApply", applyHovered, PjmGuiUtils.BTN_GREEN)
                : PjmGuiUtils.BTN_DISABLED;
        g.fill(apply.x(), apply.y(), apply.x2(), apply.y2(), bg);
        if (enabled) g.fill(apply.x(), apply.y(), apply.x() + 2, apply.y2(), PjmGuiUtils.ACCENT);
        g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.equip").getString(),
                apply.x() + apply.w() / 2, apply.y() + (apply.h() - LINE_H) / 2,
                enabled ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED);

        // Черновик роли ещё не применён — подсказка слева от кнопки, которая его применит.
        // Рисуется только целиком: обрезок «Класс смен…» между двумя кнопками читается хуже,
        // чем его отсутствие, а пометка на карточке «Класс» остаётся в любом случае.
        if (roleChanged()) {
            String hint = Component.translatable("gui.pjmbasemod.kit.role.pending").getString();
            int right = apply.x() - 8;
            if (font.width(hint) <= right - (close.x2() + 8)) {
                g.drawString(font, hint, right - font.width(hint),
                        apply.y() + (apply.h() - LINE_H) / 2, PjmGuiUtils.ACCENT, false);
            }
        }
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
        Card card = card(activeCard());
        switch (card.kind()) {
            case ROLE -> drawRoleRows(g, mouseX, mouseY);
            case WEAPON -> drawWeaponRows(g, card.slot(), mouseX, mouseY);
            case GEAR -> drawGearRows(g, card.slot(), mouseX, mouseY);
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

    private void drawWeaponRows(GuiGraphics g, String slot, int mouseX, int mouseY) {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(slot);
        String currentId = draft().weaponId(slot);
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

    /**
     * Список записей слота снаряжения. Первая строка — «Без предмета»: пустой выбор законен,
     * и снять выбранное иначе нечем. Сдвиг индекса на единицу — тот же приём, что в списке
     * обвесов, чтобы источник нумерации был один на оба списка.
     */
    private void drawGearRows(GuiGraphics g, String slot, int mouseX, int mouseY) {
        List<KitSnapshot.GearView> pool = gearPool(slot);
        String currentId = draft().gearId(slot);
        for (int i = 0; i < listRows(); i++) {
            int index = listScroll + i;
            if (index >= listSize()) break;
            Rect row = dropdownRow(i);
            boolean hovered = row.contains(mouseX, mouseY);
            if (index == 0) {
                g.fill(row.x() + 1, row.y() + 1, row.x2() - 1, row.y2() - 1,
                        rowColor(ROW_KEY + "gear:none", hovered,
                                currentId.isEmpty() ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW));
                g.drawString(font, Component.translatable("gui.pjmbasemod.kit.no_item").getString(),
                        row.x() + 6, row.y() + 5, PjmGuiUtils.TEXT_DIM, false);
                continue;
            }
            KitSnapshot.GearView view = pool.get(index - 1);
            int base = view.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (view.id().equals(currentId) ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW);
            g.fill(row.x() + 1, row.y() + 1, row.x2() - 1, row.y2() - 1,
                    view.locked() ? base : rowColor(ROW_KEY + "gear:" + view.id(), hovered, base));

            boolean showReason = view.locked() && !view.lockReason().isBlank();
            g.drawString(font, PjmGuiUtils.ellipsize(font, gearName(view),
                            showReason ? row.w() - 90 : row.w() - 12),
                    row.x() + 6, row.y() + 5,
                    view.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY, false);
            if (showReason) {
                String reason = Component.translatable(view.lockReason(), view.requiredRank()).getString();
                g.drawString(font, reason, row.x2() - 6 - font.width(reason), row.y() + 5,
                        PjmGuiUtils.TEXT_MUTED, false);
            }
        }
    }

    private void drawAttachList(GuiGraphics g, int mouseX, int mouseY) {
        String weaponSlot = activeWeaponSlot();
        if (weaponSlot == null || attachmentListSlot == null) return;
        KitSnapshot.WeaponView view = selected(weaponSlot);
        if (view == null) return;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentListSlot);
        if (list == null) return;

        Rect d = attachDropdown();
        g.fill(d.x(), d.y(), d.x2(), d.y2(), PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, d.x(), d.y(), d.w(), d.h(), PjmGuiUtils.SCREEN_BORDER);
        g.enableScissor(d.x(), d.y(), d.x2(), d.y2());

        String chosen = draft().attachments(weaponSlot).get(attachmentListSlot);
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
                    ? TaczClientCompat.attachmentName(attachment.id()) : attachment.displayName();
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

        // Вращение предпросмотра. Зона — тот же dollBox(), которым он и рисуется, а условие —
        // тот же itemFade, которым решается, рисовать ли предмет вообще: жест не может начаться
        // там, где крутить нечего. Проверка стоит перед закрытием списков намеренно: предмет
        // виден только при открытом списке, и без этого перетаскивание закрывало бы список.
        if (itemFade > 0.01f && dollBox().contains(mouseX, mouseY)) {
            rotating = true;
            return true;
        }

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

        // Диапазон тот же, что и в drawRail: уехавшая за край карточка не кликается.
        int first = railScroll();
        for (int i = first; i < first + visibleCards(); i++) {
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
            // roleId снимка — это роль черновика: предпросмотр возвращает снимок выбранной
            // роли, назначает её сервер только по этому пакету.
            PjmNetworking.sendToServer(new KitApplyPacket(snapshot().roleId(), draft()));
            onClose();
            return true;
        }
        if (closeButton().contains(mouseX, mouseY)) {
            onClose();
            return true;
        }
        return false;
    }

    /**
     * Вращение предпросмотра — прямое перетаскивание: ближняя к зрителю сторона модели идёт
     * за курсором. Горизонталь свободна и заворачивается по кругу, вертикаль ограничена
     * {@link #ROTATE_PITCH_LIMIT} — иначе модель переворачивается и читаться перестаёт.
     *
     * <p>Знаки выведены из системы координат GUI (X вправо, Y <b>вниз</b>, Z на зрителя):
     * поворот вокруг {@code +Y} на положительный угол уводит ближнюю точку в {@code +x},
     * поворот вокруг {@code +X} — в {@code -y}, то есть вверх по экрану.</p>
     */
    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!rotating || button != 0) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        previewYaw = (previewYaw + (float) dragX * ROTATE_PER_PIXEL) % 360f;
        previewPitch = Mth.clamp(previewPitch - (float) dragY * ROTATE_PER_PIXEL,
                -ROTATE_PITCH_LIMIT, ROTATE_PITCH_LIMIT);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) rotating = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private boolean handleListClick(double mouseX, double mouseY) {
        int row = hoveredRow(mouseX, mouseY);
        if (row < 0) return false;
        int index = listScroll + row;
        Card card = card(activeCard());
        return switch (card.kind()) {
            case ROLE -> selectRole(index);
            case WEAPON -> selectWeapon(card.slot(), index);
            case GEAR -> selectGear(card.slot(), index);
        };
    }

    /**
     * Выбор роли: клиент только шлёт пакет предпросмотра и закрывает список. Роль при этом
     * не назначается — сервер отвечает {@code KitSyncPacket} с пулами и лоадаутом выбранной
     * роли, а применяет её по «Экипировать». Состав оружия не перерисовывается оптимистично:
     * пулы приходят с сервера.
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

    private boolean selectWeapon(String slot, int index) {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(slot);
        if (index < 0 || index >= pool.size()) return false;
        KitSnapshot.WeaponView view = pool.get(index);
        if (view.locked()) {
            PjmUiSounds.playDenied();
            return true;
        }
        PjmUiSounds.playClick();
        // Смена ствола сбрасывает обвесы слота: обвесы старого на новом бессмысленны.
        ClientKitState.setDraft(draft().withWeapon(slot, view.id()));
        closeLists();
        return true;
    }

    /** Выбор снаряжения; строка 0 — «Без предмета», она же снимает выбор (пустой id). */
    private boolean selectGear(String slot, int index) {
        if (index == 0) {
            PjmUiSounds.playClick();
            ClientKitState.setDraft(draft().withGear(slot, null));
            closeLists();
            return true;
        }
        List<KitSnapshot.GearView> pool = gearPool(slot);
        int item = index - 1;
        if (item < 0 || item >= pool.size()) return false;
        KitSnapshot.GearView view = pool.get(item);
        if (view.locked()) {
            PjmUiSounds.playDenied();
            return true;
        }
        PjmUiSounds.playClick();
        ClientKitState.setDraft(draft().withGear(slot, view.id()));
        closeLists();
        return true;
    }

    private boolean handleAttachListClick(double mouseX, double mouseY) {
        String weaponSlot = activeWeaponSlot();
        if (weaponSlot == null || attachmentListSlot == null) return false;
        KitSnapshot.WeaponView view = selected(weaponSlot);
        if (view == null) return false;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentListSlot);
        if (list == null) return false;
        if (!attachDropdown().contains(mouseX, mouseY)) return false;

        for (int i = 0; i < attachListRows(); i++) {
            int index = listScroll + i;
            if (index >= attachListSize()) break;
            if (!attachDropdownRow(i).contains(mouseX, mouseY)) continue;
            if (index == 0) {
                PjmUiSounds.playClick();
                ClientKitState.setDraft(draft().withAttachment(weaponSlot, attachmentListSlot, null));
            } else {
                KitSnapshot.AttachmentView attachment = list.get(index - 1);
                if (attachment.locked()) {
                    PjmUiSounds.playDenied();
                    return true;
                }
                PjmUiSounds.playClick();
                ClientKitState.setDraft(
                        draft().withAttachment(weaponSlot, attachmentListSlot, attachment.id()));
            }
            closeLists();
            return true;
        }
        return false;
    }

    /**
     * Прокрутка открытого списка, а при закрытых списках — самого рельса: карточек стало
     * 3 + броня + curios, и на низком разрешении они не влезают между полосами.
     *
     * <p>Открыт всегда ровно один из двух списков (строка обвеса кликается только когда
     * выпадашка карточки закрыта), поэтому оба делят {@link #listScroll} — иначе хвост
     * длинного списка обвесов был бы недостижим за десятой строкой.</p>
     */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        int size = listOpen ? listSize() : (attachmentListSlot != null ? attachListSize() : -1);
        if (size < 0) {
            railScroll = Mth.clamp(railScroll() - (int) Math.signum(deltaY), 0, maxRailScroll());
            return true;
        }
        listScroll = Mth.clamp(listScroll - (int) Math.signum(deltaY), 0, Math.max(0, size - MAX_ROWS));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
