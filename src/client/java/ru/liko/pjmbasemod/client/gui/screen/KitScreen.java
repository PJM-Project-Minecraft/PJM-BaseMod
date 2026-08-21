package ru.liko.pjmbasemod.client.gui.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.compat.CuriosPreviewCompat;
import ru.liko.pjmbasemod.client.compat.TaczClientCompat;
import ru.liko.pjmbasemod.client.compat.WarbornArmorCompat;
import ru.liko.pjmbasemod.client.compat.WarbornExplosivesCompat;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.client.kit.ClientKitState;
import ru.liko.pjmbasemod.client.kit.ClientWeaponBuilds;
import ru.liko.pjmbasemod.client.rank.ClientRankState;
import ru.liko.pjmbasemod.client.render.KitDollRenderer;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.kit.KitGearRules;
import ru.liko.pjmbasemod.common.kit.KitManager;
import ru.liko.pjmbasemod.common.kit.KitPreviewEquipment;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Полноэкранный экран снаряжения роли (вёрстка по образцу Battlefield): верхняя полоса
 * с классом, званием и заголовком; слева прокручиваемый рельс слотов (основное,
 * пистолет и по карточке на каждый слот снаряжения из снимка); по центру кукла игрока
 * и постоянная нижняя полоса выбора класса,
 * подменяемая выбранным стволом или предметом; справа две карточки — сводка и статы с
 * обвесами (у снаряжения обвесов нет, там только описание); внизу «Закрыть» и «Экипировать».
 *
 * <p>Состав рельса динамический — его строит {@link #cards()}, и от него зависят и вся
 * геометрия, и хит-тест. Класс, выбранный в нижней полосе, — <b>черновик</b>: сервер отвечает
 * пулами выбранной роли, но назначает её только по «Экипировать», поэтому расхождение
 * с назначенной ролью помечается подсказкой у кнопки.</p>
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
    /** Иконка 14×14 помещается в строку 18 px с полем по 2 px сверху и снизу. */
    private static final int DROPDOWN_ICON_SIZE = 14;
    /** Начало текста после иконки: 3 px слева + 14 px иконка + 5 px зазор. */
    private static final int DROPDOWN_TEXT_WITH_ICON = 22;
    /** Насколько иконка увеличивает ширину строки относительно прежнего отступа текста 6 px. */
    private static final int DROPDOWN_ICON_EXTRA = DROPDOWN_TEXT_WITH_ICON - 6;
    private static final int MAX_ROWS = 10;
    /** Выбор ролей — плитками, а не длинным списком строк. */
    private static final int ROLE_TILE_GAP = 4;
    /** Иконки класса должны читаться как отдельная нижняя панель, а не как ещё один список. */
    private static final int ROLE_TILE_MIN_SIZE = 30;
    private static final int ROLE_TILE_MAX_SIZE = 44;
    private static final int ATTACH_ROW_H = 16;
    /** Компактные кнопки обмена сборкой между заголовком «Обвесы» и списком слотов. */
    private static final int BUILD_BUTTON_H = 14;
    private static final int BUILD_BUTTON_GAP = 4;
    /** Линия, заголовок, кнопки обмена и отступ до первой строки обвеса. */
    private static final int ATTACH_SECTION_H = 36;
    /** Акцентная линия, заголовок «Боеприпас» и отступ до первой строки списка типов. */
    private static final int AMMO_ROWS_TOP = 20;
    /** Выпадающие окна растут по содержимому, но не забирают половину экрана. */
    private static final int DROPDOWN_MIN_W = 112;
    private static final int DROPDOWN_MAX_W = 210;
    private static final int ATTACH_DROPDOWN_MIN_W = 104;
    private static final int ATTACH_DROPDOWN_MAX_W = 190;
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
     * Старый рендер за курсором заваливал фигуру на 30° и выносил голову из области.
     */
    private static final float DOLL_YAW = 35f;
    /** За сколько миллисекунд кукла приближается и разворачивается к слоту. */
    private static final float DOLL_CAMERA_MS = 180f;
    /** За сколько оружие плавно переезжает в свободную от окон часть центра. */
    private static final float WEAPON_VIEWPORT_MS = 140f;
    private static final int WEAPON_VIEWPORT_GAP = 8;
    private static final int WEAPON_VIEWPORT_MIN_H = 48;
    /**
     * Градусов поворота предпросмотра ствола на пиксель перетаскивания: полный оборот
     * укладывается в 360 px — примерно треть ширины окна, жест не выматывает руку.
     */
    private static final float ROTATE_PER_PIXEL = 1f;

    /**
     * Единый пользовательский набор пиктограмм текущих боевых ролей — по одной на каждое
     * значение {@link CombatRole}. Роль без записи молча остаётся без иконки
     * ({@link #drawRoleIcon} вернёт {@code false}), поэтому при добавлении роли в enum
     * запись обязана появиться и здесь.
     */
    private static final Map<CombatRole, RoleIcon> ROLE_ICONS = Map.ofEntries(
            Map.entry(CombatRole.SQUAD_LEADER, roleIcon("special_force", 16)),
            Map.entry(CombatRole.ASSAULT, roleIcon("assault", 16)),
            Map.entry(CombatRole.RECON, roleIcon("sniper", 16)),
            Map.entry(CombatRole.SUPPORT, roleIcon("machine_gunner_icon", 16)),
            Map.entry(CombatRole.MEDIC, roleIcon("medic", 16)),
            Map.entry(CombatRole.PILOT, roleIcon("pilot_icon", 16)),
            Map.entry(CombatRole.CREW, roleIcon("crew_icon", 16)),
            Map.entry(CombatRole.ENGINEER, roleIcon("electronic_warfare_icon", 16)));
    /** Порядок в нижней полосе: инженер стоит сразу после медика. */
    private static final List<CombatRole> ROLE_SELECTOR_ORDER = List.of(
            CombatRole.SQUAD_LEADER,
            CombatRole.ASSAULT,
            CombatRole.RECON,
            CombatRole.SUPPORT,
            CombatRole.MEDIC,
            CombatRole.ENGINEER,
            CombatRole.PILOT,
            CombatRole.CREW);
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
    /** GUI-панели должны писать depth ближе камеры, чем кукла и item-renderer. */
    private static final float OVERLAY_RENDER_Z = 400f;
    /**
     * {@code renderItem} сам добавляет 150 по Z. Следующее окно поднимаем ещё на 10 выше,
     * чтобы его фон гарантированно перекрыл иконки предыдущего окна при пересечении.
     */
    private static final float OVERLAY_WINDOW_Z_STEP = ITEM_RENDER_Z + 10f;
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
    private static final float CLOSE_ANIMATION_MS = 180f;
    private static final float SLIDE_MS = 200f;
    private static final float SLIDE_STEP_MS = 40f;
    private static final float LIST_MS = 120f;
    private static final float CROSSFADE_MS = 120f;
    private static final float HOVER_MS = 90f;
    /** Инерция шкал ТТХ: примерно за 220 мс полоса проходит 90% пути до нового значения. */
    private static final float STAT_FILL_RESPONSE_MS = 96f;
    private static final int SLIDE_DIST = 28;

    /** Вид карточки рельса: от него зависят и список, и правая колонка. */
    private enum CardKind { WEAPON, GEAR }

    /**
     * Карточка рельса: вид плюс id слота ({@code "primary"}/{@code "sidearm"} у оружия,
     * {@code "helmet"}/{@code "curio:back"}/… у снаряжения). Состав рельса динамический —
     * его строит {@link #cards()}, и им же питаются отрисовка и хит-тест.
     */
    private record Card(CardKind kind, String slot) {}

    /** Размер исходника нужен blit: одна пользовательская иконка имеет сетку 15×15. */
    private record RoleIcon(ResourceLocation texture, int sourceSize) {}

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

    /** Отдельный канал анимации для каждой характеристики каждого оружейного/броневого слота. */
    private record StatAnimationKey(CardKind kind, String slot, String stat) {}

    /** Ключ итоговой отдачи: любое изменение выбранного обвеса инвалидирует значение. */
    private record RecoilKey(String gunId, String slot, Map<String, String> attachments) {}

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

    /** Камера куклы: масштаб, высота фокуса на модели и доворот от базового ракурса. */
    private record DollCamera(float zoom, float focusY, float yaw) {}

    /** Прямоугольник зоны — общий тип для всех геометрических методов. */
    private record Rect(int x, int y, int w, int h) {
        int x2() { return x + w; }
        int y2() { return y + h; }
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    /** Какая карточка рельса активна. */
    private int activeCard;
    /** Визуальный порядок ролей пересчитывается только при новом серверном снимке. */
    @Nullable
    private KitSnapshot roleOrderSnapshot;
    private List<KitSnapshot.RoleView> roleOrderCache = List.of();
    /** Прокрутка рельса в карточках; читать только через {@link #railScroll()}. */
    private int railScroll;
    /** Прокрутка ТТХ снаряжения на низком GUI scale, где все строки не помещаются сразу. */
    private int gearStatsScroll;
    /** Прокрутка списка типов боеприпаса: у ПТУР их больше, чем строк в карточке. */
    private int ammoScroll;
    /**
     * Роль, назначенная сервером на момент открытия экрана. Захватывается один раз в поле:
     * {@code init()} перезапускается при смене размера окна, и захват там принял бы за
     * назначенную роль черновика, из-за чего пометка расхождения исчезала бы после ресайза.
     * Снимок к этому моменту уже в {@link ClientKitState} — {@code ClientPacketHandlersImpl}
     * зовёт {@code update()} до конструктора экрана.
     */
    private final String assignedRole = ClientKitState.snapshot().roleId();
    /** Открыт ли список активной карточки оружия или снаряжения. */
    private boolean listOpen;
    /** Закрывающийся список ещё рисуется, но уже не перехватывает ввод. */
    private boolean listClosing;
    private long listClosedAt;
    private float listCloseFrom = 1f;
    /**
     * Открытые окна обвесов: слот TACZ → момент открытия. LinkedHashMap сохраняет
     * порядок: последнее окно рисуется и перехватывает клик последним.
     */
    private final Map<String, Long> attachmentPanels = new LinkedHashMap<>();
    /** Момент и начальная высота обратной анимации каждого закрывающегося окна. */
    private final Map<String, Long> attachmentPanelClosedAt = new HashMap<>();
    private final Map<String, Float> attachmentPanelCloseFrom = new HashMap<>();
    /** Независимая прокрутка каждого окна обвеса. */
    private final Map<String, Integer> attachmentPanelScroll = new HashMap<>();
    /** Готовые ItemStack мини-иконок: TACZ lookup/builder не должны выполняться каждый кадр. */
    private final Map<String, ItemStack> dropdownIconCache = new HashMap<>();
    /** Прокрутка основного списка карточки. */
    private int listScroll;

    /** Момент открытия экрана и момент раскрытия последнего списка — база всех анимаций. */
    private final long openedAt = Util.getMillis();
    private long listOpenedAt;
    /** Начата ли обратная анимация; реально Screen закроется по её завершении. */
    private boolean closing;
    private long closeStartedAt;
    /** Реальные миллисекунды прошлого кадра — от них считается плавность наведения. */
    private long lastFrame;
    private float frameDelta = 16f;
    /** Необрезанное время кадра: экспонента шкал безопасна даже после длинного лага. */
    private float statFrameDelta = 16f;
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
    /** Текущие сглаженные параметры камеры куклы. */
    private float dollZoom = 1f;
    private float dollFocusY = 0.9f;
    private float dollExtraYaw;
    /** Сглаженная геометрия отдельного оружейного viewport. */
    private float weaponViewportCenterY = Float.NaN;
    private float weaponViewportHeight;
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
    @Nullable private RecoilKey recoilKey;
    private float recoilValue;
    /** Текущее визуальное заполнение шкал; целевые числа сами обновляются без задержки. */
    private final Map<StatAnimationKey, Float> animatedStatFills = new HashMap<>();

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
     * Состав рельса кадра: два слота оружия, затем слоты снаряжения в порядке,
     * пришедшем от сервера (броня сверху вниз, дальше curios по алфавиту). Единственный
     * источник состава — им питаются и отрисовка, и хит-тест, и вся геометрия рельса.
     */
    private List<Card> cards() {
        List<Card> list = new ArrayList<>(2 + snapshot().gear().size());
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
     * Этот {@code null} — единственный гейт, отсекающий пути обвесов от снаряжения: без него
     * активный слот снаряжения выдавал бы себя за основной ствол и клик по строке обвеса
     * менял бы обвесы основного, пока открыто снаряжение.
     */
    @Nullable
    private String activeWeaponSlot() {
        Card card = card(activeCard());
        return switch (card.kind()) {
            case WEAPON -> card.slot();
            case GEAR -> null;
        };
    }

    /** Пул снаряжения слота; неизвестный слот — пустой список. */
    private List<KitSnapshot.GearView> gearPool(String slot) {
        return snapshot().gear().getOrDefault(slot, List.of());
    }

    /** Необязательные слоты имеют нулевую строку «Без предмета»; обязательные начинаются с пула. */
    private static int gearIndexOffset(String slot) {
        return KitGearRules.requiresSelection(slot) ? 0 : 1;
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

    /** Запись снаряжения из черновика; null возможен только у необязательного слота. */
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

    /**
     * Виден ли сейчас предмет вместо куклы из-за раскрытого списка. Карточка гранаты/предмета
     * специалиста держит предмет и без списка —
     * это решается в {@code render} по самому предпросмотру, а не здесь.
     */
    private boolean showingItem() {
        return listOpen || listClosing || !attachmentPanels.isEmpty();
    }

    private void closeLists() {
        closeMainList();
        for (String slot : List.copyOf(attachmentPanels.keySet())) {
            closeAttachmentPanel(slot);
        }
        forgetRowHovers();
    }

    private void closeMainList() {
        if (!listOpen) return;
        listCloseFrom = listProgress();
        listOpen = false;
        listClosing = true;
        listClosedAt = Util.getMillis();
    }

    private void closeAttachmentPanel(String slot) {
        if (!attachmentPanels.containsKey(slot) || attachmentPanelClosedAt.containsKey(slot)) return;
        attachmentPanelCloseFrom.put(slot, attachmentPanelProgress(slot));
        attachmentPanelClosedAt.put(slot, Util.getMillis());
    }

    /** Мгновенный сброс нужен только при переходе на другую карточку с другим набором данных. */
    private void discardAttachmentPanels() {
        attachmentPanels.clear();
        attachmentPanelScroll.clear();
        attachmentPanelClosedAt.clear();
        attachmentPanelCloseFrom.clear();
    }

    private void openList() {
        listClosing = false;
        listOpenedAt = Util.getMillis();
        listScroll = 0;
        forgetRowHovers();
    }

    /** Открывает/закрывает только один слот обвеса, не трогая остальные окна. */
    private void toggleAttachmentPanel(String slot) {
        if (attachmentPanels.containsKey(slot) && !attachmentPanelClosedAt.containsKey(slot)) {
            closeAttachmentPanel(slot);
            return;
        }
        attachmentPanelClosedAt.remove(slot);
        attachmentPanelCloseFrom.remove(slot);
        attachmentPanels.remove(slot);
        attachmentPanels.put(slot, Util.getMillis());
        attachmentPanelScroll.putIfAbsent(slot, 0);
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
        if (listClosing) {
            float closing = 1f - Mth.clamp((Util.getMillis() - listClosedAt) / LIST_MS, 0f, 1f);
            return listCloseFrom * closing;
        }
        return Mth.clamp((Util.getMillis() - listOpenedAt) / LIST_MS, 0f, 1f);
    }

    /** Каждое окно обвеса выезжает от своего момента открытия. */
    private float attachmentPanelProgress(String slot) {
        Long closed = attachmentPanelClosedAt.get(slot);
        if (closed != null) {
            float closing = 1f - Mth.clamp((Util.getMillis() - closed) / LIST_MS, 0f, 1f);
            return attachmentPanelCloseFrom.getOrDefault(slot, 1f) * closing;
        }
        Long opened = attachmentPanels.get(slot);
        return opened == null ? 0f : Mth.clamp((Util.getMillis() - opened) / LIST_MS, 0f, 1f);
    }

    /** Появление экрана целиком. */
    private float intro() {
        if (!closing) return progress(0f, INTRO_MS);
        return 1f - Mth.clamp((Util.getMillis() - closeStartedAt) / CLOSE_ANIMATION_MS, 0f, 1f);
    }

    private static float ease(float t) {
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    /** Смещение карточки рельса при въезде слева (0 — анимация закончилась). */
    private int railSlide(int index) {
        float value = closing ? intro() : progress(index * SLIDE_STEP_MS, SLIDE_MS);
        return -Math.round((1f - ease(value)) * SLIDE_DIST);
    }

    /** Смещение правой карточки при въезде справа. */
    private int rightSlide(int index) {
        float value = closing ? intro() : progress(index * SLIDE_STEP_MS, SLIDE_MS);
        return Math.round((1f - ease(value)) * SLIDE_DIST);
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
     * Масштаб куклы в пикселях на блок. Зажимается по обеим сторонам области, чтобы сам
     * силуэт оставался в центре; длинные модели оружия при этом не режутся её границами.
     */
    private int dollScale(Rect box) {
        float byHeight = box.h() * DOLL_FILL / DOLL_HEIGHT_BLOCKS;
        float byWidth = box.w() * DOLL_FILL / DOLL_WIDTH_BLOCKS;
        return Math.max(1, (int) Math.min(byHeight, byWidth));
    }

    /** Область куклы: под неё же рисуется предмет во время кроссфейда. */
    private Rect dollBox() {
        int y = contentY1() + 10;
        // Между предпросмотром и постоянной полосой классов остаются две
        // строки: название предмета и его подзаголовок. Панель не должна их закрывать.
        int bottom = Math.min(contentY2() - 36, roleGridFull().y() - 36);
        return new Rect(centerX1(), y, Math.max(40, centerX2() - centerX1()),
                Math.max(40, bottom - y));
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

    /** Сколько записей раскрывает карточка; оружейный слот без пула не притворяется кнопкой. */
    private int listSize(Card card) {
        return switch (card.kind()) {
            case WEAPON -> snapshot().pool(card.slot()).size();
            // Пустую строку добавляем только там, где сервер разрешает оставить слот пустым.
            case GEAR -> gearPool(card.slot()).size() + gearIndexOffset(card.slot());
        };
    }

    /** Сколько записей в списке активной карточки. */
    private int listSize() {
        return listSize(card(activeCard()));
    }

    private int listRows() {
        return Mth.clamp(listSize(), 0, MAX_ROWS);
    }

    /** Короткая правая метка «от такого-то ранга»; пусто означает отсутствие порога. */
    private String rankFrom(String requiredRank) {
        return requiredRank == null || requiredRank.isBlank() ? ""
                : Component.translatable("gui.pjmbasemod.kit.rank_from", requiredRank).getString();
    }

    /**
     * Правая подпись варианта. Минимальный ранг виден даже у уже доступной записи; если
     * запись закрыта по другой причине (например, по фракции), показываются обе причины.
     */
    private String availability(boolean locked, String lockReason, String requiredRank) {
        String rank = rankFrom(requiredRank);
        if (!locked || lockReason == null || lockReason.isBlank()
                || "gui.pjmbasemod.kit.lock.rank".equals(lockReason)) {
            return rank;
        }
        String reason = Component.translatable(lockReason, requiredRank).getString();
        return rank.isBlank() ? reason : reason + " · " + rank;
    }

    /** Занятость либо причина блокировки роли — единое правило для замера и рендера. */
    private String roleRight(KitSnapshot.RoleView role) {
        if (role.locked() && !role.lockReason().isBlank()) {
            // requiredRank подставляется в %s ключа блокировки по званию; остальные ключи
            // аргумента не имеют и лишний просто игнорируют.
            return Component.translatable(role.lockReason(), role.requiredRank()).getString();
        }
        return role.limit() < 0
                ? role.taken() + " · " + Component.translatable("gui.pjmbasemod.kit.role.unlimited").getString()
                : role.taken() + "/" + role.limit();
    }

    /** Полная ширина текста строки без внешних полей окна. */
    private int rowContentWidth(String name, String right, int leftExtra) {
        int split = right == null || right.isBlank() ? 0 : 8 + font.width(right);
        return leftExtra + font.width(name) + split;
    }

    /** Ширина основного списка по самому широкому варианту, с разумным верхним пределом. */
    private int dropdownDesiredWidth(Card card) {
        int content = 0;
        switch (card.kind()) {
            case WEAPON -> {
                for (KitSnapshot.WeaponView view : snapshot().pool(card.slot())) {
                    content = Math.max(content, rowContentWidth(weaponName(view),
                            availability(view.locked(), view.lockReason(), view.requiredRank()),
                            DROPDOWN_ICON_EXTRA));
                }
            }
            case GEAR -> {
                content = rowContentWidth(
                        Component.translatable("gui.pjmbasemod.kit.no_item").getString(), "",
                        DROPDOWN_ICON_EXTRA);
                for (KitSnapshot.GearView view : gearPool(card.slot())) {
                    content = Math.max(content, rowContentWidth(gearName(view),
                            availability(view.locked(), view.lockReason(), view.requiredRank()),
                            DROPDOWN_ICON_EXTRA));
                }
            }
        }
        int scrollbar = listSize(card) > MAX_ROWS ? 4 : 0;
        return Mth.clamp(content + 14 + scrollbar, DROPDOWN_MIN_W, DROPDOWN_MAX_W);
    }

    /**
     * Выпадашка активной карточки — справа от неё, высота анимирована. Верх зажимается
     * с обеих сторон: при прокрутке рельса {@code card.y()} уезжает выше {@link #contentY1()},
     * и зажим только снизу выпустил бы список на верхнюю полосу.
     */
    private Rect dropdown() {
        Rect card = slotCard(activeCard());
        int x = card.x2() + 4;
        int available = Math.max(1, centerX2() - x);
        int w = Math.min(available, dropdownDesiredWidth(card(activeCard())));
        int full = Math.max(ROW_H, listRows() * ROW_H);
        int y = Mth.clamp(card.y(), contentY1(), Math.max(contentY1(), contentY2() - full));
        return new Rect(x, y, w, Math.max(1, Math.round(full * listProgress())));
    }

    /**
     * Полоса классов занимает нижнюю центральную область из референса. На нормальной ширине
     * все иконки идут одной строкой; на узком GUI переносятся, не залезая на боковые колонки.
     */
    private int roleGridColumns() {
        int roles = Math.max(1, roleViews().size());
        int available = Math.max(1, centerX2() - centerX1());
        int fit = Math.max(1, (available + ROLE_TILE_GAP)
                / (ROLE_TILE_MIN_SIZE + ROLE_TILE_GAP));
        return Math.min(roles, fit);
    }

    private int roleTileW() {
        int available = Math.max(1, centerX2() - centerX1());
        int columns = roleGridColumns();
        int fitted = (available - ROLE_TILE_GAP * (columns - 1)) / columns;
        return Mth.clamp(fitted, Math.min(ROLE_TILE_MIN_SIZE, available), ROLE_TILE_MAX_SIZE);
    }

    private int roleTileH() {
        return roleTileW();
    }

    /** Полные границы сетки без анимации — единый источник геометрии плиток. */
    private Rect roleGridFull() {
        int columns = roleGridColumns();
        int rows = Math.max(1, Mth.ceil(roleViews().size() / (float) columns));
        int w = roleTileW() * columns + ROLE_TILE_GAP * (columns - 1);
        int h = roleTileH() * rows + ROLE_TILE_GAP * (rows - 1);
        int x = centerX1() + Math.max(0, (centerX2() - centerX1() - w) / 2);
        int y = Math.max(contentY1(), contentY2() - h - 8);
        return new Rect(x, y, w, h);
    }

    private Rect roleTile(int index) {
        Rect grid = roleGridFull();
        int columns = roleGridColumns();
        int x = grid.x() + (index % columns) * (roleTileW() + ROLE_TILE_GAP);
        int y = grid.y() + (index / columns) * (roleTileH() + ROLE_TILE_GAP);
        return new Rect(x, y, roleTileW(), roleTileH());
    }

    /** Индекс постоянной плитки роли под курсором. */
    private int hoveredRole(double mx, double my) {
        if (!roleGridFull().contains(mx, my)) return -1;
        for (int i = 0; i < roleViews().size(); i++) {
            if (roleTile(i).contains(mx, my)) return i;
        }
        return -1;
    }

    /**
     * Серверный снимок хранит канонический набор, а экран задаёт только визуальный порядок.
     * Неизвестные будущие роли не теряются: после известных они остаются в серверном порядке.
     */
    private List<KitSnapshot.RoleView> roleViews() {
        KitSnapshot current = snapshot();
        if (current == roleOrderSnapshot) return roleOrderCache;
        List<KitSnapshot.RoleView> source = current.roles();
        List<KitSnapshot.RoleView> ordered = new ArrayList<>(source.size());
        for (CombatRole wanted : ROLE_SELECTOR_ORDER) {
            for (KitSnapshot.RoleView view : source) {
                if (CombatRole.byIdOrAlias(view.roleId()) == wanted) {
                    ordered.add(view);
                    break;
                }
            }
        }
        for (KitSnapshot.RoleView view : source) {
            if (!ordered.contains(view)) ordered.add(view);
        }
        roleOrderSnapshot = current;
        roleOrderCache = List.copyOf(ordered);
        return roleOrderCache;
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
     * строки режимов нет), поэтому считается оно тем же
     * {@link #stats(KitSnapshot.WeaponView, String)},
     * которым блок и рисуется — разъехаться отрисовке и хит-тесту здесь физически негде.
     *
     * <p>Хвост {@link #ATTACH_SECTION_H}: акцентная линия, заголовок, компактные кнопки
     * копирования и вставки сборки, затем 4 px до первой строки.</p>
     */
    private int attachRowsTop() {
        String slot = activeWeaponSlot();
        KitSnapshot.WeaponView view = slot == null ? null : selected(slot);
        int rows = view == null ? 0 : stats(view, slot).size();
        return STATS_TOP + rows * STAT_ROW_H + ATTACH_SECTION_H;
    }

    private Rect copyBuildButton() {
        Rect card = rightBottomCard();
        int innerW = card.w() - 16;
        int w = Math.max(1, (innerW - BUILD_BUTTON_GAP) / 2);
        return new Rect(card.x() + 8, card.y() + attachRowsTop() - BUILD_BUTTON_H - 4,
                w, BUILD_BUTTON_H);
    }

    private Rect pasteBuildButton() {
        Rect copy = copyBuildButton();
        return new Rect(copy.x2() + BUILD_BUTTON_GAP, copy.y(), copy.w(), copy.h());
    }

    /** На низкой высоте кнопки могут целиком уйти под scissor карточки — тогда не кликаем их. */
    private boolean buildButtonsVisible() {
        Rect card = rightBottomCard();
        Rect copy = copyBuildButton();
        Rect paste = pasteBuildButton();
        return copy.y() >= card.y() && copy.y2() <= card.y2()
                && paste.x() >= card.x() && paste.x2() <= card.x2();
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

    /**
     * Типы боеприпаса выбранного снаряжения активной карточки. Пустой список — белого
     * списка у записи нет, тип определяет само оружие, и выбирать игроку нечего: тогда
     * нижняя карточка показывает обычный блок ТТХ.
     */
    private List<KitSnapshot.AttachmentView> ammoOptions() {
        Card card = card(activeCard());
        if (card.kind() != CardKind.GEAR) return List.of();
        KitSnapshot.GearView view = selectedGear(card.slot());
        return view == null ? List.of() : view.ammoOptions();
    }

    private Rect ammoRow(int index) {
        Rect card = rightBottomCard();
        return new Rect(card.x() + 8, card.y() + AMMO_ROWS_TOP + index * ATTACH_ROW_H,
                card.w() - 16, ATTACH_ROW_H - 2);
    }

    /**
     * Сколько строк списка боеприпасов помещается в карточку — общий предел отрисовки и
     * хит-теста: иначе клик ниже карточки выбирал бы невидимую строку. Остаток даёт прокрутка.
     */
    private int visibleAmmoRows() {
        Rect card = rightBottomCard();
        int fits = Math.max(0, (card.y2() - card.y() - AMMO_ROWS_TOP) / ATTACH_ROW_H);
        return Math.min(ammoOptions().size(), fits);
    }

    private int maxAmmoScroll() {
        return Math.max(0, ammoOptions().size() - visibleAmmoRows());
    }

    /** Всего строк в списке обвесов: +1 на «без обвеса» — снять надетый прицел иначе нечем. */
    private int attachListSize(String attachmentSlot) {
        String slot = activeWeaponSlot();
        if (slot == null || attachmentSlot == null) return 0;
        KitSnapshot.WeaponView view = selected(slot);
        if (view == null) return 0;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentSlot);
        return list == null ? 0 : list.size() + 1;
    }

    private int attachListRows(String attachmentSlot) {
        return Math.min(MAX_ROWS, attachListSize(attachmentSlot));
    }

    /** Ширина списка конкретного слота обвеса по локализованным именам и меткам ранга. */
    private int attachDropdownDesiredWidth(String attachmentSlot) {
        int content = rowContentWidth(
                Component.translatable("gui.pjmbasemod.kit.no_attachment").getString(), "",
                DROPDOWN_ICON_EXTRA);
        String weaponSlot = activeWeaponSlot();
        KitSnapshot.WeaponView weapon = weaponSlot == null ? null : selected(weaponSlot);
        List<KitSnapshot.AttachmentView> list = weapon == null
                ? null : weapon.attachments().get(attachmentSlot);
        if (list != null) {
            for (KitSnapshot.AttachmentView attachment : list) {
                String name = attachment.displayName().isBlank()
                        ? TaczClientCompat.attachmentName(attachment.id()) : attachment.displayName();
                content = Math.max(content, rowContentWidth(name,
                        availability(attachment.locked(), attachment.lockReason(), attachment.requiredRank()),
                        DROPDOWN_ICON_EXTRA));
            }
        }
        int scrollbar = attachListSize(attachmentSlot) > MAX_ROWS ? 4 : 0;
        return Mth.clamp(content + 14 + scrollbar, ATTACH_DROPDOWN_MIN_W, ATTACH_DROPDOWN_MAX_W);
    }

    /**
     * Окна обвесов раскладываются справа налево в свободной центральной области.
     * При двух-трёх окнах каждое остаётся широким; на узком экране ширина уменьшается,
     * но все открытые окна остаются доступными и не накладываются на куклу.
     */
    private Rect attachDropdown(String attachmentSlot) {
        List<String> open = List.copyOf(attachmentPanels.keySet());
        int ordinal = Math.max(0, open.indexOf(attachmentSlot));
        int count = Math.max(1, open.size());
        int available = Math.max(1, rightX() - centerX1() - 6);
        int gap = 6;
        int perWindow = Math.max(1, (available - gap * (count - 1)) / count);
        // Одинаковая ширина не даёт соседним окнам «прыгать» при открытии ещё одного,
        // но берётся она по самому широкому из реально открытых списков.
        int desired = ATTACH_DROPDOWN_MIN_W;
        for (String openSlot : open) {
            desired = Math.max(desired, attachDropdownDesiredWidth(openSlot));
        }
        int w = Math.min(perWindow, Math.min(ATTACH_DROPDOWN_MAX_W, desired));
        int x = rightX() - 6 - w - ordinal * (w + gap);
        int index = Math.max(0, attachSlots().indexOf(attachmentSlot));
        int full = Math.max(ROW_H, attachListRows(attachmentSlot) * ROW_H);
        int y = Mth.clamp(attachRow(index).y(), contentY1(), Math.max(contentY1(), contentY2() - full));
        return new Rect(Math.max(centerX1(), x), y, w,
                Math.max(1, Math.round(full * attachmentPanelProgress(attachmentSlot))));
    }

    private Rect attachDropdownRow(String attachmentSlot, int index) {
        Rect d = attachDropdown(attachmentSlot);
        return new Rect(d.x(), d.y() + index * ROW_H, d.w(), ROW_H);
    }

    /**
     * Крупнейший свободный прямоугольник центра, не занятый открытыми выпадающими окнами.
     *
     * <p>Окна лежат выше по depth ({@code OVERLAY_RENDER_Z}) и всегда накрывают предпросмотр,
     * поэтому единственный способ его не потерять — увести оружие из-под них. Раньше здесь
     * искалась только свободная полоса <b>по вертикали</b>, а список выбора оружия занимает
     * как раз середину центра по высоте: полосы в {@link #WEAPON_VIEWPORT_MIN_H} не
     * оставалось, метод падал на всю область, и ствол оказывался ровно под открытым меню.
     * Теперь кандидатов четыре — полосы справа, слева, снизу и сверху от объединяющего
     * прямоугольника всех окон; берётся самая большая по площади.</p>
     */
    private Rect weaponPreviewTargetBox() {
        Rect base = dollBox();
        List<Rect> blockers = new ArrayList<>();
        if (listOpen || listClosing) blockers.add(dropdown());
        for (String slot : attachmentPanels.keySet()) blockers.add(attachDropdown(slot));
        if (blockers.isEmpty()) return base;

        // Ищем свободную полосу только по вертикали, ширина всегда полная. Уводить ствол
        // вбок нельзя: по ширине он и так занимает почти весь центр, и сдвиг вынес бы его
        // на карточки рельса либо на правую колонку.
        blockers.sort((left, right) -> Integer.compare(left.y(), right.y()));
        int cursor = base.y();
        int bestY = base.y();
        int bestH = 0;
        for (Rect blocker : blockers) {
            int start = Math.max(base.y(), blocker.y() - WEAPON_VIEWPORT_GAP);
            int end = Math.min(base.y2(), blocker.y2() + WEAPON_VIEWPORT_GAP);
            if (end <= base.y() || start >= base.y2()) continue;
            if (start > cursor && start - cursor > bestH) {
                bestY = cursor;
                bestH = start - cursor;
            }
            cursor = Math.max(cursor, end);
        }
        if (base.y2() - cursor > bestH) {
            bestY = cursor;
            bestH = base.y2() - cursor;
        }
        return bestH >= WEAPON_VIEWPORT_MIN_H
                ? new Rect(base.x(), bestY, base.w(), bestH) : base;
    }

    /** Переезд viewport сглажен отдельно от раскрытия окон, чтобы ствол не телепортировался. */
    private Rect weaponPreviewBox() {
        Rect base = dollBox();
        Rect target = weaponPreviewTargetBox();
        float targetCenter = (target.y() + target.y2()) / 2f;
        if (Float.isNaN(weaponViewportCenterY)) {
            weaponViewportCenterY = targetCenter;
            weaponViewportHeight = target.h();
        } else {
            float step = Mth.clamp(frameDelta / WEAPON_VIEWPORT_MS, 0f, 1f);
            weaponViewportCenterY = Mth.lerp(step, weaponViewportCenterY, targetCenter);
            weaponViewportHeight = Mth.lerp(step, weaponViewportHeight, target.h());
        }
        int h = Mth.clamp(Math.round(weaponViewportHeight), 1, base.h());
        int y = Mth.clamp(Math.round(weaponViewportCenterY - h / 2f), base.y(), base.y2() - h);
        return new Rect(base.x(), y, base.w(), h);
    }

    /**
     * Есть ли что применять — иначе «Экипировать» неактивна (и рисуется, и кликается).
     * Смотрим на кит, а не на выбор: «Без предмета» в единственном слоте снаряжения — законное
     * состояние, и по выбору кнопка бы погасла, заперев игрока (снять шлем и получить
     * фиксированную часть кита стало бы нечем). Пустой кит сервер и так не выдаёт.
     */
    private boolean canApply() {
        return roleChanged() || !snapshot().primary().isEmpty() || !snapshot().sidearm().isEmpty()
                || !snapshot().gear().isEmpty() || snapshot().hasFixed();
    }

    // -------------------------------------------------------------------------
    // Рендер
    // -------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        // Реальная длительность кадра: анимации наведения и кроссфейда не зависят от FPS.
        long elapsed = lastFrame == 0L ? 16L : Math.max(0L, now - lastFrame);
        statFrameDelta = elapsed;
        // Остальные линейные анимации зажимаются: в отличие от экспоненты они могут перескочить цель.
        frameDelta = Mth.clamp(elapsed, 0L, 100L);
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
        // Гранату и предмет специалиста кукла не носит (см. rendersOnDoll), а в руке у неё
        // основной ствол — при закрытом списке выбранное в этих слотах не было видно вовсе.
        // Поэтому их карточка держит предмет по центру постоянно: тот же 3D-рендер модели с
        // вращением мышью, что и у ствола, а не только на время раскрытого списка.
        boolean itemCard = showingItem()
                || (activeKind() == CardKind.GEAR && shown != null && !shown.equipment());
        float target = itemCard && shown != null && !shown.stack().isEmpty() ? 1f : 0f;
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

        // Одного порядка вызовов недостаточно: entity/item renderer уже записал depth на z=150.
        // Поднимаем все выезжающие окна над 3D, чтобы кукла и ствол не пробивали их.
        PoseStack overlayPose = g.pose();
        overlayPose.pushPose();
        overlayPose.translate(0f, 0f, OVERLAY_RENDER_Z);
        if (listOpen || listClosing) drawList(g, mouseX, mouseY);
        drawRoleSelector(g, mouseX, mouseY);
        float windowZ = 0f;
        for (String attachmentSlot : List.copyOf(attachmentPanels.keySet())) {
            windowZ += OVERLAY_WINDOW_Z_STEP;
            overlayPose.pushPose();
            overlayPose.translate(0f, 0f, windowZ);
            try {
                drawAttachList(g, attachmentSlot, mouseX, mouseY);
            } finally {
                overlayPose.popPose();
            }
        }
        overlayPose.popPose();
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
            boolean expandable = listSize(card) > 0;
            boolean opened = expandable && active && listOpen;
            int bg = active ? PjmGuiUtils.SCREEN_SELECT
                    : rowColor("card" + i, hovered, PjmGuiUtils.SCREEN_ROW);
            g.fill(r.x(), r.y(), r.x2(), r.y2(), bg);
            if (active) g.fill(r.x(), r.y(), r.x() + 2, r.y2(), PjmGuiUtils.ACCENT);

            // Иконка и обе строки центрируются по фактической высоте карточки: при её
            // сжатии литералы +10/+12/+28 вылезли бы за нижний край.
            int icon = cardIconSize();
            drawCardIcon(g, card, r.x() + 8, r.y() + (r.h() - icon) / 2, icon);

            int textX = r.x() + icon + 16;
            int indicatorW = expandable ? 16 : 0;
            int textW = r.w() - (icon + 22) - indicatorW;
            int mid = r.y() + r.h() / 2;

            if (expandable) {
                PjmGuiUtils.drawExpandArrow(g, r.x2() - 9, mid, 3, opened,
                        opened || hovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
            }

            g.drawString(font, PjmGuiUtils.ellipsize(font, cardLabel(card).toUpperCase(Locale.ROOT),
                    textW), textX, mid - LINE_H - 1, PjmGuiUtils.TEXT_LABEL, false);
            g.drawString(font, PjmGuiUtils.ellipsize(font, cardValue(card), textW), textX, mid + 1,
                    PjmGuiUtils.TEXT_PRIMARY, false);
        }

        // Скроллбар в зазоре между рельсом и центром (pad() >= 8, ширина полосы 3).
        if (cards.size() > visible) {
            PjmGuiUtils.drawScrollbar(g, railX() + railW() + 1, railTop(),
                    contentY2() - railTop(), cards.size(), visible, first);
        }
    }

    /** Подпись карточки: у оружия — ключ слота, у снаряжения — имя слота. */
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

    private static RoleIcon roleIcon(String file, int sourceSize) {
        return new RoleIcon(ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID,
                "textures/icon/" + file + ".png"), sourceSize);
    }

    /**
     * Рисует пиктограмму строго в её нативном размере, центрируя внутри отведённой области.
     * При GUI scale 2 исходные 16 px уже занимают 32 физических пикселя; дополнительное
     * растягивание делало линии грубыми, а уменьшение до 12 px съедало мелкие детали.
     */
    private boolean drawRoleIcon(GuiGraphics g, @Nullable CombatRole role,
                                 int x, int y, int boxSize) {
        RoleIcon icon = role == null ? null : ROLE_ICONS.get(role);
        if (icon == null) return false;
        int drawSize = Math.min(boxSize, icon.sourceSize());
        int drawX = x + (boxSize - drawSize) / 2;
        int drawY = y + (boxSize - drawSize) / 2;
        g.blit(icon.texture(), drawX, drawY, 0, 0, drawSize, drawSize,
                icon.sourceSize(), icon.sourceSize());
        return true;
    }

    /** Рамочная монограмма для старой роли, которой пользовательской иконки пока нет. */
    private void drawRoleFallback(GuiGraphics g, @Nullable CombatRole role,
                                  int x, int y, int boxSize) {
        int size = Math.min(16, boxSize);
        int left = x + (boxSize - size) / 2;
        int top = y + (boxSize - size) / 2;
        int color = role == null ? PjmGuiUtils.ACCENT : 0xFF000000 | role.color();
        int corner = Math.min(5, size / 3);
        // Четыре угловые скобы повторяют язык самих присланных пиктограмм.
        g.fill(left, top, left + corner, top + 1, color);
        g.fill(left, top, left + 1, top + corner, color);
        g.fill(left + size - corner, top, left + size, top + 1, color);
        g.fill(left + size - 1, top, left + size, top + corner, color);
        g.fill(left, top + size - 1, left + corner, top + size, color);
        g.fill(left, top + size - corner, left + 1, top + size, color);
        g.fill(left + size - corner, top + size - 1, left + size, top + size, color);
        g.fill(left + size - 1, top + size - corner, left + size, top + size, color);
        String mark = switch (role) {
            case SQUAD_LEADER -> "SL";
            case ASSAULT -> "A";
            case RECON -> "R";
            case SUPPORT -> "S";
            case MEDIC -> "+";
            case PILOT -> "P";
            case CREW -> "C";
            case ENGINEER -> "E";
            case null, default -> "?";
        };
        g.drawCenteredString(font, mark, left + size / 2, top + (size - LINE_H) / 2,
                PjmGuiUtils.TEXT_PRIMARY);
    }

    private void drawRoleEmblem(GuiGraphics g, @Nullable CombatRole role,
                                int x, int y, int boxSize) {
        if (!drawRoleIcon(g, role, x, y, boxSize)) {
            drawRoleFallback(g, role, x, y, boxSize);
        }
    }

    /** Иконка карточки: сам предмет оружейного или вещевого слота. */
    private void drawCardIcon(GuiGraphics g, Card card, int x, int y, int size) {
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
            case WEAPON -> {
                KitSnapshot.WeaponView view = selected(card.slot());
                yield view == null ? null : weaponName(view);
            }
            case GEAR -> {
                if (KitManager.CLASS_ITEM_SLOT.equals(card.slot()) && draft().specialistItems().size() > 1) {
                    yield Component.translatable("gui.pjmbasemod.kit.specialist_items_selected",
                            draft().specialistItems().size()).getString();
                }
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
        if (view == null) return ItemStack.EMPTY;
        Minecraft minecraft = Minecraft.getInstance();
        return KitManager.resolveItem(view.itemId(), 1, view.nbt(),
                minecraft.level == null ? null : minecraft.level.registryAccess());
    }

    private String gearName(KitSnapshot.GearView view) {
        if (!view.displayName().isBlank()) return view.displayName();
        ItemStack stack = cachedGearDropdownIcon(view);
        return stack.isEmpty() ? view.itemId() : stack.getHoverName().getString();
    }

    private static String itemName(String itemId) {
        ItemStack stack = KitManager.resolveItem(itemId, 1);
        return stack.isEmpty() ? itemId : stack.getHoverName().getString();
    }

    // -------------------------------------------------------------------------
    // Центр — кукла и предмет с кроссфейдом
    // -------------------------------------------------------------------------

    private void drawCenter(GuiGraphics g, @Nullable Preview shown) {
        Rect box = dollBox();
        float alpha = intro();
        boolean equipment = shown != null && shown.equipment();

        // Кукла уступает место предмету не затуханием, а сменой на середине кроссфейда:
        // затухать ей нечем. Тело игрока рисуется типом entity_translucent (альфа работает),
        // а снаряжение Curios — armor_cutout_no_cull без блендинга, и на полупрозрачной кукле
        // оно оставалось сплошным, «просвечивая сквозь персонажа» (см. KitDollRenderer.forceOpaque).
        // Снаряжение не подменяем item-иконкой: оно показывается на кукле, чтобы
        // WarBorn/GeckoLib вызвал свой родной 3D armor renderer.
        if ((itemFade < 0.5f || equipment) && minecraft != null && minecraft.player != null) {
            drawDoll(g, box, minecraft.player, equipment ? shown : null);
        }

        if (!equipment && itemFade > 0.01f && shown != null && !shown.stack().isEmpty()) {
            g.setColor(1f, 1f, 1f, itemFade * alpha);
            drawItemPreview(g, weaponPreviewBox(), shown.stack());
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
        // Размер модели считается от ВСЕЙ центральной области, а не от свободного
        // прямоугольника: раскрытие окна передвигает ствол, но не должно его уменьшать.
        Rect scaleReference = dollBox();
        // Скиссор по центральной области — жёсткая гарантия, что ствол не окажется на
        // карточках рельса слева и на колонке обвесов справа. Масштаб подобран так, что в
        // базовом ракурсе модель влезает целиком и обрезка не срабатывает вовсе; она нужна
        // только на поворотах, где длина ствола ложится по диагонали.
        g.enableScissor(scaleReference.x(), scaleReference.y(),
                scaleReference.x2(), scaleReference.y2());
        try {
            float centerX = (box.x() + box.x2()) / 2f;
            float centerY = (box.y() + box.y2()) / 2f;
            if (TaczClientCompat.renderGun(g, stack, centerX, centerY,
                    scaleReference.w(), scaleReference.h(), previewYaw, previewPitch)) {
                return;
            }
            // Взрывчатка WarBorn: её GUI-перспектива — плоский спрайт, объёмную модель
            // отдаёт только не-GUI контекст (см. WarbornExplosivesCompat.renderModel).
            if (WarbornExplosivesCompat.renderModel(g, stack, centerX, centerY,
                    scaleReference.w(), scaleReference.h(), previewYaw, previewPitch)) {
                return;
            }
            PoseStack pose = g.pose();
            pose.pushPose();
            pose.translate((box.x() + box.x2()) / 2f, (box.y() + box.y2()) / 2f, ITEM_RENDER_Z);
            // Предмет вписывается в область — на узком центре 6× вылезал бы за края.
            float itemScale = Mth.clamp(Math.min(scaleReference.w(), scaleReference.h()) / 24f, 2f, 6f);
            pose.scale(itemScale, itemScale, 1f);
            // Наклон снаружи поворота: получается обычный «поворотный стол», а не кувыркание.
            pose.mulPose(Axis.XP.rotationDegrees(previewPitch));
            pose.mulPose(Axis.YP.rotationDegrees(previewYaw));
            pose.translate(0f, 0f, -ITEM_RENDER_Z);
            g.renderItem(stack, -8, -8);
            pose.popPose();
        } finally {
            g.disableScissor();
        }
    }

    /**
     * Кукла в статичной позе с надетым выбором черновика.
     *
     * <p>Сущность рисует отдельный {@link KitDollRenderer}: он не следует за курсором,
     * изолирует depth сторонних TACZ/GeckoLib-слоёв и после прохода полностью восстанавливает
     * состояние рендера. Здесь углы фиксированы, {@code xRot} = 0, наклона нет вовсе.</p>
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
        DollCamera targetCamera = dollCamera(override, player);
        float cameraStep = Mth.clamp(frameDelta / DOLL_CAMERA_MS, 0f, 1f);
        dollZoom = Mth.lerp(cameraStep, dollZoom, targetCamera.zoom());
        dollFocusY = Mth.lerp(cameraStep, dollFocusY, targetCamera.focusY());
        dollExtraYaw += Mth.wrapDegrees(targetCamera.yaw() - dollExtraYaw) * cameraStep;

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
        // В режиме просмотра снаряжения родные Curios/GeckoLib-layer'ы могут быть шире
        // силуэта игрока, поэтому держим их внутри центральной рамки. У обычной куклы
        // горизонталь остаётся свободной: длинный TACZ в руках не должен обрезаться.
        boolean clipEquipment = override != null && override.equipment();
        g.enableScissor(clipEquipment ? box.x() : 0, box.y(),
                clipEquipment ? box.x2() : width, box.y2());
        try {
            if (saved != null) {
                equipPreview(player, override);
                curios = CuriosPreviewCompat.begin(player, previewCurios(override));
            }
            // На снаряжении drag вращает всю куклу; у ствола тот же угол
            // применяется непосредственно к item-модели в drawItemPreview.
            float previewBodyYaw = 180f + DOLL_YAW + dollExtraYaw
                    + (override == null ? 0f : previewYaw);
            player.yBodyRot = previewBodyYaw;
            player.setYRot(previewBodyYaw);
            player.setXRot(0f);
            player.yHeadRot = player.getYRot();
            player.yHeadRotO = player.getYRot();
            // Масштаб делится на getScale() ровно как в ванили: размер в пикселях не должен
            // зависеть от атрибута масштаба сущности.
            float entityScale = player.getScale();
            float focus = Mth.clamp(dollFocusY, 0f, player.getBbHeight());
            float visibleScale = dollScale(box) * dollZoom;
            KitDollRenderer.render(g, player,
                    (box.x() + box.x2()) / 2f, (box.y() + box.y2()) / 2f,
                    visibleScale / entityScale, focus);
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
     * Ракурс на выбранную часть экипировки. Высота задаётся в координатах модели игрока:
     * 0 — подошвы, {@code getBbHeight()} — макушка. Для спинных Curios кукла разворачивается
     * спиной, остальные слоты остаются в выразительном ракурсе три четверти.
     */
    private static DollCamera dollCamera(@Nullable Preview override, LocalPlayer player) {
        float center = player.getBbHeight() / 2f;
        if (override == null || override.gearSlot() == null) {
            return new DollCamera(1f, center, 0f);
        }
        return switch (override.gearSlot()) {
            case "helmet" -> new DollCamera(1.55f, 1.53f, 6f);
            case "chest" -> new DollCamera(1.38f, 1.08f, -5f);
            case "legs" -> new DollCamera(1.34f, 0.62f, 7f);
            case "boots" -> new DollCamera(1.48f, 0.22f, 10f);
            case "curio:back" -> new DollCamera(1.32f, 1.08f, 145f);
            default -> override.gearSlot().startsWith(KitManager.CURIO_PREFIX)
                    ? new DollCamera(1.34f, 1.05f, 28f)
                    : new DollCamera(1f, center, 0f);
        };
    }

    /**
     * Надевает на живого игрока выбор черновика — ровно на один вызов рендера, с возвратом
     * через {@link #restoreEquipment}. Пишем прямо в списки клиентского инвентаря, а не через
     * {@code setItemSlot}: тот дёргает хуки смены экипировки, а нам нужна чистая подмена
     * ссылок на один кадр. На сервер это не уходит — инвентарь клиента authoritative-копией
     * не является, сервер его перезаписывает своим содержимым.
     *
     * <p>При просмотре другого класса все четыре ванильных бронеслота сначала входят в план
     * как пустые, затем выбранные предметы снимка заменяют их. Поэтому класс без
     * {@code helmet} снимает шлем предыдущего класса. У уже назначенного класса подменяются
     * только выбираемые слоты: его фиксированная броня не входит в снимок {@code gear} и
     * продолжает браться с живого игрока.</p>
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

        Map<String, ItemStack> selectedArmor = new LinkedHashMap<>();
        for (String slot : snapshot().gear().keySet()) {
            EquipmentSlot armorSlot = KitManager.armorSlot(slot);
            if (armorSlot == null) continue;   // curios ванильный рендер игрока и так не рисует
            ItemStack stack = override != null && slot.equals(override.gearSlot())
                    ? override.stack() : gearStack(selectedGear(slot));
            selectedArmor.put(slot, stack);
        }
        for (Map.Entry<String, ItemStack> entry
                : KitPreviewEquipment.armor(
                        roleChanged(), KitManager.ARMOR_ORDER,
                        selectedArmor, ItemStack.EMPTY).entrySet()) {
            EquipmentSlot armorSlot = KitManager.armorSlot(entry.getKey());
            if (armorSlot != null) armor.set(armorSlot.getIndex(), entry.getValue());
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
            int offset = gearIndexOffset(card.slot());
            int row = hoveredRow(mouseX, mouseY);
            if (row >= 0) {
                int index = listScroll + row;
                // Нулевая пустая строка есть только у необязательного слота.
                if (offset == 1 && index == 0) return null;
                int item = index - offset;
                if (item >= 0 && item < pool.size()) return gearPreview(pool.get(item));
            }
            KitSnapshot.GearView chosen = selectedGear(card.slot());
            return chosen == null ? null : gearPreview(chosen);
        }

        String slot = activeWeaponSlot();
        if (slot == null) return null;
        KitSnapshot.WeaponView view = null;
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

    private Preview gearPreview(KitSnapshot.GearView view) {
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

    /** Конвертирует Map<String, List<AttachmentView>> в Map<String, String> (attachmentId). */
    private static java.util.Map<String, String> flattenAttachments(java.util.Map<String, java.util.List<KitSnapshot.AttachmentView>> attachments) {
        if (attachments == null || attachments.isEmpty()) return java.util.Map.of();
        java.util.Map<String, String> result = new java.util.LinkedHashMap<>();
        for (var entry : attachments.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                result.put(entry.getKey(), entry.getValue().get(0).id());
            }
        }
        return result;
    }

    private String weaponName(KitSnapshot.WeaponView view) {
        if (!view.displayName().isBlank()) return view.displayName();
        ItemStack stack = cachedWeaponDropdownIcon(view);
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
            drawGearColumn(g, active.slot(), top, card, mouseX, mouseY);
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

        // Верхняя карточка: настоящая TACZ-модель текущей сборки в фиксированном боковом
        // ракурсе. GUI-иконка ганпака была маленькой диагональной картинкой и не показывала
        // установленные обвесы. Нулевая внешняя yaw оставляет профиль, заданный TACZ для
        // ItemDisplayContext.FIXED; пользовательское вращение центрального превью сюда не
        // протекает, поэтому карточка всегда остаётся читаемой.
        int modelTop = top.y() + 4;
        int modelBottom = top.y2() - 28;
        int modelHeight = Math.max(0, modelBottom - modelTop);
        ItemStack icon = stackOf(view, slot);
        boolean renderedGun = false;
        if (!icon.isEmpty() && modelHeight > 0) {
            // Виртуальная область 2.8:1 увеличивает боковой профиль примерно на 40%
            // относительно прежнего 2:1, но scissor по-прежнему удерживает его в карточке.
            // Длинный ствол не залезает на название и патроны, хотя сама модель получает
            // почти всю ширину колонки.
            g.enableScissor(top.x() + 4, modelTop, top.x2() - 4, modelBottom);
            try {
                renderedGun = TaczClientCompat.renderGun(g, icon,
                        top.x() + top.w() / 2f, modelTop + modelHeight / 2f,
                        Math.min(top.w() - 8f, modelHeight * 2.8f), modelHeight, 0f, 0f);
            } finally {
                g.disableScissor();
            }
        }
        // Без TACZ/мира сохраняем ванильный fallback вместо пустой карточки.
        if (!renderedGun && !icon.isEmpty() && modelHeight > 0) {
            int iconSize = Math.min(32, modelHeight);
            PoseStack pose = g.pose();
            pose.pushPose();
            pose.translate(top.x() + top.w() / 2f - iconSize / 2f,
                    modelTop + (modelHeight - iconSize) / 2f, 0f);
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
                TaczCompat.magazineSizeWithAttachments(view.gunId(), flattenAttachments(view.attachments()))).getString();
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
        List<Stat> stats = stats(view, slot);
        for (int i = 0; i < stats.size(); i++) {
            drawStat(g, sx, card.y() + STATS_TOP + i * STAT_ROW_H, sw, stats.get(i));
        }
        // Вся секция отсчитывается назад от attachRowsTop(): блок ТТХ, кнопки и хит-тест
        // не разъедутся при изменении количества строк характеристик.
        int rowsTop = card.y() + attachRowsTop();
        PjmGuiUtils.drawAccentLine(g, sx, rowsTop - 34, sw);
        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.attachments").getString()
                .toUpperCase(Locale.ROOT), sx, rowsTop - 30, PjmGuiUtils.TEXT_LABEL, false);

        if (buildButtonsVisible()) {
            drawBuildButton(g, copyBuildButton(), mouseX, mouseY,
                    "gui.pjmbasemod.kit.build.copy", "buildCopy");
            drawBuildButton(g, pasteBuildButton(), mouseX, mouseY,
                    "gui.pjmbasemod.kit.build.paste", "buildPaste");
        }

        List<String> slots = attachSlots();
        for (int i = 0; i < visibleAttachRows(); i++) {
            String attachSlot = slots.get(i);
            Rect row = attachRow(i);
            boolean hovered = row.contains(mouseX, mouseY);
            boolean opened = attachmentPanels.containsKey(attachSlot)
                    && !attachmentPanelClosedAt.containsKey(attachSlot);
            g.fill(row.x(), row.y(), row.x2(), row.y2(),
                    opened ? PjmGuiUtils.SCREEN_SELECT
                            : rowColor("attach" + attachSlot, hovered, PjmGuiUtils.SCREEN_ROW_LOCKED));
            g.drawString(font, Component.translatable("gui.pjmbasemod.kit.attach." + attachSlot).getString(),
                    row.x() + 4, row.y() + 3, PjmGuiUtils.TEXT_DIM, false);
            String chosen = draft().attachments(slot).get(attachSlot);
            String value = chosen == null ? "—" : attachmentName(view, attachSlot, chosen);
            g.drawString(font, PjmGuiUtils.ellipsize(font, value, row.w() / 2 - 20),
                    row.x() + row.w() / 2, row.y() + 3, PjmGuiUtils.TEXT_PRIMARY, false);
            PjmGuiUtils.drawExpandArrow(g, row.x2() - 9, row.y() + 3 + LINE_H / 2, 3, opened,
                    opened || hovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
        }
        g.disableScissor();
    }

    private void drawBuildButton(GuiGraphics g, Rect button, int mouseX, int mouseY,
                                 String translationKey, String hoverKey) {
        boolean hovered = button.contains(mouseX, mouseY);
        g.fill(button.x(), button.y(), button.x2(), button.y2(),
                rowColor(hoverKey, hovered, PjmGuiUtils.SCREEN_ROW_LOCKED));
        String label = Component.translatable(translationKey).getString();
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, label, button.w() - 6),
                button.x() + button.w() / 2, button.y() + (button.h() - LINE_H) / 2,
                hovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
    }

    /**
     * Правая колонка слота снаряжения: предмет и его описание. Обвесов у снаряжения нет, зато
     * у оружия специалиста бывает белый список типов боеприпаса — он и занимает нижнюю
     * карточку вместо блока ТТХ (у ствола SBW ванильных характеристик брони всё равно нет).
     */
    private void drawGearColumn(GuiGraphics g, String slot, Rect top, Rect card,
                                int mouseX, int mouseY) {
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
        // При выборе типа боеприпаса подпись показывает выбранный, а не тот, что стоит у ствола.
        String chosenAmmo = draft().ammoId(slot);
        String ammoItemId = view.ammoOptions().isEmpty() || chosenAmmo.isBlank()
                ? view.ammoItemId() : chosenAmmo;
        String subtitle = ammoItemId.isBlank()
                ? gearSlotLabel(slot)
                : Component.translatable("gui.pjmbasemod.kit.ammo_line",
                        itemName(ammoItemId), view.ammoCount()).getString();
        g.drawCenteredString(font, PjmGuiUtils.ellipsize(font, subtitle, top.w() - 12),
                cx, top.y2() - 12, PjmGuiUtils.TEXT_MUTED);

        if (card.h() <= 0) return;
        if (!view.ammoOptions().isEmpty()) {
            drawAmmoRows(g, slot, view, card, mouseX, mouseY);
            return;
        }
        g.enableScissor(card.x(), card.y(), card.x2(), card.y2());
        int sx = card.x() + 8;
        int sw = card.w() - 16;
        List<Stat> stats = gearStatRows(view);
        if (stats.isEmpty()) {
            g.drawString(font, PjmGuiUtils.ellipsize(font, shortId(view.itemId()), sw),
                    sx, card.y() + 8, PjmGuiUtils.TEXT_DIM, false);
            if (view.locked() && !view.lockReason().isBlank()) {
                String reason = Component.translatable(view.lockReason(), view.requiredRank()).getString();
                g.drawString(font, PjmGuiUtils.ellipsize(font, reason, sw),
                        sx, card.y() + 22, PjmGuiUtils.TEXT_MUTED, false);
            }
            g.disableScissor();
            return;
        }
        // Заголовок здесь намеренно не занимает отдельную строку: на минимальном GUI scale
        // карточка высотой 40 px, и 23 px заголовка скрыли бы вообще все характеристики.
        int statsTop = card.y() + 4;
        int reservedBottom = view.locked() && !view.lockReason().isBlank() ? 18 : 4;
        int visibleStats = Math.min(stats.size(), Math.max(0,
                (card.y2() - reservedBottom - statsTop) / STAT_ROW_H));
        int maxScroll = Math.max(0, stats.size() - visibleStats);
        gearStatsScroll = Mth.clamp(gearStatsScroll, 0, maxScroll);
        int statWidth = maxScroll > 0 ? sw - 5 : sw;
        for (int i = 0; i < visibleStats; i++) {
            drawStat(g, sx, statsTop + i * STAT_ROW_H, statWidth, stats.get(gearStatsScroll + i));
        }
        if (maxScroll > 0 && visibleStats > 0) {
            int trackY = statsTop - 2;
            int trackH = visibleStats * STAT_ROW_H;
            int thumbH = Math.max(6, Math.round(trackH * visibleStats / (float) stats.size()));
            int thumbTravel = trackH - thumbH;
            int thumbY = trackY + Math.round(thumbTravel * gearStatsScroll / (float) maxScroll);
            g.fill(card.x2() - 3, trackY, card.x2() - 1, trackY + trackH, PjmGuiUtils.SCREEN_ROW_LOCKED);
            g.fill(card.x2() - 3, thumbY, card.x2() - 1, thumbY + thumbH, PjmGuiUtils.ACCENT);
        }
        if (view.locked() && !view.lockReason().isBlank()) {
            String reason = Component.translatable(view.lockReason(), view.requiredRank()).getString();
            g.drawString(font, PjmGuiUtils.ellipsize(font, reason, sw),
                    sx, card.y2() - 14, PjmGuiUtils.TEXT_MUTED, false);
        }
        g.disableScissor();
    }

    /**
     * Список типов боеприпаса: строка на тип, выбранный отмечен акцентной полосой, недоступный
     * по званию — приглушён и с порогом справа. Строк бывает больше, чем влезает в карточку,
     * поэтому список прокручивается колесом, а видимый диапазон один и для отрисовки, и для клика.
     */
    private void drawAmmoRows(GuiGraphics g, String slot, KitSnapshot.GearView view,
                             Rect card, int mouseX, int mouseY) {
        g.enableScissor(card.x(), card.y(), card.x2(), card.y2());
        int sx = card.x() + 8;
        int sw = card.w() - 16;
        PjmGuiUtils.drawAccentLine(g, sx, card.y() + 4, sw);
        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.ammo_type").getString()
                .toUpperCase(Locale.ROOT), sx, card.y() + 8, PjmGuiUtils.TEXT_LABEL, false);

        List<KitSnapshot.AttachmentView> options = view.ammoOptions();
        int visible = visibleAmmoRows();
        ammoScroll = Mth.clamp(ammoScroll, 0, maxAmmoScroll());
        String chosen = draft().ammoId(slot);
        for (int i = 0; i < visible; i++) {
            KitSnapshot.AttachmentView option = options.get(ammoScroll + i);
            Rect row = ammoRow(i);
            boolean hovered = row.contains(mouseX, mouseY);
            boolean active = option.id().equals(chosen);
            g.fill(row.x(), row.y(), row.x2(), row.y2(), active ? PjmGuiUtils.SCREEN_SELECT
                    : rowColor("ammo" + option.id(), hovered, PjmGuiUtils.SCREEN_ROW_LOCKED));
            if (active) g.fill(row.x(), row.y(), row.x() + 2, row.y2(), PjmGuiUtils.ACCENT);

            String right = availability(option.locked(), option.lockReason(), option.requiredRank());
            int rightWidth = right.isBlank() ? 0 : font.width(right) + 6;
            String name = option.displayName().isBlank() ? itemName(option.id()) : option.displayName();
            g.drawString(font, PjmGuiUtils.ellipsize(font, name, row.w() - 12 - rightWidth),
                    row.x() + 6, row.y() + 3,
                    option.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY, false);
            if (rightWidth > 0) {
                g.drawString(font, right, row.x2() - rightWidth + 2, row.y() + 3,
                        option.locked() ? PjmGuiUtils.TEXT_GOLD : PjmGuiUtils.TEXT_DIM, false);
            }
        }
        if (maxAmmoScroll() > 0 && visible > 0) {
            PjmGuiUtils.drawScrollbar(g, card.x2() - 4, card.y() + AMMO_ROWS_TOP,
                    visible * ATTACH_ROW_H, options.size(), visible, ammoScroll);
        }
        g.disableScissor();
    }

    /**
     * Полный блок ТТХ записи снаряжения: строка боезапаса/количества плюс характеристики
     * самого предмета. Единственный источник и для отрисовки, и для предела прокрутки —
     * иначе последняя строка оказывалась бы недостижимой ровно на эту одну.
     */
    private static List<Stat> gearStatRows(KitSnapshot.GearView view) {
        List<Stat> stats = new ArrayList<>();
        if (!view.ammoItemId().isBlank()) {
            stats.add(new Stat("ammo", Integer.toString(view.ammoCount()), -1f));
        } else if (view.ammoCount() > 1) {
            // Запись без боеприпаса выдаётся стаком (гранаты, аптечки) — сколько именно.
            stats.add(new Stat("count", Integer.toString(view.ammoCount()), -1f));
        }
        stats.addAll(gearStats(gearStack(view)));
        return stats;
    }

    /**
     * Характеристики обычной брони, баллистика брони WarBorn и параметры взрывчатки
     * WarBorn Explosives. Обе интеграции необязательные, поэтому отсутствие мода не ломает экран.
     */
    private static List<Stat> gearStats(ItemStack stack) {
        List<Stat> result = new ArrayList<>();
        List<Stat> grenade = grenadeStats(stack);
        if (!grenade.isEmpty()) return grenade;

        Map<String, Double> warborn = WarbornArmorCompat.armorStats(stack);
        addWarbornStat(result, warborn, ".protection_class", "protection_class", 6f, false, false);
        addWarbornStat(result, warborn, ".bullet_resistance", "bullet_resistance", 1f, true, false);
        addWarbornStat(result, warborn, ".blast_damage_multiplier", "blast_resistance", 1f, true, true);
        addWarbornStat(result, warborn, ".armor_movement_speed", "movement_speed", -1f, true, false);

        if (stack.getItem() instanceof ArmorItem armor) {
            result.add(new Stat("armor", number(armor.getDefense()), share(armor.getDefense(), 9f)));
            result.add(new Stat("toughness", number(armor.getToughness()), share(armor.getToughness(), 4.5f)));
            float knockback = armor.getMaterial().value().knockbackResistance();
            if (knockback > 0f) {
                result.add(new Stat("knockback_resistance", percent(knockback), share(knockback, 0.2f)));
            }
        }
        if (stack.isDamageableItem() && stack.getMaxDamage() > 0) {
            result.add(new Stat("durability", Integer.toString(stack.getMaxDamage()), -1f));
        }
        return result;
    }

    /**
     * ТТХ гранаты WarBorn Explosives. Порядок тот же, что у ствола: сначала что решает выбор
     * (тип взрывателя и запал), потом поражение — радиусы и осколки. Шкалы считаются от
     * максимума по всей взрывчатке мода, а не от константы: «6 м» само по себе игроку ничего
     * не говорит, а «6 из 10 по арсеналу» — говорит.
     */
    private static List<Stat> grenadeStats(ItemStack stack) {
        Map<String, Double> source = WarbornExplosivesCompat.grenadeStats(stack);
        if (source.isEmpty()) return List.of();

        List<Stat> result = new ArrayList<>(7);
        if (source.containsKey("grenade_type")) {
            // Дымовая шашка: осколков и радиусов у неё нет, показывать нечего кроме типа.
            result.add(new Stat("grenade_type",
                    Component.translatable("gui.pjmbasemod.kit.stat.grenade_type.smoke").getString(), -1f));
            return result;
        }
        Double impact = source.get("fuse_type");
        if (impact != null) {
            result.add(new Stat("fuse_type", Component.translatable(impact > 0d
                    ? "gui.pjmbasemod.kit.stat.fuse_type.impact"
                    : "gui.pjmbasemod.kit.stat.fuse_type.timer").getString(), -1f));
        }
        addGrenadeStat(result, source, "fuse", value ->
                Component.translatable("gui.pjmbasemod.kit.stat.seconds", number(value / 20f)).getString());
        addGrenadeStat(result, source, "blast_lethal", KitScreen::meters);
        addGrenadeStat(result, source, "blast_max", KitScreen::meters);
        addGrenadeStat(result, source, "shrapnel_count", value -> Integer.toString(Math.round(value)));
        addGrenadeStat(result, source, "shrapnel_damage", value -> number(value));
        addGrenadeStat(result, source, "shrapnel_range", KitScreen::meters);
        return result;
    }

    /** Строка ТТХ гранаты со шкалой от максимума по арсеналу; нулевое значение пропускается. */
    private static void addGrenadeStat(List<Stat> target, Map<String, Double> source, String key,
                                       java.util.function.Function<Float, String> format) {
        Double raw = source.get(key);
        if (raw == null || Math.abs(raw) < 1.0E-6d) return;
        float value = raw.floatValue();
        float max = (float) WarbornExplosivesCompat.maximum(key);
        target.add(new Stat(key, format.apply(value), max > 0f ? share(value, max) : -1f));
    }

    private static String meters(float value) {
        return Component.translatable("gui.pjmbasemod.kit.stat.meters", number(value)).getString();
    }

    private static void addWarbornStat(List<Stat> target, Map<String, Double> source, String idSuffix,
                                       String statKey, float max, boolean asPercent, boolean invert) {
        for (Map.Entry<String, Double> entry : source.entrySet()) {
            if (!entry.getKey().endsWith(idSuffix)) continue;
            float value = (float) (invert ? Math.max(0d, -entry.getValue()) : entry.getValue());
            if (Math.abs(value) < 1.0E-6f) return;
            String formatted = asPercent
                    ? ("movement_speed".equals(statKey) ? signedPercent(value) : percent(value))
                    : number(value);
            target.add(new Stat(statKey, formatted, max > 0f ? share(value, max) : -1f));
            return;
        }
    }

    private static String percent(double value) {
        return Math.round(value * 100d) + "%";
    }

    private static String signedPercent(double value) {
        long percent = Math.round(value * 100d);
        return (percent > 0 ? "+" : "") + percent + "%";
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
            int filled = Math.round(w * animatedStatFill(stat));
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
     * Экспоненциальное приближение не зависит от FPS и не перескакивает цель при длинном кадре.
     * Первый показ слота начинается с пустой шкалы, а последующие изменения плавно продолжаются
     * от уже нарисованного значения — в том числе при смене предмета или обвеса в реальном времени.
     */
    private float animatedStatFill(Stat stat) {
        Card active = card(activeCard());
        StatAnimationKey key = new StatAnimationKey(active.kind(), active.slot(), stat.key());
        float target = Mth.clamp(stat.fill(), 0f, 1f);
        float current = animatedStatFills.getOrDefault(key, 0f);
        float step = 1f - (float) Math.exp(-statFrameDelta / STAT_FILL_RESPONSE_MS);
        float animated = Mth.lerp(step, current, target);
        if (Math.abs(animated - target) < 0.001f) animated = target;
        animatedStatFills.put(key, animated);
        return animated;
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
    private List<Stat> stats(KitSnapshot.WeaponView view, String slot) {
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

        // stackOf собирает оружие из текущего ClientKitState.draft: после клика по обвесу
        // следующий же кадр получает итоговую отдачу из модификаторов самого TACZ.
        float recoil = configuredRecoil(view, slot);
        list.add(new Stat("recoil", number(recoil), share(recoil, max.recoil())));

        float spread = TaczCompat.spread(gunId);
        list.add(new Stat("spread", number(spread), share(spread, max.spread())));

        list.add(new Stat("magazines", String.valueOf(view.magazines()), -1f));

        List<String> modes = TaczCompat.fireModes(gunId);
        if (!modes.isEmpty()) list.add(new Stat("firemode", String.join("/", modes), -1f));

        // Общий резерв секции (заголовок + кнопки) и всех строк слотов. Константа та же,
        // что в attachRowsTop: на малой высоте ТТХ не могут вытеснить кликабельный слот.
        int reserve = ATTACH_SECTION_H + attachSlots().size() * ATTACH_ROW_H;
        int fits = Math.max(0, (rightBottomCard().h() - STATS_TOP - reserve) / STAT_ROW_H);
        return fits >= list.size() ? list : list.subList(0, fits);
    }

    /** Один расчёт TACZ на неизменный черновик; новый обвес даёт новый ключ уже в следующем кадре. */
    private float configuredRecoil(KitSnapshot.WeaponView view, String slot) {
        RecoilKey current = new RecoilKey(view.gunId(), slot, Map.copyOf(draft().attachments(slot)));
        if (!current.equals(recoilKey)) {
            recoilKey = current;
            recoilValue = TaczCompat.recoil(stackOf(view, slot));
        }
        return recoilValue;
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
        // чем его отсутствие; выбранная плитка внизу и так показывает текущий черновик.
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
            case WEAPON -> drawWeaponRows(g, card.slot(), mouseX, mouseY);
            case GEAR -> drawGearRows(g, card.slot(), mouseX, mouseY);
        }
        g.disableScissor();

        int size = listSize();
        if (size > listRows()) {
            PjmGuiUtils.drawScrollbar(g, d.x2() - 4, d.y(), d.h(), size, listRows(), listScroll);
        }
    }

    /**
     * Две части строки не пересекаются даже при минимальной ширине: правая метка получает
     * не больше половины места, имя занимает остаток, обе стороны при необходимости
     * сокращаются многоточием.
     */
    private void drawDropdownText(GuiGraphics g, Rect row, String name, int nameColor,
                                  String right, int leftInset) {
        int available = Math.max(0, row.w() - leftInset - 6);
        String shownRight = right == null || right.isBlank() ? ""
                : fitDropdownText(right, available / 2);
        int rightWidth = font.width(shownRight);
        int nameWidth = Math.max(0, available - (shownRight.isBlank() ? 0 : rightWidth + 8));
        String shownName = fitDropdownText(name, nameWidth);
        if (!shownName.isBlank()) {
            g.drawString(font, shownName, row.x() + leftInset, row.y() + 5, nameColor, false);
        }
        if (!shownRight.isBlank()) {
            g.drawString(font, shownRight, row.x2() - 6 - rightWidth, row.y() + 5,
                    PjmGuiUtils.TEXT_MUTED, false);
        }
    }

    /** {@link PjmGuiUtils#ellipsize} возвращает «...» даже при ширине 0; здесь это не нужно. */
    private String fitDropdownText(String text, int maxWidth) {
        return maxWidth < font.width("...") ? "" : PjmGuiUtils.ellipsize(font, text, maxWidth);
    }

    /**
     * Мини-иконка реального предмета записи. Рендер идёт тем же ItemStack, который выдаст
     * сервер, поэтому сторонняя броня, TACZ-стволы и TACZ-обвесы используют собственные
     * модели/текстуры, а не вручную подобранные пиктограммы.
     */
    private void drawDropdownItemIcon(GuiGraphics g, Rect row, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(row.x() + 3f, row.y() + 2f, 0f);
        float scale = DROPDOWN_ICON_SIZE / 16f;
        pose.scale(scale, scale, 1f);
        g.renderItem(stack, 0, 0);
        pose.popPose();
    }

    private ItemStack cachedWeaponDropdownIcon(KitSnapshot.WeaponView view) {
        String key = "gun:" + view.gunId();
        ItemStack cached = dropdownIconCache.get(key);
        if (cached != null) return cached;
        ItemStack created = weaponStack(view);
        dropdownIconCache.put(key, created);
        return created;
    }

    private ItemStack cachedGearDropdownIcon(KitSnapshot.GearView view) {
        String key = "gear:" + view.itemId() + ':' + view.nbt();
        ItemStack cached = dropdownIconCache.get(key);
        if (cached != null) return cached;
        ItemStack created = gearStack(view);
        dropdownIconCache.put(key, created);
        return created;
    }

    private ItemStack cachedAttachmentDropdownIcon(KitSnapshot.AttachmentView attachment) {
        String key = "attachment:" + attachment.id();
        ItemStack cached = dropdownIconCache.get(key);
        if (cached != null) return cached;
        ResourceLocation id = ResourceLocation.tryParse(attachment.id());
        ItemStack created = id == null ? ItemStack.EMPTY : TaczCompat.createStack(id, 1);
        dropdownIconCache.put(key, created);
        return created;
    }

    private ItemStack cachedEmptyDropdownIcon() {
        ItemStack cached = dropdownIconCache.get("empty");
        if (cached != null) return cached;
        ItemStack created = new ItemStack(Items.BARRIER);
        dropdownIconCache.put("empty", created);
        return created;
    }

    /** Постоянная нижняя полоса выбора класса. */
    private void drawRoleSelector(GuiGraphics g, int mouseX, int mouseY) {
        Rect grid = roleGridFull();
        g.fill(grid.x(), grid.y(), grid.x2(), grid.y2(), PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, grid.x(), grid.y(), grid.w(), grid.h(), PjmGuiUtils.SCREEN_BORDER);
        drawRoleGrid(g, mouseX, mouseY);
        drawRoleTooltip(g, mouseX, mouseY);
    }

    private void drawRoleGrid(GuiGraphics g, int mouseX, int mouseY) {
        List<KitSnapshot.RoleView> roles = roleViews();
        for (int i = 0; i < roles.size(); i++) {
            KitSnapshot.RoleView role = roles.get(i);
            Rect tile = roleTile(i);
            boolean hovered = hoveredRole(mouseX, mouseY) == i;
            boolean current = role.roleId().equalsIgnoreCase(snapshot().roleId());

            int base = role.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (current ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW);
            g.fill(tile.x() + 1, tile.y() + 1, tile.x2() - 1, tile.y2() - 1,
                    role.locked() ? base : rowColor(ROW_KEY + "role:" + role.roleId(), hovered, base));
            if (current) g.fill(tile.x(), tile.y2() - 2, tile.x2(), tile.y2(), PjmGuiUtils.ACCENT);

            CombatRole enumRole = CombatRole.byIdOrAlias(role.roleId());
            int iconBox = Math.min(24, Math.max(12, tile.h() - LINE_H - 8));
            drawRoleEmblem(g, enumRole, tile.x() + (tile.w() - iconBox) / 2, tile.y() + 3, iconBox);
            String occupancy = role.locked() ? "×"
                    : (role.limit() < 0 ? "∞" : role.taken() + "/" + role.limit());
            g.drawCenteredString(font, occupancy, tile.x() + tile.w() / 2,
                    tile.y2() - LINE_H - 3,
                    role.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_DIM);
        }
    }

    /** Карточка описания поднимается над нижней полосой и не закрывает сами иконки. */
    private void drawRoleTooltip(GuiGraphics g, int mouseX, int mouseY) {
        int index = hoveredRole(mouseX, mouseY);
        List<KitSnapshot.RoleView> roles = roleViews();
        if (index < 0 || index >= roles.size()) return;
        KitSnapshot.RoleView role = roles.get(index);
        Rect grid = roleGridFull();
        Rect tile = roleTile(index);
        int available = Math.max(1, centerX2() - centerX1());
        int w = Math.min(260, available);
        int textW = Math.max(1, w - 10);
        Component description = Component.translatable(
                "gui.pjmbasemod.kit.role.description." + role.roleId());
        List<FormattedCharSequence> descriptionLines = font.split(description, textW);
        if (descriptionLines.isEmpty()) descriptionLines = List.of(description.getVisualOrderText());
        int h = 51 + Math.max(0, descriptionLines.size() - 1) * 10;
        int x = Mth.clamp(tile.x() + tile.w() / 2 - w / 2,
                centerX1(), Math.max(centerX1(), centerX2() - w));
        int y = Math.max(contentY1(), grid.y() - h - 6);
        g.fill(x, y, x + w, y + h, PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, x, y, w, h, PjmGuiUtils.SCREEN_BORDER);
        CombatRole enumRole = CombatRole.byIdOrAlias(role.roleId());
        drawRoleEmblem(g, enumRole, x + 5, y + 5, 16);
        String name = Component.translatable("role.pjmbasemod." + role.roleId()).getString();
        int color = role.locked() ? PjmGuiUtils.TEXT_MUTED
                : (enumRole == null ? PjmGuiUtils.TEXT_PRIMARY : 0xFF000000 | enumRole.color());
        g.drawString(font, PjmGuiUtils.ellipsize(font, name, w - 30), x + 25, y + 6, color, false);
        int descriptionY = y + 22;
        for (int i = 0; i < descriptionLines.size(); i++) {
            g.drawString(font, descriptionLines.get(i), x + 5, descriptionY + i * 10,
                    PjmGuiUtils.TEXT_DIM, false);
        }
        int statusY = descriptionY + descriptionLines.size() * 10 + 6;
        g.drawString(font, PjmGuiUtils.ellipsize(font, roleRight(role), textW), x + 5, statusY,
                role.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY, false);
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

            int color = view.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY;
            drawDropdownItemIcon(g, row, cachedWeaponDropdownIcon(view));
            drawDropdownText(g, row, weaponName(view), color,
                    availability(view.locked(), view.lockReason(), view.requiredRank()),
                    DROPDOWN_TEXT_WITH_ICON);
        }
    }

    /** Список снаряжения; строка «Без предмета» отсутствует у обязательных слотов. */
    private void drawGearRows(GuiGraphics g, String slot, int mouseX, int mouseY) {
        List<KitSnapshot.GearView> pool = gearPool(slot);
        boolean specialist = KitManager.CLASS_ITEM_SLOT.equals(slot);
        int offset = gearIndexOffset(slot);
        String currentId = draft().gearId(slot);
        for (int i = 0; i < listRows(); i++) {
            int index = listScroll + i;
            if (index >= listSize()) break;
            Rect row = dropdownRow(i);
            boolean hovered = row.contains(mouseX, mouseY);
            if (offset == 1 && index == 0) {
                g.fill(row.x() + 1, row.y() + 1, row.x2() - 1, row.y2() - 1,
                        rowColor(ROW_KEY + "gear:none", hovered,
                                (specialist ? draft().specialistItems().isEmpty() : currentId.isEmpty())
                                        ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW));
                drawDropdownItemIcon(g, row, cachedEmptyDropdownIcon());
                drawDropdownText(g, row,
                        Component.translatable("gui.pjmbasemod.kit.no_item").getString(),
                        PjmGuiUtils.TEXT_DIM, "", DROPDOWN_TEXT_WITH_ICON);
                continue;
            }
            KitSnapshot.GearView view = pool.get(index - offset);
            boolean selected = specialist ? draft().hasSpecialistItem(view.id()) : view.id().equals(currentId);
            int base = view.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (selected ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW);
            g.fill(row.x() + 1, row.y() + 1, row.x2() - 1, row.y2() - 1,
                    view.locked() ? base : rowColor(ROW_KEY + "gear:" + view.id(), hovered, base));

            drawDropdownItemIcon(g, row, cachedGearDropdownIcon(view));
            drawDropdownText(g, row, gearName(view),
                    view.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY,
                    availability(view.locked(), view.lockReason(), view.requiredRank()),
                    DROPDOWN_TEXT_WITH_ICON);
        }
    }

    private void drawAttachList(GuiGraphics g, String attachmentSlot, int mouseX, int mouseY) {
        String weaponSlot = activeWeaponSlot();
        if (weaponSlot == null) return;
        KitSnapshot.WeaponView view = selected(weaponSlot);
        if (view == null) return;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentSlot);
        if (list == null) return;

        Rect d = attachDropdown(attachmentSlot);
        g.fill(d.x(), d.y(), d.x2(), d.y2(), PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, d.x(), d.y(), d.w(), d.h(), PjmGuiUtils.SCREEN_BORDER);
        g.enableScissor(d.x(), d.y(), d.x2(), d.y2());

        int scroll = attachmentPanelScroll.getOrDefault(attachmentSlot, 0);
        String chosen = draft().attachments(weaponSlot).get(attachmentSlot);
        for (int i = 0; i < attachListRows(attachmentSlot); i++) {
            int index = scroll + i;
            if (index >= attachListSize(attachmentSlot)) break;
            Rect row = attachDropdownRow(attachmentSlot, i);
            boolean hovered = row.contains(mouseX, mouseY);
            if (index == 0) {
                g.fill(row.x() + 1, row.y() + 1, row.x2() - 1, row.y2() - 1,
                        rowColor(ROW_KEY + "att:" + attachmentSlot + ":none", hovered,
                                chosen == null ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW));
                drawDropdownItemIcon(g, row, cachedEmptyDropdownIcon());
                drawDropdownText(g, row,
                        Component.translatable("gui.pjmbasemod.kit.no_attachment").getString(),
                        PjmGuiUtils.TEXT_DIM, "", DROPDOWN_TEXT_WITH_ICON);
                continue;
            }
            KitSnapshot.AttachmentView attachment = list.get(index - 1);
            int base = attachment.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (attachment.id().equals(chosen) ? PjmGuiUtils.SCREEN_SELECT : PjmGuiUtils.SCREEN_ROW);
            g.fill(row.x() + 1, row.y() + 1, row.x2() - 1, row.y2() - 1,
                    attachment.locked() ? base : rowColor(
                            ROW_KEY + "att:" + attachmentSlot + ":" + attachment.id(), hovered, base));

            String name = attachment.displayName().isBlank()
                    ? TaczClientCompat.attachmentName(attachment.id()) : attachment.displayName();
            drawDropdownItemIcon(g, row, cachedAttachmentDropdownIcon(attachment));
            drawDropdownText(g, row, name,
                    attachment.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY,
                    availability(attachment.locked(), attachment.lockReason(), attachment.requiredRank()),
                    DROPDOWN_TEXT_WITH_ICON);
        }
        g.disableScissor();

        if (attachListSize(attachmentSlot) > attachListRows(attachmentSlot)) {
            PjmGuiUtils.drawScrollbar(g, d.x2() - 4, d.y(), d.h(),
                    attachListSize(attachmentSlot), attachListRows(attachmentSlot), scroll);
        }
    }

    // -------------------------------------------------------------------------
    // Ввод
    // -------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        if (closing) return true;

        // Окна рисуются в порядке открытия, поэтому клик проверяем в обратном:
        // последнее окно всегда верхнее, даже если на очень узком экране окна частично перекрылись.
        List<String> openPanels = attachmentPanels.keySet().stream()
                .filter(slot -> !attachmentPanelClosedAt.containsKey(slot)).toList();
        for (int i = openPanels.size() - 1; i >= 0; i--) {
            String attachmentSlot = openPanels.get(i);
            if (handleAttachListClick(attachmentSlot, mouseX, mouseY)) return true;
            if (attachDropdown(attachmentSlot).contains(mouseX, mouseY)) return true;
        }
        int roleIndex = hoveredRole(mouseX, mouseY);
        if (roleIndex >= 0 && selectRole(roleIndex)) return true;
        if (roleGridFull().contains(mouseX, mouseY)) return true;
        if (listOpen && handleListClick(mouseX, mouseY)) return true;
        if (listOpen && dropdown().contains(mouseX, mouseY)) return true;

        if (handleBuildButtonClick(mouseX, mouseY)) return true;

        // Вращение предпросмотра. Зона — тот же dollBox(), которым он и рисуется, а условие —
        // тот же itemFade, которым решается, рисовать ли предмет вообще: жест не может начаться
        // там, где крутить нечего. Проверка стоит перед закрытием списков намеренно: предмет
        // виден только при открытом списке, и без этого перетаскивание закрывало бы список.
        if (itemFade > 0.01f && dollBox().contains(mouseX, mouseY)) {
            rotating = true;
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
            boolean sameCard = activeCard() == i;
            if (sameCard && listOpen) {
                closeMainList();
                forgetRowHovers();
                return true;
            }
            if (!sameCard) {
                listClosing = false;
                discardAttachmentPanels();
                gearStatsScroll = 0;
                ammoScroll = 0;
            }
            activeCard = i;
            // Пустой пул выпадашку не открывает — иначе игрок получает пустую чёрную коробку.
            if (listSize() > 0) {
                listOpen = true;
                openList();
            } else {
                listOpen = false;
                forgetRowHovers();
            }
            return true;
        }

        List<String> slots = attachSlots();
        for (int i = 0; i < visibleAttachRows(); i++) {
            if (!attachRow(i).contains(mouseX, mouseY)) continue;
            PjmUiSounds.playClick();
            toggleAttachmentPanel(slots.get(i));
            return true;
        }

        // Диапазон тот же, что в drawAmmoRows: невидимая строка не кликается.
        List<KitSnapshot.AttachmentView> ammo = ammoOptions();
        ammoScroll = Mth.clamp(ammoScroll, 0, maxAmmoScroll());
        for (int i = 0; i < visibleAmmoRows(); i++) {
            if (!ammoRow(i).contains(mouseX, mouseY)) continue;
            KitSnapshot.AttachmentView option = ammo.get(ammoScroll + i);
            if (option.locked()) {
                PjmUiSounds.playDenied();
                return true;
            }
            PjmUiSounds.playClick();
            ClientKitState.setDraft(draft().withAmmo(card(activeCard()).slot(), option.id()));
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
        if (listOpen || !attachmentPanels.isEmpty()) {
            closeLists();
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
        Card card = card(activeCard());
        int row = hoveredRow(mouseX, mouseY);
        if (row < 0) return false;
        int index = listScroll + row;
        return switch (card.kind()) {
            case WEAPON -> selectWeapon(card.slot(), index);
            case GEAR -> selectGear(card.slot(), index);
        };
    }

    /**
     * Выбор роли: клиент только шлёт пакет предпросмотра и закрывает открытые списки. Роль при этом
     * не назначается — сервер отвечает {@code KitSyncPacket} с пулами и лоадаутом выбранной
     * роли, а применяет её по «Экипировать». Состав оружия не перерисовывается оптимистично:
     * пулы приходят с сервера.
     */
    private boolean selectRole(int index) {
        List<KitSnapshot.RoleView> roles = roleViews();
        if (index < 0 || index >= roles.size()) return false;
        KitSnapshot.RoleView role = roles.get(index);
        if (role.locked()) {
            PjmUiSounds.playDenied();
            if (DonateLinks.isDonateReason(role.lockReason())) DonateLinks.open(this);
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
            if (DonateLinks.isDonateReason(view.lockReason())) DonateLinks.open(this);
            return true;
        }
        PjmUiSounds.playClick();
        ClientKitState.selectWeapon(slot, view);
        closeLists();
        return true;
    }

    /** Выбор снаряжения; пустая строка есть только у необязательного слота. */
    private boolean selectGear(String slot, int index) {
        boolean specialist = KitManager.CLASS_ITEM_SLOT.equals(slot);
        int offset = gearIndexOffset(slot);
        if (offset == 1 && index == 0) {
            PjmUiSounds.playClick();
            ClientKitState.setDraft(draft().withGear(slot, null));
            gearStatsScroll = 0;
            ammoScroll = 0;
            closeLists();
            return true;
        }
        List<KitSnapshot.GearView> pool = gearPool(slot);
        int item = index - offset;
        if (item < 0 || item >= pool.size()) return false;
        KitSnapshot.GearView view = pool.get(item);
        if (view.locked()) {
            PjmUiSounds.playDenied();
            if (DonateLinks.isDonateReason(view.lockReason())) DonateLinks.open(this);
            return true;
        }
        PjmUiSounds.playClick();
        if (specialist) {
            ClientKitState.setDraft(draft().withSpecialistItem(view.id(), !draft().hasSpecialistItem(view.id())));
        } else {
            ClientKitState.setDraft(draft().withGear(slot, view.id()));
        }
        gearStatsScroll = 0;
        ammoScroll = 0;
        // Оставляем пул открытым, пока игрок отмечает несколько предметов специалиста.
        if (!specialist) closeLists();
        return true;
    }

    private boolean handleAttachListClick(String attachmentSlot, double mouseX, double mouseY) {
        String weaponSlot = activeWeaponSlot();
        if (weaponSlot == null) return false;
        KitSnapshot.WeaponView view = selected(weaponSlot);
        if (view == null) return false;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentSlot);
        if (list == null) return false;
        if (!attachDropdown(attachmentSlot).contains(mouseX, mouseY)) return false;

        int scroll = attachmentPanelScroll.getOrDefault(attachmentSlot, 0);
        for (int i = 0; i < attachListRows(attachmentSlot); i++) {
            int index = scroll + i;
            if (index >= attachListSize(attachmentSlot)) break;
            if (!attachDropdownRow(attachmentSlot, i).contains(mouseX, mouseY)) continue;
            if (index == 0) {
                PjmUiSounds.playClick();
                ClientKitState.setAttachment(weaponSlot, view, attachmentSlot, null);
            } else {
                KitSnapshot.AttachmentView attachment = list.get(index - 1);
                if (attachment.locked()) {
                    PjmUiSounds.playDenied();
                    return true;
                }
                PjmUiSounds.playClick();
                ClientKitState.setAttachment(
                        weaponSlot, view, attachmentSlot, attachment.id());
            }
            // Панель остаётся открытой: подбор обвеса — перебор вариантов, а не разовый выбор.
            return true;
        }
        return false;
    }

    /** Копирование/вставка переносимого кода для выбранных сейчас класса и ствола. */
    private boolean handleBuildButtonClick(double mouseX, double mouseY) {
        if (!buildButtonsVisible()) return false;
        String weaponSlot = activeWeaponSlot();
        if (weaponSlot == null) return false;
        KitSnapshot.WeaponView weapon = selected(weaponSlot);
        if (weapon == null) return false;

        if (copyBuildButton().contains(mouseX, mouseY)) {
            String code = ClientKitState.exportWeaponBuild(weaponSlot, weapon);
            if (code.isBlank()) {
                PjmUiSounds.playDenied();
                showBuildMessage("gui.pjmbasemod.kit.build.invalid");
                return true;
            }
            minecraft.keyboardHandler.setClipboard(code);
            PjmUiSounds.playClick();
            showBuildMessage("gui.pjmbasemod.kit.build.copied");
            return true;
        }
        if (!pasteBuildButton().contains(mouseX, mouseY)) return false;

        ClientWeaponBuilds.ImportResult result = ClientKitState.importWeaponBuild(
                weaponSlot, weapon, minecraft.keyboardHandler.getClipboard());
        if (result.success()) {
            PjmUiSounds.playClick();
            if (minecraft.player != null) {
                minecraft.player.displayClientMessage(Component.translatable(
                        "gui.pjmbasemod.kit.build.imported", result.accepted(), result.total()), true);
            }
        } else {
            PjmUiSounds.playDenied();
            String key = switch (result.status()) {
                case WRONG_CLASS -> "gui.pjmbasemod.kit.build.wrong_class";
                case WRONG_WEAPON -> "gui.pjmbasemod.kit.build.wrong_weapon";
                default -> "gui.pjmbasemod.kit.build.invalid";
            };
            showBuildMessage(key);
        }
        return true;
    }

    private void showBuildMessage(String translationKey) {
        if (minecraft.player != null) {
            minecraft.player.displayClientMessage(Component.translatable(translationKey), true);
        }
    }

    /** Колесо меняет то окно, над которым стоит курсор; у каждого окна своя прокрутка. */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        List<String> openPanels = attachmentPanels.keySet().stream()
                .filter(slot -> !attachmentPanelClosedAt.containsKey(slot)).toList();
        for (int i = openPanels.size() - 1; i >= 0; i--) {
            String attachmentSlot = openPanels.get(i);
            if (!attachDropdown(attachmentSlot).contains(mouseX, mouseY)) continue;
            int value = attachmentPanelScroll.getOrDefault(attachmentSlot, 0);
            int max = Math.max(0, attachListSize(attachmentSlot) - MAX_ROWS);
            attachmentPanelScroll.put(attachmentSlot,
                    Mth.clamp(value - (int) Math.signum(deltaY), 0, max));
            return true;
        }
        if (listOpen && dropdown().contains(mouseX, mouseY)) {
            listScroll = Mth.clamp(listScroll - (int) Math.signum(deltaY),
                    0, Math.max(0, listSize() - MAX_ROWS));
            return true;
        }
        if (activeKind() == CardKind.GEAR && rightBottomCard().contains(mouseX, mouseY)
                && !ammoOptions().isEmpty()) {
            ammoScroll = Mth.clamp(ammoScroll - (int) Math.signum(deltaY), 0, maxAmmoScroll());
            return true;
        }
        if (activeKind() == CardKind.GEAR && rightBottomCard().contains(mouseX, mouseY)) {
            KitSnapshot.GearView view = selectedGear(card(activeCard()).slot());
            if (view != null) {
                Rect card = rightBottomCard();
                int reservedBottom = view.locked() && !view.lockReason().isBlank() ? 18 : 4;
                int visible = Math.max(0, (card.h() - reservedBottom - 4) / STAT_ROW_H);
                int max = Math.max(0, gearStatRows(view).size() - visible);
                gearStatsScroll = Mth.clamp(gearStatsScroll - (int) Math.signum(deltaY), 0, max);
                return true;
            }
        }
        railScroll = Mth.clamp(railScroll() - (int) Math.signum(deltaY), 0, maxRailScroll());
        return true;
    }

    /** Escape и обе кнопки сначала проигрывают обратную анимацию, затем снимают Screen. */
    @Override
    public void onClose() {
        if (closing) return;
        closing = true;
        closeStartedAt = Util.getMillis();
        rotating = false;
        closeLists();
    }

    @Override
    public void tick() {
        super.tick();
        long now = Util.getMillis();
        if (listClosing && now - listClosedAt >= LIST_MS) {
            listClosing = false;
        }
        for (String slot : List.copyOf(attachmentPanelClosedAt.keySet())) {
            if (now - attachmentPanelClosedAt.get(slot) < LIST_MS) continue;
            attachmentPanelClosedAt.remove(slot);
            attachmentPanelCloseFrom.remove(slot);
            attachmentPanels.remove(slot);
            attachmentPanelScroll.remove(slot);
        }
        if (closing && now - closeStartedAt >= CLOSE_ANIMATION_MS) {
            super.onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
