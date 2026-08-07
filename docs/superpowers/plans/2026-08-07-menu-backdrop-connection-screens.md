# Свой фон вместо панорамы и экраны подключения — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Убрать ванильную панораму со всех экранов без мира, заменив её слайд-шоу мода, и одеть три экрана подключения (`ConnectScreen`, `ReceivingLevelScreen`, `DisconnectedScreen`) в стиль PJM.

**Architecture:** Один миксин глушит `Screen.renderPanorama` и рисует общий `MenuBackdrop` — фон меняется разом везде. Хром трёх экранов рисуется клиентским обработчиком `ScreenEvent.Render.Post`, доступ к приватным строкам статуса даёт интерфейс-маркер `PjmConnectionScreen`, реализуемый тремя тонкими миксинами. Ванильный текст статуса глушится точечным `@Redirect`, ванильные виджеты заменяются на `PjmUiButton` в `ScreenEvent.Init.Post`.

**Tech Stack:** Minecraft 1.21.1, NeoForge 21.1.172, Java 21, SpongePowered Mixin, JUnit 5.

## Global Constraints

- Основной язык кода, комментариев и коммитов — **русский**.
- `src/main` **никогда** не импортирует `src/client`. Обратное направление легально.
- Миксины живут в `src/main/java/ru/liko/pjmbasemod/mixin/` и регистрируются в `src/main/resources/pjmbasemod.mixins.json` (клиентские — в секции `client`).
- Верификация — только `./gradlew compileJava`, `./gradlew compileClientJava`, `./gradlew test`. `runClient` из этого каталога не работает (`!` в пути ломает dev-лаунчер).
- Юнит-тесты идут только по классам **без импортов Minecraft** — на тестовом classpath MC нет (образцы: `MatchRules`, `CommanderVote`, `ScheduleWindowTest`).
- Новые lang-ключи добавляются **во все пять** файлов: `ru_ru`, `en_us`, `uk_ua`, `de_de`, `zh_cn`.
- Спека: `docs/superpowers/specs/2026-08-07-menu-backdrop-connection-screens-design.md`.

### Отступление от спеки (осознанное)

Спека предполагала, что `ConnectionSkin` живёт в `common/menu` и вызывается из миксинов, отменяющих
`render` целиком. При чтении ванильных исходников нашлась дешевле и безопаснее схема: хром рисуется
из `ScreenEvent.Render.Post`, поэтому `ConnectionSkin` переезжает в `src/client` (где ему доступны
`PjmGuiUtils`, `PjmUiButton`, `ModKeyBindings`), а миксины остаются тонкими — только доступ к
приватным полям и глушение одной строки текста. В main остаётся лишь `MenuBackdrop` (его зовёт
миксин панорамы), `MenuTiming`, `PjmPalette` и интерфейс `PjmConnectionScreen`. Поведение и внешний
вид — как в спеке.

---

## File Structure

**Создаются в `src/main/java/ru/liko/pjmbasemod/`:**

| Файл | Ответственность |
|---|---|
| `common/menu/MenuTiming.java` | Чистая арифметика циклов: индекс кадра и прогресс кросс-фейда. Без импортов Minecraft. |
| `common/menu/PjmPalette.java` | Два цвета, нужных по обе стороны границы source set'ов. Без импортов Minecraft. |
| `common/menu/MenuBackdrop.java` | Слайд-шоу семи фонов: предзагрузка, таймер, кросс-фейд, отрисовка. |
| `common/menu/PjmConnectionScreen.java` | Интерфейс-маркер: `pjm$status()` / `pjm$detail()`. Реализуется миксинами. |
| `mixin/ScreenPanoramaMixin.java` | Глушит `Screen.renderPanorama`, рисует `MenuBackdrop`. |
| `mixin/ConnectScreenMixin.java` | Отдаёт приватный `status`, глушит ванильный centered-текст. |
| `mixin/ReceivingLevelScreenMixin.java` | Отдаёт статус для `Reason.OTHER`, глушит ванильный текст только в этом случае. |
| `mixin/DisconnectedScreenMixin.java` | Отдаёт `title` и `details.reason()`. |

**Создаются в `src/client/java/ru/liko/pjmbasemod/client/`:**

| Файл | Ответственность |
|---|---|
| `gui/ConnectionSkin.java` | Хром: вуаль, лого + вордмарк, нижняя панель с версией, статус, индикатор, подсказки. |
| `gui/ConnectionScreens.java` | `@EventBusSubscriber(Dist.CLIENT)`: подмена кнопок в `Init.Post`, раскладка в `Render.Pre`, хром в `Render.Post`. |

**Создаётся в `src/test/java/ru/liko/pjmbasemod/`:** `common/menu/MenuTimingTest.java`.

**Изменяются:** `src/main/resources/pjmbasemod.mixins.json`, `client/gui/PjmGuiUtils.java`, `client/gui/screen/TacticalMainMenuScreen.java`, пять lang-файлов, `CLAUDE.md`.

---

### Task 1: Чистая арифметика циклов и палитра

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/menu/MenuTiming.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/menu/PjmPalette.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/menu/MenuTimingTest.java`

**Interfaces:**
- Consumes: ничего.
- Produces: `MenuTiming.indexAt(long elapsedMs, long periodMs, int count) -> int`, `MenuTiming.fadeAt(long elapsedMs, long periodMs, long fadeMs) -> float` (0..1), `PjmPalette.ACCENT` (`int`, `0xFFFFB020`), `PjmPalette.TEXT_IDLE` (`int`, `0xFFB8BDC4`).

- [ ] **Шаг 1: Написать падающий тест**

Создать `src/test/java/ru/liko/pjmbasemod/common/menu/MenuTimingTest.java`:

```java
package ru.liko.pjmbasemod.common.menu;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Арифметика слайд-шоу и ротации подсказок — чистая, без Minecraft на classpath. */
class MenuTimingTest {

    @Test
    void indexWalksTheCycleAndWraps() {
        assertEquals(0, MenuTiming.indexAt(0L, 10_000L, 7));
        assertEquals(0, MenuTiming.indexAt(9_999L, 10_000L, 7));
        assertEquals(1, MenuTiming.indexAt(10_000L, 10_000L, 7));
        assertEquals(6, MenuTiming.indexAt(69_000L, 10_000L, 7));
        assertEquals(0, MenuTiming.indexAt(70_000L, 10_000L, 7), "после последнего кадра цикл замыкается");
    }

    @Test
    void indexSurvivesDegenerateInput() {
        assertEquals(0, MenuTiming.indexAt(12_345L, 10_000L, 0), "пустой список не должен делить на ноль");
        assertEquals(0, MenuTiming.indexAt(12_345L, 10_000L, 1));
        assertEquals(0, MenuTiming.indexAt(12_345L, 0L, 7), "нулевой период не должен делить на ноль");
        assertEquals(0, MenuTiming.indexAt(-5L, 10_000L, 7));
    }

    @Test
    void fadeIsZeroUntilTheTailOfThePeriod() {
        assertEquals(0f, MenuTiming.fadeAt(0L, 10_000L, 2_000L));
        assertEquals(0f, MenuTiming.fadeAt(7_999L, 10_000L, 2_000L));
        assertEquals(0f, MenuTiming.fadeAt(8_000L, 10_000L, 2_000L), "фейд начинается ровно с нуля");
    }

    @Test
    void fadeRisesToOneAtTheEndOfThePeriod() {
        assertEquals(0.5f, MenuTiming.fadeAt(9_000L, 10_000L, 2_000L), 0.001f);
        assertEquals(1f, MenuTiming.fadeAt(19_999L, 10_000L, 2_000L), 0.001f);
        assertEquals(0.5f, MenuTiming.fadeAt(19_000L, 10_000L, 2_000L), 0.001f, "фейд повторяется каждый период");
    }

    @Test
    void fadeSurvivesDegenerateInput() {
        assertEquals(0f, MenuTiming.fadeAt(5_000L, 10_000L, 0L), "нулевой фейд — мгновенная смена");
        assertEquals(0f, MenuTiming.fadeAt(5_000L, 0L, 2_000L));
        assertEquals(0f, MenuTiming.fadeAt(-5L, 10_000L, 2_000L));
        assertEquals(1f, MenuTiming.fadeAt(9_999L, 10_000L, 50_000L), 0.001f, "фейд длиннее периода обрезается");
    }
}
```

- [ ] **Шаг 2: Убедиться, что тест падает**

Запустить: `./gradlew test --tests "ru.liko.pjmbasemod.common.menu.MenuTimingTest"`
Ожидается: FAIL — компиляция не проходит, `MenuTiming` не существует.

- [ ] **Шаг 3: Написать `MenuTiming`**

Создать `src/main/java/ru/liko/pjmbasemod/common/menu/MenuTiming.java`:

```java
package ru.liko.pjmbasemod.common.menu;

/**
 * Арифметика циклов меню: какой элемент показываем и насколько проявлен следующий.
 *
 * <p>Чистый класс без импортов Minecraft — покрыт юнит-тестами (образец: {@code MatchRules}).
 * Используется и слайд-шоу фона, и ротацией подсказок на экранах подключения.</p>
 */
public final class MenuTiming {

    private MenuTiming() {}

    /**
     * Индекс элемента цикла для прошедшего времени.
     *
     * @param elapsedMs время с начала цикла; отрицательное считается нулём
     * @param periodMs  длительность одного элемента; ноль и меньше — всегда первый элемент
     * @param count     размер цикла; ноль и меньше — всегда 0
     */
    public static int indexAt(long elapsedMs, long periodMs, int count) {
        if (count <= 0 || periodMs <= 0 || elapsedMs <= 0) return 0;
        return (int) ((elapsedMs / periodMs) % count);
    }

    /**
     * Прогресс кросс-фейда в хвосте текущего периода: 0 — следующий элемент ещё не виден,
     * 1 — проявлен полностью. Фейд длиннее периода обрезается по периоду.
     */
    public static float fadeAt(long elapsedMs, long periodMs, long fadeMs) {
        if (periodMs <= 0 || fadeMs <= 0 || elapsedMs < 0) return 0f;
        long fade = Math.min(fadeMs, periodMs);
        long inPeriod = elapsedMs % periodMs;
        long fadeStart = periodMs - fade;
        if (inPeriod < fadeStart) return 0f;
        float t = (inPeriod - fadeStart) / (float) fade;
        return Math.min(1f, Math.max(0f, t));
    }
}
```

- [ ] **Шаг 4: Запустить тест — должен пройти**

Запустить: `./gradlew test --tests "ru.liko.pjmbasemod.common.menu.MenuTimingTest"`
Ожидается: PASS, 5 тестов.

- [ ] **Шаг 5: Создать `PjmPalette`**

Создать `src/main/java/ru/liko/pjmbasemod/common/menu/PjmPalette.java`:

```java
package ru.liko.pjmbasemod.common.menu;

/**
 * Цвета, нужные по обе стороны границы source set'ов: клиентскому GUI ({@code PjmGuiUtils})
 * и меню-хрому, который рисуется из миксинов в {@code src/main}. Единый источник — дублировать
 * константы через границу нельзя, разъедутся.
 */
public final class PjmPalette {

    /** Акцентный янтарный. */
    public static final int ACCENT = 0xFFFFB020;

    /** Стальной бело-серый — обычный текст пунктов меню. */
    public static final int TEXT_IDLE = 0xFFB8BDC4;

    private PjmPalette() {}
}
```

- [ ] **Шаг 6: Собрать и закоммитить**

```bash
./gradlew compileJava && ./gradlew test --tests "ru.liko.pjmbasemod.common.menu.MenuTimingTest"
git add src/main/java/ru/liko/pjmbasemod/common/menu/ src/test/java/ru/liko/pjmbasemod/common/menu/
git commit -m "feat(menu): арифметика циклов меню и общая палитра"
```

---

### Task 2: `MenuBackdrop` — единый фон, главное меню переходит на него

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/menu/MenuBackdrop.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/PjmGuiUtils.java:45` (константа `ACCENT`)
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/TacticalMainMenuScreen.java` (вырезать слайд-шоу)

**Interfaces:**
- Consumes: `MenuTiming.indexAt`, `MenuTiming.fadeAt`, `PjmPalette.ACCENT`, `PjmPalette.TEXT_IDLE`.
- Produces: `MenuBackdrop.render(GuiGraphics g, int width, int height)` — рисует фон на весь переданный прямоугольник.

- [ ] **Шаг 1: Создать `MenuBackdrop`**

Создать `src/main/java/ru/liko/pjmbasemod/common/menu/MenuBackdrop.java`:

```java
package ru.liko.pjmbasemod.common.menu;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * Слайд-шоу фонов меню — замена ванильной панорамы. Единственный источник фона: его рисует и
 * главное меню, и {@code ScreenPanoramaMixin} на всех экранах без загруженного мира.
 *
 * <p>Состояние статическое: таймер не сбрасывается при переходе между экранами, поэтому фон
 * не «прыгает» при открытии настроек или подключении к серверу.</p>
 *
 * <p>Класс клиентский по факту вызова, но лежит в {@code src/main}: его зовёт миксин, а миксины
 * из main не имеют права импортировать {@code src/client} (см. {@code PlayerSkinClientCache}).</p>
 */
public final class MenuBackdrop {

    private static final ResourceLocation[] SLIDES = {
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_1.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_2.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_3.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_4.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_5.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_6.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_7.png")
    };

    private static final long SLIDE_MS = 10_000L;
    private static final long FADE_MS = 2_000L;
    private static final int TEX_W = 640;
    private static final int TEX_H = 330;

    /** Текстуры прогреваются по одной за кадр: разом семь штук дают заметный фриз на открытии. */
    private static int preloadIndex = 0;
    private static long startMs = 0L;

    private MenuBackdrop() {}

    public static void render(GuiGraphics g, int width, int height) {
        try {
            if (preloadIndex < SLIDES.length) {
                preloadNext(g);
                draw(g, SLIDES[0], width, height, 1f);
                return;
            }
            long elapsed = Util.getMillis() - startMs;
            int index = MenuTiming.indexAt(elapsed, SLIDE_MS, SLIDES.length);
            float fade = MenuTiming.fadeAt(elapsed, SLIDE_MS, FADE_MS);

            draw(g, SLIDES[index], width, height, 1f);
            if (fade > 0f) {
                draw(g, SLIDES[(index + 1) % SLIDES.length], width, height, fade);
            }
        } catch (Exception e) {
            // Текстура не загрузилась — лучше чёрный фон, чем падение рендера меню.
            g.fill(0, 0, width, height, 0xFF000000);
        }
    }

    private static void preloadNext(GuiGraphics g) {
        try {
            g.blit(SLIDES[preloadIndex], -1, -1, 1, 1, 0f, 0f, 1, 1, TEX_W, TEX_H);
        } catch (Exception ignored) {
        }
        preloadIndex++;
        if (preloadIndex >= SLIDES.length) {
            startMs = Util.getMillis();
        }
    }

    private static void draw(GuiGraphics g, ResourceLocation texture, int width, int height, float alpha) {
        if (alpha >= 1f) {
            RenderSystem.disableBlend();
            g.setColor(1f, 1f, 1f, 1f);
        } else {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.setColor(1f, 1f, 1f, alpha);
        }
        g.blit(texture, 0, 0, width, height, 0f, 0f, TEX_W, TEX_H, TEX_W, TEX_H);
        RenderSystem.disableBlend();
        g.setColor(1f, 1f, 1f, 1f);
    }
}
```

- [ ] **Шаг 2: Перевести `PjmGuiUtils.ACCENT` на палитру**

В `src/client/java/ru/liko/pjmbasemod/client/gui/PjmGuiUtils.java` заменить строку 45:

```java
    // Акцентный янтарный
    public static final int ACCENT             = 0xFFFFB020;
```

на:

```java
    // Акцентный янтарный — единый источник в common/menu, чтобы меню-хром из миксинов
    // и клиентское GUI не разъехались по цвету.
    public static final int ACCENT             = PjmPalette.ACCENT;
```

Добавить импорт `import ru.liko.pjmbasemod.common.menu.PjmPalette;`. Остальные константы файла не трогать — `ACCENT_DIM` и `TEXT_GOLD` остаются как есть.

- [ ] **Шаг 3: Вырезать слайд-шоу из главного меню**

В `src/client/java/ru/liko/pjmbasemod/client/gui/screen/TacticalMainMenuScreen.java`:

1. Удалить поля и константы: массив `BACKGROUNDS` (строки 43–51), `SLIDE_DURATION`, `FADE_DURATION`, `TEX_WIDTH`, `TEX_HEIGHT`, `preloadIndex`, `allTexturesPreloaded`, `slideshowStartTime`.
2. Удалить методы `preloadNextTexture(GuiGraphics)` и `renderSlideshowBackground(GuiGraphics, long)` целиком (строки 386–437).
3. Заменить константу `COLOR_TEXT_IDLE` на ссылку:

```java
    private static final int COLOR_TEXT_IDLE = PjmPalette.TEXT_IDLE; // стальной бело-серый
```

4. В `render(...)` заменить вызов

```java
        long renderTime = System.currentTimeMillis();
        ...
        // Полноэкранный слайд-шоу фон (без блюра — как в BF5)
        renderSlideshowBackground(guiGraphics, renderTime);
```

на

```java
        // Полноэкранный слайд-шоу фон (без блюра — как в BF5), общий с остальными экранами меню.
        MenuBackdrop.render(guiGraphics, this.width, this.height);
```

Локальная переменная `renderTime` больше не нужна — удалить её, если после правки не используется.

5. Добавить импорты `ru.liko.pjmbasemod.common.menu.MenuBackdrop` и `ru.liko.pjmbasemod.common.menu.PjmPalette`; удалить импорт `com.mojang.blaze3d.systems.RenderSystem`, если он больше не используется (он ещё нужен для отрисовки лого — проверить перед удалением).

- [ ] **Шаг 4: Собрать**

```bash
./gradlew compileJava && ./gradlew compileClientJava
```
Ожидается: BUILD SUCCESSFUL.

- [ ] **Шаг 5: Закоммитить**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/menu/MenuBackdrop.java \
        src/client/java/ru/liko/pjmbasemod/client/gui/PjmGuiUtils.java \
        src/client/java/ru/liko/pjmbasemod/client/gui/screen/TacticalMainMenuScreen.java
git commit -m "refactor(menu): слайд-шоу фона вынесено в MenuBackdrop"
```

---

### Task 3: Миксин панорамы — свой фон на всех экранах без мира

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/mixin/ScreenPanoramaMixin.java`
- Modify: `src/main/resources/pjmbasemod.mixins.json`

**Interfaces:**
- Consumes: `MenuBackdrop.render(GuiGraphics, int, int)`.
- Produces: ничего для других задач; побочный эффект — ванильная панорама больше не рисуется нигде.

Опорный факт: `Screen.renderPanorama(GuiGraphics, float)` — `protected`, вызывается из `Screen.renderBackground` (при `minecraft.level == null`) и из `ReceivingLevelScreen.renderBackground` (ветка `Reason.OTHER`). `Screen.width` и `Screen.height` — публичные поля.

- [ ] **Шаг 1: Написать миксин**

Создать `src/main/java/ru/liko/pjmbasemod/mixin/ScreenPanoramaMixin.java`:

```java
package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.common.menu.MenuBackdrop;

/**
 * Убивает ванильную панораму главного меню: вместо кубической сцены рисуется слайд-шоу мода.
 *
 * <p>{@code Screen.renderPanorama} — единственная точка вызова панорамы в 1.21.1 (её зовут
 * {@code Screen.renderBackground} при {@code level == null} и {@code ReceivingLevelScreen}
 * в ветке {@code Reason.OTHER}), поэтому одного миксина хватает на все экраны без мира:
 * настройки, список серверов, подключение, экран кика.</p>
 *
 * <p>Ванильные {@code renderBlurredBackground} и {@code renderMenuBackground} после нас
 * отрабатывают как обычно — они дают читаемость текста поверх фона.</p>
 */
@Mixin(Screen.class)
public class ScreenPanoramaMixin {

    @Inject(method = "renderPanorama", at = @At("HEAD"), cancellable = true)
    private void pjm$ownBackdrop(GuiGraphics guiGraphics, float partialTick, CallbackInfo ci) {
        Screen self = (Screen) (Object) this;
        MenuBackdrop.render(guiGraphics, self.width, self.height);
        ci.cancel();
    }
}
```

- [ ] **Шаг 2: Зарегистрировать миксин**

В `src/main/resources/pjmbasemod.mixins.json` добавить `"ScreenPanoramaMixin"` в массив `client` (после `"LightTextureMixin"`), сохранив алфавитный порядок остальных записей.

- [ ] **Шаг 3: Собрать и проверить JSON**

```bash
./gradlew compileJava && ./gradlew compileClientJava
python3 -c "import json; json.load(open('src/main/resources/pjmbasemod.mixins.json')); print('mixins.json OK')"
```
Ожидается: BUILD SUCCESSFUL и `mixins.json OK`.

- [ ] **Шаг 4: Закоммитить**

```bash
git add src/main/java/ru/liko/pjmbasemod/mixin/ScreenPanoramaMixin.java src/main/resources/pjmbasemod.mixins.json
git commit -m "feat(menu): свой фон вместо ванильной панорамы на всех экранах без мира"
```

---

### Task 4: Доступ к статусам трёх экранов подключения

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/menu/PjmConnectionScreen.java`
- Create: `src/main/java/ru/liko/pjmbasemod/mixin/ConnectScreenMixin.java`
- Create: `src/main/java/ru/liko/pjmbasemod/mixin/ReceivingLevelScreenMixin.java`
- Create: `src/main/java/ru/liko/pjmbasemod/mixin/DisconnectedScreenMixin.java`
- Modify: `src/main/resources/pjmbasemod.mixins.json`

**Interfaces:**
- Consumes: ничего.
- Produces: интерфейс `PjmConnectionScreen` с методами `@Nullable Component pjm$status()` и `@Nullable default Component pjm$detail()`. Три ванильных экрана начинают его реализовывать, поэтому клиентский код проверяет `screen instanceof PjmConnectionScreen` и получает строки без рефлексии. `pjm$status() == null` означает «этот экран одевать не надо» (портальные переходы).

Опорные факты из исходников 1.21.1:
- `ConnectScreen.status` — `private Component`, `render` рисует его через `guiGraphics.drawCenteredString(this.font, this.status, this.width / 2, this.height / 2 - 50, 16777215)`.
- `ReceivingLevelScreen.reason` — `private final Reason`, `render` рисует константу `DOWNLOADING_TERRAIN_TEXT` тем же `drawCenteredString`.
- `DisconnectedScreen.details` — `private final DisconnectionDetails`, причина берётся `details.reason()`; заголовок доступен публично через `getTitle()`.

- [ ] **Шаг 1: Интерфейс-маркер**

Создать `src/main/java/ru/liko/pjmbasemod/common/menu/PjmConnectionScreen.java`:

```java
package ru.liko.pjmbasemod.common.menu;

import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Метка «этот ванильный экран мы одеваем в стиль мода» плюс доступ к его приватным строкам.
 * Реализуется миксинами в {@code ConnectScreen}, {@code ReceivingLevelScreen} и
 * {@code DisconnectedScreen}; клиентский обработчик проверяет {@code instanceof} и не знает
 * ничего о полях ванильных классов.
 */
public interface PjmConnectionScreen {

    /**
     * Крупная строка статуса по центру экрана.
     *
     * @return {@code null}, если экран нужно оставить ванильным (портальный переход)
     */
    @Nullable
    Component pjm$status();

    /** Пояснение под статусом — причина отключения. По умолчанию нет. */
    @Nullable
    default Component pjm$detail() {
        return null;
    }
}
```

- [ ] **Шаг 2: Миксин `ConnectScreen`**

Создать `src/main/java/ru/liko/pjmbasemod/mixin/ConnectScreenMixin.java`:

```java
package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import ru.liko.pjmbasemod.common.menu.PjmConnectionScreen;

/**
 * Экран подключения к серверу: отдаём приватный статус наружу и глушим ванильную строку по
 * центру — вместо неё клиентский {@code ConnectionSkin} рисует свою, крупнее и в стиле мода.
 */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin implements PjmConnectionScreen {

    @Shadow
    private Component status;

    @Override
    public Component pjm$status() {
        return this.status;
    }

    @Redirect(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;drawCenteredString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"
            )
    )
    private void pjm$skipVanillaStatus(GuiGraphics guiGraphics, Font font, Component text, int x, int y, int color) {
        // Ничего не рисуем: статус выводит ConnectionSkin из ScreenEvent.Render.Post.
    }
}
```

- [ ] **Шаг 3: Миксин `ReceivingLevelScreen`**

Создать `src/main/java/ru/liko/pjmbasemod/mixin/ReceivingLevelScreenMixin.java`:

```java
package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import ru.liko.pjmbasemod.common.menu.PjmConnectionScreen;

/**
 * Экран загрузки местности. Одеваем только сетевой вход в мир ({@code Reason.OTHER});
 * портальные переходы (незер, энд) — часть игрового процесса, там остаётся ваниль.
 */
@Mixin(ReceivingLevelScreen.class)
public abstract class ReceivingLevelScreenMixin implements PjmConnectionScreen {

    @Shadow
    @org.spongepowered.asm.mixin.Final
    private ReceivingLevelScreen.Reason reason;

    @Override
    public Component pjm$status() {
        return this.reason == ReceivingLevelScreen.Reason.OTHER
                ? Component.translatable("multiplayer.downloadingTerrain")
                : null;
    }

    @Redirect(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;drawCenteredString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"
            )
    )
    private void pjm$skipVanillaStatus(GuiGraphics guiGraphics, Font font, Component text, int x, int y, int color) {
        if (this.reason != ReceivingLevelScreen.Reason.OTHER) {
            guiGraphics.drawCenteredString(font, text, x, y, color);
        }
        // Для Reason.OTHER строку рисует ConnectionSkin.
    }
}
```

- [ ] **Шаг 4: Миксин `DisconnectedScreen`**

Создать `src/main/java/ru/liko/pjmbasemod/mixin/DisconnectedScreenMixin.java`:

```java
package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import ru.liko.pjmbasemod.common.menu.PjmConnectionScreen;

/**
 * Экран отключения: заголовок берём публичным {@code getTitle()}, причину — из приватных
 * {@code details}. Своего {@code render} у экрана нет, весь текст живёт в виджетах — их снимает
 * клиентский обработчик в {@code ScreenEvent.Init.Post}.
 */
@Mixin(DisconnectedScreen.class)
public abstract class DisconnectedScreenMixin implements PjmConnectionScreen {

    @Shadow
    @Final
    private DisconnectionDetails details;

    @Override
    public Component pjm$status() {
        return ((Screen) (Object) this).getTitle();
    }

    @Override
    public Component pjm$detail() {
        return this.details.reason();
    }
}
```

- [ ] **Шаг 5: Зарегистрировать три миксина**

В `src/main/resources/pjmbasemod.mixins.json` добавить в массив `client`: `"ConnectScreenMixin"`, `"DisconnectedScreenMixin"`, `"ReceivingLevelScreenMixin"`.

- [ ] **Шаг 6: Собрать и проверить JSON**

```bash
./gradlew compileJava && ./gradlew compileClientJava
python3 -c "import json; json.load(open('src/main/resources/pjmbasemod.mixins.json')); print('mixins.json OK')"
```
Ожидается: BUILD SUCCESSFUL и `mixins.json OK`.

- [ ] **Шаг 7: Закоммитить**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/menu/PjmConnectionScreen.java \
        src/main/java/ru/liko/pjmbasemod/mixin/ConnectScreenMixin.java \
        src/main/java/ru/liko/pjmbasemod/mixin/ReceivingLevelScreenMixin.java \
        src/main/java/ru/liko/pjmbasemod/mixin/DisconnectedScreenMixin.java \
        src/main/resources/pjmbasemod.mixins.json
git commit -m "feat(menu): доступ к статусам экранов подключения и глушение ванильного текста"
```

---

### Task 5: Хром экранов подключения

**Files:**
- Create: `src/client/java/ru/liko/pjmbasemod/client/gui/ConnectionSkin.java`
- Create: `src/client/java/ru/liko/pjmbasemod/client/gui/ConnectionScreens.java`
- Modify: `src/client/resources/assets/pjmbasemod/lang/ru_ru.json`, `en_us.json`, `uk_ua.json`, `de_de.json`, `zh_cn.json`

**Interfaces:**
- Consumes: `PjmConnectionScreen.pjm$status()`, `PjmConnectionScreen.pjm$detail()`, `MenuTiming.indexAt`, `MenuTiming.fadeAt`, `PjmGuiUtils.ACCENT`, `PjmGuiUtils.versionLabel()`, `PjmUiButton(int, int, int, int, Component, Button.OnPress)`.
- Produces: `ConnectionSkin.render(GuiGraphics g, Font font, int width, int height, Component status, @Nullable Component detail)` и `ConnectionSkin.BUTTON_BOTTOM_MARGIN` (`int`, 64) — обработчик по нему раскладывает кнопки.

Опорные факты: `ScreenEvent.Init.Post` кладёт виджет через `Screen::addEventWidget` (Renderable попадает в список отрисовки), `Screen.repositionElements()` по умолчанию вызывает `rebuildWidgets()` → на ресайзе `Init.Post` придёт снова. `Button.onPress()` — публичный, поэтому действие ванильной кнопки переносится на свою одной лямбдой.

- [ ] **Шаг 1: Добавить lang-ключи**

В `src/client/resources/assets/pjmbasemod/lang/ru_ru.json` добавить рядом с блоком `menu.pjm.*`:

```json
  "menu.pjm.tip.prefix": "ПОДСКАЗКА",
  "menu.pjm.tip.keybinds": "Обязательно настрой управление: Настройки → Управление → PJM BaseMod. Часть клавиш мода конфликтует с другими модами сборки.",
  "menu.pjm.tip.1": "Рация в слоте спины делает носителя точкой возрождения фракции — берегите его.",
  "menu.pjm.tip.2": "Каждая смерть стоит фракции тикет. Кончились тикеты — фракция выбывает из раунда.",
  "menu.pjm.tip.3": "Отряд собирается через радиальное меню: приглашения, позывной, командный канал рации.",
  "menu.pjm.tip.4": "Роль задаёт снаряжение. Переодеться можно только в своей зоне базы.",
  "menu.pjm.tip.5": "В чужой зоне базы отсчёт до смерти уже пошёл — уходи, пока не истёк.",
  "menu.pjm.tip.6": "Техника в гараже оплачивается тикетами фракции, а её потеря списывает их снова.",
  "menu.pjm.tip.7": "Командира фракции выбирают лидеры отрядов — заявиться может только лидер.",
  "menu.pjm.tip.8": "Отстающий по точкам захвата теряет тикеты пассивно, даже без единого боя.",
  "menu.pjm.tip.9": "Бег, плавание, прыжки и удары тратят выносливость — на нуле спринт отключается.",
  "menu.pjm.tip.10": "Приказ фракции подсвечивает цель на карте мира, за работу в её зоне дают опыт."
```

В `en_us.json` — те же ключи:

```json
  "menu.pjm.tip.prefix": "TIP",
  "menu.pjm.tip.keybinds": "Set up your controls first: Options → Controls → PJM BaseMod. Some mod keys clash with other mods in the pack.",
  "menu.pjm.tip.1": "A radio in the back slot turns its carrier into a faction spawn point — keep them alive.",
  "menu.pjm.tip.2": "Every death costs the faction a ticket. Out of tickets means out of the round.",
  "menu.pjm.tip.3": "Squads are run from the radial menu: invites, callsign, command radio channel.",
  "menu.pjm.tip.4": "Your role defines your kit. You can only change gear inside your own base zone.",
  "menu.pjm.tip.5": "Inside an enemy base zone the countdown to death is already running — get out.",
  "menu.pjm.tip.6": "Garage vehicles cost faction tickets, and losing one charges the faction again.",
  "menu.pjm.tip.7": "The faction commander is elected by squad leaders — only a leader may run.",
  "menu.pjm.tip.8": "Trailing on capture points drains your tickets passively, with no fighting at all.",
  "menu.pjm.tip.9": "Sprinting, swimming, jumping and melee burn stamina — at zero your sprint cuts out.",
  "menu.pjm.tip.10": "A faction order highlights its target on the world map and pays XP for working its zone."
```

В `uk_ua.json`, `de_de.json`, `zh_cn.json` добавить те же 12 ключей, переведя тексты с русского варианта. Порядок ключей во всех пяти файлах одинаковый.

- [ ] **Шаг 2: Написать `ConnectionSkin`**

Создать `src/client/java/ru/liko/pjmbasemod/client/gui/ConnectionSkin.java`:

```java
package ru.liko.pjmbasemod.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.menu.MenuTiming;

import java.util.Locale;

/**
 * Общий хром экранов подключения: вуаль поверх фона, лого с вордмарком, нижняя панель с версией,
 * крупный статус, indeterminate-индикатор и ротация подсказок.
 *
 * <p>Фон под всем этим рисует {@code MenuBackdrop} через миксин панорамы — здесь только надстройка.</p>
 */
public final class ConnectionSkin {

    /** Отступ нижней кнопки от низа экрана — по нему обработчик раскладывает виджеты. */
    public static final int BUTTON_BOTTOM_MARGIN = 64;

    private static final ResourceLocation LOGO =
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/icon/pjm_512x512.png");

    private static final int BAR_HEIGHT = 22;
    private static final int LOGO_SIZE = 46;

    /** Индикатор: сегмент пробегает направляющую за период. */
    private static final int TRACK_WIDTH = 200;
    private static final int TRACK_HEIGHT = 2;
    private static final long SWEEP_MS = 1_200L;

    /** Подсказки: сколько держится одна и сколько длится проявление следующей. */
    private static final long TIP_MS = 6_000L;
    private static final long TIP_FADE_MS = 600L;
    private static final int TIP_COUNT = 10;

    /**
     * Первой всегда идёт подсказка про бинды: дефолты мода конфликтуют с TACZ и SuperbWarfare,
     * и игрок, не заглянувший в настройки, половину функций просто не откроет.
     */
    private static long shownSince = 0L;

    private ConnectionSkin() {}

    /** Сбрасывает ротацию подсказок — зовётся при открытии экрана подключения. */
    public static void resetTips() {
        shownSince = Util.getMillis();
    }

    public static void render(GuiGraphics g, Font font, int width, int height,
                              Component status, @Nullable Component detail) {
        // Вуаль: фон остаётся виден, но текст читается.
        g.fill(0, 0, width, height, 0xA0000000);

        drawWordmark(g, font);
        drawBottomBar(g, font, width, height);

        int centerX = width / 2;
        int statusY = height / 2 - 40;

        g.pose().pushPose();
        g.pose().translate(centerX, statusY, 0);
        g.pose().scale(1.6f, 1.6f, 1f);
        String statusText = status.getString().toUpperCase(Locale.ROOT);
        g.drawString(font, statusText, -font.width(statusText) / 2, 0, 0xFFFFFFFF, false);
        g.pose().popPose();

        drawSweep(g, centerX - TRACK_WIDTH / 2, statusY + 26);

        if (detail != null) {
            g.drawCenteredString(font, detail, centerX, statusY + 44, 0xFFFF6B6B);
        }

        drawTip(g, font, centerX, statusY + (detail != null ? 66 : 48), width);
    }

    private static void drawWordmark(GuiGraphics g, Font font) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(LOGO, 2, 10, LOGO_SIZE, LOGO_SIZE, 0f, 0f, 512, 512, 512, 512);
        RenderSystem.disableBlend();

        int textX = 2 + LOGO_SIZE + 16;
        g.pose().pushPose();
        g.pose().translate(textX, 14, 0);
        g.pose().scale(2.0f, 2.0f, 1.0f);
        g.drawString(font, "PROJECT", 0, 0, PjmGuiUtils.ACCENT, false);
        g.drawString(font, "MINECRAFT", 0, 10, 0xFFFFFFFF, false);
        g.pose().popPose();
        g.fill(textX, 55, textX + 46, 57, PjmGuiUtils.ACCENT);
    }

    private static void drawBottomBar(GuiGraphics g, Font font, int width, int height) {
        int barY = height - BAR_HEIGHT;
        g.fill(0, barY, width, height, 0xB0000000);
        g.fill(0, barY, width, barY + 1, PjmGuiUtils.ACCENT & 0x66FFFFFF);

        String version = PjmGuiUtils.versionLabel();
        g.drawString(font, version, width - font.width(version) - 12, barY + (BAR_HEIGHT - 8) / 2, 0x99FFFFFF, false);
    }

    /** Indeterminate-индикатор: реального процента ни один из трёх экранов не даёт. */
    private static void drawSweep(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + TRACK_WIDTH, y + TRACK_HEIGHT, 0x40FFFFFF);

        long phase = Util.getMillis() % SWEEP_MS;
        int segment = TRACK_WIDTH / 4;
        int travel = TRACK_WIDTH + segment;
        int head = (int) (travel * (phase / (float) SWEEP_MS)) - segment;

        int from = Math.max(x, x + head);
        int to = Math.min(x + TRACK_WIDTH, x + head + segment);
        if (to > from) {
            g.fill(from, y, to, y + TRACK_HEIGHT, PjmGuiUtils.ACCENT);
        }
    }

    private static void drawTip(GuiGraphics g, Font font, int centerX, int y, int width) {
        long elapsed = Util.getMillis() - shownSince;

        // Первое окно — закреплённая подсказка про бинды, дальше обычная ротация.
        Component tip = elapsed < TIP_MS
                ? Component.translatable("menu.pjm.tip.keybinds")
                : Component.translatable("menu.pjm.tip." + (MenuTiming.indexAt(elapsed - TIP_MS, TIP_MS, TIP_COUNT) + 1));

        float fade = MenuTiming.fadeAt(elapsed, TIP_MS, TIP_FADE_MS);
        int alpha = (int) (0xFF * (1f - fade * 0.75f));

        String prefix = Component.translatable("menu.pjm.tip.prefix").getString();
        g.drawCenteredString(font, prefix, centerX, y, (alpha << 24) | (PjmGuiUtils.ACCENT & 0x00FFFFFF));

        int maxWidth = Math.min(width - 60, 420);
        int lineY = y + 12;
        for (net.minecraft.util.FormattedCharSequence line : font.split(tip, maxWidth)) {
            g.drawCenteredString(font, line, centerX, lineY, (alpha << 24) | 0x00D8DDE4);
            lineY += 11;
        }
    }
}
```

- [ ] **Шаг 3: Написать обработчик `ConnectionScreens`**

Создать `src/client/java/ru/liko/pjmbasemod/client/gui/ConnectionScreens.java`:

```java
package ru.liko.pjmbasemod.client.gui;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.gui.widget.PjmUiButton;
import ru.liko.pjmbasemod.common.menu.PjmConnectionScreen;

import java.util.ArrayList;
import java.util.List;

/**
 * Одевает три ванильных экрана подключения в стиль мода: снимает ванильный текст-виджеты,
 * меняет ванильные кнопки на {@link PjmUiButton} и дорисовывает хром поверх кадра.
 *
 * <p>Сами экраны не подменяются: {@code ConnectScreen} держит внутри поток соединения, а
 * {@code ReceivingLevelScreen} — колбэк готовности мира, копировать эту логику незачем.</p>
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT)
public final class ConnectionScreens {

    private static final int BUTTON_WIDTH = 200;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BUTTON_GAP = 4;

    private ConnectionScreens() {}

    /** Экран одеваем, только если миксин отдал статус (портальные переходы отдают null). */
    private static PjmConnectionScreen dressed(Screen screen) {
        if (screen instanceof PjmConnectionScreen connection && connection.pjm$status() != null) {
            return connection;
        }
        return null;
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (dressed(screen) == null) return;

        ConnectionSkin.resetTips();

        List<Button> vanillaButtons = new ArrayList<>();
        for (GuiEventListener listener : List.copyOf(screen.children())) {
            if (listener instanceof StringWidget || listener instanceof MultiLineTextWidget) {
                // Заголовок и причину рисует ConnectionSkin — ванильные надписи убираем.
                event.removeListener(listener);
            } else if (listener instanceof Button button) {
                vanillaButtons.add(button);
            }
        }

        for (Button vanilla : vanillaButtons) {
            event.removeListener(vanilla);
            event.addListener(new PjmUiButton(
                    vanilla.getX(), vanilla.getY(), BUTTON_WIDTH, BUTTON_HEIGHT,
                    vanilla.getMessage(), pressed -> vanilla.onPress()));
        }
    }

    /**
     * Раскладка кнопок считается каждый кадр от текущего размера экрана: у
     * {@code DisconnectedScreen} свой {@code repositionElements}, который наши виджеты не двигает.
     */
    @SubscribeEvent
    public static void onRenderPre(ScreenEvent.Render.Pre event) {
        Screen screen = event.getScreen();
        if (dressed(screen) == null) return;

        List<PjmUiButton> buttons = new ArrayList<>();
        for (GuiEventListener listener : screen.children()) {
            if (listener instanceof PjmUiButton button) buttons.add(button);
        }
        if (buttons.isEmpty()) return;

        int step = BUTTON_HEIGHT + BUTTON_GAP;
        int y = screen.height - ConnectionSkin.BUTTON_BOTTOM_MARGIN - (buttons.size() - 1) * step;
        for (AbstractWidget button : buttons) {
            button.setX(screen.width / 2 - BUTTON_WIDTH / 2);
            button.setY(y);
            y += step;
        }
    }

    @SubscribeEvent
    public static void onRenderPost(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        PjmConnectionScreen connection = dressed(screen);
        if (connection == null) return;

        Component status = connection.pjm$status();
        ConnectionSkin.render(event.getGuiGraphics(), screen.getMinecraft().font,
                screen.width, screen.height, status, connection.pjm$detail());
    }
}
```

Если `Screen.getMinecraft()` в 1.21.1 недоступен, взять шрифт как `net.minecraft.client.Minecraft.getInstance().font` — обработчик клиентский, это законно.

- [ ] **Шаг 4: Собрать и проверить lang**

```bash
./gradlew compileJava && ./gradlew compileClientJava
for f in ru_ru en_us uk_ua de_de zh_cn; do python3 -c "import json,sys; json.load(open('src/client/resources/assets/pjmbasemod/lang/$f.json')); print('$f OK')"; done
```
Ожидается: BUILD SUCCESSFUL и пять строк `OK`.

- [ ] **Шаг 5: Проверить, что ключи есть во всех пяти файлах**

```bash
for f in ru_ru en_us uk_ua de_de zh_cn; do echo -n "$f: "; grep -c '"menu.pjm.tip' src/client/resources/assets/pjmbasemod/lang/$f.json; done
```
Ожидается: во всех пяти файлах по `12`.

- [ ] **Шаг 6: Закоммитить**

```bash
git add src/client/java/ru/liko/pjmbasemod/client/gui/ConnectionSkin.java \
        src/client/java/ru/liko/pjmbasemod/client/gui/ConnectionScreens.java \
        src/client/resources/assets/pjmbasemod/lang/
git commit -m "feat(menu): свои экраны подключения — хром, индикатор и подсказки"
```

---

### Task 6: Документация

**Files:**
- Modify: `CLAUDE.md`

**Interfaces:**
- Consumes: всё готовое из задач 1–5.
- Produces: ничего.

- [ ] **Шаг 1: Описать подсистему в `CLAUDE.md`**

В раздел «Подсистемы (`common/<package>/`)» добавить перед `### role`:

```markdown
### menu
`MenuBackdrop` — слайд-шоу семи фонов (`textures/gui/menu_background_1..7.png`) вместо ванильной
панорамы. Единственный источник фона: его зовёт и `TacticalMainMenuScreen`, и `ScreenPanoramaMixin`,
который глушит `Screen.renderPanorama` — поэтому свой фон стоит на всех экранах без загруженного
мира (настройки, список серверов, подключение, кик). `MenuTiming` — чистая арифметика циклов
(индекс кадра, прогресс кросс-фейда), покрыта `MenuTimingTest`. `PjmPalette` — два цвета, общих
для клиентского GUI и меню-хрома из миксинов.
`PjmConnectionScreen` — интерфейс-маркер, который через миксины реализуют `ConnectScreen`,
`ReceivingLevelScreen` и `DisconnectedScreen`: отдаёт статус и пояснение, `null` в статусе означает
«оставить ванильным» (портальные переходы). Хром рисует клиентский `client/gui/ConnectionSkin`
из `ScreenEvent.Render.Post`, кнопки меняет на `PjmUiButton` `client/gui/ConnectionScreens` в
`ScreenEvent.Init.Post`. Реального процента загрузки в 1.21.1 нет ни у одного из трёх экранов —
индикатор indeterminate. Подсказки: `menu.pjm.tip.1..10` в ротации, `menu.pjm.tip.keybinds`
закреплена первой.
```

- [ ] **Шаг 2: Дополнить список миксинов**

В разделе «Conventions» в строке про миксины дописать после `клиентский AbstractClientPlayerMixin`:
`, ScreenPanoramaMixin (свой фон вместо панорамы), ConnectScreenMixin/ReceivingLevelScreenMixin/DisconnectedScreenMixin (экраны подключения)`.

- [ ] **Шаг 3: Закоммитить**

```bash
git add CLAUDE.md
git commit -m "docs: подсистема menu — фон меню и экраны подключения"
```

---

## Финальная проверка

```bash
./gradlew compileJava && ./gradlew compileClientJava && ./gradlew test
```
Ожидается: BUILD SUCCESSFUL, `MenuTimingTest` — 5 тестов PASS.

Внутриигровая проверка — на стороне пользователя (клиент из этого каталога не запускается, `!` в пути).
Смотреть: главное меню (фон не изменился), настройки и список серверов (панорамы нет, стоит слайд-шоу),
подключение к серверу, загрузка местности, экран кика, переход через незер-портал (должен остаться
ванильным). Доводка вида — по скриншотам.
