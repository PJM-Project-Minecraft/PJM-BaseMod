# PJM BaseMod — Agent Instructions

Тактический PvP-мод для **Minecraft 1.21.1 / NeoForge 21.1.172 / Java 21**. MODID `pjmbasemod`, group `ru.liko`.

**Язык общения, комментариев и документации — русский.**

> Подробная архитектура описана в [`CLAUDE.md`](./CLAUDE.md). Этот файл — краткая выжимка критичных для агента правил. При расхождении доверяй реальному коду, а не [`DOCS.md`](./DOCS.md)/[`docs/`](./docs) (там идеализированная документация с несуществующими классами).

## Build & verify

```bash
./gradlew compileJava        # сборка common (src/main)
./gradlew compileClientJava  # сборка client (src/client)
./gradlew build              # полная сборка трёх JAR + datagen
./gradlew runData            # datagen → src/generated/resources
./gradlew verifySourceSetBoundaries verifyServerJarContents  # строгая проверка разделения
```

**`runClient` / `runServer` НЕ РАБОТАЮТ** из этого каталога: путь содержит `!Curseforge Mods`, символ `!` ломает dev-лаунчер NeoForge. Верификация агента = `compileJava` + `compileClientJava` + валидация JSON. Внутриигровую проверку выполняет пользователь.

## Архитектура: три source set'а (критично)

| Source set | Путь | Назначение |
|------------|------|------------|
| `common` | `src/main` | Общие типы и серверная gameplay-логика для integrated/dedicated server |
| `client` | `src/client` | GUI, рендер, ввод (зависит от `main`) |
| `server` | `src/server` | Только dedicated-server entrypoint и dedicated-only адаптеры |

**Жёсткое правило:** `client`/`server` импортируют `main`, но **`main` НИКОГДА не импортирует `client`** (иначе ломается dedicated-server JAR). Развязка S→C через прокси `PjmNetworking.CLIENT` (интерфейс `ClientPacketProxy`, по умолчанию `NOOP`), который `ClientInit` подменяет на `ClientPacketHandlersImpl`.

`main` входит и в client JAR, и в server JAR. Поэтому обычные менеджеры, `SavedData`, проверки
пакетов и другая серверная gameplay-логика остаются в `src/main`: они нужны встроенному серверу
одиночной игры. В `src/server` переносится только код, который принципиально не должен работать на
integrated server.

### Правила герметичной границы

- Любые обращения к `net.minecraft.client`, Blaze3D, LWJGL и пакету
  `ru.liko.pjmbasemod.client` разрешены только в `src/client/java`.
- Клиентские mixin-классы лежат в `src/client/java/ru/liko/pjmbasemod/mixin/`, даже если их имена
  перечислены в секции `client` общего mixin JSON. Общие и серверные mixin-классы остаются в
  `src/main/java/ru/liko/pjmbasemod/mixin/`.
- Все `assets/**` (текстуры, модели, локализация, звуки, шейдеры) лежат в
  `src/client/resources`. В `src/main/resources` остаются `data/**`, metadata и общие mixin JSON.
- Клиентские кэши и presentation-state (`Client*State`) всегда лежат в `src/client`, даже если не
  импортируют классы Minecraft. Пакеты и передаваемые по сети immutable snapshots остаются в
  `src/main`.
- `verifySourceSetBoundaries` блокирует client-ссылки/assets в common/server, а
  `verifyServerJarContents` блокирует client-пакеты и assets в server JAR. Не отключать эти задачи
  ради прохождения сборки — исправлять расположение файла или seam между source set'ами.

## Ключевые конвенции

- **Сеть:** пакеты регистрируются в `common/network/PjmNetworking`; при изменении состава пакетов **бампать `VERSION`**. C→S → `ServerPacketHandlers`/менеджеры; S→C → метод в `ClientPacketProxy` (default noop) + реализация в `ClientPacketHandlersImpl`.
- **События:** всё через `@EventBusSubscriber`. Server-хаб — `common/event/PjmServerEvents`. Отложенные действия на входе (телепорт) делать в `onPlayerTick`, **не** в `onLogin` (entity ещё не заспавнен).
- **Персистентность:** ванильный `SavedData` (`*SavedData` классы, per-world).
- **JSON-регистры** грузятся из `config/pjmbasemod/<subsystem>/` (НЕ из ресурсов мода), перезагрузка на `ServerStartedEvent` и `/pjm ... reload`.
- **Команды/состояние игроков:** через ванильный **scoreboard** (`Teams.resolvePlayerTeamId`, `Teams.all()`, пакет `common/teams/`). Классов `PjmPlayerData`/`PjmPermissions` нет.
- **GUI:** кастомные `Screen` **без `AbstractContainerMenu`**. Полноэкранные меню наследуют `PjmBaseScreen` (масштабирование, чтобы не вылезать за края) — см. [`docs/GUI_SCREENS.md`](./docs/GUI_SCREENS.md).
- **Звуки:** `SoundEvents` в моде = собственный `SoundEvent`, передавай напрямую в `level.playSound(...)` без `.value()`.
- **Mixins:** новые добавлять в пакет `mixin/` соответствующего source set: client-only — в
  `src/client`, общие/server — в `src/main`; сторону также указывать в mixin JSON.
- **Локализация:** при добавлении ключа — **во все 5 языков** (`src/client/resources/assets/pjmbasemod/lang/`: `ru_ru`, `en_us`, `uk_ua`, `de_de`, `zh_cn`).

## Шаблон новой подсистемы

`common/<name>/`: `*Manager` + `*Registry` (JSON) + `*SavedData` + `*Snapshot` + `*Permissions` → пакеты в `common/network/packet/` → регистрация в `PjmNetworking` (+ бамп `VERSION`) → метод в `ClientPacketProxy` + реализация в `ClientPacketHandlersImpl` → `client/gui/screen/*Screen` → клиентский `client/<name>/Client*State`.

## Тесты и Git

- Изменения кода по возможности сопровождай тестами; для багфиксов — регрессионные тесты.
- После каждой логически завершённой итерации предлагай закоммитить изменения с чётким сообщением (проблема + решение).

## Codex и Qdrant

- Для поиска незнакомой реализации сначала вызывай `qdr` MCP `semantic_search`, затем читай найденный диапазон строк; широкий `rg` используй только для точных символов и callers.
- Не перезаписывай незакоммиченные изменения пользователя. Для стандартной верификации запускай `./dev-check`; он выполняет безопасные для этого проекта `compileJava` и `compileClientJava`.

## Документация подсистем

- [`docs/DEPENDENCIES.md`](./docs/DEPENDENCIES.md) — опциональные зависимости
- [`docs/GUI_SCREENS.md`](./docs/GUI_SCREENS.md) — как делать GUI-экраны (`PjmBaseScreen`, масштабирование)
- [`docs/FACTION_COMMANDER.md`](./docs/FACTION_COMMANDER.md) — роль командира фракции
- [`docs/ROLES.md`](./docs/ROLES.md) — боевые роли и лимиты
