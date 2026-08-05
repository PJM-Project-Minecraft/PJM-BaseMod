# Аудит мусора и переусложнения

**Дата:** 2026-08-05
**Метод:** read-only обход всех трёх source set'ов, ресурсов и JSON-конфигов; каждая находка проверена точным grep-паттерном, а не подстрокой.
**Исключено из объёма:** `common/campaign/`, `common/alliance/`, поля расписания `Config.CapturePoints`, `CostEntry` / `VehicleDefinition.cost` — они удаляются переходом на раундовые матчи.

Общий вывод: база опрятная. На 57 тысяч строк Java — около 75 строк мусора и 18 осиротевших бинарников. Раздутых слоёв абстракции и дублирующихся систем нет.

## 1. Осиротевшие текстуры — 18 файлов, ~1.36 МБ

`src/client/resources/assets/pjmbasemod/textures/icon/` — `close`, `equipment`, `food`, `load`, `lock`,
`medicine`, `menu`, `personalization`, `points`, `target`, `unload`, `dead_icon`, `ru_icon`,
`logo_16x16`, `logo_64x64`, `nato_icon`;
`textures/gui/` — `team_oks_background`, `team_okv_background`.

Проверено точным паттерном ссылки (`"имя"`, `icon/имя.png`, `roleIcon("имя"...)`) — ноль совпадений.
Наивный grep по подстроке даёт ложные срабатывания: `load` матчится на `Loadout`, `lock` — на
несвязанные строки. Осторожно: `medic.png` **используется** (`KitScreen.java:178`), а соседняя
`medicine.png` — нет.

Косвенное подтверждение: в ветке `feat/kit-loadout` 11 из этих файлов уже удаляются вручную.

**Риск:** низкий. Ассеты, не код.

## 2. Мёртвый конфиг интеграции с JourneyMap — 4 поля

`Config.java`: `capturePoints.journeymapEnabled` / `journeymapFillAlpha` / `journeymapBorderAlpha` /
`journeymapNeutralColorRgb` — ни один геттер не вызывается за пределами `Config.java`.

Здесь не просто неиспользуемый конфиг, а **прямое противоречие**: собственный оверлей карты
(`client/worldmap/overlay/MapOverlays.java`) держит те же значения хардкодом. `NEUTRAL_COLOR = 0x9B9B9B`
совпадает с дефолтом конфига байт-в-байт, `CONTESTED_COLOR = 0xE0A020` не имеет аналога в конфиге вовсе,
alpha-каналы прописаны построчно. Самодельная карта заменила план интеграции с JourneyMap, а конфиг остался.

Опасность не в десяти лишних строках, а в том, что следующая правка цветов карты пойдёт в конфиг
и молча ничего не изменит.

**Решение:** либо удалить поля, либо довести провод до `MapOverlays`. Как есть — ловушка.

## 3. Ещё 7 мёртвых полей и методов конфига

| Что | Где | Почему мёртвое |
|---|---|---|
| `getModerationDefaultTempBanMinutes()`, `getModerationDefaultMuteMinutes()` | `Config.java:311-312` | `ModerationCommands.executeBan/executeMute` всегда требуют явный `duration` — дефолт не читается никогда |
| `getItemSwitchDisplayTime()` / `hud.itemSwitchDisplayMs` | `Config.java:107` | ноль внешних вызовов |
| `isSquadHud()` / `hud.squadHud` | `Config.java:100` | ноль внешних вызовов (упомянут только как пример в прозе `docs/DEPENDENCIES.md`) |
| `getTeam1Name()`, `getTeam2Name()` | `Config.java:402-406` | тривиальные обёртки над `getTeams()`, который используется напрямую везде |
| `parseTimeToMinute(String)` | `Config.java:422-434` | обслуживал `capturePoints.scheduleWindows` — уходит вместе с ним |

**Итого:** ~25 строк. Риск низкий.

## 4. Осиротевшие ключи локализации — 4 ключа × 5 языков

`gui.pjmbasemod.donate.locked_short`, `gui.pjmbasemod.equipment.wrong_role`,
`pjmbasemod.command.inventory.reloaded`, `pjmbasemod.command.inventory.reload_failed`.

Присутствуют во всех пяти языках, ноль ссылок в коде. Два `inventory.*` никогда и не были подключены:
обработчик `/pjm ... reload inventory` (`PjmCommands.java:339-345`) строит отчёт через
`Component.literal(...)` напрямую.

**Итого:** 20 строк.

## 5. Два мёртвых публичных метода

- `PermissionReady.clear()` (`common/permission/PermissionReady.java:59-61`) — javadoc обещает вызов
  при остановке сервера, но `PjmServerEvents` не подписан ни на `ServerStoppingEvent`, ни на
  `ServerStoppedEvent` вообще.
- `ModerationSavedData.ipBans()` (`common/moderation/ModerationSavedData.java:72-74`) — массовый геттер;
  используется только одиночный `ipBan(String)` в `ModerationService.java:273`.

## 6. Документационный дрейф — самое дорогое по цене ошибки

`CLAUDE.md` инструктирует агентов «сверяйся с реальным кодом, а не с DOCS.md», но сам устарел:

- **`common/capturepoint/`** (853 строки) описан одной фразой «в разработке» внутри раздела `teams`.
  По факту это центральная, полностью проведённая подсистема: тик, полное дерево `/pjm capturepoint`,
  использование в `FactionManagementScreen`, `MapOverlays`, `CapturePointEditor`, `MapScreen`.
  Собственного раздела нет.
- **`common/fleet/`** (401 строка) упомянут мельком в разделе `maptrack`, хотя он центральный для
  лимитов гаража, вайпа, карты и уничтожения техники.
- **Таблица документации** не включает `docs/MISSILE_STRIKES.md`, `docs/SIGNAL_HUNT.md`,
  `docs/WORLDMAP_PORT.md`. Первые два при сверке с кодом точны. Третий описывает архитектуру,
  которой нет: фоновый воркер цвета, `ChunkSnapshot`, `GpuRefreshQueue` — `WorldMapEngine` прямо
  комментирует «фоновый воркер цвета не нужен» и считает всё синхронно.

## 7. Обратная проблема (не мусор, а отсутствующее)

`CustomizationManager.java:29` строит путь `textures/icon/customization/<type>_default.png`,
но каталога `textures/icon/customization/` в ресурсах нет.

## Что проверено и мусором НЕ является

- `ClientPacketProxy` с единственной реализацией — это ровно тот прокси, которым `CLAUDE.md` объясняет
  развязку `main`/`client`. Архитектурная необходимость, не переусложнение.
- `KitAccess` с единственной анонимной реализацией — существует ради тестируемости `LoadoutValidator`
  без Minecraft, и тест реально есть (`LoadoutValidationTest`).
- `RateLimiter` (73 строки) — покрыт тестом, готового скользящего окна в JDK нет, Guava не подключена.
- Пакеты `permission`, `report`, `death`, `wipe`, `serverevent`, `moderation`, `antigrief`, `missile`,
  `mapmarker` — не описаны в `CLAUDE.md`, но полностью обвязаны. Это пробел документации, не мёртвый код.

## Приоритет

1. **Конфиг JourneyMap** (находка 2) — единственная находка, которая активно вводит в заблуждение.
2. **Документационный дрейф** (находка 6) — цена ошибки выше, чем у любых строк кода.
3. **18 текстур** (находка 1) — самое крупное по объёму, риск нулевой.
