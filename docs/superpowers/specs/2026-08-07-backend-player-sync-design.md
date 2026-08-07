# Синхронизация ранга/XP игроков с бэкендом Launcher

Дата: 2026-08-07. Статус: утверждён.

## Цель

Постоянные данные игроков (ранг, XP) доступны вне игры — в дашборде и Telegram-боте
инфры Launcher — и управляемы оттуда (выдача/снятие XP админом) с применением онлайн,
без релога игрока.

## Решение в одну строку

Никакой новой БД: данные living в существующем Postgres инфры Launcher; мод общается
с Go-бэкендом по HTTP тем же паттерном, что `anticheat-neoforge` (общий секрет,
`java.net.http.HttpClient`). SavedData мода остаётся авторитетным для геймплея.

## Отвергнутые альтернативы

- **Embedded БД в моде (SQLite/H2)** — дашборд/бот данных не видят, «управлять извне»
  потребовало бы отдельной синхронизации. Лишняя инфра.
- **Мод напрямую в Postgres (JDBC)** — креды БД на игровом сервере, дубль GORM-моделей.

## Архитектура

```
RankService (мод) ──dirty-set──> BackendClient ──POST /api/game/players/sync──> Go backend ──GORM──> Postgres
RankService <──addXpDirect── BackendClient <──POST /api/game/adjustments/poll── (очередь правок)
Дашборд/бот ──adminapi──> очередь PlayerXpAdjustment (не пишут XP напрямую)
```

**Ключевой инвариант:** внешние правки НЕ пишут XP в БД напрямую — они кладутся в
очередь `PlayerXpAdjustment`. Мод забирает правку, применяет через существующий
`RankService.addXpDirect`/`addXpOffline`, пушит новое состояние. Один источник истины
(SavedData мода), конфликт-резолюшена нет by design.

## Бэкенд (Go, `Launcher/backend/internal/`)

GORM-модели (AutoMigrate, как у остальных):

- `PlayerProfile`: `uuid` (PK, string), `name`, `xp` (int64), `rank_id` (string),
  `updated_at`.
- `PlayerXpAdjustment`: `id` (PK), `uuid`, `delta` (int64) **или** `set_value`
  (nullable int64; заполнено — приоритет над delta), `reason`, `created_by`,
  `created_at`, `applied_at` (nullable; null = ожидает применения).

Эндпоинты мода (auth: заголовок с общим секретом, паттерн `ANTICHEAT_SECRET`;
новый env `GAME_API_SECRET`, в dev при пустом — деривация из JWT_SECRET как у античита):

- `POST /api/game/players/sync` — батч `[{uuid, name, xp, rankId}]`, upsert по uuid.
- `POST /api/game/adjustments/poll` — вернуть неприменённые правки; тело запроса
  содержит ACK-список id, применённых с прошлого раза (`applied_at = now()`).

Админские ручки — в существующем `adminapi` (существующая auth дашборда):

- `GET /api/admin/game/players` — список профилей (пагинация как в соседних ручках).
- `POST /api/admin/game/players/:uuid/adjust` — создать `PlayerXpAdjustment`.

## Мод (`common/backend/`)

- `BackendClient` — singleton, `java.net.http.HttpClient` на своём executor'е.
  Весь HTTP асинхронный; игровой тик никогда не ждёт сеть. Применение правок —
  только через `server.execute()`.
- Конфиг-секция `backend`: `enabled` (false), `url`, `secret`, `pushSeconds` (30),
  `pollSeconds` (10).
- **Push**: точка изменения XP в `RankService` кладёт uuid в потокобезопасный
  dirty-set; флаш батчем раз в `pushSeconds` + при логауте игрока. При сетевой
  ошибке dirty-set не чистится — ретрай следующим флашем.
- **Poll**: раз в `pollSeconds` — забрать правки → онлайн-игроку `addXpDirect`,
  офлайн — `addXpOffline` → id в ACK следующего poll-запроса. Причина в логе XP —
  `admin` (существующая).
- При старте сервера — полный sync онлайн-игроков (замена ретрай-очереди на диске).
- `enabled=false` → ни трафика, ни тредов.

Чистая логика (батчинг, слияние правок, ACK-набор) — отдельный класс без импортов
Minecraft, покрыт юнит-тестом (образец — `MatchRules`).

## Обработка ошибок

- Бэкенд недоступен: лог warn (rate-limited), игра не страдает, данные копятся.
- Неверный секрет / 4xx: лог error, подсистема продолжает ретраить (конфиг могли
  поправить на бэке).
- Правка для несуществующего в SavedData игрока: `addXpOffline` создаёт запись —
  штатный путь.

## Верификация

- Go: `go vet ./... && go test ./...` (docker-паттерн из CLAUDE.md инфры).
- Мод: `./gradlew compileJava compileClientJava test`.
- Ручная проверка: правка из дашборда → XP у онлайн-игрока меняется ≤ pollSeconds.

## Сознательно скипнуто (добавлять по потребности)

- WebSocket-пуш — поллинга хватает.
- Дисковая ретрай-очередь — re-sync онлайн-игроков при старте дешевле.
- Синк статистики боёв / фракции / роли — следующая итерация на ту же трубу
  (расширение `PlayerProfile` + тот же sync-эндпоинт).
