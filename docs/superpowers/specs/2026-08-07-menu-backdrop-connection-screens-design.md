# Свой фон вместо панорамы и экраны подключения

Дата: 2026-08-07

## Задача

1. Убрать ванильную панораму Minecraft со **всех** экранов без загруженного мира — вместо неё
   рисуется то же слайд-шоу, что уже стоит фоном главного меню.
2. Заменить своими три экрана подключения: `ConnectScreen` (соединение с сервером),
   `ReceivingLevelScreen` (загрузка местности), `DisconnectedScreen` (кик/разрыв).

Список серверов (`JoinMultiplayerScreen`) и настройки остаются ванильными — им меняется только фон.

## Что уже есть

- `client/gui/screen/TacticalMainMenuScreen` — своё главное меню, подменяет `TitleScreen` в
  `ClientEvents.java:47` через `ScreenEvent.Opening`. Внутри — слайд-шоу из семи текстур
  `textures/gui/menu_background_1..7.png` с предзагрузкой и кросс-фейдом (`SLIDE_DURATION = 10000`,
  `FADE_DURATION = 2000`).
- Миксины проекта живут в `src/main/java/ru/liko/pjmbasemod/mixin/`, клиентские перечислены в
  секции `client` файла `pjmbasemod.mixins.json`.

## Факты из исходников 1.21.1 (сверено, не по памяти)

- `Screen.renderPanorama(GuiGraphics, float)` — `protected`, вызывается ровно из двух мест:
  `Screen.renderBackground` (при `minecraft.level == null`) и
  `ReceivingLevelScreen.renderBackground` (ветка `Reason.OTHER`). Один миксин закрывает оба.
- `ConnectScreen.status` — приватное поле `Component`, обновляется по ходу соединения; кнопка
  «Отмена» добавляется в `init`.
- `ReceivingLevelScreen` ждёт `BooleanSupplier levelReceived` — **процента загрузки в 1.21.1 нет**,
  только «готово/не готово». Прогресс-бар 0–100 % там нарисовать невозможно.
- `DisconnectedScreen` — чистая ваниль на `LinearLayout` из `StringWidget`, `MultiLineTextWidget` и
  кнопки; своего `render` не имеет. Причина лежит в `details.reason()`.

## Архитектура

Ограничение: миксины лежат в `src/main`, а `main` не имеет права импортировать `src/client`.
Значит рендер-хелперы, которые зовут миксины, тоже живут в main — как `SkinManagerMixin` зовёт
`common/customization/PlayerSkinClientCache`. Обратное направление (`client → main`) легально,
поэтому `TacticalMainMenuScreen` спокойно импортирует хелперы.

### Новый пакет `common/menu/`

| Класс | Ответственность |
|---|---|
| `MenuBackdrop` | Слайд-шоу: список из 7 текстур, предзагрузка по одной за кадр, таймер, кросс-фейд. Публичный `render(GuiGraphics, int width, int height)`. Состояние статическое — фон непрерывен при переходах между экранами. |
| `ConnectionSkin` | Хром трёх экранов: вуаль, лого + вордмарк + акцент-черта, нижняя панель с версией, ротация подсказок, indeterminate-индикатор, крупный статусный текст. Публичный `render(GuiGraphics, Font, int w, int h, Component status, @Nullable Component detail)`. |
| `PjmPalette` | Два цвета, которые нужны по обе стороны границы source set'ов: `ACCENT = 0xFFFFB020`, `TEXT_IDLE = 0xFFB8BDC4`. |

Первые две — client-only по факту вызова (миксины бьют только по клиентским классам), но физически
в main. Палитра не дублируется: `PjmGuiUtils.ACCENT` и `TacticalMainMenuScreen.COLOR_TEXT_IDLE`
становятся ссылками на `PjmPalette` — 19 файлов клиента, зовущих `PjmGuiUtils.ACCENT`, при этом не
меняются. Строка версии собирается через `ModList` — main-safe.

### Миксины (все в `pjmbasemod.mixins.json`, секция `client`)

| Миксин | Инъекция |
|---|---|
| `ScreenPanoramaMixin` | `Screen.renderPanorama` @HEAD cancellable → `MenuBackdrop.render(...)` + `ci.cancel()`. Ванильные `renderBlurredBackground`/`renderMenuBackground` после него отрабатывают как обычно — они и дают читаемость на настройках и списке серверов. |
| `ConnectScreenMixin` | Аксессор на `status`; `render` @HEAD cancellable → `ConnectionSkin.render(...)` + отрисовка виджетов; в `init` @TAIL кнопка «Отмена» переносится в нижнюю панель. |
| `ReceivingLevelScreenMixin` | `render` @HEAD cancellable → `ConnectionSkin` со статусом `multiplayer.downloadingTerrain`. Срабатывает только при `Reason.OTHER`: портальные фоны (незер/энд) — часть игрового перехода, не трогаются. |
| `DisconnectedScreenMixin` | `render` @HEAD cancellable → `ConnectionSkin` с заголовком и `details.reason()` в красном акценте. Ванильные `StringWidget`/`MultiLineTextWidget` в `init` не добавляются, кнопка возврата остаётся и переносится в нижнюю панель. |

### Правка существующего кода

`TacticalMainMenuScreen` теряет `BACKGROUNDS`, `TEX_WIDTH/TEX_HEIGHT`, `SLIDE_DURATION`,
`FADE_DURATION`, `preloadIndex`, `allTexturesPreloaded`, `slideshowStartTime`,
`preloadNextTexture()`, `renderSlideshowBackground()` (~50 строк) — вместо них вызов
`MenuBackdrop.render(...)`.

## Компоновка экранов подключения

```
[слайд-шоу на весь экран, поверх — тёмная вуаль ~0xA0]
 лого + PROJECT/MINECRAFT + акцент-черта        ← левый верх, как в главном меню
                    СОЕДИНЕНИЕ С СЕРВЕРОМ       ← крупный статус по центру
                    ▬▬▬▬▬▬▭▭▭▭▭                 ← indeterminate-индикатор
                    Подсказка: ...              ← ротация подсказок
 ▸ ОТМЕНА                          ver. PJMBASEMOD x.y.z   ← нижняя панель
```

Строки по экранам:

| Экран | Статус | Дополнительно | Кнопка |
|---|---|---|---|
| `ConnectScreen` | поле `status` (соединение / вход / передача) | — | «Отмена» (ванильное действие) |
| `ReceivingLevelScreen` | `multiplayer.downloadingTerrain` | — | нет |
| `DisconnectedScreen` | `title` экрана | причина из `details.reason()`, красный акцент | «В меню» / «В список серверов» (ванильное действие) |

**Индикатор** — indeterminate: акцентный сегмент бежит по направляющей ~200 px, период ~1.2 с,
фаза от `Util.getMillis()`. Реального процента ни один из трёх экранов не даёт, полоса 0–100 %
была бы враньём.

**Подсказки** — ключи `menu.pjm.tip.1` … `menu.pjm.tip.10` во всех пяти lang-файлах
(`ru_ru`, `en_us`, `uk_ua`, `de_de`, `zh_cn`). Темы: рация как мобильный респавн, тикеты фракции,
отряды и каналы рации, боевые роли и киты, зона базы, гараж на тикетах, командир фракции,
точки захвата, выносливость, приказы фракции. Смена каждые 6 с с фейдом; стартовый индекс
случайный при открытии экрана, дальше по кругу.

**Закреплённая подсказка про бинды** — отдельный ключ `menu.pjm.tip.keybinds`, не участвует в
ротации: показывается первой на каждом экране подключения (первые 6 с), дальше начинается обычная
ротация. Причина: дефолты `ModKeyBindings` (`H` радиальное меню, `K` кит, `X`/`Z` рации фракции и
командования, `M` карта, `Y` режим чата, `N` модерация) конфликтуют с биндами TACZ и SuperbWarfare
из сборки — игрок, не заглянувший в настройки, половину функций мода просто не откроет. Текст
ведёт в «Настройки → Управление → PJM BaseMod».

## Обработка ошибок

- Текстура фона не загрузилась → `MenuBackdrop` падает на сплошную заливку `0xFF000000`
  (поведение уже есть в `renderSlideshowBackground`, переносится как есть).
- Ключ подсказки отсутствует → `Component.translatable` вернёт сам ключ; строка подсказки
  рисуется только если непустая.
- Миксины помечены `require = 1`: несовпадение сигнатуры — падение на старте, а не тихая ваниль.

## Проверка

- `./gradlew compileJava` + `./gradlew compileClientJava`.
- Валидация пяти lang-файлов (JSON) и `pjmbasemod.mixins.json`.
- Внутриигровая проверка — на стороне пользователя: клиент из этого каталога не запускается
  (`!` в пути ломает dev-лаунчер). Доводка вида — по скриншотам трёх экранов, не по описанию.

## Вне объёма

- `JoinMultiplayerScreen` и `OptionsScreen` своими не делаем — им меняется только фон.
- Свой арт под экраны подключения не рисуем: переиспользуются те же семь фонов слайд-шоу.
- Портальные фоны `ReceivingLevelScreen` (`NETHER_PORTAL`, `END_PORTAL`) остаются ванильными.
