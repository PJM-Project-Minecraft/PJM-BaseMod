# Сквады, каналы рации и чистка радиального меню

Дата: 2026-07-26
Статус: утверждено пользователем

## Задача

1. Система сквадов (отрядов) внутри фракции, управление — через круговое (радиальное) меню.
2. Настройка рации в том же меню: громкость + вкл/выкл.
3. Разделить бинды рации: канал сквада — всем, командный канал — только лидерам сквадов
   и командиру/замам (модель Squad).
4. Убрать пункт «Роли» из радиалки у тех, кто не может назначать роли.

Вне этой спеки: клон KeybindAtlas (визуальная карта клавиатуры) — отдельная итерация;
метки сквада на HUD/карте; спавн на лидере сквада.

## 1. Подсистема `common/squad/`

### `Squad`

Изменяемый класс (не record — состав меняется):

| Поле | Тип | Смысл |
|------|-----|-------|
| `id` | `int` | Глобально уникальный, из счётчика в SavedData |
| `teamId` | `String` | Фракция-владелец (scoreboard-команда) |
| `name` | `String` | Позывной из фиксированного списка |
| `leader` | `UUID` | Лидер сквада |
| `members` | `LinkedHashSet<UUID>` | Состав, включая лидера, в порядке вступления |
| `open` | `boolean` | Открытый — вступают сами; закрытый — только по приглашению |

Позывные: `Альфа, Браво, Чарли, Дельта, Эхо, Фокстрот, Гольф, Отель` — при создании берётся
первый свободный в этой фракции. Текстового ввода нет: в радиалке его негде набрать.

### `SquadSavedData extends SavedData`

- `Map<String teamId, Map<Integer id, Squad>> squads`
- `int nextId`
- `Map<UUID player, Map<Integer squadId, Long expiresAtMs>> invites` — приглашения с TTL.

Персистентно (переживает рестарт). Протухшие приглашения выбрасываются лениво при чтении.

### `SquadManager`

Статические операции, все — серверные, все возвращают `boolean`/`Optional` и сами рассылают синк:

- `create(ServerPlayer)` — создаёт сквад во фракции игрока, автор становится лидером.
  Отказ: нет фракции, уже в скваде, достигнут `maxSquadsPerTeam`, свободных позывных нет.
- `join(ServerPlayer, int squadId)` — вступление. Разрешено, если сквад открыт **либо** есть
  действующее приглашение (одноразовое, снимается при вступлении). Отказ при `maxSize`.
- `leave(ServerPlayer)` — выход. Если вышел лидер — лидерство переходит следующему по
  `members`; если сквад опустел — удаляется.
- `disband(ServerPlayer)` — только лидер, распускает сквад.
- `invite(ServerPlayer leader, ServerPlayer target)` — только лидер; цель должна быть из той же
  фракции и вне сквада. Кладёт приглашение с TTL `squad.inviteTtlMinutes` и шлёт цели
  сообщение в чат с кликабельной кнопкой `/pjm squad accept <id>`.
- `kick(ServerPlayer leader, UUID target)` — только лидер, себя выгнать нельзя.
- `setOpen(ServerPlayer leader, boolean open)` — только лидер.
- `transferLeader(ServerPlayer leader, UUID target)` — только лидер, цель должна быть в скваде.
- `squadOf(ServerPlayer)` / `squadOf(MinecraftServer, UUID)` → `@Nullable Squad`.
- `isSquadLeader(ServerPlayer)` — используется правом на командный канал.
- `onPlayerLogin(ServerPlayer)` — шлёт синк.
- `clearAll(MinecraftServer)` — вызывается из `WipeService.wipeAll`.

Игрок, вышедший с сервера, **остаётся** в скваде (сквад — не онлайн-структура, в отличие от
`RadioSpawnManager`). Смена фракции → игрок автоматически покидает сквад
(проверка в `FactionJoinActions` / при вступлении в команду).

### Конфиг: секция `squad`

| Ключ | Дефолт | Смысл |
|------|--------|-------|
| `enabled` | `true` | Выключает подсистему целиком: пункты радиалки скрыты, командный канал доступен только командиру/замам |
| `maxSize` | `9` | Максимум игроков в скваде |
| `maxSquadsPerTeam` | `8` | Максимум сквадов на фракцию |
| `inviteTtlMinutes` | `10` | TTL приглашения |

Клампы в `Config.validate` по образцу секции `faction`.

## 2. Рация: два бинда, два канала

### `RadioChannel` (enum в `common/voice/` или `common/radio/`)

`SQUAD` и `COMMAND`. Кодируется в пакетах как byte/enum-codec.

| Бинд | Канал | Кто может говорить | Кто слышит |
|------|-------|--------------------|------------|
| `SQUAD_RADIO` (новый, дефолт `X`) | `SQUAD` | любой член сквада | остальные члены его сквада |
| `COMMAND_RADIO` (существующий, `Z`) | `COMMAND` | лидеры сквадов фракции + командир + замы | они же |

Игрок вне сквада и без прав командира не может передавать ни по одному каналу
(`SQUAD` — некому, `COMMAND` — нет права). Проксимити-голос SVC не затрагивается.

### Изменения в пакетах

- `RadioSwitchPacket(boolean isPressed, RadioChannel channel)` — C→S.
- `RadioEventPacket(UUID senderId, boolean isStart, RadioChannel channel)` — S→C,
  чтобы HUD подписывал источник («СКВАД» / «КМД»).
- `PjmNetworking.VERSION`: `59` → `60`.

### Изменения в `PjmVoiceChatPlugin`

- `Set<UUID> broadcastingPlayers` → `Map<UUID, RadioChannel> broadcasting`.
- `getTeammates(sender, team)` → `resolveListeners(sender, channel)`:
  - `SQUAD` — `SquadManager.squadOf(sender)`, все члены онлайн кроме отправителя;
  - `COMMAND` — по фракции: лидеры всех сквадов + командир + замы, кроме отправителя.
  - Итерация по `getPlayerList().getPlayers().toArray(...)` сохраняется — вызов идёт из
    потока войсчата, живой список даёт CME (уже исправлялось коммитом 7603cb9).
- `onPlayerStartRadio(ServerPlayer, RadioChannel)` — проверка права на канал; `canUseRadio(player, channel)`
  заменяет `canUseTeamRadio`. `VoicechatBridge` (рефлексия) обновляется под новые сигнатуры.
- Громкость — одна SVC-категория `pjm_radio` на оба канала. Второй ползунок не заводим.

### Клиент

- `RadioManager` держит текущий канал передачи; `tick()` смотрит оба бинда, `COMMAND` имеет
  приоритет при одновременном нажатии. Передача блокируется локальным «выкл» (см. ниже).
- `HudOverlay`/`getRadioSpeakerName` — префикс канала у имени говорящего.

## 3. Радиальное меню

### `Page.MAIN`

- Пункт «Роли» показывается **только** при `ClientRoleState.canAssignRoles()`. У рядового
  игрока пункта нет вовсе (сейчас он есть, но погашен — это и путало).
- Добавляются «Сквад» → `Page.SQUAD` и «Рация» → `Page.RADIO`.
- Оба скрыты, если игрок вне фракции или подсистема выключена (`ClientSquadState.enabled()`).

### `Page.SQUAD`

Вне сквада:
- `Создать сквад` (недоступен при лимите),
- по одному сегменту на сквад фракции: `<Позывной> N/9`, открытые кликабельны, закрытые —
  серые с иконкой замка (клик недоступен, вступление только по приглашению),
- `Назад`.

В скваде (рядовой): `Покинуть сквад`, `Назад`. Центр круга — позывной и состав.

В скваде (лидер), дополнительно:
- `Пригласить <ник>` — цель берётся по наведению курсора на игрока (переиспользуем
  `resolveRoleTarget`, обобщив его в `resolveLookedPlayer`); без цели пункт погашен;
- `Открытый` / `Закрытый` — тумблер;
- `Передать лидерство <ник>` — тоже по наведению, цель должна быть в скваде;
- `Расформировать`.

### `Page.RADIO`

- Пять сегментов громкости: `0 / 25 / 50 / 75 / 100 %`, активный подсвечен цветом действия
  (используем существующий механизм `isActive`).
- `Рация: вкл/выкл` — «выкл» означает громкость 0 **и** блокировку передачи. Отдельного
  хранилища не заводим: состояние выводится из громкости `== 0`.
- `Назад`.

Запись громкости — `VoicechatClient.CATEGORY_VOLUME_CONFIG.setVolume("pjm_radio", v)` +
`save()`, всё в `try/catch (Throwable)`: SVC — мягкая зависимость, класс может отсутствовать.
Обёртка — `client/radio/RadioVolume.java` (get/set, дефолт 1.0 при отсутствии SVC).

## 4. Сеть

| Пакет | Направление | Содержимое |
|-------|-------------|------------|
| `SquadSyncPacket` | S→C | `boolean enabled`, список сквадов фракции (`id`, `name`, `leaderName`, `size`, `open`), `int mySquadId` (-1 — вне сквада), `boolean amLeader`, список ников состава своего сквада |
| `SquadActionPacket` | C→S | `SquadAction action` (CREATE/JOIN/LEAVE/DISBAND/INVITE/KICK/SET_OPEN/TRANSFER), `int squadId`, `UUID target` (nullable), `boolean flag` |
| `RadioSwitchPacket` | C→S | + поле `RadioChannel` |
| `RadioEventPacket` | S→C | + поле `RadioChannel` |

Один action-пакет вместо восьми — сервер валидирует права по action.
Синк рассылается всем членам фракции при любом изменении и на логине.
Клиентское зеркало — `client/squad/ClientSquadState`, обновляется из `ClientPacketHandlersImpl`,
метод добавляется в `ClientPacketProxy` (default noop).

Приглашение доставляется не пакетом, а сообщением в чат с кликабельным
`/pjm squad accept <id>` — GUI приглашений не нужен.

## 5. Команды

`/pjm squad list | create | join <id> | accept <id> | leave | disband | invite <ник> |
kick <ник> | open | close | transfer <ник>`

Плюс админский `/pjm squad clear [фракция]` для аварийной чистки. Дерево — в `PjmCommands`.

## 6. Локализация

Все новые ключи (`gui.pjmbasemod.radial.squad.*`, `gui.pjmbasemod.radial.radio.*`,
`key.pjmbasemod.squad_radio`, `message.pjmbasemod.squad.*`) — во все пять языков:
`ru_ru`, `en_us`, `uk_ua`, `de_de`, `zh_cn`.

## 7. Верификация

`runClient`/`runServer` в этом каталоге не работают (символ `!` в пути), поэтому:

- `./gradlew compileJava` — common;
- `./gradlew compileClientJava` — client;
- валидация всех изменённых JSON (`python3 -m json.tool`);
- логическая проверка `SquadManager` — самопроверка не встраивается: тестового фреймворка в
  проекте нет, добавлять его ради одной подсистемы — за рамками задачи. Ключевые инварианты
  (лидер всегда в составе, пустой сквад удаляется, приглашение одноразовое) проверяются
  пользователем в игре из пути без `!`.

## Порядок реализации

1. `common/squad/` (модель + SavedData + Manager) + секция конфига + вайп.
2. Пакеты + `PjmNetworking` (VERSION 60) + `ClientSquadState`.
3. Каналы рации: enum, пакеты, `PjmVoiceChatPlugin`, `VoicechatBridge`, `ModKeyBindings`,
   `RadioManager`.
4. Радиалка: скрытие «Ролей», страницы `SQUAD` и `RADIO`, `RadioVolume`.
5. Команды `/pjm squad`.
6. Локализация ×5, документация `docs/SQUADS.md`, обновление `CLAUDE.md`.
