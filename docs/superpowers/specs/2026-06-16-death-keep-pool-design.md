# Death-Keep пул предметов — дизайн

Дата: 2026-06-16
Статус: согласован, готов к плану реализации

## Задача

Добавить в конфиг мода список («пул») предметов, которые **не выпадают при смерти игрока**.
Поведение для предметов из пула — локальный `keepInventory`: они не падают на землю,
а остаются у игрока после респавна.

Это **не** связано со складом (warehouse) — там дропа/рандома нет. Речь о ванильном
дропе инвентаря при смерти `ServerPlayer`.

## Поведение (согласовано с пользователем)

- Предметы из пула при смерти **остаются в инвентаре** (keep), а не уничтожаются.
- Матчинг — по **registry-id предмета** и по **тегам** (префикс `#`).
- Матчинг игнорирует NBT/компоненты: «все АК сохраняются» независимо от обвесов.

## Конфиг

Файл: `config/pjmbasemod/config.json` (существующий Gson-конфиг, класс `Config.java`).

Новая секция:

```json
"deathKeep": {
  "enabled": true,
  "items": [
    "superbwarfare:ak_47",
    "tacz:modern_kinetic_gun",
    "#minecraft:swords"
  ]
}
```

- `enabled` (bool, дефолт `true`) — общий выключатель подсистемы.
- `items` (List<String>, дефолт пустой) — записи:
  - без `#` → точное совпадение registry-id предмета (`namespace:path`);
  - с `#` → тег предметов (`#namespace:path`), совпадает любой предмет из тега.

### Изменения в `Config.java`

1. Новый вложенный класс `static final class DeathKeep { boolean enabled = true; List<String> items = new ArrayList<>(); }`.
2. Поле `DeathKeep deathKeep = new DeathKeep();` в `ConfigData`.
3. В `ConfigData.normalize()`: `if (deathKeep == null) deathKeep = new DeathKeep();` и
   `if (deathKeep.items == null) deathKeep.items = new ArrayList<>();`.
4. Геттеры публичного API:
   - `public static boolean isDeathKeepEnabled()` → `data().deathKeep.enabled`;
   - `public static List<? extends String> getDeathKeepItems()` → `data().deathKeep.items`.
5. Перезагрузка — через существующий `Config.reload()` (новых точек reload не требуется).

## Логика

Новая подсистема: пакет `common/death/`, класс `DeathKeepService` с
`@EventBusSubscriber(modid = Pjmbasemod.MODID)`.

### Резолв пула

- Парсим `Config.getDeathKeepItems()` в две коллекции:
  - `Set<ResourceLocation>` точных id предметов;
  - `List<TagKey<Item>>` тегов (для записей с `#`).
- Матч-функция `matches(ItemStack stack)`:
  - `false`, если стек пуст;
  - `true`, если `stack.getItem()` registry-id в множестве id;
  - `true`, если стек входит хотя бы в один из тегов (`stack.is(tag)`);
  - иначе `false`.
- Резолв выполняется лениво на каждом событии смерти из актуального конфига
  (без собственного кеша), чтобы `/pjm reload` сразу действовал. Объём проверок
  невелик (один игрок, ~40 слотов), производительность не критична.

### События

1. `@SubscribeEvent onDeath(LivingDeathEvent)`:
   - ранний выход, если `!Config.isDeathKeepEnabled()`;
   - проверка `event.getEntity() instanceof ServerPlayer player`;
   - проходим по `player.getInventory()` (main + armor + offhand);
   - для каждого совпавшего стека: копируем стек в стэш и **очищаем слот**
     (`setItem(slot, ItemStack.EMPTY)`), чтобы ванильный дроп его не уронил;
   - стэш: `static final Map<UUID, List<ItemStack>> STASH = new HashMap<>()`,
     ключ — UUID игрока.
   - Очистка слотов происходит до того, как ванилла дропнет инвентарь в `die()`,
     поэтому предметы не выпадают вообще.

2. `@SubscribeEvent onClone(PlayerEvent.Clone)`:
   - обрабатываем только `event.isWasDeath()`;
   - берём стэш по UUID нового игрока, возвращаем стеки в инвентарь
     (`player.getInventory().add(stack)`; что не влезло — `player.drop(stack, false)`
     как страховка);
   - удаляем запись из `STASH`.

3. `@SubscribeEvent onLogin(PlayerEvent.PlayerLoggedInEvent)` (страховка):
   - если по какой-то причине осталась «зависшая» запись в `STASH` для этого UUID
     (например, игрок вышел между смертью и респавном) — возвращаем предметы и чистим запись.

### Взаимодействие с `keepInventory`

Если включён ванильный геймрул `keepInventory`, дропа инвентаря нет и `Clone`
копирует инвентарь целиком. Наш обработчик `onDeath` всё равно «вынет» предметы в стэш
и очистит слоты, а `onClone` их вернёт — итог тот же. Поведение остаётся корректным.

## Граничные случаи

- **Выход между смертью и респавном** — страховка в `onLogin` возвращает предметы.
- **Полный инвентарь при возврате** — лишнее роняем рядом с игроком (`player.drop`).
- **Несколько смертей подряд** — каждая запись по UUID перезаписывается/дополняется;
  после возврата запись удаляется.
- **Пустой/выключенный пул** — подсистема ничего не делает.

## YAGNI — чего не делаем

- Без рандома, весов, вероятностей — простой чёрно-белый список.
- Без отдельного JSON-реестра (как warehouse/ranks) — хватает списка в `config.json`.
- Без матчинга по NBT/компонентам — только id и теги.
- Без UI и локализации (нет пользовательских строк).
- Без новых сетевых пакетов (логика чисто серверная).

## Точки интеграции в существующем коде

- `Config.java` — секция `deathKeep` + геттеры (см. выше).
- `common/death/DeathKeepService.java` — новый файл, единственная логика.
- Регистрация — через `@EventBusSubscriber` (как у `PjmServerEvents`), отдельный хаб.
  Альтернатива: добавить обработчики в `PjmServerEvents`, но отдельный сервис чище
  и соответствует шаблону подсистем мода.

## Верификация

- `./gradlew compileJava` — серверная логика и конфиг (всё в `src/main`).
- `./gradlew compileClientJava` — на случай косвенных зависимостей (клиент не затрагивается).
- Внутриигровую проверку (смерть с предметом из пула → предмет не выпал, остался после
  респавна; предмет вне пула → выпал как обычно) выполняет пользователь из пути без `!`.
