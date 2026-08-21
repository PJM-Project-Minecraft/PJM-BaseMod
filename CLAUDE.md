# CLAUDE.md

Инструкции для Claude Code при работе в этом репозитории.

## Project

Ты Senior разработчик, PJM BaseMod (`pjmbasemod`, group `ru.liko`) — тактический PvP-мод для **Minecraft 1.21.1 / NeoForge 21.1.172 / Java 21**. Базовый код-нейм `WRB-BaseMod`. Основной язык общения и комментариев — **русский**.

## Build & verify commands

```bash
./gradlew compileJava        # сборка common (src/main)
./gradlew compileClientJava  # сборка client (src/client)
./gradlew build              # полная сборка трёх JAR + datagen
./gradlew runData            # datagen → src/generated/resources (вливается обратно в main)
./gradlew verifySourceSetBoundaries verifyServerJarContents  # строгая проверка разделения
```

**`runClient` / `runServer` НЕ РАБОТАЮТ из этого каталога.** Путь содержит `!Curseforge Mods`, символ `!` ломает dev-лаунчер NeoForge на bootstrap: `IllegalArgumentException: Invalid package name: '!MSD'`. Ограничение пути, не кода. **Верификация — `compileJava` + `compileClientJava` + валидация JSON.** Внутриигровую проверку (GUI, телепорт, кастомные дименшены) выполняет пользователь из пути без `!`.

## Source set architecture (критично)

Три source set'а → три JAR:

| Source set | Путь | Назначение |
|------------|------|------------|
| `common` | `src/main` | Общие типы и серверная gameplay-логика для integrated/dedicated server |
| `client` | `src/client` | GUI, рендер, ввод — зависит от `main` |
| `server` | `src/server` | Только dedicated-server entrypoint и dedicated-only адаптеры |

**Жёсткое правило:** `client`/`server` могут импортировать `main`, но **`main` НИКОГДА не импортирует `client`** (ломается dedicated-server JAR).

Развязка через **прокси**: `PjmNetworking.CLIENT` — интерфейс `ClientPacketProxy` (по умолчанию `NOOP`). `ClientInit.onClientSetup` подменяет его на `ClientPacketHandlersImpl`. Весь S→C код в common вызывает `CLIENT.someMethod(packet)`, не зная о клиентских классах.

### Как выбирать source set для нового кода

`main` упаковывается и в client JAR, и в server JAR. Это намеренно: клиент Minecraft содержит
integrated server, поэтому gameplay-менеджеры, `SavedData`, серверные события, авторитетные проверки
C→S пакетов, сущности, реестры и сетевые snapshots должны работать из `src/main`. Большой объём
серверной логики в `main` не означает, что она стала клиентской.

В `src/server` кладётся только dedicated-only поведение: отдельный entrypoint, интеграция с
процессом dedicated server или адаптер, который не должен запускаться в одиночной игре. Перенос
обычной gameplay-логики в `src/server` сломает integrated server.

В `src/client` обязательно лежат:

- GUI, HUD, рендер, ввод, звук и локальные настройки;
- client-state и клиентские кэши, даже если это чистые Java-классы без Minecraft-импортов;
- все mixin-классы из секции `client` mixin-конфига;
- любые классы с `net.minecraft.client`, Blaze3D, LWJGL или импортом
  `ru.liko.pjmbasemod.client`;
- все `assets/**`: текстуры, модели, локализация, звуки и шейдеры.

Клиентские mixin-классы хранятся в `src/client/java/ru/liko/pjmbasemod/mixin/`; общий mixin JSON
может оставаться в `src/main/resources`, потому что его секция `client` не применяется на dedicated
server. В `src/main/resources` также остаются `data/**`, metadata и общие/server mixin-конфиги.

Граница проверяется двумя задачами:

- `verifySourceSetBoundaries` запрещает client runtime-ссылки в `main`/`server` и `assets` в
  common resources; она запускается перед `compileJava` и входит в `check`;
- `verifyServerJarContents` открывает собранный server JAR и запрещает в нём client-пакеты и
  `assets/**`; она входит в `build`.

Если проверка упала, не добавляй исключение без архитектурной причины. Перемести клиентскую
реализацию в `src/client`, а для вызова из common используй существующий seam (`ClientPacketProxy`)
или небольшой общий интерфейс/immutable snapshot без клиентских типов.

## Точки входа

- `ru.liko.pjmbasemod.Pjmbasemod` (`@Mod`, MODID `pjmbasemod`) — регистрирует `DeferredRegister`-ы (`PjmItems`, `PjmEntities`, `PjmSounds` в `common/init/`), сетевые пакеты, config.
- `client/ClientInit` (`@EventBusSubscriber Dist.CLIENT`) — ставит клиентский прокси, регистрирует рендеры сущностей, кейбайндинги.
- `server/ServerInit` — серверная точка входа.
- `Config.java` (корень пакета, не в `common/init/`) — NeoForge Config с секциями: `general`, `hud`, `teams` (TEAM_JOIN_COMMANDS), `garage`, `fleet`, `faction`, `squad`, `antigrief`, `moderation`, `logging`, `baseZone`, `commands`, `capturePoints`, `match`, `stamina`, `weapons` (лимит переноса: 1 основной + 1 вторичный ствол TACZ, вторичка задаётся `secondaryGunTypes`), `backend` (синхронизация рангов с Launcher).

## Сетевой слой

`common/network/PjmNetworking` регистрирует все пакеты. **`VERSION` (сейчас 100) — бампать при изменении состава пакетов.** Пакеты — records в `common/network/packet/` со `STREAM_CODEC`.

- **C→S**: обрабатываются в `common/network/handler/ServerPacketHandlers` или напрямую в менеджерах (`GarageManager`).
- **S→C**: маршрутизируется через `ClientPacketProxy` → `client/network/ClientPacketHandlersImpl`.

Добавляя пакет: создать record-payload → зарегистрировать в `PjmNetworking` → (для S→C) добавить метод в `ClientPacketProxy` + реализацию.

## События

Всё через `@EventBusSubscriber`. Главный server-side хаб — `common/event/PjmServerEvents`:

- `onLogin` — рассылает первичную синхронизацию подсистем, вызывает `*.onPlayerLogin`.
- `onPlayerTick` (`PlayerTickEvent.Post`) — тик-сервисы: `FactionCommanderService`, `RoleService`, `LobbyService`, `FactionMenuService`. **Отложенные действия (телепорт при входе) — здесь, не в `onLogin`**: на логине entity ещё не полностью заспавнен.
- `onServerTick` (`ServerTickEvent.Post`) — `FactionOrderManager`, `ModerationService`, `VehicleFleetManager`, менеджеры карты, матча, гаража, деплоя и ралли.
- `onServerStarted` — `reload()` датапак-регистров + startup-команды из конфига, `RankService.onServerStarted`.

## Подсистемы (`common/<package>/`)

### faction
`FactionSelectionSavedData`, `FactionSelectionSnapshot` — выбор фракции (scoreboard-команда).
`FactionMenuService` — управляет GUI выбора фракции и отряда; роль на этом экране не выбирается,
после вступления сервер назначает `CombatRole.DEFAULT`. `TeamBalanceService` разрешает выбирать только одну из наименее
численных публичных сторон; `teams.inviteOnly` в расчёт не входят.
`FactionCommanderService`, `FactionCommanderSavedData`, `CommanderElection`, `CommanderVote` —
**выборный** командир фракции (модель Squad): заявиться вправе только лидер отряда; единственный
лидер онлайн получает пост сразу, иначе первая заявка открывает окно `commander.voteSeconds`, в
котором заявляются и голосуют лидеры отрядов. Победитель — большинство голосов, при равенстве
(и при нуле голосов) заявившийся раньше. Пост снимается тиком раз в секунду, как только командир
перестал вести отряд (распустил/вышел/передал лидерство/вышел с сервера). Снятие голосованием —
строгое большинство лидеров онлайн, снятому кулдаун `commander.reapplyCooldownMinutes`;
добровольный отказ кулдауна не даёт. Подсчёт голосов — в `CommanderVote`, чистом классе **без
импортов Minecraft**, покрытом юнит-тестами (образец — `common/match/MatchRules`). Состояние
выборов (`CommanderElection`) непeрсистентно, живёт в памяти. Точки входа: пункт «Командование»
радиалки (виден только лидерам отрядов) и `/pjm commander apply|vote|resign|votekick|status`;
`/pjm faction commander set` остался аварийным путём и отказывает не-лидеру отряда.
Ракетный удар (`MissileStrikeManager`) гейтится «командир или OP» и сидит на общем на фракцию
кулдауне `commander.strikeCooldownMinutes` (ключ `команда|@commander` в `MissileStrikeSavedData`).
Конфиг-секция `commander` (voteSeconds, reapplyCooldownMinutes, strikeCooldownMinutes) —
[`docs/FACTION_COMMANDER.md`](./docs/FACTION_COMMANDER.md).
`FactionJoinActions` — действия при вступлении в фракцию.
`FactionPermissions` — права.
`FactionInviteSavedData` — приглашения в закрытые фракции (`teams.inviteOnly` в конфиге): teamId → (ник → срок, TTL `faction.inviteTtlMinutes`). Выдаёт командир/зам с правом INVITE/админ — вкладка «Приглашения» в GUI управления или `/pjm faction invite|uninvite|invites` (OP может указать фракцию явно). Закрытая фракция на экране выбора рисуется с замком; серверная проверка — в `FactionMenuService.handleSelection`, приглашение одноразовое. Помимо приглашений — постоянный whitelist в конфиге (`teams.whitelist`: id фракции → список ников): вписанные игроки вступают без приглашения (переживает сброс раунда).
`FactionOrderSavedData`, `FactionOrderManager` + enum `OrderType` (TEXT/ATTACK/DEFEND) — приказ фракции: свободный текст либо боевая задача по точке захвата. Разовое уведомление + постоянная HUD-плашка у всех членов команды; у боевого приказа цель подсвечивается на карте мира пульсирующей обводкой и пилюлей типа. Выдача — вкладка «Приказ» (переключатель типа + список точек) или ПКМ по точке на карте мира. Выполнение: ATTACK — точка перешла к команде (хук в `CapturePointManager`, приказ снимается сам), DEFEND — точка осталась своей к истечению TTL; XP (`faction.orderCompleteXp`) получают те, кто в зоне задачи (`faction.orderZoneRadius` вокруг bbox точки). Клиент: `ClientFactionOrderState`, `FactionOrderHudOverlay`.
`FactionMenuService.managedTeam(actor)` — **единственная** проверка прав фракции: возвращает свою
команду, если игрок её командир либо OP, иначе `null`. Заместителей, заявок на снабжение и экрана
управления фракцией больше нет; приглашения и кик идут командами `/pjm faction invite|kick`,
роли — пунктом «Роли» радиалки, приказ — ПКМ по точке на карте мира. Конфиг-секция `faction`
(orderMaxLength, orderDefaultTtlMinutes, orderMaxTtlMinutes, orderZoneXpMultiplier, inviteTtlMinutes).

### menu
`client/gui/MenuBackdrop` — слайд-шоу семи фонов (`textures/gui/menu_background_1..7.png`) вместо ванильной
панорамы. Единственный источник фона: его зовёт и `TacticalMainMenuScreen`, и `ScreenPanoramaMixin`,
который глушит `Screen.renderPanorama` — поэтому свой фон стоит на всех экранах без загруженного
мира (настройки, список серверов, подключение, кик). `common/menu/MenuTiming` — чистая арифметика
циклов (индекс кадра, прогресс кросс-фейда), покрыта `MenuTimingTest`.
`common/menu/PjmPalette` — два цвета, общих для клиентского GUI и меню-хрома из миксинов.
`common/menu/PjmConnectionScreen` — интерфейс-маркер, который через миксины реализуют `ConnectScreen`,
`ReceivingLevelScreen` и `DisconnectedScreen`: отдаёт статус и пояснение, `null` в статусе означает
«оставить ванильным» (портальные переходы). Хром рисует клиентский `client/gui/ConnectionSkin`
из `ScreenEvent.Render.Post`, кнопки меняет на `PjmUiButton` `client/gui/ConnectionScreens` в
`ScreenEvent.Init.Post`. Реального процента загрузки в 1.21.1 нет ни у одного из трёх экранов —
индикатор indeterminate. Подсказки: `menu.pjm.tip.1..10` в ротации, `menu.pjm.tip.keybinds`
закреплена первой.

### role
`RoleService`, `RoleSavedData` — боевая роль игрока (enum `CombatRole`). Игроков во фракции
без роли не бывает: нет записи (новичок, сброс, смена фракции) → `CombatRole.DEFAULT` = штурмовик.
Дефолт виртуальный (в `RoleSavedData` не пишется) — не занимает слот лимита и не запускает
кулдаун смены роли; вне фракции роли нет вовсе (`currentRole` → `null`).
`RoleLimitRegistry` — `config/pjmbasemod/roles/limits.json`: лимит мест на фракцию (`teams`)
и минимальное звание роли (`ranks`, общее для всех фракций). Гейт по званию — в
`RoleService.assignRoleTo`, единственной точке назначения роли; OP его обходит, командир нет.
`RolePermissions` — проверки прав роли.

### rank
`RankService`, `RankSavedData`, `RankRegistry`, `RankDefinition`, `RankConfig`, `RankSnapshot` — система XP и ранга. JSON-конфиг из `config/pjmbasemod/ranks/`.
Ранг даёт перки выносливости (`staminaMax`/`staminaRegenPerSecond`); `null` в поле → значение из `config.json`.
`RankService.adminBadge` — бейдж администрации (OP ≥ 2) иконкой `rangs/admin.png` из того же
bitmap-шрифта `rank_icons` (глиф U+E010, константа `RankService.ADMIN_GLYPH`). Рисуется везде, где
показывается звание: чат (`ChatService.decorate`), TAB (`PjmServerEvents.onTabListName`) и
тактический TAB-оверлей (`TacticalTabOverlay` строку собирает сам и опознаёт админа по глифу в
присланном display name — как `[КМД]`/`[сокр]`). От настроек рангов не зависит.

**За что дают XP и где это настраивается** (везде 0 = источник выключен, хардкода нет).
**В фазе BATTLE все источники ниже копят личный счёт раунда, а не XP** — XP по ним выдаётся
один раз, в фазе RESULTS (см. `### match`); вне боя и при `match.enabled = false` начисление
мгновенное, как раньше:

| Причина (`reason` в логе) | Настройка |
|---|---|
| `kill` / `teamkill` | `ranks.json` → `enemyKillXp` / `teamKillXp` |
| `vehicle` (уничтожена техника врага) | `ranks.json` → `enemyVehicleDestroyXp` |
| `capture_point` (захват точки, всем в полигоне) | `ranks.json` → `sectorCaptureXp` |
| `radio_spawn` (возрождение на твоей рации) | `ranks.json` → `radioSpawnXp` |
| `revive` (поднял сокомандника из нока, мод Trauma) | `ranks.json` → `revivePlayerXp` |
| `order_complete` (выполнен приказ фракции) | `config.json` → `faction.orderCompleteXp` |
| `match_win` (победа фракции в раунде) | `config.json` → `match.winnerXpBonus` |
| `match_score` (конвертация личного счёта в конце раунда) | `config.json` → `match.scoreToXpMultiplier` |
| `admin` | `/pjm rank addxp\|setxp` | Синхронизируется пакетами `RankSyncPacket` / `RankXpPacket`.

### backend
`BackendClient`, `SyncQueue` — зеркалирование ранга/XP в Postgres инфраструктуры Launcher по
HTTP (заголовок `X-Game-Secret`). Своей БД у мода нет: авторитетен `RankSavedData`, бэкенд —
витрина для дашборда и бота. Правки извне идут очередью `player_xp_adjustments`, мод их поллит
и применяет через `RankService.addXpDirect`/`addXpOffline`. Весь HTTP работает на отдельном
daemon-планировщике, игровой тик сеть не ждёт. Конфиг-секция `backend` описана в
[`docs/BACKEND_SYNC.md`](./docs/BACKEND_SYNC.md).

### garage
`GarageManager`, `GarageSavedData`, `GarageTerminalSavedData`, `GarageTerminalSettings` — управление гаражами.
`VehicleRegistry`, `VehicleDefinition`, `StoredVehicle`, `CostEntry` — JSON-реестр техники.
`GaragePermissions`, `GarageSnapshot`, `GarageType` — права и снапшот для GUI.
`GarageType`: `GROUND` / `AVIATION` — два типа гаражей с раздельными слотами.
`NotebookItem` — предмет, размещающий терминал-«ноутбук» (`NotebookEntity`, GeckoLib).
**Техника оплачивается тикетами фракции, а не предметами**: `CostEntry`/`VehicleDefinition.cost`
удалены, `supplyCost` — реальная цена в тикетах (списывается и при заказе сборки, и при
уничтожении машины, там с `match.vehicleTicketMultiplier`). Сорвавшаяся сборка возвращает тикеты
(`MatchManager.refundTickets`), ремонт бесплатен, выбывшей фракции гараж закрыт. Цена ноль =
бесплатно: OP, игрок вне фракции и **весь гараж при `match.enabled = false`**.
Пул техники: терминал, привязанный к **именованному гаражу** (`/pjm garage create|delete|garages|team|bind|unbind`,
реестр в `GarageSavedData.named`, ключ `garage:<id>`) → его пул; гараж с фракцией открывается только ей.
Непривязанный терминал → общий пул команды (`team:<id>`) либо личный (`player:<uuid>`).
Очередь `PendingCraft` — сборки И ремонты (сдача повреждённой техники: полный починенный NBT + таймер
по доле урона). Конфиг-секция `garage`: enabled, assemblySlots (параллельные сборки на тип), repairSecondsPerFullHealth.
Готовность сборки/ремонта объявляется всей фракции; очередь видна в GUI
(лента с прогресс-барами в нижней полосе экрана, нормировка — по `QueueEntry.totalSeconds`).
Аварийная очистка: `/pjm garage pending list|clear [фракция]`.
Клиентский экран: `client/gui/screen/GarageScreen` — панель 600×340 на `PjmBaseScreen`,
вёрстка по образцу `KitScreen`: рельс слева (сегмент `Сборка|Гараж|В поле`, поиск, чипы
категорий), 3D-превью по центру (драг мышью крутит модель), карточка ТТХ справа, кнопки
действий в нижней полосе. **Клик по строке рельса — выбор, а не действие.** Отбор строк —
чистый `GarageFilter` (без импортов Minecraft, покрыт `GarageFilterTest`). ТТХ карточки
снимаются на клиенте с превью-сущности через `common/compat/SbwVehicleStats` (ПР, класс,
места, вооружение, двигатель, батарея) — по сети не гоняются; брони там нет, в SBW это
`DamageModifiers`, помеченный `@ServerOnly`. Вкладка «В поле» — техника фракции, уже
выехавшая в мир (`GarageSnapshot.FieldEntry` из `VehicleFleetSavedData`; чужой команде
список не отправляется). Тикеты в шапке берутся из `ClientMatchState`, не из снимка.
Дизайн: [`docs/superpowers/specs/2026-08-07-garage-screen-redesign-design.md`](./docs/superpowers/specs/2026-08-07-garage-screen-redesign-design.md).

### inventory
`InventoryLimitService`, `InventoryLimitRegistry`, `InventoryLimitConfig` — блокировка слотов инвентаря.
`SlotMixin` — инжект в `Slot.mayPickup` / `Slot.mayPlace`, запрещает взаимодействие с заблокированными слотами.
Синхронизируется `LockedSlotsPacket` (S→C). Клиентское зеркало: `client/inventory/LockedSlotsClientState`.

### kit
`KitRegistry`, `KitConfig`, `KitDefinition`, `KitWeapon`, `KitAttachment`, `KitFixedItem` — киты ролей
из `config/pjmbasemod/kits/kits.json`. Кит = снаряжение `CombatRole`, отдельной системы классов нет.
`recon` — отдельная роль; legacy-id `sniper` мигрирует в неё кит, лоадаут, сборки оружия,
лимиты и сохранённую роль. `support` аналогично принимает legacy-id `machine_gunner`.
Слоты: основное оружие + пистолет, броня/curios, `class_item` специалиста и `grenade`
(метательная взрывчатка WarBornExplosives) выбираются игроком;
остальное — фиксированный список роли. У оружия SuperbWarfare в `class_item` тип боеприпаса
определяется автоматически, настраивается только `ammoCount`; все боеприпасы выдаются вне hotbar.
У многозарядных систем (РПГ, ПТУР) тип боеприпаса можно открывать **по званию** — поле `ammo`
записи снаряжения: белый список типов (`KitAttachment`, тот же record, что у обвесов) с `minRank`
у каждого; кандидаты берутся у самого ствола (`SbwGunCompat.ammoOptions`), выбор игрока лежит
в `Loadout.ammo` и ревалидируется фоллбэком на первый доступный.
`curio:arms` — обязательный слот повязки: пустой/устаревший выбор сервер заменяет первой доступной записью пула;
клиент не показывает для него вариант «Без предмета».
`Loadout` + `KitLoadoutStore` — выбор игрока в `config/pjmbasemod/kits/loadouts.json` (**JSON, не SavedData**),
свой лоадаут на каждую роль. `LoadoutValidator` + `KitAccess` — ревалидация против пула, звания и фракции:
недоступная запись не отказывает в выдаче, а падает на первую доступную.
`KitManager.issue` — единственная точка выдачи (`RESPAWN` | `MENU`): чистит инвентарь кроме пула
`deathKeep`, надевает броню в слоты брони, пропускает заблокированные `InventoryLimitRegistry` слоты,
патроны выводит из данных ствола. Меню (`KitScreen`, бинд `K`) открывает **сервер** после проверки
`BaseZoneManager.isInsideOwnZone` — переодеться можно только в своей зоне базы; на респавне кит
выдаётся автоматически везде, включая спавн на рации. Редактор — `KitAdminScreen` + `KitAdminService`
(`/pjm kit edit`, нода `pjmbasemod.kit.admin`): пул по ролям, захват ствола из руки, белый список
обвесов с кандидатами от TACZ и гейтом по званию. Слоты обвесов, совместимость, патрон, ёмкость
магазина и режимы огня берутся у TACZ (`TaczCompat`), а не описываются в конфиге —
[`docs/KITS.md`](./docs/KITS.md).

### teams
`Teams` (пакет `common/teams/`) — резолв боевых команд (фракций) через ванильный **scoreboard**:
- `Teams.resolvePlayerTeamId(ServerPlayer)` → id команды или null
- `Teams.all()` → `List<Config.ConfiguredTeam>` с `.id()`
- `Teams.displayName/color/normalize/isCombatTeam` — утилиты для отображения команд.
Ранее назывался `FrontlineTeams` и жил в пакете `common/frontline/`; система захвата линии фронта (`FrontlineManager`/`SavedData`/`Chunk`/`Sector`/`BlueMap`/`JourneyMap`/`HudOverlay`) и система регионов (`RegionManager`/`SavedData`) **удалены** — заменяются подсистемой точек захвата (`common/capturepoint/`, в разработке).

### match
`MatchManager`, `MatchSavedData`, `MatchPhase`, `MatchRules` — раундовые матчи поверх точек
захвата. Фазы по кругу LOBBY → STAGING → BATTLE →
RESULTS (`MatchManager.onServerTick` при `match.enabled = true`; обычные **переходы фаз** проверяются
раз в секунду, дедлайн BATTLE — каждый тик; **дренаж и проверка последнего выжившего — каждый тик**, чтобы исход раунда не
зависел от того, каким стоком списан последний тикет); у
каждой из **трёх** фракций пул тикетов (ресурс респавнов, стартовое значение помнится
пофракционно — знаменатель полосы HUD), утекающий из пяти стоков — смерть игрока в бою
(небоевые смерти — зона базы, `/kill` — бесплатны), выход из игры в бою
(`match.ticketsPerCombatLogout`), потеря точки захвата, уничтожение техники, пассивный дренаж
по отставанию в точках (`MatchRules.drain`, плацдармы — точки, привязанные к зоне базы — в счёт
точек не идут); на нуле фракция выбывает (`MatchManager.eliminateTeam`), её
точки уходят в нейтраль, а игроки до конца боя становятся vanilla-spectator
(`MatchSpectatorService`; прежний режим возвращается в новом раунде или при выключении матчей).
Выбывает и фракция, которую все покинули дольше чем
на `match.abandonGraceSeconds` (`checkAbandonedTeams`; отсчёт в памяти, после рестарта заново).
Раунд кончается, когда осталась одна невыбывшая
фракция либо истекло время боя (после `0:00` захват и остальные боевые события уже не принимаются;
победитель по числу точек, при равенстве — по накопленным
точко-секундам владения, затем по тикетам, строго больше второго места,
`MatchRules.timeoutWinner`; исторические метрики выбывших сторон из тайбрейка исключаются). Простой сервера дольше 30 секунд не засчитывается раунду:
`absorbDowntime` сдвигает дедлайны фаз на его длину. Сброс раунда (`resetRound`) чистит
поле боя (`WipeService.resetForRound`) и разводит по фазе LOBBY — **ранги и XP не трогаются**,
персистентны.
Отсчёт LOBBY держится гейтом `MatchRules.lobbyGate`: `match.minPlayers` выбравших сторону,
игроки минимум в двух фракциях, у каждой заселённой фракции есть завершённая зона базы;
закрытый гейт отменяет и уже начатый отсчёт. На входе в BATTLE фракции с пустым ростером
помечаются выбывшими (`markNonParticipants` — «не играет в этом раунде»), а смена уже выбранной
стороны в бою запрещена (`MatchManager.canJoinTeam`, гейт в обоих путях `FactionMenuService`).
**Сценарии** (`Scenario`, `ScenarioRegistry`, `config/pjmbasemod/scenarios/*.json`) — пресет
раунда: стороны с тикетами и стартовой техникой, расстановка владельцев точек, длительность боя,
режим. Фракция вне `sides` в раунде не играет (нет на экране выбора, помечается выбывшей на
старте), точка вне `points` выключена (`MatchManager.isPointActive` — гейт в `CapturePointManager`
и в подсчёте точек). Пустой `points` расстановку не переопределяет, пустой каталог сценариев —
рабочее состояние (играем по снимку `startingOwners`). Ротация — `match.rotation`, индекс в
`MatchSavedData`, сдвигается при сбросе раунда.
**Режим `MatchMode.INVASION`** — асимметричный штурм: ровно две стороны с ролями
`attacker`/`defender`, храповик взятых точек (`MatchSavedData.lockedPoints`), дренаж выключен,
таймаут отдаёт победу обороне, победа атаки — все отбираемые точки (`MatchRules.invasionWinner`).
Гейт лобби умеет окна расписания (`match.scheduleWindows`, локальное время сервера, окно через
полночь одной строкой) — причина `schedule` в `MatchRules.lobbyGate`, чистая проверка
`MatchRules.withinSchedule` покрыта `ScheduleWindowTest`.
Команды `/pjm match status|on|off|start|end|snapshot|scenario [check|<id>]|skip|reload|tickets`.
Предпросмотр экрана итогов без раунда — `/pjm debug open match_results [игрок]`
(`MatchManager.previewResults`: мир даёт фракции, лестницу званий и XP, счёт выдуман, прибавка
подобрана под пересечение ближайшего порога). Подробности — [`docs/MATCH.md`](./docs/MATCH.md).
HUD боя — `MatchHudOverlay`: лента вверху по центру (иконка и имя своей фракции, зелёная
полоса своих тикетов, коробки точек захвата с буквами по `order` в цвете владельца, красные
полосы противников заливкой справа налево, таймер фазы). `MatchSyncPacket` собирается
**адресно**: поле `myTeamId` говорит клиенту, чья полоса своя, `myRole`/`myScore` — роль в
Invasion и личный счёт. Под лентой строка «роль · сценарий · счёт»; свой счёт по ходу боя виден
ещё и в TAB на своей строке (чужой не присылается вовсе). Иконки фракций — по соглашению
`textures/icon/team/<teamId>.png`, файла нет → квадрат цветом команды (`PjmOptionalIcons`).
Личный счёт раунда: в фазе BATTLE `RankService.addXp` кладёт дельту в `MatchSavedData.RoundStat`
(счёт + убийства/смерти/захваты) вместо XP; в фазе RESULTS `MatchManager.finishRound`
конвертирует счёт (`MatchRules.scoreToXp`, множитель `match.scoreToXpMultiplier`), добавляет
`match.winnerXpBonus` победителям и шлёт адресный `MatchResultsPacket` → `MatchResultsScreen`
(страницы с автолистанием: прогресс с анимацией XP по лестнице званий, топ-3 с моделями
игроков, итоговая таблица и — если каталог сценариев не пуст — **голосование за сценарий
следующего раунда**: три кандидата по ротации, `MatchVotePacket`/`MatchVoteSyncPacket`, голосуют
только игравшие (боевая фракция либо набранный счёт), выход снимает голос, итог
считает `MatchRules.voteWinner` и применяет `resetRound` вместо сдвига ротации; ничья и ноль
голосов дают первого кандидата, то есть прежнее поведение). Счёт и статистика не зависят от
`ranks.enabled`: гейт `RankService.rewardsActive` пропускает дельты в бою и при выключенных
рангах, а `recordCapture` считается до проверки `sectorCaptureXp`. Прямой путь мимо счёта — `RankService.addXpDirect` (админ-команды
и сама конвертация), для офлайн-игроков — `addXpOffline`: выход до конца раунда заработанное
не сжигает. В фазе RESULTS лента HUD не рисуется — её заменяет экран.

### basezone
`BaseZone`, `BaseZoneSavedData`, `BaseZoneManager` — зоны базы (блочный AABB с Y +
owner-команда). Враг в чужой зоне получает полноэкранное предупреждение с отсчётом
и погибает от кастомного `DamageType` `pjmbasemod:base_zone`, если не вышел. OP и
creative/spectator игнорируют защиту. Внутри зоны **всем**, включая владельцев,
запрещено применять развёртывание и метательную взрывчатку (миномёт, дроны, мины,
гранаты) — список `baseZone.blockedItems`, гейт `BaseZoneManager.shouldCancelUse` в
`PlayerInteractEvent.RightClickItem`/`RightClickBlock`. Конфиг-секция `baseZone` (enabled,
countdownSeconds, blockExplosions, blockedItems). Команды `/pjm basezone`. Enforcement — серверный, в
`PjmServerEvents.onPlayerTick`. К зоне привязывается **точка захвата**
(`CapturePointSavedData.Entry.baseZone`, ПКМ по точке на карте → «Зона базы») — стартовый
плацдарм цепочки: владелец берётся у зоны, точка неотбираемая
(`CapturePointManager.baseZoneOwner`/`forceBaseOwner`). Документация —
[`docs/BASE_ZONE.md`](./docs/BASE_ZONE.md).

### squad
`Squad`, `SquadSavedData`, `SquadManager` — отряды внутри фракции: позывные из фиксированного
пула (alpha…hotel) + необязательное имя от лидера (`Squad.setName`, 24 символа), лидер,
открытые/закрытые, приглашения с TTL. Персистентно, чистится сбросом раунда матча; смена фракции
выкидывает из отряда. Управление — экран `client/gui/screen/SquadScreen` (открывается пунктом
«Отряд» радиалки) и `/pjm squad`. Конфиг-секция `squad` (enabled, maxSize, maxSquadsPerTeam,
inviteTtlMinutes). Рация разделена на два канала (`RadioChannel`): `FACTION` (бинд `X`, слышит
**вся фракция**) и `COMMAND` (бинд `Z`, лидеры отрядов + командир/замы). Слушателей считает
`SquadManager.listeners`, вещание — `PjmVoiceChatPlugin`. Громкость канала — страница
«Рация» в радиалке (`RadioVolume` → категория SVC `pjm_radio`). Пункт «Роли» в радиалке
виден только тем, кто может назначать роли — [`docs/SQUADS.md`](./docs/SQUADS.md).

### stamina
`StaminaService` — выносливость игрока: серверная, **не персистентная** (при входе шкала полная).
Трата — бег **или** плавание (за секунду, в `PjmServerEvents.onPlayerTick`; не складываются —
плавание в ванилле требует зажатого спринта), прыжок (`LivingJumpEvent`,
до сервера долетает через `handleMovePlayer`) и удар в ближнем бою (`AttackEntityEvent`).
Факт движения считается по сдвигу координат за тик (`State.stepSqr`), а не по
`getDeltaMovement()` — у серверного игрока он почти всегда ноль, из-за чего бег не тратил ничего.
Шкала и восстановление берутся у ранга (`ranks.json`), при `null`/выключенных рангах — из секции
`stamina`. Восстановление после паузы `regenDelaySeconds`. На нуле — истощение: сервер снимает спринт и вешает
Slowness, клиент (`ClientStaminaState.enforce` в тике `ClientEvents`) гасит клавиши бега/прыжка —
движение игрока авторитетно у клиента, сервером его не остановить. Синк — `StaminaSyncPacket`
(только при изменении процента/флага), HUD — `StaminaHudOverlay`: 10 сегментов по центру над
компасом, клиент сам сглаживает присланный процент и проявляет/гасит шкалу альфой (полная шкала
не рисуется, но исчезает не рывком), при истощении сегменты пульсируют красным. Конфиг-секция `stamina`.

### maptrack
`MapTrackService` — слой живых тиммейтов, техники и дронов фракции на полноэкранной карте. Своих
реестров не заводит: люди — онлайн-состав scoreboard-команды (минус спектейторы и ванишнутые),
техника — записи `VehicleFleetSavedData` своей команды (позиция берётся у живой сущности,
иначе `lastPos` записи) плюс техника, в которой сидит тиммейт (фоллбэк при `fleet.enabled=false`).
Дроны PJM-Drones (`fpvdrone`) — прямо из мира через `common/compat/PjmDronesCompat`: реестра у них
нет, борт живёт обычной сущностью. Мод не даёт борту умереть (при уроне health форсится в 1,
аппарат ложится обломком), но вместе с падением отпускает тикет чанка — упавший вдали обломок
уходит в выгруженный чанк и из обхода мира пропадает. Поэтому `MapTrackService.lastSeen` помнит
последнюю позицию; запись снимается, только когда чанк той позиции **загружен**, а борта в нём
нет (подобрали) — иначе выгрузка чанка была бы неотличима от подбора. Кэш в памяти, рестарт
обломки стирает (`ponytail:` в коде). Типов мода нет ни на компиляции, ни в рантайме (его jar на
classpath BaseMod'а не лежит) — борта опознаются по id типа (`fpvdrone:drone`,
`fpvdrone:loitering_munition`), владелец читается из NBT (`OwnerUUID` / `Owner`); оба контракта
персистентные, то есть стабильнее сигнатур классов. Фракция берётся у **живого владельца**, а не
пишется борту при запуске: сменил сторону — борт уехал с карты бывших союзников.
Вид метки едет в пакете строкой (`MapTrackSyncPacket.Vehicle.kind`) и читается клиентом двояко:
**без двоеточия** — имя тактического маркера (`vehicle`, `drone`) → `marker_<kind>.png`, тинтуется
цветом фракции; **с двоеточием** — id предмета (`fpvdrone:mavic_drone`) → рисуется его инвентарная
иконка как есть, **без тинта** (весь смысл — отличить FPV от «Мавика» и «Ланцета», перекраска в
цвет команды это бы и стёрла). Предмет борта резолвится на сервере таблицей `DroneType` → предмет
в `PjmDronesCompat.DRONE_ITEMS` — зеркало `ModItems.droneItemFor`, вызвать оригинал нельзя.
Подпись борта — **ник пилота** (`Vehicle.name`), название борта дописывает клиент из предмета
(локализация у него, а не у сервера): выходит «DJI Mavic 3 Pro · Лихо». Борта подписаны на любом
зуме, техника — с `scale >= 2.0`: техники бывают десятки и её подписи сливаются, бортов единицы.
Незнакомый тип борта, неизвестный маркер и отсутствующий арт падают на общую метку
(`MapOverlays.markerFor`/`iconItem` через `PjmOptionalIcons`), а не на розово-чёрный квадрат.
Раз в секунду из `PjmServerEvents.onServerTick` каждой команде уходит свой `MapTrackSyncPacket`;
чужой команде пакет не отправляется вовсе. Клиент: `ClientMapTrackState` (интерполяция между
снимками) → `MapOverlays.drawTeammates`/`drawVehicles`. Свой отряд — акцентный цвет + ник,
остальная фракция — цвет команды, ник на зуме `scale >= 2.0`. Командир фракции отображается
золотой звездой, лидер отряда — общей с `KitScreen` пиктограммой `special_force.png` из
`CombatRoleIcons`; статус приходит в `Mate.marker`,
а собственный маркер использует те же правила через клиентские commander/squad-снимки.

### radiospawn
`RadioSpawnManager` — спавн на радейках (как Radio Backpack в Arma Reforger): живой сокомандник
с надетым `warbornrenewed:backpack-ussr-radio` в curio-слоте «back» — мобильная точка возрождения
фракции. Слоты (`MAX_ACTIVE = 3` на фракцию) занимают онлайн-носители в порядке появления,
пересчёт раз в секунду в `onServerTick`; вытесненные видят статус в actionbar. При смерти уходит
`RadioSpawnListPacket` со списком носителей, выбор возвращается `RadioSpawnSelectPacket` и
применяется телепортом в `PlayerRespawnEvent`; носитель получает XP (`ranks.json` → `radioSpawnXp`).
После возрождения рация уходит на перезарядку `SPAWN_COOLDOWN_SECONDS = 20` секунд (карта
`COOLDOWNS`, проверка авторитетно серверная) — на экране смерти такая рация остаётся в списке
серой кнопкой с локальным отсчётом. Состояние **не персистентно**: живёт в памяти, слоты
восстанавливаются по факту онлайна. Curios — мягкая зависимость, без мода спавн просто не работает.

### vanish
`VanishService` — ваниш админа: игрок пропадает из TAB и из мира для всех, кроме себя и других
админов (`hasPermissions(2)`). Админы видят ванишнутых в мире и в TAB с приставкой `[V]`
(через `PlayerEvent.TabListNameFormat` + `refreshTabListName`), поэтому к ним работает обычный `/tp`.
Сущность скрывается через `ServerPlayerMixin` (`broadcastToPlayer` → `false`, `ChunkMap`
снимает парность сам); TAB — рассылкой `ClientboundPlayerInfoRemovePacket`. Состояние —
сессионный набор + флаг в `PERSISTED_NBT_TAG` (переживает релог). Команда `/pjm vanish [цель]`
(алиас `/vanish`).

### dimension
`PjmDimensions`, `LobbyService` — кастомные дименшены через datapack JSON.
Пара файлов: `data/pjmbasemod/dimension/<name>.json` + `data/pjmbasemod/dimension_type/<name>.json`.
В Java: `ResourceKey<Level>` → `server.getLevel(key)`.
Платформы/структуры ставятся кодом (`LobbyService.ensurePlatform`), не генератором.

### chat
`ChatService`, `ChatMode` — режимы чата.
Клиент: `client/chat/ClientChatModeState`.

### voice / radio (client-only)
`common/voice/` — `PjmVoiceChatPlugin`, `VoicechatBridge` (Simple Voice Chat integration, `compileOnly`).
`client/radio/` — `RadioManager`, `PjmVoiceChatClientPlugin`, `RadioStaticSoundInstance`, `VoiceChatBridge`, `VoiceChatActionBarHud`.
Сервер: `RadioAudioProcessor` (`common/audio/`), пакеты `RadioEventPacket`, `RadioSwitchPacket`.

### customization
`CustomizationManager`, `CustomizationOption`, `CustomizationType` — кастомизация (скины/цвета техники).

### compat
`SbwVehicleClassifier` — SuperBWarfare определение типа техники.
`TaczCompat`, `TaczIntegration` — мост к TACZ (сборка стволов, опознание, тип, индекс ганпака). Обвесы,
поставленные модом при выдаче ствола, несъёмны: слоты пишутся в `CUSTOM_DATA`
(`common/inventory/AttachmentLockService`), запрет — миксинами в обработчики пакетов TACZ
(`TaczAttachmentUnloadMixin`, `TaczAttachmentRefitMixin`, конфиг `pjmbasemod.tacz.mixins.json`,
`required=false`). Свои обвесы в свободные слоты игрок ставит и снимает свободно.
`client/compat/WarBornGuardCompat` — клиентская совместимость WarBorn Guard.

## Клиентские state-классы (зеркала)

Каждая подсистема имеет клиентский singleton-state в `src/client/.../client/<subsystem>/`:
`ClientFactionCommanderState`, `ClientFrontlineState`, `ClientRankState`, `ClientRoleState`,
`ClientRegionState`, `LockedSlotsClientState`, `ClientChatModeState`.
Обновляются из `ClientPacketHandlersImpl` при получении sync-пакетов.

## Клиентские GUI

**Экраны** (`client/gui/screen/`): `FactionSelectionScreen`, `GarageScreen`, `TacticalMainMenuScreen`, `RadialMenuScreen` (радиальное меню выбора).
GUI — кастомные `Screen` **без `AbstractContainerMenu`**.
Полноэкранные меню наследуют **`PjmBaseScreen`** (`client/gui/screen/`): автоматическое масштабирование панели через `PoseStack`, чтобы не вылезала за края при любом разрешении. Рисуй в `renderScaled()`, мышь — в `*Scaled`-методах. Подробности и шаблон — [`docs/GUI_SCREENS.md`](./docs/GUI_SCREENS.md).

**Оверлеи** (`client/gui/overlay/`): `FrontlineHudOverlay`, `RankHudOverlay`, `HudOverlay`, `NotificationOverlay`, `VoiceChatOverlay`, `CustomHotbarOverlay`, `CancelVanillaHotbar`.

**Утилиты**: `PjmGuiUtils`, `PjmUiSounds`, `PjmUiButton` (виджет), `GuiItemIcons`.

**Кейбайндинги**: `client/input/ModKeyBindings`.

## Персистентность

Состояние мира — ванильный **`SavedData`**: `*SavedData` классы. Доступ через `level.getDataStorage().computeIfAbsent(...)`. Каждый класс — per-world сохранение. Примеры: `FactionSelectionSavedData`, `GarageSavedData`, `GarageTerminalSavedData`, `RankSavedData`, `RoleSavedData`, `FactionCommanderSavedData`.

## Конфигурируемые JSON-регистры

Загружаются из `config/pjmbasemod/<subsystem>/` (НЕ из ресурсов мода), читаются через Gson:
`VehicleRegistry`, `KitRegistry`, `RoleLimitRegistry`, `RankRegistry`.
Перезагружаются на `ServerStartedEvent` и через `/pjm ... reload`.

## Команды

Brigadier-дерево: `common/command/PjmCommands` (корень `/pjm`).
Регистрация через `RegisterCommandsEvent`.

## Локализация

5 языков: `src/client/resources/assets/pjmbasemod/lang/ru_ru.json`, `en_us.json`, `uk_ua.json`, `de_de.json`, `zh_cn.json`. При добавлении ключа — **во все пять**.

## Опциональные зависимости

`geckolib` (required — используется для `NotebookEntity`), `voicechat`/Simple Voice Chat (`compileOnly`), `journeymap` (client), `bluemap`, `superbwarfare`, `tacz`. Soft-deps загружаются через `common/compat/` и `client/compat/`.

**PJM-Drones (`fpvdrone`) — особый случай:** его jar на classpath нет вовсе (собирается отдельным
репозиторием, `build/libs` пуст). Интеграция идёт без единого его типа — по id сущности и ключам
NBT (`PjmDronesCompat`). Так BaseMod собирается независимо: добавлять `compileOnly files(...)` на
чужой сборочный артефакт значит завязать свою сборку на порядок сборки соседнего репозитория.

## Шаблон новой подсистемы (по образцу garage)

1. `common/<name>/` — `*Manager` + `*Registry` (JSON) + `*SavedData` + `*Snapshot` + `*Permissions`
2. Пакеты: `Open*Packet` (S→C), `*SyncPacket` (S→C), action-пакеты (C→S) в `common/network/packet/`
3. Регистрация в `PjmNetworking`, бамп `VERSION`
4. Метод в `ClientPacketProxy` (default noop) + реализация в `ClientPacketHandlersImpl`
5. `client/gui/screen/*Screen` (extends `Screen`, без ContainerMenu)
6. Клиентский state-класс `client/<name>/Client*State`

## Документация (`docs/`)

Актуальная документация по подсистемам, сверенная с кодом:

| Файл | О чём |
|------|-------|
| [`docs/ROLES.md`](./docs/ROLES.md) | Система боевых ролей: назначение через radial menu, лимиты. |
| [`docs/KITS.md`](./docs/KITS.md) | Система китов: кит как снаряжение роли, `kits.json` и `loadouts.json`, выдача и ревалидация, экран игрока и редактор, интеграция с TACZ. |
| [`docs/FACTION_COMMANDER.md`](./docs/FACTION_COMMANDER.md) | Роль командира фракции (`КМД`), отдельная от XP-званий. |
| [`docs/SQUADS.md`](./docs/SQUADS.md) | Отряды внутри фракции, приглашения, каналы рации (отряд/командный), страницы радиального меню. |
| [`docs/MATCH.md`](./docs/MATCH.md) | Раундовые матчи: фазы, тикеты, выбывание, конфиг match. |
| [`docs/GUI_SCREENS.md`](./docs/GUI_SCREENS.md) | Руководство по полноэкранным `Screen`-меню с масштабированием (`PjmBaseScreen`). |
| [`docs/DEPENDENCIES.md`](./docs/DEPENDENCIES.md) | Зависимости фронтенда: что UI ожидает от мода, импорты по слоям. |
| [`docs/BACKEND_SYNC.md`](./docs/BACKEND_SYNC.md) | Зеркалирование ранга/XP в Postgres инфраструктуры Launcher, конфиг `backend`, эндпоинты. |

## Предостережение по DOCS.md

`DOCS.md` и `docs/` — **идеализированная** документация: описывают классы и команды (`DynamicDimensionManager`, `PjmCommonEvents`, `/pjm dimension`), которых в коде **нет**. Сверяйся с реальным кодом, а не с DOCS.

## Conventions

- Команды/состояние игроков — через ванильный **scoreboard** (`Teams.resolvePlayerTeamId`, `Teams.all()`, пакет `common/teams/`). Классов `PjmPlayerData`/`PjmPermissions` нет.
- `SoundEvents` в моде = собственный `SoundEvent` (не ванильный `Holder<SoundEvent>`). Передавай напрямую в `level.playSound(...)`, без `.value()`.
- Гаражи двух типов: `GarageType.GROUND` и `GarageType.AVIATION` — раздельные слоты и терминалы.
- Mixins (пакет `mixin/`, конфиг `pjmbasemod.mixins.json`): `SlotMixin` (блокировка инвентаря), `ServerPlayerMixin` (ваниш через `broadcastToPlayer`), клиентский `AbstractClientPlayerMixin`, ScreenPanoramaMixin (свой фон вместо панорамы), ConnectScreenMixin/ReceivingLevelScreenMixin/DisconnectedScreenMixin (экраны подключения). Миксины в чужие моды — отдельными конфигами с `required=false`: `pjmbasemod.sbw.mixins.json` (SuperbWarfare), `pjmbasemod.tacz.mixins.json` (TACZ, несъёмные обвесы).

## Git и контроль версий

После каждой успешной итерации предлагай закоммитить изменения.

---

## Семантический поиск по коду (Qdrant) — ОБЯЗАТЕЛЬНО

Кодовая база проиндексирована в локальном Qdrant. **Любой поиск «по смыслу»
(«где реализовано X», «как работает Y») начинай со скилла `semantic-code-search`**,
а не с перебора grep/Glob по каталогам:

```bash
/home/liko/Разработка/Qdrant/qdrant.sh search -p pjm-basemod "захват контрольной точки"
```

Выдаёт путь:строку и фрагмент — дальше читай файлы точечно. Grep используй только
для точных идентификаторов/строк, которые уже известны (`GarageSyncPacket`, `PjmDimensions.LOBBY`).
После крупных изменений переиндексируй: `qdrant.sh index pjm-basemod`. Если Qdrant не
запущен (`qdrant.sh status`) — подними его (`qdrant.sh start`), а не откатывайся на grep.
