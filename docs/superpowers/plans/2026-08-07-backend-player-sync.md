# Синхронизация ранга/XP с бэкендом Launcher — план имплементации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ранг и XP игроков PJM BaseMod живут в Postgres инфры Launcher, видны дашборду/боту и правятся оттуда с применением в игре без релога.

**Architecture:** Мод пушит батчем состояние XP в Go-бэкенд по HTTP (общий секрет в заголовке, паттерн P5 из `anticheat-neoforge`) и раз в N секунд поллит очередь админских правок, применяя их через существующий `RankService.addXpDirect`/`addXpOffline`. Внешние потребители НЕ пишут XP напрямую — только кладут запись в очередь `PlayerXpAdjustment`. SavedData мода остаётся единственным источником истины, конфликт-резолюшена нет.

**Tech Stack:** Go 1.26 + Fiber v3 + GORM (бэкенд `~/Разработка/Launcher/backend`), Java 21 + NeoForge 21.1.172 (мод), `java.net.http.HttpClient`, Gson, JUnit 5.

## Global Constraints

- Два репозитория. Бэкенд: `/home/liko/Разработка/Launcher` (задачи 1–4). Мод: `/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod` (задачи 5–9). Коммиты — раздельные, в своём репозитории.
- Go на дев-машине только в Docker. Тесты бэкенда гонять так:
  ```bash
  cd "/home/liko/Разработка/Launcher" && docker run --rm \
    -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
    -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm go test ./...
  ```
- `runClient`/`runServer` мода НЕ РАБОТАЮТ из этого каталога (символ `!` в пути). Верификация мода — только `./gradlew compileJava compileClientJava test`.
- Язык комментариев и сообщений коммитов — русский.
- Мод НИКОГДА не импортирует `src/client` из `src/main`. Вся работа — в `src/main`.
- Заголовок аутентификации мода: `X-Game-Secret`. Env бэкенда: `GAME_API_SECRET`.
- Игровой тик никогда не ждёт сеть: весь HTTP в моде — на своём executor'е, применение результатов — через `server.execute(...)`.
- Причина XP для внешних правок — строка `admin` (уже используется существующими админ-командами).

---

### Task 1: GORM-модели профиля игрока и очереди правок

**Files:**
- Create: `backend/internal/models/gameplayer.go`
- Modify: `backend/internal/database/database.go` (список в `AutoMigrate`, строки 38–66)
- Test: `backend/internal/models/gameplayer_test.go`

**Interfaces:**
- Consumes: ничего.
- Produces: `models.PlayerProfile{UUID string, Name string, XP int64, RankID string, UpdatedAt time.Time}`, `models.PlayerXpAdjustment{ID uint, UUID string, Delta int64, SetValue *int64, Reason string, CreatedBy string, CreatedAt time.Time, AppliedAt *time.Time}`.

- [ ] **Step 1: Написать падающий тест**

Создай `backend/internal/models/gameplayer_test.go`:

```go
package models_test

import (
	"testing"
	"time"

	"launcher-backend/internal/models"

	"gorm.io/driver/sqlite"
	"gorm.io/gorm"
)

func TestPlayerProfileAndAdjustmentMigrate(t *testing.T) {
	db, err := gorm.Open(sqlite.Open("file:gameplayer_test?mode=memory&cache=shared"), &gorm.Config{})
	if err != nil {
		t.Fatalf("open: %v", err)
	}
	if err := db.AutoMigrate(&models.PlayerProfile{}, &models.PlayerXpAdjustment{}); err != nil {
		t.Fatalf("migrate: %v", err)
	}

	p := models.PlayerProfile{UUID: "11111111-1111-1111-1111-111111111111", Name: "Liko", XP: 500, RankID: "sergeant"}
	if err := db.Create(&p).Error; err != nil {
		t.Fatalf("create profile: %v", err)
	}

	set := int64(1000)
	adj := models.PlayerXpAdjustment{UUID: p.UUID, Delta: 0, SetValue: &set, Reason: "проверка", CreatedBy: "admin"}
	if err := db.Create(&adj).Error; err != nil {
		t.Fatalf("create adjustment: %v", err)
	}
	if adj.ID == 0 {
		t.Fatal("ID правки должен проставляться автоинкрементом")
	}
	if adj.AppliedAt != nil {
		t.Fatal("новая правка обязана быть неприменённой (applied_at IS NULL)")
	}

	now := time.Now()
	if err := db.Model(&adj).Update("applied_at", now).Error; err != nil {
		t.Fatalf("ack: %v", err)
	}

	var pending int64
	db.Model(&models.PlayerXpAdjustment{}).Where("applied_at IS NULL").Count(&pending)
	if pending != 0 {
		t.Fatalf("после ACK неприменённых правок быть не должно, получено %d", pending)
	}
}
```

- [ ] **Step 2: Запустить тест, убедиться что падает**

```bash
cd "/home/liko/Разработка/Launcher" && docker run --rm \
  -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
  -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm \
  go test ./internal/models/ -run TestPlayerProfileAndAdjustmentMigrate -v
```
Ожидание: FAIL — `undefined: models.PlayerProfile`.

- [ ] **Step 3: Написать модели**

Создай `backend/internal/models/gameplayer.go`:

```go
package models

import "time"

// PlayerProfile — снимок игрового прогресса игрока PJM BaseMod. Пишется ТОЛЬКО модом
// (upsert по UUID из /api/game/players/sync); дашборд и бот читают. Авторитетный
// источник — SavedData игрового сервера, здесь зеркало для отображения вне игры.
type PlayerProfile struct {
	UUID      string    `gorm:"type:uuid;primaryKey" json:"uuid"`
	Name      string    `gorm:"size:64;index" json:"name"`
	XP        int64     `gorm:"not null;default:0" json:"xp"`
	RankID    string    `gorm:"size:64" json:"rankId"`
	UpdatedAt time.Time `json:"updatedAt"`
}

// PlayerXpAdjustment — очередь правок XP извне игры. Дашборд/бот НЕ трогают
// PlayerProfile.XP: они кладут сюда запись, мод её забирает поллингом, применяет
// и ACK-ает (applied_at). Это снимает необходимость разрешать конфликты записи.
//
// SetValue != nil — «выставить ровно столько», иначе применяется Delta.
type PlayerXpAdjustment struct {
	ID        uint       `gorm:"primaryKey" json:"id"`
	UUID      string     `gorm:"type:uuid;index" json:"uuid"`
	Delta     int64      `gorm:"not null;default:0" json:"delta"`
	SetValue  *int64     `json:"setValue,omitempty"`
	Reason    string     `gorm:"size:255" json:"reason"`
	CreatedBy string     `gorm:"size:64" json:"createdBy"`
	CreatedAt time.Time  `json:"createdAt"`
	AppliedAt *time.Time `gorm:"index" json:"appliedAt,omitempty"`
}
```

- [ ] **Step 4: Добавить модели в AutoMigrate**

В `backend/internal/database/database.go`, внутри `db.AutoMigrate(...)`, перед закрывающей скобкой добавь:

```go
		// Игровой прогресс PJM BaseMod (пишет мод, читают дашборд и бот).
		&models.PlayerProfile{},
		&models.PlayerXpAdjustment{},
```

- [ ] **Step 5: Запустить тесты, убедиться что проходят**

```bash
cd "/home/liko/Разработка/Launcher" && docker run --rm \
  -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
  -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm \
  go vet ./... && docker run --rm \
  -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
  -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm \
  go test ./internal/models/ ./internal/database/ -v
```
Ожидание: PASS.

- [ ] **Step 6: Коммит**

```bash
cd "/home/liko/Разработка/Launcher"
git add backend/internal/models/gameplayer.go backend/internal/models/gameplayer_test.go backend/internal/database/database.go
git commit -m "feat(game): модели профиля игрока и очереди правок XP"
```

---

### Task 2: Конфиг GAME_API_SECRET

**Files:**
- Modify: `backend/internal/config/config.go` (поле в структуре `Config` рядом с `AnticheatSecret` ~строка 36; чтение env ~строка 106; деривация ~строки 128–132)
- Test: `backend/internal/config/config_test.go` (дописать тест)

**Interfaces:**
- Consumes: ничего.
- Produces: `cfg.GameAPISecret string` — секрет для эндпоинтов `/api/game/*`. Пуст в env → деривируется как `"game:" + cfg.JWTSecret`.

- [ ] **Step 1: Написать падающий тест**

Допиши в `backend/internal/config/config_test.go`:

```go
func TestGameAPISecretDerivedFromJWT(t *testing.T) {
	t.Setenv("JWT_SECRET", "some-long-jwt-secret-value")
	t.Setenv("GAME_API_SECRET", "")
	cfg := config.Load()
	if cfg.GameAPISecret != "game:some-long-jwt-secret-value" {
		t.Fatalf("пустой GAME_API_SECRET должен деривироваться из JWT, получено %q", cfg.GameAPISecret)
	}
}

func TestGameAPISecretFromEnv(t *testing.T) {
	t.Setenv("JWT_SECRET", "some-long-jwt-secret-value")
	t.Setenv("GAME_API_SECRET", "explicit-game-secret")
	cfg := config.Load()
	if cfg.GameAPISecret != "explicit-game-secret" {
		t.Fatalf("GAME_API_SECRET из env должен использоваться как есть, получено %q", cfg.GameAPISecret)
	}
}
```

Если в файле нет импорта пакета `config` под именем `config` (тесты в пакете `config` без суффикса `_test`) — подстрой вызовы под фактический стиль файла: `Load()` вместо `config.Load()`, `Config` вместо `config.Config`. Проверь первой строкой файла: `package config` или `package config_test`.

- [ ] **Step 2: Запустить тест, убедиться что падает**

```bash
cd "/home/liko/Разработка/Launcher" && docker run --rm \
  -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
  -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm \
  go test ./internal/config/ -run TestGameAPISecret -v
```
Ожидание: FAIL — `cfg.GameAPISecret undefined`.

- [ ] **Step 3: Добавить поле, чтение и деривацию**

В `backend/internal/config/config.go`, в структуру `Config` рядом с `AnticheatSecret`:

```go
	// GameAPISecret — общий секрет эндпоинтов /api/game/* (мод PJM BaseMod).
	// Отдельный от античит-секрета: разные потребители, разный радиус утечки.
	GameAPISecret string
```

В литерал конфигурации (там же, где `AnticheatSecret: env("ANTICHEAT_SECRET", "")`):

```go
		GameAPISecret: env("GAME_API_SECRET", ""),
```

После блока деривации `AnticheatSecret` (там, где `slog.Warn("ANTICHEAT_SECRET not set...")`):

```go
	if cfg.GameAPISecret == "" {
		cfg.GameAPISecret = "game:" + cfg.JWTSecret
		slog.Warn("GAME_API_SECRET not set, deriving from JWT secret")
	}
```

- [ ] **Step 4: Запустить тесты, убедиться что проходят**

```bash
cd "/home/liko/Разработка/Launcher" && docker run --rm \
  -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
  -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm \
  go test ./internal/config/ -v
```
Ожидание: PASS все тесты пакета.

- [ ] **Step 5: Коммит**

```bash
cd "/home/liko/Разработка/Launcher"
git add backend/internal/config/config.go backend/internal/config/config_test.go
git commit -m "feat(config): GAME_API_SECRET для игровых эндпоинтов"
```

---

### Task 3: Эндпоинты для мода — sync и poll

**Files:**
- Create: `backend/internal/gameapi/handler.go`
- Create: `backend/internal/gameapi/handler_test.go`
- Modify: `backend/cmd/server/main.go` (блок регистрации роутов, рядом с `anticheat.NewHandler(...)`, ~строка 150)
- Modify: `docker-compose.yml` (env `GAME_API_SECRET` в сервисе `server`)

**Interfaces:**
- Consumes: `models.PlayerProfile`, `models.PlayerXpAdjustment` (Task 1), `cfg.GameAPISecret` (Task 2).
- Produces:
  - `gameapi.NewHandler(db *gorm.DB, secret string) Handler`
  - `(Handler) RegisterRoutes(app *fiber.App)`
  - `POST /api/game/players/sync`, тело `{"players":[{"uuid":"…","name":"…","xp":123,"rankId":"…"}]}` → `{"ok":true,"saved":N}`
  - `POST /api/game/adjustments/poll`, тело `{"ack":[1,2,3]}` → `{"adjustments":[{"id":1,"uuid":"…","delta":100,"setValue":null,"reason":"…"}]}`
  - Оба требуют заголовок `X-Game-Secret`, иначе 401.

- [ ] **Step 1: Написать падающий тест**

Создай `backend/internal/gameapi/handler_test.go`:

```go
package gameapi_test

import (
	"encoding/json"
	"io"
	"net/http"
	"strconv"
	"strings"
	"testing"

	"launcher-backend/internal/gameapi"
	"launcher-backend/internal/models"

	"github.com/gofiber/fiber/v3"
	"gorm.io/driver/sqlite"
	"gorm.io/gorm"
)

const secret = "test-game-secret"

func newApp(t *testing.T) (*fiber.App, *gorm.DB) {
	t.Helper()
	db, err := gorm.Open(sqlite.Open("file:gameapi_test?mode=memory&cache=shared"), &gorm.Config{})
	if err != nil {
		t.Fatalf("open: %v", err)
	}
	if err := db.AutoMigrate(&models.PlayerProfile{}, &models.PlayerXpAdjustment{}); err != nil {
		t.Fatalf("migrate: %v", err)
	}
	db.Exec("DELETE FROM player_profiles")
	db.Exec("DELETE FROM player_xp_adjustments")

	app := fiber.New()
	gameapi.NewHandler(db, secret).RegisterRoutes(app)
	return app, db
}

func post(t *testing.T, app *fiber.App, path, body, hdr string) (int, string) {
	t.Helper()
	req, _ := http.NewRequest(http.MethodPost, path, strings.NewReader(body))
	req.Header.Set("Content-Type", "application/json")
	if hdr != "" {
		req.Header.Set("X-Game-Secret", hdr)
	}
	resp, err := app.Test(req, fiber.TestConfig{Timeout: 0})
	if err != nil {
		t.Fatalf("test request: %v", err)
	}
	data, _ := io.ReadAll(resp.Body)
	return resp.StatusCode, string(data)
}

func TestSyncRejectsWrongSecret(t *testing.T) {
	app, _ := newApp(t)
	code, _ := post(t, app, "/api/game/players/sync", `{"players":[]}`, "wrong")
	if code != http.StatusUnauthorized {
		t.Fatalf("ожидался 401, получен %d", code)
	}
}

func TestSyncUpsertsProfile(t *testing.T) {
	app, db := newApp(t)
	body := `{"players":[{"uuid":"11111111-1111-1111-1111-111111111111","name":"Liko","xp":500,"rankId":"sergeant"}]}`
	if code, out := post(t, app, "/api/game/players/sync", body, secret); code != http.StatusOK {
		t.Fatalf("ожидался 200, получен %d: %s", code, out)
	}
	// Повторный синк с другим XP — обновление, не дубль.
	body2 := `{"players":[{"uuid":"11111111-1111-1111-1111-111111111111","name":"Liko","xp":900,"rankId":"lieutenant"}]}`
	post(t, app, "/api/game/players/sync", body2, secret)

	var profiles []models.PlayerProfile
	db.Find(&profiles)
	if len(profiles) != 1 {
		t.Fatalf("ожидалась одна запись, получено %d", len(profiles))
	}
	if profiles[0].XP != 900 || profiles[0].RankID != "lieutenant" {
		t.Fatalf("upsert не обновил запись: %+v", profiles[0])
	}
}

func TestPollReturnsPendingAndAcksApplied(t *testing.T) {
	app, db := newApp(t)
	adj := models.PlayerXpAdjustment{UUID: "11111111-1111-1111-1111-111111111111", Delta: 250, Reason: "награда", CreatedBy: "admin"}
	if err := db.Create(&adj).Error; err != nil {
		t.Fatalf("create: %v", err)
	}

	code, out := post(t, app, "/api/game/adjustments/poll", `{"ack":[]}`, secret)
	if code != http.StatusOK {
		t.Fatalf("ожидался 200, получен %d: %s", code, out)
	}
	var first struct {
		Adjustments []models.PlayerXpAdjustment `json:"adjustments"`
	}
	if err := json.Unmarshal([]byte(out), &first); err != nil {
		t.Fatalf("json: %v (%s)", err, out)
	}
	if len(first.Adjustments) != 1 || first.Adjustments[0].Delta != 250 {
		t.Fatalf("ожидалась одна правка на +250, получено %+v", first.Adjustments)
	}

	// ACK по id — правка больше не возвращается.
	_, out2 := post(t, app, "/api/game/adjustments/poll",
		`{"ack":[`+strconv.FormatUint(uint64(first.Adjustments[0].ID), 10)+`]}`, secret)
	var second struct {
		Adjustments []models.PlayerXpAdjustment `json:"adjustments"`
	}
	if err := json.Unmarshal([]byte(out2), &second); err != nil {
		t.Fatalf("json: %v (%s)", err, out2)
	}
	if len(second.Adjustments) != 0 {
		t.Fatalf("после ACK правок быть не должно, получено %+v", second.Adjustments)
	}
}
```

- [ ] **Step 2: Запустить тест, убедиться что падает**

```bash
cd "/home/liko/Разработка/Launcher" && docker run --rm \
  -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
  -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm \
  go test ./internal/gameapi/ -v
```
Ожидание: FAIL — пакет `gameapi` не существует.

- [ ] **Step 3: Написать хендлер**

Создай `backend/internal/gameapi/handler.go`:

```go
// Package gameapi — эндпоинты для игрового сервера Minecraft (мод PJM BaseMod).
// Аутентификация — общий секрет в заголовке X-Game-Secret, как у P5-хендшейка
// античита: у игрового сервера нет пользовательской сессии, а mTLS здесь избыточен.
package gameapi

import (
	"crypto/subtle"
	"net/http"
	"time"

	"launcher-backend/internal/models"

	"github.com/gofiber/fiber/v3"
	"gorm.io/gorm"
	"gorm.io/gorm/clause"
)

type Handler struct {
	db     *gorm.DB
	secret string
}

func NewHandler(db *gorm.DB, secret string) Handler {
	return Handler{db: db, secret: secret}
}

func (h Handler) RegisterRoutes(app *fiber.App) {
	g := app.Group("/api/game")
	g.Use(h.requireSecret)
	g.Post("/players/sync", h.syncPlayers)
	g.Post("/adjustments/poll", h.pollAdjustments)
}

// requireSecret — постоянное по времени сравнение секрета. Пустой секрет на сервере
// закрывает эндпоинты полностью (безопасный дефолт), а не открывает их всем.
func (h Handler) requireSecret(c fiber.Ctx) error {
	if h.secret == "" ||
		subtle.ConstantTimeCompare([]byte(c.Get("X-Game-Secret")), []byte(h.secret)) != 1 {
		return c.Status(http.StatusUnauthorized).JSON(fiber.Map{"message": "unauthorized"})
	}
	return c.Next()
}

type syncPlayer struct {
	UUID   string `json:"uuid"`
	Name   string `json:"name"`
	XP     int64  `json:"xp"`
	RankID string `json:"rankId"`
}

type syncRequest struct {
	Players []syncPlayer `json:"players"`
}

// syncPlayers — батч-upsert снимка прогресса. Мод шлёт только изменившихся игроков.
func (h Handler) syncPlayers(c fiber.Ctx) error {
	var req syncRequest
	if err := c.Bind().Body(&req); err != nil {
		return c.Status(http.StatusBadRequest).JSON(fiber.Map{"message": "bad request"})
	}
	if len(req.Players) == 0 {
		return c.JSON(fiber.Map{"ok": true, "saved": 0})
	}

	now := time.Now()
	rows := make([]models.PlayerProfile, 0, len(req.Players))
	for _, p := range req.Players {
		if p.UUID == "" {
			continue
		}
		rows = append(rows, models.PlayerProfile{
			UUID: p.UUID, Name: p.Name, XP: p.XP, RankID: p.RankID, UpdatedAt: now,
		})
	}
	if len(rows) == 0 {
		return c.JSON(fiber.Map{"ok": true, "saved": 0})
	}

	err := h.db.Clauses(clause.OnConflict{
		Columns:   []clause.Column{{Name: "uuid"}},
		DoUpdates: clause.AssignmentColumns([]string{"name", "xp", "rank_id", "updated_at"}),
	}).Create(&rows).Error
	if err != nil {
		return c.Status(http.StatusInternalServerError).JSON(fiber.Map{"message": "save failed"})
	}
	return c.JSON(fiber.Map{"ok": true, "saved": len(rows)})
}

type pollRequest struct {
	// Ack — id правок, применённых модом с прошлого опроса.
	Ack []uint `json:"ack"`
}

// pollAdjustments — ACK применённых + выдача неприменённых. Один round-trip:
// отдельная ручка подтверждения означала бы окно, в котором правка применена
// в игре, но на бэкенде ещё висит как ожидающая, и прилетела бы второй раз.
func (h Handler) pollAdjustments(c fiber.Ctx) error {
	var req pollRequest
	if err := c.Bind().Body(&req); err != nil {
		return c.Status(http.StatusBadRequest).JSON(fiber.Map{"message": "bad request"})
	}

	if len(req.Ack) > 0 {
		now := time.Now()
		if err := h.db.Model(&models.PlayerXpAdjustment{}).
			Where("id IN ? AND applied_at IS NULL", req.Ack).
			Update("applied_at", now).Error; err != nil {
			return c.Status(http.StatusInternalServerError).JSON(fiber.Map{"message": "ack failed"})
		}
	}

	var pending []models.PlayerXpAdjustment
	if err := h.db.Where("applied_at IS NULL").Order("id ASC").Limit(500).Find(&pending).Error; err != nil {
		return c.Status(http.StatusInternalServerError).JSON(fiber.Map{"message": "query failed"})
	}
	return c.JSON(fiber.Map{"adjustments": pending})
}
```

- [ ] **Step 4: Запустить тесты, убедиться что проходят**

```bash
cd "/home/liko/Разработка/Launcher" && docker run --rm \
  -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
  -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm \
  go test ./internal/gameapi/ -v
```
Ожидание: PASS (3 теста).

Если `c.Bind().Body(&req)` не компилируется — сверься с тем, как парсит тело `backend/internal/anticheat/p5.go` (метод `p5Verify`), и используй тот же вызов.

- [ ] **Step 5: Зарегистрировать роуты в main.go**

В `backend/cmd/server/main.go`, после блока регистрации `anticheat.NewHandler(...).RegisterRoutes(...)`, добавь:

```go
	// Игровые эндпоинты мода PJM BaseMod (профиль игрока, очередь правок XP).
	gameapi.NewHandler(db, cfg.GameAPISecret).RegisterRoutes(app)
```

и импорт `"launcher-backend/internal/gameapi"` в блок импортов.

- [ ] **Step 6: Прокинуть секрет в docker-compose**

В `docker-compose.yml`, в `environment` сервиса `server`, после блока `ANTICHEAT_P5_*`:

```yaml
      # Секрет эндпоинтов /api/game/* (мод PJM BaseMod). Пусто в dev → деривируется из JWT.
      GAME_API_SECRET: "${GAME_API_SECRET:-}"
```

- [ ] **Step 7: Полная проверка бэкенда**

```bash
cd "/home/liko/Разработка/Launcher" && docker run --rm \
  -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
  -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm \
  sh -c "go vet ./... && go test ./..."
```
Ожидание: PASS, без ошибок vet.

- [ ] **Step 8: Коммит**

```bash
cd "/home/liko/Разработка/Launcher"
git add backend/internal/gameapi backend/cmd/server/main.go docker-compose.yml
git commit -m "feat(gameapi): эндпоинты синхронизации профиля и опроса правок XP"
```

---

### Task 4: Админские ручки — список профилей и создание правки

**Files:**
- Modify: `backend/internal/adminapi/handler.go` (регистрация роутов, строки 26–39; новые методы в конец файла)
- Test: `backend/internal/adminapi/gameplayers_test.go`

**Interfaces:**
- Consumes: `models.PlayerProfile`, `models.PlayerXpAdjustment` (Task 1).
- Produces:
  - `GET /api/admin/game/players?q=<подстрока ника>&page=<n>` → `{"items":[…PlayerProfile],"total":N,"page":n,"pageSize":50}`
  - `POST /api/admin/game/players/:uuid/adjust`, тело `{"delta":100,"setValue":null,"reason":"…"}` → 201 + созданная правка.

- [ ] **Step 1: Написать падающий тест**

Создай `backend/internal/adminapi/gameplayers_test.go`:

```go
package adminapi_test

import (
	"encoding/json"
	"io"
	"net/http"
	"strings"
	"testing"

	"launcher-backend/internal/adminapi"
	"launcher-backend/internal/models"

	"github.com/gofiber/fiber/v3"
	"gorm.io/driver/sqlite"
	"gorm.io/gorm"
)

func newAdminApp(t *testing.T) (*fiber.App, *gorm.DB) {
	t.Helper()
	db, err := gorm.Open(sqlite.Open("file:adminapi_game_test?mode=memory&cache=shared"), &gorm.Config{})
	if err != nil {
		t.Fatalf("open: %v", err)
	}
	if err := db.AutoMigrate(&models.PlayerProfile{}, &models.PlayerXpAdjustment{}); err != nil {
		t.Fatalf("migrate: %v", err)
	}
	db.Exec("DELETE FROM player_profiles")
	db.Exec("DELETE FROM player_xp_adjustments")

	app := fiber.New()
	// Пропускающий middleware: проверка админских прав — предмет тестов auth, не этих.
	adminapi.NewHandler(db).RegisterRoutes(app, func(c fiber.Ctx) error { return c.Next() })
	return app, db
}

func TestListGamePlayers(t *testing.T) {
	app, db := newAdminApp(t)
	db.Create(&models.PlayerProfile{UUID: "11111111-1111-1111-1111-111111111111", Name: "Liko", XP: 500})
	db.Create(&models.PlayerProfile{UUID: "22222222-2222-2222-2222-222222222222", Name: "Petya", XP: 100})

	req, _ := http.NewRequest(http.MethodGet, "/api/admin/game/players?q=Lik", nil)
	resp, err := app.Test(req, fiber.TestConfig{Timeout: 0})
	if err != nil {
		t.Fatalf("test: %v", err)
	}
	body, _ := io.ReadAll(resp.Body)
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("ожидался 200, получен %d: %s", resp.StatusCode, body)
	}
	var out struct {
		Items []models.PlayerProfile `json:"items"`
		Total int64                  `json:"total"`
	}
	if err := json.Unmarshal(body, &out); err != nil {
		t.Fatalf("json: %v (%s)", err, body)
	}
	if len(out.Items) != 1 || out.Items[0].Name != "Liko" {
		t.Fatalf("фильтр по нику не сработал: %+v", out.Items)
	}
}

func TestCreateAdjustment(t *testing.T) {
	app, db := newAdminApp(t)
	db.Create(&models.PlayerProfile{UUID: "11111111-1111-1111-1111-111111111111", Name: "Liko", XP: 500})

	req, _ := http.NewRequest(http.MethodPost,
		"/api/admin/game/players/11111111-1111-1111-1111-111111111111/adjust",
		strings.NewReader(`{"delta":250,"reason":"награда за ивент"}`))
	req.Header.Set("Content-Type", "application/json")
	resp, err := app.Test(req, fiber.TestConfig{Timeout: 0})
	if err != nil {
		t.Fatalf("test: %v", err)
	}
	body, _ := io.ReadAll(resp.Body)
	if resp.StatusCode != http.StatusCreated {
		t.Fatalf("ожидался 201, получен %d: %s", resp.StatusCode, body)
	}

	var stored []models.PlayerXpAdjustment
	db.Find(&stored)
	if len(stored) != 1 || stored[0].Delta != 250 || stored[0].AppliedAt != nil {
		t.Fatalf("правка должна лежать неприменённой: %+v", stored)
	}
}

func TestCreateAdjustmentRejectsEmpty(t *testing.T) {
	app, _ := newAdminApp(t)
	req, _ := http.NewRequest(http.MethodPost,
		"/api/admin/game/players/11111111-1111-1111-1111-111111111111/adjust",
		strings.NewReader(`{"delta":0,"reason":"пусто"}`))
	req.Header.Set("Content-Type", "application/json")
	resp, _ := app.Test(req, fiber.TestConfig{Timeout: 0})
	if resp.StatusCode != http.StatusBadRequest {
		t.Fatalf("правка без delta и без setValue должна отклоняться, получен %d", resp.StatusCode)
	}
}
```

- [ ] **Step 2: Запустить тест, убедиться что падает**

```bash
cd "/home/liko/Разработка/Launcher" && docker run --rm \
  -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
  -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm \
  go test ./internal/adminapi/ -run TestListGamePlayers -v
```
Ожидание: FAIL — 404 (роут не зарегистрирован).

- [ ] **Step 3: Добавить роуты и методы**

В `backend/internal/adminapi/handler.go`, в конец `RegisterRoutes`:

```go
	g.Get("/game/players", h.listGamePlayers)
	g.Post("/game/players/:uuid/adjust", h.adjustGamePlayerXP)
```

В конец файла:

```go
const gamePlayersPageSize = 50

// listGamePlayers — зеркало игрового прогресса. Только чтение: XP правится
// исключительно через очередь (adjustGamePlayerXP), которую разбирает мод.
func (h Handler) listGamePlayers(c fiber.Ctx) error {
	page := atoiQuery(c, "page", 1)
	query := h.db.Model(&models.PlayerProfile{})
	if q := strings.TrimSpace(c.Query("q", "")); q != "" {
		query = query.Where("name LIKE ?", "%"+q+"%")
	}

	var total int64
	if err := query.Count(&total).Error; err != nil {
		return c.Status(http.StatusInternalServerError).JSON(errorResponse{Message: "Не удалось получить список"})
	}
	var items []models.PlayerProfile
	if err := query.Order("xp DESC").
		Offset((page - 1) * gamePlayersPageSize).Limit(gamePlayersPageSize).
		Find(&items).Error; err != nil {
		return c.Status(http.StatusInternalServerError).JSON(errorResponse{Message: "Не удалось получить список"})
	}
	return c.JSON(fiber.Map{"items": items, "total": total, "page": page, "pageSize": gamePlayersPageSize})
}

// adjustGamePlayerXP — постановка правки XP в очередь. Прямая запись в PlayerProfile
// запрещена намеренно: авторитетен игровой сервер, он же применяет правку и присылает
// новое состояние — иначе пришлось бы разрешать конфликт двух писателей.
func (h Handler) adjustGamePlayerXP(c fiber.Ctx) error {
	var req struct {
		Delta    int64  `json:"delta"`
		SetValue *int64 `json:"setValue"`
		Reason   string `json:"reason"`
	}
	if err := c.Bind().Body(&req); err != nil {
		return c.Status(http.StatusBadRequest).JSON(errorResponse{Message: "Некорректный запрос"})
	}
	if req.Delta == 0 && req.SetValue == nil {
		return c.Status(http.StatusBadRequest).JSON(errorResponse{Message: "Нужен delta или setValue"})
	}

	createdBy := ""
	if user, ok := auth.CurrentUser(c); ok {
		createdBy = user.Login
	}
	adj := models.PlayerXpAdjustment{
		UUID:      c.Params("uuid"),
		Delta:     req.Delta,
		SetValue:  req.SetValue,
		Reason:    req.Reason,
		CreatedBy: createdBy,
	}
	if err := h.db.Create(&adj).Error; err != nil {
		return c.Status(http.StatusInternalServerError).JSON(errorResponse{Message: "Не удалось создать правку"})
	}
	return c.Status(http.StatusCreated).JSON(adj)
}
```

Добавь в импорты файла `"strings"` и `"launcher-backend/internal/models"`, если их там ещё нет.

- [ ] **Step 4: Запустить тесты, убедиться что проходят**

```bash
cd "/home/liko/Разработка/Launcher" && docker run --rm \
  -v "$PWD/backend":/src -v launcher_gocache:/root/.cache/go-build \
  -v launcher_gomodcache:/go/pkg/mod -w /src golang:1.26-bookworm \
  sh -c "go vet ./... && go test ./..."
```
Ожидание: PASS.

- [ ] **Step 5: Коммит**

```bash
cd "/home/liko/Разработка/Launcher"
git add backend/internal/adminapi/
git commit -m "feat(adminapi): список игровых профилей и постановка правки XP в очередь"
```

---

### Task 5: Конфиг-секция `backend` в моде

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/Config.java` (поле секции в `ConfigData` ~строка 429, ветка в `normalize()`, класс секции рядом с `Web` ~строка 710, геттеры рядом с web-геттерами ~строка 289)

**Interfaces:**
- Consumes: ничего.
- Produces: `Config.isBackendEnabled()`, `Config.getBackendUrl()`, `Config.getBackendSecret()`, `Config.getBackendPushSeconds()`, `Config.getBackendPollSeconds()`.

- [ ] **Step 1: Добавить класс секции**

В `Config.java`, рядом с классом `Web` (после него), добавь:

```java
    /**
     * Синхронизация прогресса игроков с бэкендом инфраструктуры (Launcher).
     * Мод пушит XP/ранг батчем и поллит очередь админских правок; сетевой сбой
     * игру не задевает — данные копятся и уходят следующей попыткой.
     * Выключено по умолчанию: без бэкенда подсистема не должна ходить в сеть.
     */
    static final class Backend {
        boolean enabled = false;
        /** Базовый URL без завершающего слэша: {@code https://launcher.example.com}. */
        String url = "";
        /** Общий секрет, заголовок {@code X-Game-Secret}. На бэкенде — {@code GAME_API_SECRET}. */
        String secret = "";
        /** Как часто выгружать накопленные изменения XP. */
        int pushSeconds = 30;
        /** Как часто спрашивать бэкенд о правках, сделанных из дашборда/бота. */
        int pollSeconds = 10;
    }
```

- [ ] **Step 2: Подключить секцию к модели**

В `ConfigData` (после `RadioSpawn radioSpawn = new RadioSpawn();`):

```java
        Backend backend = new Backend();
```

В `normalize()` (в конец метода, перед закрывающей скобкой):

```java
            if (backend == null) backend = new Backend();
            backend.pushSeconds = clamp(backend.pushSeconds, 5, 3_600);
            backend.pollSeconds = clamp(backend.pollSeconds, 5, 3_600);
            if (backend.url == null) backend.url = "";
            if (backend.secret == null) backend.secret = "";
```

- [ ] **Step 3: Добавить геттеры**

Рядом с web-геттерами (`getWebPublicUrl()`):

```java
    public static boolean isBackendEnabled()   { return data().backend.enabled; }
    public static String  getBackendUrl()      { return data().backend.url.replaceAll("/+$", ""); }
    public static String  getBackendSecret()   { return data().backend.secret; }
    public static int     getBackendPushSeconds() { return data().backend.pushSeconds; }
    public static int     getBackendPollSeconds() { return data().backend.pollSeconds; }
```

- [ ] **Step 4: Компиляция**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod" && ./gradlew compileJava
```
Ожидание: BUILD SUCCESSFUL.

- [ ] **Step 5: Коммит**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod"
git add src/main/java/ru/liko/pjmbasemod/Config.java
git commit -m "feat(backend): конфиг-секция синхронизации с бэкендом"
```

---

### Task 6: Чистая логика — dirty-set и слияние правок

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/backend/SyncQueue.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/backend/SyncQueueTest.java`

**Interfaces:**
- Consumes: ничего (класс без импортов Minecraft — как `MatchRules`).
- Produces:
  - `SyncQueue.markDirty(UUID id)`
  - `Set<UUID> SyncQueue.drainDirty()` — забрать и очистить набор
  - `void SyncQueue.restoreDirty(Set<UUID> ids)` — вернуть при сбое отправки
  - `void SyncQueue.markApplied(long adjustmentId)` / `List<Long> SyncQueue.drainAcks()`
  - `static long SyncQueue.resolveXp(long currentXp, long delta, Long setValue)` — какой XP должен получиться

- [ ] **Step 1: Написать падающий тест**

Создай `src/test/java/ru/liko/pjmbasemod/common/backend/SyncQueueTest.java`:

```java
package ru.liko.pjmbasemod.common.backend;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SyncQueueTest {

    @Test
    void drainReturnsMarkedAndClears() {
        SyncQueue queue = new SyncQueue();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        queue.markDirty(a);
        queue.markDirty(b);
        queue.markDirty(a); // дубль не должен удваивать работу

        Set<UUID> drained = queue.drainDirty();
        assertEquals(Set.of(a, b), drained);
        assertTrue(queue.drainDirty().isEmpty(), "повторный drain обязан быть пустым");
    }

    @Test
    void restoreReturnsIdsAfterFailedSend() {
        SyncQueue queue = new SyncQueue();
        UUID a = UUID.randomUUID();
        queue.markDirty(a);
        Set<UUID> drained = queue.drainDirty();

        queue.restoreDirty(drained);
        assertEquals(Set.of(a), queue.drainDirty(), "сбой отправки не должен терять игрока");
    }

    @Test
    void restoreKeepsNewerMarks() {
        SyncQueue queue = new SyncQueue();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        queue.markDirty(a);
        Set<UUID> inFlight = queue.drainDirty();
        // Пока отправка шла, изменился другой игрок.
        queue.markDirty(b);
        queue.restoreDirty(inFlight);

        assertEquals(Set.of(a, b), queue.drainDirty());
    }

    @Test
    void acksDrainOnce() {
        SyncQueue queue = new SyncQueue();
        queue.markApplied(5L);
        queue.markApplied(7L);

        assertEquals(List.of(5L, 7L), queue.drainAcks());
        assertTrue(queue.drainAcks().isEmpty());
    }

    @Test
    void resolveXpPrefersSetValueOverDelta() {
        assertEquals(1000L, SyncQueue.resolveXp(500L, 250L, 1000L));
    }

    @Test
    void resolveXpAppliesDeltaWhenNoSetValue() {
        assertEquals(750L, SyncQueue.resolveXp(500L, 250L, null));
    }

    @Test
    void resolveXpNeverGoesNegative() {
        assertEquals(0L, SyncQueue.resolveXp(100L, -500L, null));
        assertEquals(0L, SyncQueue.resolveXp(100L, 0L, -20L));
    }
}
```

- [ ] **Step 2: Запустить тест, убедиться что падает**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod" && ./gradlew test --tests '*SyncQueueTest*'
```
Ожидание: FAIL — класс `SyncQueue` не найден (ошибка компиляции тестов).

- [ ] **Step 3: Написать реализацию**

Создай `src/main/java/ru/liko/pjmbasemod/common/backend/SyncQueue.java`:

```java
package ru.liko.pjmbasemod.common.backend;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Очереди синхронизации с бэкендом: кого выгружать (dirty-set) и какие правки уже
 * применены (ACK). Класс намеренно без импортов Minecraft — вся арифметика решения
 * «какой XP должен получиться» проверяется юнит-тестами, как {@code MatchRules}.
 *
 * <p>Потокобезопасен: наполняется с серверного треда, вычитывается с сетевого.</p>
 */
public final class SyncQueue {

    private final Set<UUID> dirty = new LinkedHashSet<>();
    private final List<Long> acks = new ArrayList<>();

    /** Игрок изменился — выгрузить при следующем флаше. */
    public synchronized void markDirty(UUID playerId) {
        if (playerId != null) dirty.add(playerId);
    }

    /** Забрать накопленных и очистить набор. */
    public synchronized Set<UUID> drainDirty() {
        if (dirty.isEmpty()) return Set.of();
        Set<UUID> copy = new LinkedHashSet<>(dirty);
        dirty.clear();
        return copy;
    }

    /**
     * Вернуть в очередь после неудачной отправки. Пометки, появившиеся пока шёл
     * запрос, сохраняются — потому это объединение, а не замена.
     */
    public synchronized void restoreDirty(Set<UUID> ids) {
        if (ids != null) dirty.addAll(ids);
    }

    /** Правка применена в игре — подтвердить бэкенду следующим опросом. */
    public synchronized void markApplied(long adjustmentId) {
        acks.add(adjustmentId);
    }

    public synchronized List<Long> drainAcks() {
        if (acks.isEmpty()) return List.of();
        List<Long> copy = new ArrayList<>(acks);
        acks.clear();
        return copy;
    }

    /**
     * Какой XP должен получиться после правки. {@code setValue != null} — выставить ровно
     * столько (админ задал значение), иначе прибавить дельту. Ниже нуля XP не опускается.
     */
    public static long resolveXp(long currentXp, long delta, Long setValue) {
        long result = setValue != null ? setValue : currentXp + delta;
        return Math.max(0L, result);
    }
}
```

- [ ] **Step 4: Запустить тест, убедиться что проходит**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod" && ./gradlew test --tests '*SyncQueueTest*'
```
Ожидание: PASS (7 тестов).

- [ ] **Step 5: Коммит**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod"
git add src/main/java/ru/liko/pjmbasemod/common/backend/SyncQueue.java src/test/java/ru/liko/pjmbasemod/common/backend/SyncQueueTest.java
git commit -m "feat(backend): очереди выгрузки и подтверждений с юнит-тестами"
```

---

### Task 7: BackendClient — HTTP-транспорт мода

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/backend/BackendClient.java`

**Interfaces:**
- Consumes: `SyncQueue` (Task 6), геттеры `Config.isBackendEnabled()`/`getBackendUrl()`/`getBackendSecret()`/`getBackendPushSeconds()`/`getBackendPollSeconds()` (Task 5), эндпоинты `/api/game/players/sync` и `/api/game/adjustments/poll` (Task 3), `RankService.addXpDirect`/`addXpOffline`, `RankSavedData.get(server).xp(uuid)`, `RankRegistry.get().rankForXp(int)`.
- Produces:
  - `BackendClient.markDirty(UUID playerId)` — вызывается из `RankService`
  - `BackendClient.onServerStarted(MinecraftServer server)` — запуск планировщика
  - `BackendClient.onServerStopping()` — остановка
  - `BackendClient.flushNow(MinecraftServer server)` — принудительная выгрузка (логаут)

- [ ] **Step 1: Написать реализацию**

Создай `src/main/java/ru/liko/pjmbasemod/common/backend/BackendClient.java`:

```java
package ru.liko.pjmbasemod.common.backend;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.rank.RankRegistry;
import ru.liko.pjmbasemod.common.rank.RankSavedData;
import ru.liko.pjmbasemod.common.rank.RankService;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Мост к бэкенду инфраструктуры (Launcher): выгружает XP/ранг игроков и забирает
 * правки, сделанные из дашборда или Telegram-бота.
 *
 * <p>Весь HTTP идёт на своём планировщике: игровой тик сеть не ждёт никогда.
 * Применение правок возвращается на серверный тред через {@code server.execute}.
 * Сбой связи не мешает игре — выгрузка копится в {@link SyncQueue} и уходит следующей
 * попыткой; правки бэкенд повторит сам, пока не получит подтверждение.</p>
 */
public final class BackendClient {

    private BackendClient() {}

    private static final SyncQueue QUEUE = new SyncQueue();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private static volatile ScheduledExecutorService scheduler;
    /** Состояние связи: логируем смену, а не каждую неудачную попытку (иначе консоль зашумится). */
    private static volatile boolean linkOk = false;

    /** Игрок изменился — выгрузить при ближайшем флаше. */
    public static void markDirty(UUID playerId) {
        if (!Config.isBackendEnabled()) return;
        QUEUE.markDirty(playerId);
    }

    public static void onServerStarted(MinecraftServer server) {
        if (!active() || scheduler != null) return;
        ScheduledExecutorService exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "pjm-backend-sync");
            t.setDaemon(true);
            return t;
        });
        scheduler = exec;

        // Стартовый снимок онлайна: перезапуск сервера не должен оставлять бэкенд
        // с устаревшими значениями (дисковой ретрай-очереди у нас намеренно нет).
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            QUEUE.markDirty(player.getUUID());
        }

        long push = Config.getBackendPushSeconds();
        long poll = Config.getBackendPollSeconds();
        exec.scheduleWithFixedDelay(() -> safely(() -> pushOnce(server)), push, push, TimeUnit.SECONDS);
        exec.scheduleWithFixedDelay(() -> safely(() -> pollOnce(server)), poll, poll, TimeUnit.SECONDS);
        Pjmbasemod.LOGGER.info("Backend sync: включён ({}, push {}с, poll {}с)",
                Config.getBackendUrl(), push, poll);
    }

    public static void onServerStopping() {
        ScheduledExecutorService exec = scheduler;
        scheduler = null;
        if (exec != null) exec.shutdownNow();
    }

    /** Немедленная выгрузка (логаут игрока) — не ждём следующего тика планировщика. */
    public static void flushNow(MinecraftServer server) {
        ScheduledExecutorService exec = scheduler;
        if (exec == null || !active()) return;
        exec.execute(() -> safely(() -> pushOnce(server)));
    }

    private static boolean active() {
        return Config.isBackendEnabled()
                && !Config.getBackendUrl().isBlank()
                && !Config.getBackendSecret().isBlank();
    }

    private static void safely(Runnable task) {
        try {
            task.run();
        } catch (Exception e) {
            // Планировщик отменяет задачу, выбросившую исключение — глушим здесь,
            // иначе одна сетевая ошибка навсегда останавливает синхронизацию.
            if (linkOk) {
                Pjmbasemod.LOGGER.warn("Backend sync: ошибка задачи: {}", e.toString());
                linkOk = false;
            }
        }
    }

    // ---------------------------------------------------------------- выгрузка

    private static void pushOnce(MinecraftServer server) {
        Set<UUID> ids = QUEUE.drainDirty();
        if (ids.isEmpty()) return;

        // Чтение SavedData — на серверном треде; собираем тело там же и отдаём сюда.
        String body;
        try {
            body = server.submit(() -> buildSyncBody(server, ids)).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            QUEUE.restoreDirty(ids);
            return;
        }
        if (body == null) return;

        if (!post("/api/game/players/sync", body)) {
            QUEUE.restoreDirty(ids);
        }
    }

    private static String buildSyncBody(MinecraftServer server, Set<UUID> ids) {
        RankSavedData data = RankSavedData.get(server);
        JsonArray players = new JsonArray();
        for (UUID id : ids) {
            int xp = data.xp(id);
            JsonObject entry = new JsonObject();
            entry.addProperty("uuid", id.toString());
            entry.addProperty("name", displayName(server, id));
            entry.addProperty("xp", xp);
            entry.addProperty("rankId", RankRegistry.get().rankForXp(xp).id());
            players.add(entry);
        }
        JsonObject root = new JsonObject();
        root.add("players", players);
        return root.toString();
    }

    /** Ник для отображения в панели. Офлайн-игрока в кеше профилей может не быть — тогда пусто. */
    private static String displayName(MinecraftServer server, UUID id) {
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getGameProfile().getName();
        return server.getProfileCache() == null ? ""
                : server.getProfileCache().get(id).map(p -> p.getName()).orElse("");
    }

    // ---------------------------------------------------------------- опрос правок

    private static void pollOnce(MinecraftServer server) {
        List<Long> acks = QUEUE.drainAcks();
        JsonArray ackArray = new JsonArray();
        for (Long id : acks) ackArray.add(id);
        JsonObject request = new JsonObject();
        request.add("ack", ackArray);

        String response = postForBody("/api/game/adjustments/poll", request.toString());
        if (response == null) {
            // Подтверждения не доехали — вернём их в очередь, иначе правка прилетит повторно.
            for (Long id : acks) QUEUE.markApplied(id);
            return;
        }

        JsonObject root = JsonParser.parseString(response).getAsJsonObject();
        if (!root.has("adjustments") || !root.get("adjustments").isJsonArray()) return;
        JsonArray list = root.getAsJsonArray("adjustments");
        if (list.isEmpty()) return;

        server.execute(() -> {
            for (JsonElement element : list) {
                applyAdjustment(server, element.getAsJsonObject());
            }
        });
    }

    /** Применение одной правки. Строго на серверном треде (вызывается из {@code server.execute}). */
    private static void applyAdjustment(MinecraftServer server, JsonObject adjustment) {
        UUID playerId;
        try {
            playerId = UUID.fromString(adjustment.get("uuid").getAsString());
        } catch (Exception e) {
            // Битую запись подтверждаем, иначе бэкенд будет слать её вечно.
            if (adjustment.has("id")) QUEUE.markApplied(adjustment.get("id").getAsLong());
            return;
        }

        long delta = adjustment.has("delta") ? adjustment.get("delta").getAsLong() : 0L;
        Long setValue = adjustment.has("setValue") && !adjustment.get("setValue").isJsonNull()
                ? adjustment.get("setValue").getAsLong() : null;

        int currentXp = RankSavedData.get(server).xp(playerId);
        long target = SyncQueue.resolveXp(currentXp, delta, setValue);
        int effective = (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, target - currentXp));

        if (effective != 0) {
            ServerPlayer online = server.getPlayerList().getPlayer(playerId);
            if (online != null) {
                RankService.addXpDirect(online, effective, "admin");
            } else {
                RankService.addXpOffline(server, playerId, effective, "admin");
            }
            QUEUE.markDirty(playerId);
            Pjmbasemod.LOGGER.info("Backend sync: правка XP {} на {} ({})", playerId, effective,
                    adjustment.has("reason") ? adjustment.get("reason").getAsString() : "");
        }
        if (adjustment.has("id")) QUEUE.markApplied(adjustment.get("id").getAsLong());
    }

    // ---------------------------------------------------------------- транспорт

    private static boolean post(String path, String body) {
        return postForBody(path, body) != null;
    }

    /** {@code null} — запрос не удался (сеть, не-2xx). Тело ответа — при успехе. */
    private static String postForBody(String path, String body) {
        if (!active()) return null;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(Config.getBackendUrl() + path))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("X-Game-Secret", Config.getBackendSecret())
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                // 401 — самая частая тихая поломка: секрет мода не совпал с GAME_API_SECRET.
                Pjmbasemod.LOGGER.warn("Backend sync: {} ответил {} — проверь backend.secret в конфиге",
                        path, response.statusCode());
                linkOk = false;
                return null;
            }
            if (!linkOk) {
                Pjmbasemod.LOGGER.info("Backend sync: связь с бэкендом установлена");
                linkOk = true;
            }
            return response.body();
        } catch (Exception e) {
            if (linkOk) {
                Pjmbasemod.LOGGER.warn("Backend sync: запрос {} не удался: {}", path, e.toString());
                linkOk = false;
            }
            return null;
        }
    }
}
```

- [ ] **Step 2: Компиляция**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod" && ./gradlew compileJava
```
Ожидание: BUILD SUCCESSFUL.

Если `server.getProfileCache().get(id)` не компилируется (в 1.21.1 сигнатура — `get(UUID)` возвращает `Optional<GameProfile>`), сверься с фактическим API: замени на вариант, который возвращает `Optional`, либо оставь только ник онлайн-игрока и пустую строку для офлайна — ник в панели не критичен.

- [ ] **Step 3: Коммит**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod"
git add src/main/java/ru/liko/pjmbasemod/common/backend/BackendClient.java
git commit -m "feat(backend): HTTP-клиент выгрузки XP и опроса правок"
```

---

### Task 8: Хуки — старт/стоп сервера, изменение XP, логаут

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/rank/RankService.java` (метод `setXpInternal` ~строка 352; метод `addXpOffline` ~строка 139)
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java` (`onServerStarted`, `onLogout` ~строка 261; добавить `onServerStopping`)

**Interfaces:**
- Consumes: `BackendClient.markDirty(UUID)`, `BackendClient.onServerStarted(MinecraftServer)`, `BackendClient.onServerStopping()`, `BackendClient.flushNow(MinecraftServer)` (Task 7).
- Produces: ничего нового наружу.

- [ ] **Step 1: Пометка изменившегося XP**

В `RankService.setXpInternal`, сразу после `data.setXp(player.getUUID(), newXp);`:

```java
        // Единственная точка изменения XP онлайн-игрока — здесь и помечаем к выгрузке.
        ru.liko.pjmbasemod.common.backend.BackendClient.markDirty(player.getUUID());
```

В `RankService.addXpOffline`, сразу после `data.setXp(playerId, newXp);`:

```java
        ru.liko.pjmbasemod.common.backend.BackendClient.markDirty(playerId);
```

- [ ] **Step 2: Запуск и остановка планировщика**

В `PjmServerEvents.onServerStarted`, в конец метода:

```java
        ru.liko.pjmbasemod.common.backend.BackendClient.onServerStarted(event.getServer());
```

(Сверься с фактическим типом события в этом методе: если сервер достаётся иначе — используй имеющуюся переменную.)

Добавь новый обработчик рядом с `onServerStarted`:

```java
    @SubscribeEvent
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        ru.liko.pjmbasemod.common.backend.BackendClient.onServerStopping();
    }
```

- [ ] **Step 3: Выгрузка при логауте**

В `PjmServerEvents.onLogout`, внутри блока `if (event.getEntity() instanceof ServerPlayer sp)`, последней строкой:

```java
            // Игрок ушёл — не ждём следующего тика планировщика, выгружаем сразу.
            ru.liko.pjmbasemod.common.backend.BackendClient.flushNow(sp.server);
```

- [ ] **Step 4: Компиляция и тесты**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod" && ./gradlew compileJava compileClientJava test
```
Ожидание: BUILD SUCCESSFUL, все тесты зелёные.

- [ ] **Step 5: Коммит**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod"
git add src/main/java/ru/liko/pjmbasemod/common/rank/RankService.java src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java
git commit -m "feat(backend): хуки выгрузки XP на изменение, логаут и жизненный цикл сервера"
```

---

### Task 9: Документация

**Files:**
- Create: `docs/BACKEND_SYNC.md`
- Modify: `CLAUDE.md` (таблица документации в разделе «Документация (`docs/`)»; новая подсистема в разделе «Подсистемы»; секция `backend` в перечислении секций `Config.java`)

**Interfaces:**
- Consumes: всё предыдущее.
- Produces: ничего.

- [ ] **Step 1: Написать документ**

Создай `docs/BACKEND_SYNC.md`:

```markdown
# Синхронизация с бэкендом Launcher

Ранг и XP игроков зеркалятся в Postgres инфраструктуры (репозиторий `Launcher`),
чтобы их видели дашборд и Telegram-бот и могли править оттуда.

## Как это устроено

Своей БД у мода нет. Мод — HTTP-клиент Go-бэкенда:

- **Выгрузка.** Любое изменение XP помечает игрока в `SyncQueue`; раз в
  `backend.pushSeconds` накопленное уходит батчем на `POST /api/game/players/sync`
  (upsert в `player_profiles`). Логаут выгружает немедленно.
- **Правки извне.** Дашборд и бот **не пишут XP напрямую** — они кладут запись в
  `player_xp_adjustments`. Раз в `backend.pollSeconds` мод забирает неприменённые
  правки (`POST /api/game/adjustments/poll`), применяет их через
  `RankService.addXpDirect` (онлайн) либо `addXpOffline` и подтверждает id
  следующим опросом.

Единственный источник истины — `RankSavedData` игрового сервера. Из-за этого
конфликта двух писателей не возникает и разрешать его не нужно.

## Конфигурация

Секция `backend` в `config/pjmbasemod/config.json`:

| Поле | По умолчанию | Смысл |
|------|--------------|-------|
| `enabled` | `false` | Выключено — ни трафика, ни фоновых потоков |
| `url` | `""` | Базовый URL бэкенда без слэша на конце |
| `secret` | `""` | Общий секрет, заголовок `X-Game-Secret` |
| `pushSeconds` | `30` | Период выгрузки накопленных изменений |
| `pollSeconds` | `10` | Период опроса правок |

На стороне бэкенда тот же секрет — env `GAME_API_SECRET` (пустой в dev
деривируется из `JWT_SECRET`).

## Поведение при сбоях

Бэкенд недоступен или отвечает не-2xx: игра не страдает. Выгрузка возвращается
в очередь и уходит следующей попыткой, неподтверждённые правки бэкенд пришлёт
повторно. В лог пишется одна строка на смену состояния связи, а не на каждую
попытку. Ответ 401 почти всегда означает расхождение `backend.secret` и
`GAME_API_SECRET`.

Дисковой ретрай-очереди нет намеренно: при старте сервера мод выгружает всех
онлайн-игроков заново, чего достаточно.

## Эндпоинты

| Метод | Путь | Кто зовёт |
|-------|------|-----------|
| POST | `/api/game/players/sync` | Мод (секрет) |
| POST | `/api/game/adjustments/poll` | Мод (секрет) |
| GET | `/api/admin/game/players` | Дашборд (сессия админа) |
| POST | `/api/admin/game/players/:uuid/adjust` | Дашборд (сессия админа) |
```

- [ ] **Step 2: Обновить CLAUDE.md**

В разделе «Подсистемы (`common/<package>/`)» добавь подраздел (после `### rank`):

```markdown
### backend
`BackendClient`, `SyncQueue` — зеркалирование ранга/XP в Postgres инфраструктуры
Launcher по HTTP (заголовок `X-Game-Secret`). Своей БД у мода нет: авторитетен
`RankSavedData`, бэкенд — витрина для дашборда и бота. Правки извне идут очередью
`player_xp_adjustments`, мод их поллит и применяет через `RankService.addXpDirect`
/`addXpOffline`. Весь HTTP — на своём планировщике, игровой тик сеть не ждёт.
Конфиг-секция `backend` — [`docs/BACKEND_SYNC.md`](./docs/BACKEND_SYNC.md).
```

В перечислении секций `Config.java` (раздел «Точки входа») добавь `backend` в список секций.

В таблицу раздела «Документация (`docs/`)» добавь строку:

```markdown
| [`docs/BACKEND_SYNC.md`](./docs/BACKEND_SYNC.md) | Зеркалирование ранга/XP в Postgres инфры Launcher, конфиг `backend`, эндпоинты. |
```

- [ ] **Step 3: Финальная проверка**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod" && ./gradlew compileJava compileClientJava test
```
Ожидание: BUILD SUCCESSFUL.

- [ ] **Step 4: Переиндексировать семантический поиск**

```bash
/home/liko/Разработка/Qdrant/qdrant.sh index pjm-basemod
```

- [ ] **Step 5: Коммит**

```bash
cd "/home/liko/Разработка/NeoForge/Curseforge Mods/PJM-BaseMod"
git add docs/BACKEND_SYNC.md CLAUDE.md
git commit -m "docs(backend): описание синхронизации с бэкендом Launcher"
```

---

## Ручная проверка после всех задач

Внутриигровую проверку выполняет пользователь из пути без `!`:

1. Поднять dev-стек инфры: `cd ~/Разработка/Launcher && ./dev.sh`.
2. В `config/pjmbasemod/config.json` задать `backend.enabled = true`,
   `backend.url = "http://127.0.0.1:8080"`, `backend.secret` = значение
   `GAME_API_SECRET` бэкенда (или `game:<JWT_SECRET>`, если env пуст).
3. Зайти в игру, получить XP (`/pjm rank addxp <ник> 100`) — в логе сервера
   появляется «Backend sync: связь с бэкендом установлена», в таблице
   `player_profiles` через ≤ `pushSeconds` видно новое значение.
4. Создать правку: `POST /api/admin/game/players/<uuid>/adjust` с телом
   `{"delta":500,"reason":"тест"}` — XP игрока меняется в игре через
   ≤ `pollSeconds`, `applied_at` у правки проставляется.
