# Переход с вайповой кампании на раундовые матчи (Squad-модель)

**Дата:** 2026-08-05
**Статус:** дизайн утверждён, ждёт плана реализации

## Проблема

Сейчас мод живёт недельной кампанией (`common/campaign/`): удерживаемые точки тикают VP
раз в `campaign.vpIntervalMinutes`, через `campaign.durationDays` объявляется победитель по
максимуму VP и выполняется полный вайп сезона — `WipeService.wipeAll` сносит ранги, гараж,
флот, фракции, роли, отряды и командование.

Четыре независимые проблемы этой модели:

1. **Цикл слишком длинный.** Неделя — не игровая сессия. Игрок не видит ни начала, ни конца.
2. **Вайп убивает прогресс.** Ранги и XP исчезают раз в неделю; накопительной ценности нет.
3. **Нет условия победы.** VP капают фоном, победу решает таймер, а не действия игроков.
4. **Нет структуры раунда.** Нет подготовки, старта, итогов, ротации — всё идёт непрерывно.

## Решение

Раундовые матчи по модели Squad: раунд на 40–90 минут, тикеты как ресурс респавнов,
явное условие победы, ротация сценариев, полный сброс поля боя между раундами. Прогресс
игрока (ранг и XP) становится персистентным и раунды переживает.

### Что переживает раунд

| Переживает | Сбрасывается при старте нового раунда |
|---|---|
| Ранги и XP (`RankSavedData`) | Членство во фракции (scoreboard-команды) |
| Лоадауты китов (`loadouts.json` — настройка игрока, а не прогресс) | Отряды, командир, замы, приказы, заявки, гауптвахта |
| Админ-разметка: зоны базы, терминалы гаража, геометрия точек, скины, баны | Техника в гараже и флоте, предметы на карте |
| | Роли (`RoleSavedData`), владельцы точек захвата |

### Что удаляется

| Удаляем | Почему |
|---|---|
| `common/campaign/` — `CampaignManager`, `CampaignSavedData` | VP и недельный таймер заменяются тикетами и фазами |
| `common/alliance/` — `Alliances`, `AllianceSavedData` | решение пользователя; `Alliances.friendly(a, b)` в 6 файлах схлопывается в сравнение строк |
| `CampaignSyncPacket`, `client/campaign/ClientCampaignState`, `CampaignHudOverlay` | заменяются match-аналогами |
| `CostEntry`, `VehicleDefinition.cost` | техника оплачивается тикетами фракции, а не предметами |
| `Config.Campaign` | заменяется секцией `match` |
| `capturePoints.scheduleEnabled/scheduleWindows/scheduleLastState/autoEnableMinPlayers/autoEnableIgnoreTeam` и `CapturePointManager.evaluateSchedule` | расписание и порог онлайна переезжают в `match` — теперь ими управляет условие выхода из фазы лобби |

Файлы, где `Alliances` используется и требует правки:
`BaseZoneManager`, `CapturePointManager`, `CampaignManager` (удаляется целиком),
`PjmCommands`, `PjmServerEvents`, `RadioSpawnManager`.

## Архитектура

Новая подсистема `common/match/` по шаблону мода (Manager + SavedData + Registry + пакет + клиентский state).

```
MatchPhase       enum: LOBBY, STAGING, BATTLE, RESULTS
MatchSavedData   фаза, дедлайн фазы (epoch ms), id текущего сценария, индекс ротации,
                 тикеты по фракциям, множество выбывших фракций
MatchManager     тик раз в секунду из PjmServerEvents.onServerTick; переходы фаз,
                 дренаж, списание/возврат тикетов, старт и сброс раунда
Scenario         неизменяемая модель сценария (сторона → тикеты и стартовая техника, точка → стартовый владелец)
ScenarioRegistry загрузка config/pjmbasemod/scenarios/*.json через Gson, reload на ServerStartedEvent
```

Единственная точка изменения тикетов — `MatchManager.spendTickets(server, teamId, amount, reason)`
и `MatchManager.refundTickets(...)`. Все подсистемы ходят через неё, чтобы выбывание фракции,
логирование и синхронизация были в одном месте.

### Фазы

| Фаза | Что происходит | Условие выхода |
|---|---|---|
| **LOBBY** | все игроки в `PjmDimensions.LOBBY` на платформе `LobbyService`; открыт экран выбора фракции; захват точек выключен | внутри окна `match.scheduleWindows` (или окон нет) **И** всего боевых игроков онлайн ≥ `match.minPlayers` **И** истёк `match.lobbySeconds` |
| **STAGING** | телепорт каждого в зону базы своей фракции; выход из зоны заблокирован; формируются отряды, раздаются роли, выдаются киты; заспавнен стартовый пул техники сценария; захват выключен | истёк `match.stagingSeconds` |
| **BATTLE** | захват включён; тикеты текут по всем четырём источникам | осталась одна невыбывшая фракция **ИЛИ** истёк `battleMinutes` сценария |
| **RESULTS** | экран итогов у всех; начислен `match.winnerXpBonus` победителю | истёк `match.resultsSeconds` → сброс раунда → LOBBY |

Фазы LOBBY и STAGING нужны не только между раундами: игрок, зашедший в середине BATTLE,
проходит выбор фракции штатным `FactionMenuService` и спавнится в зоне базы своей фракции.
Фаза матча при этом не меняется.

При `match.enabled = false` машина фаз не тикает вовсе, а `capturePoints.enabled` остаётся
под ручным управлением команды `/pjm capturepoint` — захват работает ровно как сегодня.
Это же состояние — путь отката, если раундовая модель не зайдёт.

### Сброс раунда

Выполняется на выходе из RESULTS, в `MatchManager.resetRound`:

1. `WipeService.resetForRound(server)` — сегодняшний `wipeAll` **минус** `RankSavedData.clearAll()`.
   Метод `wipeAll` переименовывается: он больше не «вайп», а сброс поля боя.
2. Точки захвата приводятся к пресету следующего сценария (`CapturePointSavedData`), рассылается
   `broadcastMapSync`. На этапе 1, пока сценариев нет, пресетом служит текущая расстановка владельцев,
   снятая при первом старте матча и сохранённая в `MatchSavedData`.
3. Все игроки снимаются со scoreboard-команд.
4. Если `match.clearEntitiesOnReset` — удаляются техника (`SbwVehicleClassifier.isVehicleEntity`) и `ItemEntity` во всех измерениях.
5. Ротация сдвигается на следующий сценарий, фаза → LOBBY.

Отдельная команда `/pjm rank wipe` (ручной сброс рангов админом) остаётся — персистентность
рангов означает лишь то, что раунд их не трогает.

## Тикеты

Пул на фракцию, стартовое значение задаёт сценарий. Четыре стока:

| Сток | Хук | Настройка |
|---|---|---|
| Смерть игрока | `PjmServerEvents.onLivingDeath` (уже есть) | `match.ticketsPerDeath` |
| Потеря точки | `CapturePointManager.handleCaptureComplete`, списывается **прежнему** владельцу | `match.ticketsPerPointLoss` |
| Уничтожение техники | `SbwVehicleDestroyMixin` (уже есть); фракция и цена берутся из `FleetRecord.teamId` / `defId` → `VehicleDefinition.supplyCost` | `match.vehicleTicketMultiplier` |
| Пассивный дренаж | тик `MatchManager` раз в `match.drainIntervalSeconds` | `match.drainPerPointBehind` |

Формула дренажа: для каждой невыбывшей фракции списывается
`drainPerPointBehind × (точки лидера − свои точки)`. У лидера множитель нулевой — он не течёт.

Списание идёт **на смерть**, а не на респавн: иначе «умер и вышел из игры» обходится бесплатно.
Нок мода Trauma смертью не является, подъём сокомандника тикетов не стоит.

### Выбывание и конец раунда

Тикеты фракции ≤ 0 → фракция выбывает:

- её точки становятся нейтральными;
- её рации перестают быть точками возрождения (`RadioSpawnManager`);
- её игроки телепортируются в лобби; со scoreboard-команды их **не снимают** — вместо этого
  фракция помечена выбывшей в `MatchSavedData`, и `FactionMenuService` не даёт им перейти
  в живую фракцию до конца раунда (иначе выбывание обходилось бы сменой стороны);
- гараж и сборка для неё закрыты.

Раунд заканчивается, когда осталась одна невыбывшая фракция (она победитель), либо когда
истёк `battleMinutes`. По таймауту победитель определяется по числу удерживаемых точек;
при равенстве — по остатку тикетов; при равенстве и там — победителя нет.

XP победителю начисляется через `RankService.addXp(..., "match_win")` — **не** `setXp`, как
делал `CampaignManager`: тот писал абсолютное значение поверх только что вайпнутого ранга,
а ранги теперь персистентны и бонус обязан складываться с накопленным.

### Задержка респавна

Экран смерти в моде уже полностью свой: `PjmDeathScreen` → `DeploymentMapScreen`, и возрождение
на базе идёт через `minecraft.player.respawn()` прямо из карты развёртывания. Поэтому задержка
делается там же, где уже живёт кулдаун рации: сервер кладёт дедлайн в `DeathScreenPacket`,
`DeploymentMapScreen` гасит кнопки с локальным отсчётом.

Выбор рации остаётся авторитетно серверным — `RadioSpawnSelectPacket` уже проверяется на сервере,
туда добавляется та же проверка дедлайна. Возрождение на базе идёт ванильным `PERFORM_RESPAWN`
и на сервере не перехватывается: модифицированный клиент способен пропустить отсчёт.

`ponytail:` задержка базового респавна — клиентский гейт, потолок в 10 секунд читерства;
апгрейд — миксин в `ServerGamePacketListenerImpl.handleClientCommand`, если это станет проблемой.

## Сценарии

Пресеты на одной карте. Геометрия точек по-прежнему рисуется в редакторе карты и лежит
в `CapturePointSavedData` — сценарий только ссылается на id точек.

`config/pjmbasemod/scenarios/kursk_aas.json`:

```json
{
  "id": "kursk_aas",
  "displayName": "Курск — AAS",
  "battleMinutes": 60,
  "sides": {
    "usa":  { "tickets": 300, "startVehicles": ["humvee", "humvee", "truck"] },
    "ussr": { "tickets": 300, "startVehicles": ["btr", "truck"] }
  },
  "points": {
    "alpha":   "usa",
    "bravo":   "",
    "charlie": "ussr"
  }
}
```

- Точка, не перечисленная в `points`, в этом сценарии **выключена**: не тикает, не рисуется на карте, не считается в дренаже.
- Пустая строка во владельце — точка стартует нейтральной.
- Зона базы стороны резолвится по `owner` из `BaseZoneSavedData` — отдельного поля в сценарии нет.
- Стартовая техника спавнится на `GarageSpawnPoint` терминала соответствующей фракции и бесплатна.
- Сценарий, ссылающийся на несуществующую точку, фракцию или технику, логирует warning и пропускает запись; сценарий без валидных сторон отбраковывается целиком.

Ротация — `match.rotation`: список id по порядку; пустой список означает «все файлы папки по алфавиту».
Текущий индекс живёт в `MatchSavedData` и переживает рестарт.

## Гараж на тикетах

- `VehicleDefinition.cost` и класс `CostEntry` удаляются; предметная стоимость исчезает целиком.
- `VehicleDefinition.supplyCost` **меняет смысл**: теперь это реальная цена в тикетах фракции.
  Ключ в JSON остаётся прежним, чтобы не переписывать все `vehicles/*.json`; комментарий
  в классе и `docs/` обновляются.
- Списание — в момент постановки в очередь `PendingCraft`. Отмена сборки или снос терминала
  возвращают тикеты через `MatchManager.refundTickets`.
- Если тикетов не хватает — заказ отклоняется с сообщением, очередь не создаётся.
- Порог заявки командиру остаётся прежним: `faction.approvalCostThreshold` сравнивается с тем же
  `supplyCost`. `SupplyApprovalManager` не трогаем — талонная механика работает как есть.
- Ремонт техники тикетов не стоит (сдача повреждённой машины — это уже потраченный ресурс).

## Правки в существующих подсистемах

| Класс | Правка |
|---|---|
| `CapturePointManager` | тикает только в фазе BATTLE; точки вне текущего сценария пропускаются; `Alliances.friendly` → сравнение строк; `evaluateSchedule` удаляется; на переход точки — списание тикетов прежнему владельцу |
| `BaseZoneManager` | новый гейт: в фазе STAGING владелец зоны не может из неё выйти (телепорт назад + actionbar). Существующая защита от врага не меняется |
| `PjmServerEvents` | `onServerTick` вызывает `MatchManager.onServerTick`; `onLivingDeath` списывает тикет и кладёт в `DeathScreenPacket` дедлайн респавна |
| `RadioSpawnManager` | рации выбывшей фракции исключаются из списка возрождения |
| `WipeService` | `wipeAll` → `resetForRound`, без `RankSavedData.clearAll()`; `wipeRanks`/`wipeRanksForTeam` остаются для админ-команд |
| `FactionMenuService` | выбор фракции заблокирован для игроков выбывшей фракции до конца раунда. Балансировка **уже реализована** в `TeamBalanceService` и вшита в `handleSelection` — нового кода не требует |
| `SbwVehicleDestroyMixin` | помимо логирования — списание тикетов владельцу техники |
| `GarageManager` | оплата тикетами вместо предметов; отказ выбывшей фракции |
| `PjmCommands` | `/pjm campaign` → `/pjm match status\|start\|skip\|end\|scenario <id>\|tickets <фракция> <n>`; удаляется ветка союзов |
| `PjmNetworking` | `VERSION` 76 → 77 |

## Сеть и клиент

- `MatchSyncPacket` (S→C) заменяет `CampaignSyncPacket`: фаза, секунды до конца фазы, имя сценария,
  список `(фракция, цвет, тикеты, точки, выбыла)`. Шлётся при смене фазы и раз в секунду при
  изменении любого значения.
- `ClientMatchState` (`src/client/.../client/match/`) — зеркало, заменяет `ClientCampaignState`.
- `MatchHudOverlay` заменяет `CampaignHudOverlay`: сверху по центру — тикеты и точки по фракциям,
  таймер текущей фазы, название фазы.
- Экран итогов рисуется тем же оверлеем в фазе RESULTS — отдельного `Screen` и отдельного пакета не заводим.

## Конфиг: секция `match`

```
enabled                     false   — подсистема выключена по умолчанию
lobbySeconds                120
stagingSeconds              180
battleMinutes               60      — фоллбэк, если сценарий не задал свой
resultsSeconds              20
minPlayers                  0       — 0 = не ждать никого
scheduleWindows             []      — переезжает из capturePoints
rotation                    []      — пусто = все сценарии по алфавиту
startTickets                300     — фоллбэк, если сценарий не задал свой
ticketsPerDeath             1
ticketsPerPointLoss         20
vehicleTicketMultiplier     1.0     — множитель к supplyCost при уничтожении
drainIntervalSeconds        60
drainPerPointBehind         2
respawnDelaySecondsBase     10
respawnDelaySecondsRadio    20      — ожидание игрока перед высадкой на рацию;
                                      не путать с RadioSpawnManager.SPAWN_COOLDOWN_SECONDS —
                                      тот блокирует саму рацию после использования и остаётся как есть
winnerXpBonus               500     — переезжает из campaign.winnerXpBonus
clearEntitiesOnReset        true    — переезжает из campaign.wipeClearEntities
```

Секция `capturePoints` сохраняет только механику самого захвата: `enabled`, `captureTimeSeconds`,
`decayTimeSeconds`, `tickIntervalTicks`, `minAdvantage`, `contestedFreeze`, `sequential` и настройки
отрисовки. Флагом `enabled` теперь управляет `MatchManager`, а не расписание.

## Этапы

Целиком это ~10 новых файлов и ~15 изменённых. Разбивается на три независимо поставляемых этапа —
после каждого мод компилируется и играется.

**Этап 1 — каркас матча.**
`common/match/` (без `Scenario`/`ScenarioRegistry`), `MatchSyncPacket`, `ClientMatchState`,
`MatchHudOverlay`, секция `match`, все четыре стока тикетов, выбывание, конец раунда, сброс.
Удаление `common/campaign/`, `common/alliance/`, `capturePoints.schedule*`, `Config.Campaign`.
Стартовые тикеты и длительность боя — из конфига; расстановка точек одна, фиксированная
(та, что есть в `CapturePointSavedData`). Мод уже играется по-новому.

**Этап 2 — сценарии и ротация.**
`Scenario`, `ScenarioRegistry`, JSON-формат, применение пресета точек при сбросе раунда,
стартовый пул техники, ротация, `/pjm match scenario`.

**Этап 3 — гараж на тикетах.**
Удаление `CostEntry` и `VehicleDefinition.cost`, списание и возврат тикетов при сборке,
отказ выбывшей фракции, обновление `docs/` и примеров `vehicles/*.json`.

## Верификация

`runClient`/`runServer` из этого каталога не работают (символ `!` в пути ломает dev-лаунчер
NeoForge). Проверка на каждом этапе:

```bash
./gradlew compileJava
./gradlew compileClientJava
```

плюс валидация JSON сценариев. Внутриигровую проверку фаз, тикетов и HUD выполняет пользователь
из пути без `!`.

## Документация

- Новый `docs/MATCH.md` — фазы, тикеты, сценарии, конфиг `match`, команды `/pjm match`.
- `CLAUDE.md` — секция `### campaign` заменяется на `### match`, убирается упоминание союзов,
  правится `VERSION`.
- `docs/FACTION_MANAGEMENT.md` — заявки на снабжение теперь про тикеты, а не про условную цену.
- Локализация: новые ключи во все пять языков (`ru_ru`, `en_us`, `uk_ua`, `de_de`, `zh_cn`).
