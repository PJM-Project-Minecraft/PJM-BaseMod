# Админ-редактор склада (внутриигровой GUI)

Дата: 2026-08-01. Статус: утверждено, реализуется.

## Задача

Весь админ-функционал склада сейчас живёт в `/pjm warehouse …` и в ручной правке
`config/pjmbasemod/warehouse/items.json`. Нужен внутриигровой экран, из которого
настраивается склад целиком, без выхода в консоль и текстовый редактор.

## Границы

| Входит | Не входит |
|--------|-----------|
| Именованные склады: список, создание, удаление, очки пулов `supply`/`raw` | Зона приёма (`reception set/radius`) — остаётся командой |
| Каталог предметов: все поля записи, кроме сырого NBT | Ящики `crates/*.json` — остаются файлами |
| NPC-кладовщики текущего измерения: все настройки, спавн, удаление | Личные бюджеты игроков (`budget`) — остаются командой |

Каталог предметов остаётся **общим** для всех складов (как сейчас). Разница между
складами делается существующими рычагами: `allowedCategories`/`teamRestriction` у NPC,
`allowedTeams`/`allowedRoles`/`minRank` у записи предмета.

## Архитектура

### Сервер

- **`WarehouseAdminSnapshot`** (record, `common/warehouse/`) — три списка:
  склады `(id, supply, raw)`, полные записи каталога, NPC измерения игрока
  `(entityId, позиция, дистанция, настройки)`. `write`/`read` по образцу `WarehouseSnapshot`.
- **`WarehouseAdminService`** — единственная точка входа. Собирает снапшот и применяет
  действия. Каждый вход проверяет существующую ноду `WarehousePermissions.ADMIN`;
  своих проверок прав не заводит.
- **`WarehouseItemRegistry`**:
  - `upsertToConfig(def)` — заменяет запись по `id` в `items.json`, если её нет — дописывает.
    `appendToConfig` из `captureAndAdd` схлопывается в неё.
  - `applyField(def, key, value)` — статический switch по ключам, которые уже понимает
    `additem` (`name`, `quantity`, `category`, `max`, `refund`, `roles`, `teams`, `rank`,
    `rolelock`, `lockmode`) плюс `pool`, `cost`, `permission`, `access`, `approval`.
  - `applyFieldAndSave(defId, key, value)` и `recaptureAndSave(server, defId, stack)`.
  - Захват предмета из стека вынесен в общий приватный `applyStack`, которым пользуются
    и `captureAndAdd`, и `recaptureAndSave`.
- **`WarehouseItemDefinition`** — недостающие сеттеры (`setPool`, `setDisplayCategory`,
  `setPointCost`, `setRequiresApproval`, `setItemId`) и `clearItemSource()`
  (сбрасывает `itemNbt`/`tacz`/`taczId` перед повторным захватом).
- **`QuartermasterEntity`** — геттеры полей режима раздатчика.

Правка записи, пришедшей из legacy-каталога `items/<id>.json`, создаёт перекрывающую
запись в `items.json` — порядок загрузки уже такой. Удаление такой записи невозможно
(файл удаляется руками), сервер сообщает об этом в чат.

### Сеть (`VERSION` 69 → 70)

Два пакета на весь редактор:

- **C→S `WarehouseAdminActionPacket(Action action, String target, String key, String value, int amount)`**
  — enum-действие по образцу `CapturePointEditorActionPacket`:
  `REFRESH`, `WAREHOUSE_CREATE`, `WAREHOUSE_DELETE`, `POINTS_SET`, `ITEM_CAPTURE`,
  `ITEM_RECAPTURE`, `ITEM_SET`, `ITEM_DELETE`, `NPC_SPAWN`, `NPC_DELETE`, `NPC_SET`.
  У NPC-действий `amount` — entityId, у `POINTS_SET` — значение очков,
  у `ITEM_CAPTURE` — цена.
- **S→C `WarehouseAdminSyncPacket(snapshot)`** → `ClientPacketProxy.warehouseAdminSync`.
  Экран не открыт — открывается, открыт — обновляется. Флага «open» нет.

Каждое действие сервер завершает отправкой свежего снапшота. Следствие: на клиенте нет
«грязного» состояния и кнопки «Сохранить» — поле применяется по Enter/переключению,
экран всегда показывает то, что реально лежит на сервере.

### Клиент

`WarehouseAdminScreen extends PjmBaseScreen`, три вкладки в хедере. Открытие:
`/pjm warehouse edit` **и** кнопка «Редактор» в углу обычного `WarehouseScreen`
(рисуется при `mc.player.hasPermissions(2)`; сервер всё равно перепроверяет ноду).

Форма предмета — таблица дескрипторов поля (подпись, тип, ключ, текущее значение) и один
цикл рендера/кликов на все типы. Типов три: `TEXT`/`INT` (правятся общим «кочующим»
`EditBox`), `CYCLE` (кнопка перебирает фиксированный список), `BOOL` (тумблер).
Добавить поле = строка в таблице.

Списки ролей и команд — строка через запятую, как в `additem roles=a,b`: сервер
нормализует и молча отбрасывает неизвестные значения с предупреждением в лог.

Сырые `itemNbt`/`components`/`tacz` показываются одной строкой только для чтения;
менять предмет — кнопкой «Заменить предмет из руки».

## Проверка

`./gradlew compileJava compileClientJava` + валидация JSON языков.
JUnit-тест на чистую функцию слияния записи в JSON-конфиг (соседи по `src/test`:
`WarehouseTradePolicyTest`, `WarehousePoolCategoryTest`). Внутриигровую проверку делает
пользователь — `runClient` из этого каталога не работает (символ `!` в пути).

## Локализация и документация

Ключи во все пять языков. Раздел «Редактор» в `docs/WAREHOUSE.md`, упоминание в `CLAUDE.md`.
