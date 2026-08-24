# GUI-экраны: руководство по разработке

Документ описывает три допустимых режима GUI мода: фиксированная панель, интерфейс с
масштабом от разрешения и настоящее полотно «от края до края». Выбор режима определяет
координаты рендера и мыши; смешивать их внутри одного экрана нельзя.

> Касается только полноэкранных `Screen`. HUD-оверлеи (`client/gui/overlay/`) сюда не относятся — у них своя логика позиционирования.

## TL;DR

1. Для фиксированной панели наследуй `PjmBaseScreen` и передай `(guiWidth, guiHeight)`.
2. Для resolution-scaled композиции наследуй `PjmResolutionScaledScreen` и передай её
   минимальный виртуальный размер.
3. Рисуй содержимое в `renderScaled()`, полноэкранный фон — в
   `renderUnscaledBackground()`.
4. Обрабатывай мышь только в `*Scaled`-методах.
5. Прямой `Screen` допустим только для четырёх перечисленных ниже edge-to-edge полотен.
6. Бери цвета и утилиты из `PjmGuiUtils`, не хардкодь и не дублируй.

## Три режима экранов

### 1. Фиксированная панель — `PjmBaseScreen`

Панель имеет заданные `GUI_WIDTH × GUI_HEIGHT`, центрируется через `guiLeft()` / `guiTop()`
и масштабируется только вниз с безопасным отступом 8 px от каждого края. Текущие экраны:

- `CapturePointRenameScreen`, `FactionInviteScreen`, `FactionSelectionScreen`;
- `FieldGuideScreen`, `GarageScreen`, `KitAdminScreen`;
- `ModerationScreen`, `ReportAdminScreen`, `ReportScreen`;
- `SquadScreen`, `WelcomeGuideScreen`.

### 2. Масштаб от разрешения — `PjmResolutionScaledScreen`

Композиция занимает виртуальный экран и растёт вместе с разрешением. Целевой множитель —
`PjmGuiUtils.resolutionScale(height)`, то есть `clamp(height / 540, 0.75, 2.0)`.
После этого он дополнительно ограничивается реальной шириной и высотой окна относительно
`minVirtualWidth × minVirtualHeight`, чтобы контент не обрезался. Fit-cap важнее нижней
границы: в экстремально тесном окне итоговый масштаб вправе быть меньше `0.75`.

| Экран | Минимум виртуального пространства | Unscaled-фон |
|---|---:|---|
| `TacticalMainMenuScreen` | `320×540` | `MenuBackdrop` |
| `TacticalPauseMenuScreen` | `336×540` | blur мира и левый scrim |
| `RadialMenuScreen` | `320×540` | прозрачный |
| `PjmDeathScreen` | `320×540` | сплошной чёрный |

### 3. Полотно «от края до края» — прямой `Screen`

`PjmBaseScreen` решает ровно одну задачу — вписать **панель фиксированного размера** в любое
окно. Экрану, у которого такой панели нет и содержимое растягивается на весь экран, он не
нужен и мешает: масштабирование сжимало бы то, что и так посчитано от `width`/`height`.

От ванильного `Screen` напрямую наследуют ровно четыре конкретных экрана:

| Экран | Почему |
|---|---|
| `DeploymentMapScreen` | карта занимает весь экран, панель списка привязана к углу |
| `KitScreen` | полноэкранная вёрстка по образцу Battlefield: полосы во всю ширину, рельс слева, колонка справа |
| `MapScreen` | интерактивное картографическое полотно занимает весь экран |
| `MatchResultsScreen` | хедер, футер и страницы результатов адаптивно используют всё окно |

Кроме них прямым наследником `Screen` является только абстрактная база `PjmScaledScreen`.
Состав режимов фиксирует `GuiScreenScalingArchitectureTest`.

Правила для таких экранов:

- Все зоны считаются от `width` / `height`, а не от логического размера панели.
- Рисуй в обычном `render()`, мышь обрабатывай в обычных `mouseClicked` / `mouseScrolled` —
  координаты уже экранные, пересчёта нет.
- **Одна зона — один геометрический метод.** Отрисовка и хит-тест обязаны звать один и тот же
  метод (в `KitScreen` — набор методов, возвращающих `Rect`). Две независимые формулы одной
  координаты — это баг, который здесь нечем поймать: `runClient` из рабочего каталога не
  запускается, визуальной проверки нет.
- Если зона анимированно едет, **смещение считает тот же геометрический метод** — иначе клик по
  едущей карточке промахнётся мимо нарисованной.
- Цвета и утилиты — по-прежнему из `PjmGuiUtils`.

## Общий конвейер `PjmScaledScreen`

`PjmBaseScreen` и `PjmResolutionScaledScreen` наследуют `PjmScaledScreen`. Он финализирует
конвейер, чтобы экран не мог случайно применить второй scale или передать виджетам сырые
координаты мыши:

```text
render() [финальный, экранные координаты]
 ├─ renderUnscaledBackground()   // весь физический экран, без scale
 └─ pose.scale(guiScale())
     └─ renderScaled()           // виртуальные координаты
```

`renderUnscaledBackground()` по умолчанию вызывает ванильный blur/затемнение. Свой
полноэкранный фон, blur или scrim нужно рисовать именно в этом hook: `width` / `height`
здесь являются реальными экранными размерами. В `renderScaled()` фон повторно не вызывается.

Конвейер преобразует все события мыши:

- `mouseClicked` → `mouseClickedScaled`;
- `mouseReleased` → `mouseReleasedScaled`;
- `mouseDragged` → `mouseDraggedScaled`, включая `dragX` / `dragY`;
- `mouseScrolled` → `mouseScrolledScaled`;
- `mouseMoved` → `mouseMovedScaled`.

Координаты событий становятся виртуальными; дельты drag также делятся на масштаб. Дельты
колеса остаются величиной шага колеса и не масштабируются.

## Фиксированная база `PjmBaseScreen`

Путь: `src/client/.../client/gui/screen/PjmBaseScreen.java`.

Решает главную проблему: при окне меньше, чем `guiWidth × guiHeight + отступы`, вся панель **масштабируется вниз** через `PoseStack`, никогда не вылезая за края. При большом окне масштаб фиксируется на `1.0` (панель не растягивается).

- `guiScale()` = `min(1.0, width/(guiWidth+16), height/(guiHeight+16))`.
- Виртуальное пространство = экран, поделённый на масштаб. То есть в `renderScaled()` ты всегда рисуешь так, будто экран минимум `guiWidth+16 × guiHeight+16` логических пикселей.
- Координаты мыши автоматически переводятся в виртуальные перед вызовом `*Scaled`-методов.

### Ключевые методы

| Метод | Назначение |
|-------|-----------|
| `renderScaled(g, mouseX, mouseY, tick)` | **abstract** — основной рендер. Координаты виртуальные, фон уже нарисован. |
| `mouseClickedScaled(mouseX, mouseY, btn)` | Клик, виртуальные координаты. |
| `mouseScrolledScaled(mouseX, mouseY, dx, dy)` | Скролл. |
| `mouseDraggedScaled(...)` / `mouseReleasedScaled(...)` | Перетаскивание / отпускание. |
| `mouseMovedScaled(mouseX, mouseY)` | Движение курсора без кнопки. |
| `guiLeft()` / `guiTop()` | Левый/верхний угол центрированной панели (виртуальные коорд.). |
| `vWidth()` / `vHeight()` | Размер виртуального экрана. |
| `vMouseX(d)` / `vMouseY(d)` | Ручной перевод экранных координат в виртуальные (нужен редко). |

## Шаблон нового экрана

```java
public class ExampleScreen extends PjmBaseScreen {

    private static final int GUI_WIDTH = 460;
    private static final int GUI_HEIGHT = 280;
    private static final int HEADER_HEIGHT = 22;
    private static final int SIDEBAR_WIDTH = 120;

    public ExampleScreen(/* snapshot */) {
        super(Component.translatable("gui.pjmbasemod.example.title"), GUI_WIDTH, GUI_HEIGHT);
    }

    public static void open(/* snapshot */) {
        Minecraft.getInstance().setScreen(new ExampleScreen(/* ... */));
    }

    @Override
    protected void renderScaled(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int left = guiLeft();
        int top  = guiTop();

        // Панель целиком (фон + рамка + хедер + сайдбар) одним вызовом:
        PjmGuiUtils.drawScreenPanel(g, left, top, GUI_WIDTH, GUI_HEIGHT, SIDEBAR_WIDTH, HEADER_HEIGHT);

        // Заголовок и кнопка закрытия
        g.drawString(font, getTitle(), left + 8, top + 7, PjmGuiUtils.TEXT_PRIMARY, false);

        // ... содержимое ...
    }

    @Override
    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        if (button != 0) return super.mouseClickedScaled(mouseX, mouseY, button);
        int left = guiLeft();
        int top  = guiTop();

        // Кнопка закрытия в хедере
        if (mouseX >= left + GUI_WIDTH - 24 && mouseX <= left + GUI_WIDTH
                && mouseY >= top && mouseY <= top + HEADER_HEIGHT) {
            PjmUiSounds.playClick();
            onClose();
            return true;
        }
        // ... остальные зоны ...
        return super.mouseClickedScaled(mouseX, mouseY, button);
    }

    @Override
    public boolean isPauseScreen() {
        return false; // не ставить игру на паузу
    }
}
```

## Утилиты `PjmGuiUtils`

Путь: `src/client/.../client/gui/PjmGuiUtils.java`. Всё общее — здесь. **Не дублируй эти методы в экранах.**

### Цвета (палитра экранов)

| Константа | Назначение |
|-----------|-----------|
| `SCREEN_BG` | Фон панели |
| `SCREEN_BORDER` | Рамка |
| `SCREEN_HEADER` | Фон хедера |
| `SCREEN_SIDEBAR` | Фон сайдбара |
| `SCREEN_ROW` / `SCREEN_ROW_HOVER` / `SCREEN_ROW_LOCKED` | Строки списков |
| `SCREEN_SELECT` | Выделение (синее) |
| `SCREEN_SCRIM` | Затемнение поверх блюра |
| `TEXT_PRIMARY` / `TEXT_DIM` / `TEXT_MUTED` / `TEXT_LABEL` / `TEXT_GOLD` | Текст |

### Методы

| Метод | Назначение |
|-------|-----------|
| `drawScreenPanel(g, x, y, w, h, sidebarW, headerH)` | Панель целиком: фон + рамка + хедер + сайдбар. |
| `drawBorder(g, x, y, w, h, color)` | Внешняя рамка 1px. |
| `drawSmoothIcon(g, icon, x, y, w, h[, alpha])` | Иконка с билинейной фильтрацией (без пикселизации). |
| `ellipsize(font, text, maxWidth)` | Обрезка строки с «...». |
| `drawScrollbar(g, x, y, height, total, visible, scroll)` | Вертикальный скроллбар. |
| `withAlpha(color, alpha)` | Задать альфу цвета. |
| `lerpColor(from, to, t)` | Интерполяция ARGB. |

## Правила и частые ошибки

### ✅ Делай

- **Все размеры в `renderScaled()`** считай от `guiLeft()`/`guiTop()` + констант `GUI_WIDTH`/`GUI_HEIGHT`. Не используй `width`/`height` напрямую внутри `renderScaled()` для позиционирования панели.
- **Для фона на весь виртуальный экран** (затемнение под панелью) используй `vWidth()`/`vHeight()`, а не `width`/`height`.
- **Зоны клика вычисляй ОДНИМ источником.** Не дублируй формулы координат кнопок в `renderScaled()` и `mouseClickedScaled()` — они разъедутся, и кнопка перестанет нажиматься там, где нарисована. Вынеси зону в общий метод, возвращающий `Rect` (см. ниже).
- **`isPauseScreen()` → `false`** для внутриигровых меню.

### ❌ Не делай

- **Не вызывай `renderBackground()` из `renderScaled()`.** Фон уже нарисован в `render()` до масштабирования. Повторный вызов — no-op (мы его специально заглушили), но это вводит в заблуждение. Если нужно затемнение — рисуй `g.fill(0, 0, vWidth(), vHeight(), SCREEN_SCRIM)`.
- **Не переопределяй `render()` или `renderBackground()`** в наследниках — они финальные. Только `renderScaled()` и, для полноэкранного фона, `renderUnscaledBackground()`.
- **Не переопределяй `mouseClicked()`/`mouseScrolled()`** напрямую — используй `*Scaled`-версии, иначе координаты мыши будут в экранном, а не виртуальном пространстве.
- **Не хардкодь цвета** вроде `0xF216161A` — бери из `PjmGuiUtils`.
- **Не используй `width`/`height`** для центрирования панели внутри `renderScaled()` — там это уже виртуальный масштаб, нужны `vWidth()`/`vHeight()` (или просто `guiLeft()`/`guiTop()`).

## Единый источник хит-зон (паттерн `Rect`)

Главная причина «кнопка не нажимается там, где нарисована» — координаты кнопки посчитаны **дважды**: отдельно в рендере и отдельно в обработчике клика. При любой правке отступа они разъезжаются.

Решение — один метод на зону, возвращающий прямоугольник, который используют **и** рендер, **и** клик:

```java
/** Прямоугольник в виртуальных координатах с проверкой попадания мыши. */
private record Rect(int x, int y, int w, int h) {
    boolean contains(double mx, double my) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}

private Rect closeRect() {
    return new Rect(guiLeft() + GUI_WIDTH - 30, guiTop(), 30, HEADER_HEIGHT);
}
```

```java
// в renderScaled():
boolean hoverClose = closeRect().contains(mouseX, mouseY);
// в mouseClickedScaled():
if (closeRect().contains(mouseX, mouseY)) { onClose(); return true; }
```

Для зон, зависящих от строки списка, передавай y строки параметром: `craftButtonRect(int rowY)`, `withdrawRect(int rowY)` и т.п. Примеры — `GarageScreen` (`tabRect`, `storeButtonRect`, `craftButtonRect`, `spawnButtonRect`, `recycleButtonRect`).

## Модальные оверлеи внутри экрана

Если поверх экрана нужно нарисовать модальное меню (как меню выбора точки спавна в `GarageScreen`):

- Рисуй его в конце `renderScaled()` (после основного контента) или вместо контента (`return` после отрисовки оверлея).
- **Координаты — строго виртуальные.** Центрируй через `vWidth()`/`vHeight()`, НЕ через `width`/`height`. Это была реальная бага: оверлеи Garage центрировались по `width`/`height`, и при масштабе ≠ 1.0 рисовались в одном месте, а кликались в другом.
- Затемняй фон под оверлеем: `g.fill(0, 0, vWidth(), vHeight(), 0xB0000000)`.
- Клики оверлея обрабатывай в начале `mouseClickedScaled()` с ранним `return`.

## Анимации (FPS-независимость)

Анимации, обновляемые из `renderScaled()`/`render()`, выполняются **раз в кадр**, поэтому фиксированный шаг привязывает скорость к FPS: `x += (target - x) * 0.3f` на 30 и 240 FPS бежит по-разному. Так же неверно использовать `partialTick` как коэффициент сглаживания — это доля игрового тика, а не дельта времени кадра.

Правильно — экспоненциальное сглаживание по реальному времени кадра:

```java
private long lastFrameNanos;
private float animStep = 0.3f;

// в начале renderScaled():
long now = System.nanoTime();
float dt = lastFrameNanos == 0L ? 1f / 60f : (now - lastFrameNanos) / 1_000_000_000f;
lastFrameNanos = now;
dt = Mth.clamp(dt, 0f, 0.1f);            // защита от скачков (лаг/пауза)
animStep = 1f - (float) Math.exp(-dt * 21.3f); // 21.3 ≈ соответствует шагу 0.3 при 60 FPS

// далее: x += (target - x) * animStep;
```

Коэффициент `k` в `exp(-dt * k)` подбирается так, чтобы при 60 FPS совпасть со старым шагом: `k ≈ step_60fps * 60`. Примеры — `FactionSelectionScreen` (hover-лерпы) и `RadialMenuScreen` (open/hover).

**Исключение:** анимации, обновляемые в `tick()` (ваниль зовёт его фиксированно 20 раз/с, например `appear`), уже FPS-независимы — их трогать не нужно.

## HUD-оверлеи: единый масштаб под разрешение

Оверлеи (`client/gui/overlay/`) не наследуют `PjmBaseScreen` — у них своя привязка к краю.
Но чтобы плашки не были крошечными на 4K и не вылезали на маленьком окне, все они
масштабируются единым множителем из `PjmGuiUtils`:

- `PjmGuiUtils.resolutionScale(guiHeight)` — единая формула
  `clamp(guiHeight/540, 0.75, 2.0)` для GUI и HUD.
- `PjmGuiUtils.hudScale(g)` делегирует `resolutionScale(...)`. Опорная высота
  540 совпадает с тактическими меню (`height/540f`), поэтому HUD, экраны и меню — в одном ключе.
- `PjmGuiUtils.pushHudScale(g, pivotX, pivotY)` — оборачивает существующий рендер: масштабирует
  его вокруг якорной точки, **не меняя внутренних координат**. Вызвавший обязан сделать
  `g.pose().popPose()`. Pivot — точка края: top-center → `(w/2, 0)`, top-left → `(0, 0)`,
  right/top → `(w, 0)`, bottom-center → `(w/2, h)`.

Паттерн внедрения — заменить первый `g.pose().pushPose()` на `pushHudScale(...)` (парный
`popPose()` уже есть). `enableScissor` в 1.21.1 наследует текущий pose (`transformMaxBounds`),
поэтому blur-под-плашкой (scissor + `processBlurEffect`) масштабируется вместе с ней —
`pushHudScale` должен идти **до** `enableScissor`.

Компас (`HudOverlay`) и голосовой оверлей (`VoiceChatOverlay`) связаны: голос встаёт справа от
компаса. Оба берут `HudOverlay.compassScale(g)` (тот же HUD-множитель, но клампится, чтобы компас
не вылез по ширине) и `HudOverlay.compassWidth(guiWidth)`, поэтому растут синхронно.

## Эталонные примеры

- **`GarageScreen`** — вкладки, список, скроллбар, 3D-превью сущности, модальные оверлеи.
- **`FactionSelectionScreen`** — две колонки (фракции/роли), hover-анимации (FPS-независимые), затемняющий скрим.
