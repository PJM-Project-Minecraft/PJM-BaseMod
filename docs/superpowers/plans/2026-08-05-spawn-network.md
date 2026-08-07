# Спавн-сеть (база, рюкзак, ралли) — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Сделать возрождение управляемым модом: база становится настоящей точкой респавна, рюкзак-рация переезжает на общий механизм, появляется ралли отряда.

**Architecture:** Три источника возрождения (BASE / RADIO / RALLY) сводятся к одному классу `common/deploy/DeploymentService`: он хранит выбор игрока, авторитетно проверяет задержку, сам вызывает `PlayerList.respawn` и в `PlayerRespawnEvent` телепортирует по выбранному источнику. `RadioSpawnManager` теряет всю логику развёртывания и остаётся учётом слотов носителей. Ралли живёт записью в `RallySavedData` (источник истины) и сущностью `RallyEntity` (визуализация), чистые правила вынесены в `RallyRules` под юнит-тесты.

**Tech Stack:** Minecraft 1.21.1, NeoForge 21.1.172, Java 21, GeckoLib 4.x, Gson-конфиг, ванильный `SavedData`, JUnit 5.10.2.

## Global Constraints

- Основной язык комментариев, javadoc и сообщений игроку — **русский**.
- `src/main` (common) **НИКОГДА** не импортирует `src/client`. Развязка — через `ClientPacketProxy`.
- Верификация: `./gradlew compileJava` + `./gradlew compileClientJava` + `./gradlew test`. **`runClient`/`runServer` из этого каталога не работают** (символ `!` в пути ломает dev-лаунчер NeoForge).
- Юнит-тесты **не видят Minecraft**: source set `test` не расширен, любой `import net.minecraft.*` в тесте ломает `compileTestJava`. Тестировать можно только чистые классы из `src/main`.
- Классы тестов package-private (`class XxxTest {`, без `public`), в том же пакете, что и тестируемый класс.
- Ассеты (geo, animations, textures, models, lang, sounds.json) лежат в `src/client/resources/assets/pjmbasemod/`. Каталога `src/main/resources/assets/pjmbasemod/` не существует.
- Новые ключи локализации — **во все пять** файлов: `ru_ru.json`, `en_us.json`, `uk_ua.json`, `de_de.json`, `zh_cn.json`.
- `PjmNetworking.VERSION` сейчас `"85"` (`PjmNetworking.java:36`) — бампается один раз, в задаче 3, до `"86"`. История версий ведётся комментариями над объявлением, новая строка добавляется сверху.
- В `PjmNetworking.java:133` число пакетов в логе **захардкожено**: `Pjmbasemod.LOGGER.info("PJM-BaseMod: registered {} network payloads.", 86);` — правится руками при изменении состава.
- Каждый мутатор `SavedData` обязан звать `setDirty()`. `get(server)` — всегда через `server.overworld().getDataStorage()`.
- Порядок приоритетов на `PlayerRespawnEvent` жёсткий: телепорт — **NORMAL**, выдача кита (`PjmServerEvents.onRespawn` → `KitManager`) — **LOWEST**. Кит выдаётся уже на месте.
- Спека: [`docs/superpowers/specs/2026-08-05-spawn-network-design.md`](../specs/2026-08-05-spawn-network-design.md).

---

## Структура файлов

| Файл | Ответственность |
|---|---|
| `common/deploy/DeploymentService.java` | **создать** — выбор точки, гейт задержки, серверный респавн, телепорт в `PlayerRespawnEvent`, сборка списка вариантов |
| `common/deploy/DeploymentKind.java` | **создать** — enum BASE/RADIO/RALLY с числовым id для сети |
| `common/network/packet/DeploymentOptionsPacket.java` | **создать** — S→C, варианты на экран смерти; вложенный `Entry` переиспользуется маркерами |
| `common/network/packet/DeploymentMarkerSyncPacket.java` | **создать** — S→C, точки развёртывания на живую карту |
| `common/network/packet/DeploymentSelectPacket.java` | **создать** — C→S, выбор точки |
| `common/network/packet/PlaceRallyPacket.java` | **создать** — C→S, постановка ралли |
| `common/network/packet/RadioSpawnListPacket.java` | **удалить** — заменён `DeploymentOptionsPacket` |
| `common/network/packet/RadioCarrierSyncPacket.java` | **удалить** — заменён `DeploymentMarkerSyncPacket` |
| `common/network/packet/RadioSpawnSelectPacket.java` | **удалить** — заменён `DeploymentSelectPacket` |
| `common/basezone/BaseZoneManager.java` | **изменить** — добавить `spawnPos(server, team)` |
| `common/match/MatchManager.java` | **изменить** — `teleportToOwnBase` удаляется, оба вызова идут через `BaseZoneManager` |
| `common/radiospawn/RadioSpawnManager.java` | **изменить** — остаётся учёт слотов; развёртывание уезжает в `DeploymentService` |
| `common/rally/RallyRules.java` | **создать** — чистые правила, без Minecraft, под тесты |
| `common/rally/Rally.java` | **создать** — запись ралли |
| `common/rally/RallySavedData.java` | **создать** — персистентность ралли |
| `common/rally/RallyManager.java` | **создать** — тик, постановка, уничтожение, сущности |
| `common/entity/RallyEntity.java` | **создать** — GeckoLib-визуализация записи |
| `common/init/PjmEntities.java` | **изменить** — регистрация `RALLY` |
| `common/init/PjmSounds.java` | **изменить** — регистрация `rally.place` |
| `common/network/PjmNetworking.java` | **изменить** — состав пакетов, VERSION, счётчик в логе |
| `common/network/ClientPacketProxy.java` | **изменить** — методы новых S→C |
| `common/wipe/WipeService.java` | **изменить** — очистка ралли и сессии раций |
| `Config.java` | **изменить** — секции `rally` и `radioSpawn` |
| `client/network/ClientPacketHandlersImpl.java` | **изменить** — реализации новых S→C |
| `client/gui/screen/PjmDeathScreen.java` | **изменить** — хранит `DeploymentOptionsPacket.Entry` вместо радио-записей |
| `client/gui/screen/DeploymentMapScreen.java` | **изменить** — список строит сервер; клиент не зовёт `respawn()` |
| `client/gui/RadialMenuScreen.java` | **изменить** — пункт «Поставить ралли» |
| `client/deploy/ClientDeploymentState.java` | **создать** — зеркало маркеров (замена `ClientRadioCarrierState`) |
| `client/radiospawn/ClientRadioCarrierState.java` | **удалить** — заменён `ClientDeploymentState` |
| `client/renderer/PjmEntityRenderers.java` | **изменить** — рендерер ралли |
| `client/renderer/entity/RallyModel.java`, `RallyRenderer.java` | **создать** |
| `src/test/java/.../common/rally/RallyRulesTest.java` | **создать** |

---

### Task 1: База как позиция возрождения

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/basezone/BaseZoneManager.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java:435-457` (удалить `teleportToOwnBase` и `levelByName`), `:92`, `:210` (вызовы)
- Test: нет — код требует `MinecraftServer`, а тесты не видят Minecraft (см. Global Constraints). Верификация — компиляция.

**Interfaces:**
- Consumes: `BaseZoneSavedData.get(MinecraftServer)`, `BaseZone.isComplete()/owner()/dimension()/minX()/maxX()/minZ()/maxZ()/minY()`, `Teams.resolvePlayerTeamId(ServerPlayer)`.
- Produces:
  - `BaseZoneManager.spawnPos(MinecraftServer server, String team)` → `@Nullable BaseZoneManager.SpawnPos`
  - `BaseZoneManager.SpawnPos` = `record SpawnPos(ServerLevel level, double x, double y, double z)`
  - `BaseZoneManager.teleportToOwnBase(MinecraftServer server, ServerPlayer player)` → `boolean` (false — нет зоны/фракции)

- [ ] **Step 1: Добавить `SpawnPos` и `spawnPos` в `BaseZoneManager`**

Вставить в `BaseZoneManager` (после существующего `isInsideOwnZone`, около строки 107). Нужны импорты `net.minecraft.server.level.ServerLevel` и `net.minecraft.world.level.levelgen.Heightmap` — проверить, что они уже есть, иначе добавить.

```java
    /** Позиция возрождения на базе: измерение и точные координаты. */
    public record SpawnPos(ServerLevel level, double x, double y, double z) {}

    /**
     * Точка возрождения фракции — центр её завершённой зоны базы, посаженный на поверхность.
     * {@code null}, если у фракции нет завершённой зоны: тогда возрождение остаётся ванильным.
     *
     * <p>Раньше этот расчёт жил приватным в {@code MatchManager} и обслуживал только фазу
     * STAGING. Потребителей теперь два — телепорт живого и респавн мёртвого, — поэтому метод
     * возвращает позицию, а не двигает игрока.</p>
     */
    @Nullable
    public static SpawnPos spawnPos(MinecraftServer server, String team) {
        if (server == null || team == null || team.isBlank()) return null;
        for (BaseZone zone : BaseZoneSavedData.get(server).zones()) {
            if (!zone.isComplete() || !zone.owner().equals(team)) continue;
            ServerLevel level = levelByName(server, zone.dimension());
            if (level == null) return null;
            double x = (zone.minX() + zone.maxX()) / 2.0 + 0.5;
            double z = (zone.minZ() + zone.maxZ()) / 2.0 + 0.5;
            double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (int) Math.floor(x), (int) Math.floor(z));
            return new SpawnPos(level, x, Math.max(y, zone.minY()), z);
        }
        return null;
    }

    /** Телепорт в центр своей базы. {@code false} — у фракции нет зоны, игрока не трогали. */
    public static boolean teleportToOwnBase(MinecraftServer server, ServerPlayer player) {
        String team = Teams.resolvePlayerTeamId(player);
        SpawnPos pos = spawnPos(server, team);
        if (pos == null) return false;
        player.teleportTo(pos.level(), pos.x(), pos.y(), pos.z(), player.getYRot(), player.getXRot());
        return true;
    }

    private static ServerLevel levelByName(MinecraftServer server, String dimension) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(dimension)) return level;
        }
        return null;
    }
```

- [ ] **Step 2: Удалить дубликат из `MatchManager`**

Удалить целиком `MatchManager.teleportToOwnBase` (`:435-450`) и `MatchManager.levelByName` (`:452-457`).

Проверить грепом, что `levelByName` больше нигде в `MatchManager` не используется:

```bash
grep -n "levelByName" src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java
```

Ожидается: пусто. Если есть другие вызовы — оставить приватный `levelByName` в `MatchManager`, удалить только `teleportToOwnBase`.

- [ ] **Step 3: Перевести оба вызова в `MatchManager`**

В `tickStaging` (`MatchManager.java:92`) заменить:

```java
            teleportToOwnBase(server, player);
```

на:

```java
            ru.liko.pjmbasemod.common.basezone.BaseZoneManager.teleportToOwnBase(server, player);
```

В `startRound` (`MatchManager.java:210`) — та же замена.

- [ ] **Step 4: Собрать**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL. При ошибке «cannot find symbol Heightmap/ServerLevel/Nullable» — дописать импорты в `BaseZoneManager`:
`import net.minecraft.server.level.ServerLevel;`, `import net.minecraft.world.level.levelgen.Heightmap;`, `import javax.annotation.Nullable;`.

- [ ] **Step 5: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/basezone/BaseZoneManager.java src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java
git commit -m "refactor(basezone): поднять расчёт точки базы из MatchManager в BaseZoneManager"
```

---

### Task 2: `DeploymentService` — единый механизм развёртывания

Ставит базу настоящей точкой возрождения и делает задержку авторитетной. Ключевое изменение механики: **респавн инициирует сервер**, а не клиент. `PlayerList.respawn(ServerPlayer, boolean, Entity.RemovalReason)` (проверено в исходниках 1.21.1) возвращает **нового** `ServerPlayer` — старая ссылка после вызова невалидна.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/deploy/DeploymentKind.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/deploy/DeploymentService.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/DeploymentSelectPacket.java`
- Test: нет (Minecraft-код).

**Interfaces:**
- Consumes: `BaseZoneManager.spawnPos` и `BaseZoneManager.SpawnPos` (Task 1); `Teams.resolvePlayerTeamId`; `Config.isMatchEnabled()`, `Config.getMatchRespawnDelaySecondsBase()`, `Config.getMatchRespawnDelaySecondsRadio()`.
- Produces:
  - `DeploymentKind` — enum `BASE(0)`, `RADIO(1)`, `RALLY(2)`; `int id()`, `static DeploymentKind byId(int)` (неизвестный → `BASE`).
  - `DeploymentService.markDeath(ServerPlayer)` — запомнить момент смерти.
  - `DeploymentService.select(ServerPlayer player, DeploymentKind kind, UUID id)` — обработчик C→S.
  - `DeploymentService.onRespawn(PlayerEvent.PlayerRespawnEvent)` — `@SubscribeEvent`, NORMAL.
  - `DeploymentService.onServerTick(MinecraftServer)` — страховка от зависания на экране смерти.
  - `DeploymentService.delaySecondsFor(DeploymentKind)` → `int`.
  - `DeploymentService.clearSession()` — сброс между раундами.

- [ ] **Step 1: Создать `DeploymentKind`**

```java
package ru.liko.pjmbasemod.common.deploy;

/**
 * Источник возрождения. Числовой {@code id} ходит по сети — менять значения нельзя,
 * только дописывать новые в конец.
 */
public enum DeploymentKind {

    BASE(0),
    RADIO(1),
    RALLY(2);

    private final int id;

    DeploymentKind(int id) {
        this.id = id;
    }

    public int id() {
        return id;
    }

    /** Неизвестный id из сети трактуем как базу: она доступна всегда. */
    public static DeploymentKind byId(int id) {
        for (DeploymentKind kind : values()) {
            if (kind.id == id) return kind;
        }
        return BASE;
    }
}
```

- [ ] **Step 2: Создать `DeploymentSelectPacket`**

```java
package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.UUID;

/**
 * C→S: выбор точки развёртывания с экрана смерти. Сервер сам вызывает респавн,
 * когда задержка истекла — клиент {@code respawn()} больше не дёргает.
 *
 * @param kind id из {@code DeploymentKind}
 * @param id   носитель рации или ралли; для базы — нулевой UUID
 */
public record DeploymentSelectPacket(int kind, UUID id) implements CustomPacketPayload {

    /** Заглушка для базы: у неё нет идентификатора точки. */
    public static final UUID NONE = new UUID(0L, 0L);

    public static final Type<DeploymentSelectPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "deployment_select"));

    public static final StreamCodec<ByteBuf, DeploymentSelectPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, DeploymentSelectPacket::kind,
                    UUIDUtil.STREAM_CODEC, DeploymentSelectPacket::id,
                    DeploymentSelectPacket::new
            );

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
```

- [ ] **Step 3: Создать `DeploymentService` с одним источником BASE**

Ралли и рация подключаются в задачах 3 и 7 — сейчас их ветки помечены и делегируют на базу.

```java
package ru.liko.pjmbasemod.common.deploy;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.basezone.BaseZoneManager;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Единая точка развёртывания: игрок выбирает источник возрождения на экране смерти,
 * сервер проверяет задержку, сам инициирует респавн и в {@link PlayerEvent.PlayerRespawnEvent}
 * ставит игрока туда, куда тот выбрал.
 *
 * <p>Респавн инициирует именно сервер — иначе задержку возрождения на базе нельзя
 * проверить авторитетно: ванильный путь идёт от клиентского {@code player.respawn()},
 * и модифицированный клиент проходит его без ожидания.</p>
 *
 * <p>Состояние сессионное: выбор живёт от смерти до респавна, момент смерти — до него же.
 * Переживать рестарт тут нечему.</p>
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class DeploymentService {

    /** Запас поверх задержки возрождения, после которого сервер возрождает сам. */
    private static final int AUTO_RESPAWN_GRACE_SECONDS = 30;

    /** Выбранная точка: игрок → (вид, идентификатор). Живёт до респавна. */
    private static final Map<UUID, Choice> PENDING = new ConcurrentHashMap<>();

    /** Момент смерти, мс — база отсчёта задержки возрождения. */
    private static final Map<UUID, Long> DEATH_AT = new ConcurrentHashMap<>();

    private static int tickCounter;

    private DeploymentService() {}

    private record Choice(DeploymentKind kind, UUID id) {}

    // ---------------------------------------------------------------- жизненный цикл

    /**
     * Вызывается из {@code PjmServerEvents.onLivingDeath}. {@code putIfAbsent}, не {@code put}:
     * список вариантов пересылается раз в секунду, пока игрок мёртв, и безусловная запись
     * сдвигала бы момент смерти на каждой рассылке — гейт задержки не открылся бы никогда.
     */
    public static void markDeath(ServerPlayer victim) {
        if (victim == null) return;
        DEATH_AT.putIfAbsent(victim.getUUID(), System.currentTimeMillis());
    }

    /** Задержка возрождения для источника, секунды; 0 — не блокирует. */
    public static int delaySecondsFor(DeploymentKind kind) {
        if (!Config.isMatchEnabled()) return 0;
        return kind == DeploymentKind.BASE
                ? Config.getMatchRespawnDelaySecondsBase()
                : Config.getMatchRespawnDelaySecondsRadio();
    }

    /** Прошла ли задержка с момента смерти. Нет записи о смерти — считаем, что прошла. */
    private static boolean delayElapsed(ServerPlayer player, DeploymentKind kind) {
        int delay = delaySecondsFor(kind);
        if (delay <= 0) return true;
        Long diedAt = DEATH_AT.get(player.getUUID());
        return diedAt == null || System.currentTimeMillis() - diedAt >= delay * 1000L;
    }

    /**
     * Обработчик {@code DeploymentSelectPacket}. Ранний выбор молча отбрасывается —
     * клиент гасит кнопку сам, и повторный клик придёт, когда отсчёт истечёт.
     */
    public static void select(ServerPlayer player, DeploymentKind kind, UUID id) {
        if (player == null || player.getServer() == null) return;
        if (!player.isDeadOrDying()) return;
        if (!delayElapsed(player, kind)) return;
        PENDING.put(player.getUUID(), new Choice(kind, id));
        respawnNow(player);
    }

    /**
     * Серверный респавн. {@code PlayerList.respawn} возвращает НОВОГО {@code ServerPlayer} —
     * переданная ссылка после вызова невалидна, поэтому её тут больше не используют.
     * Телепорт делает {@link #onRespawn}, который сработает внутри этого же вызова
     * уже с новым игроком.
     */
    private static void respawnNow(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
    }

    /**
     * Через сколько после смерти сервер возрождает сам, если игрок ничего не выбрал.
     * Считается от задержки возрождения, а не константой: при {@code respawnDelaySeconds*}
     * больше порога страховка срабатывала бы раньше, чем игрок вообще получает право
     * выбрать точку, и отменяла бы задержку — ту самую, ради авторитетности которой
     * респавн и переехал на сервер. Конфиг допускает задержку до 300 секунд.
     */
    private static long autoRespawnMillis() {
        int delay = Math.max(delaySecondsFor(DeploymentKind.BASE),
                delaySecondsFor(DeploymentKind.RADIO));
        return (Math.max(delay, 30) + AUTO_RESPAWN_GRACE_SECONDS) * 1000L;
    }

    /**
     * Страховка от зависания на экране смерти: пакет с выбором мог не дойти, а без респавна
     * игрок заперт навсегда. Вызывается раз в секунду из {@code PjmServerEvents.onServerTick}.
     */
    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        if (++tickCounter % 20 != 0) return;
        long now = System.currentTimeMillis();
        long threshold = autoRespawnMillis();
        List<ServerPlayer> stuck = null;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.isDeadOrDying()) continue;
            Long diedAt = DEATH_AT.get(player.getUUID());
            if (diedAt == null || now - diedAt < threshold) continue;
            if (stuck == null) stuck = new ArrayList<>();
            stuck.add(player);
        }
        if (stuck == null) return;
        // Респавн строго ВНЕ обхода: PlayerList.respawn делает players.remove + players.add,
        // а getPlayers() отдаёт unmodifiableList поверх того же ArrayList — итератор увидел бы
        // сдвинувшийся modCount и бросил ConcurrentModificationException прямо из тика сервера.
        for (ServerPlayer player : stuck) {
            PENDING.put(player.getUUID(), new Choice(DeploymentKind.BASE, DeploymentSelectPacket.NONE));
            respawnNow(player);
        }
    }

    /** Приоритет NORMAL: кит выдаётся в {@code PjmServerEvents.onRespawn} с LOWEST, уже на месте. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Момент смерти отработан: следующая смерть должна запомнить свой собственный,
        // а не унаследовать этот через putIfAbsent. Снимается до любых проверок ниже.
        DEATH_AT.remove(player.getUUID());
        Choice choice = PENDING.remove(player.getUUID());
        if (choice == null) return;
        if (choice.kind() != DeploymentKind.BASE) {
            // RADIO подключается в задаче 3, RALLY — в задаче 7.
            deployToBase(player);
            return;
        }
        deployToBase(player);
    }

    /** Возрождение на базе. Нет зоны у фракции — оставляем ванильную точку. */
    private static void deployToBase(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        if (!BaseZoneManager.teleportToOwnBase(server, player)) {
            player.sendSystemMessage(Component.literal(
                    "У вашей фракции нет зоны базы — возрождение на точке мира.")
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    /** Сброс сессии между раундами. */
    public static void clearSession() {
        PENDING.clear();
        DEATH_AT.clear();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
        DEATH_AT.remove(event.getEntity().getUUID());
    }
}
```

Импорт для константы `NONE`: `import ru.liko.pjmbasemod.common.network.packet.DeploymentSelectPacket;`

- [ ] **Step 4: Зарегистрировать пакет и подключить хуки**

В `PjmNetworking.onRegisterPayloads`, в блок `===== Client → Server =====` (начинается на `:51`), добавить строкой рядом с `DeployToRadioPacket`:

```java
        r.playToServer(DeploymentSelectPacket.TYPE, DeploymentSelectPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.deploy.DeploymentService.select((ServerPlayer) ctx.player(), ru.liko.pjmbasemod.common.deploy.DeploymentKind.byId(p.kind()), p.id())));
```

В `PjmServerEvents.onLivingDeath` (`:127-144`) добавить последней строкой тела:

```java
        ru.liko.pjmbasemod.common.deploy.DeploymentService.markDeath(victim);
```

В `PjmServerEvents.onServerTick` (`:442-456`) добавить строкой перед `tickDayCycle(event.getServer());`:

```java
        ru.liko.pjmbasemod.common.deploy.DeploymentService.onServerTick(event.getServer());
```

- [ ] **Step 5: Через сервер идёт ТОЛЬКО база; путь рации не трогать**

Ветка рации остаётся ровно как была — иначе эта задача оставила бы мод в состоянии, где
возрождение на рации молча вырождается в возрождение на базе (сервер задачи 2 знает только
`BASE`). Промежуточный коммит не должен ломать работающую механику; рацию переносит задача 3.

В `DeploymentMapScreen.deploy()` (`:221-230`) заменить тело:

```java
    private void deploy(SpawnPoint p) {
        if (deployed || minecraft == null || minecraft.player == null) return;
        if (respawnDelayLeft(p) > 0) return;
        if (p.radio() != null) {
            if (cooldownLeft(p.radio()) > 0) return;
            PjmNetworking.sendToServer(new RadioSpawnSelectPacket(p.radio().id()));
        }
        deployed = true;
        minecraft.player.respawn();
    }
```

на:

```java
    private void deploy(SpawnPoint p) {
        if (deployed || minecraft == null || minecraft.player == null) return;
        if (respawnDelayLeft(p) > 0) return;
        if (p.radio() != null) {
            // Рация пока идёт прежним путём: клиентский respawn() + RadioSpawnSelectPacket.
            // Задача 3 переносит её на DeploymentService вместе с остальным.
            if (cooldownLeft(p.radio()) > 0) return;
            PjmNetworking.sendToServer(new RadioSpawnSelectPacket(p.radio().id()));
            deployed = true;
            minecraft.player.respawn();
            return;
        }
        // База — уже через сервер: только он знает, истекла ли задержка.
        PjmNetworking.sendToServer(new DeploymentSelectPacket(
                DeploymentKind.BASE.id(), DeploymentSelectPacket.NONE));
        deployed = true;
    }
```

Импорты в `DeploymentMapScreen`: **добавить** (не заменять — `RadioSpawnSelectPacket` ещё нужен)
`import ru.liko.pjmbasemod.common.deploy.DeploymentKind;` и
`import ru.liko.pjmbasemod.common.network.packet.DeploymentSelectPacket;`.

Соответственно в `DeploymentService.onRespawn` ветка «не BASE» недостижима с клиента этой
задачи, но оставлена как защита от чужого пакета — она откатывает на базу, а не падает.

- [ ] **Step 6: Собрать**

Run: `./gradlew compileJava compileClientJava`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/deploy src/main/java/ru/liko/pjmbasemod/common/network src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java src/client/java/ru/liko/pjmbasemod/client/gui/screen/DeploymentMapScreen.java
git commit -m "feat(deploy): возрождать на базе серверным респавном с авторитетной задержкой"
```

---

### Task 3: Рюкзак переезжает на `DeploymentService`

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/radiospawn/RadioSpawnManager.java` — удалить `PENDING`, `COOLDOWNS` оставить, `DEATH_AT`, `selectSpawn`, `onRespawn`, `onLogout`, `sendDeathOptions`, `syncMapCarriers`; схлопнуть `activeCarriers`/`activeCarriersOfTeam`; починить фильтр измерения и гейты десанта
- Modify: `src/main/java/ru/liko/pjmbasemod/common/deploy/DeploymentService.java` — ветка RADIO, сборка вариантов, рассылка
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/DeploymentOptionsPacket.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/DeploymentMarkerSyncPacket.java`
- Delete: `RadioSpawnListPacket.java`, `RadioCarrierSyncPacket.java`, `RadioSpawnSelectPacket.java`
- Create: `src/client/java/ru/liko/pjmbasemod/client/deploy/ClientDeploymentState.java`
- Delete: `src/client/java/ru/liko/pjmbasemod/client/radiospawn/ClientRadioCarrierState.java`
- Modify: `PjmNetworking.java`, `ClientPacketProxy.java`, `ClientPacketHandlersImpl.java`, `PjmDeathScreen.java`, `DeploymentMapScreen.java`, `MapOverlays.java`, `MapScreen.java`
- Test: нет (Minecraft-код).

**Interfaces:**
- Consumes: `DeploymentKind` (Task 2), `DeploymentService.markDeath/delaySecondsFor` (Task 2).
- Produces:
  - `DeploymentOptionsPacket.Entry` = `record Entry(int kind, UUID id, String label, BlockPos pos, int cooldownSeconds, int remainingSpawns)` — **ровно 6 полей, это предел `StreamCodec.composite`**; больше добавлять нельзя.
  - `DeploymentOptionsPacket(List<Entry> entries)` — S→C, варианты на экран смерти.
  - `DeploymentMarkerSyncPacket(List<DeploymentOptionsPacket.Entry> markers)` — S→C, точки на живую карту.
  - `DeploymentService.sendOptions(ServerPlayer victim)`; `DeploymentService.options(ServerPlayer viewer, boolean forDeathScreen)` → `List<Entry>`.
  - `RadioSpawnManager.activeCarriers(MinecraftServer server, String team, @Nullable ServerPlayer exclude, boolean skipEnemyBlocked, @Nullable ResourceKey<Level> sameDimensionAs)` → `List<ServerPlayer>` — единственный отбор носителей.
  - `RadioSpawnManager.cooldownSeconds(MinecraftServer, UUID)` — стал `public`.
  - `RadioSpawnManager.isValidCarrier(MinecraftServer, String team, UUID carrierId)` → `boolean`.
  - `RadioSpawnManager.markSpawned(MinecraftServer, ServerPlayer respawned, UUID carrierId)` — кулдаун + XP носителю.
  - `RadioSpawnManager.clearSession()`.
  - `ClientDeploymentState.markers()` / `.update(DeploymentMarkerSyncPacket)` / `.reset()`.

- [ ] **Step 1: Создать `DeploymentOptionsPacket`**

```java
package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.List;
import java.util.UUID;

/**
 * S→C: точки развёртывания, доступные получателю — база, рации, ралли.
 * Пустой список очищает варианты.
 */
public record DeploymentOptionsPacket(List<Entry> entries) implements CustomPacketPayload {

    /**
     * Одна точка развёртывания.
     *
     * @param kind            id из {@code DeploymentKind}
     * @param id              носитель рации или ралли; для базы — нулевой UUID
     * @param label           готовая подпись для UI (ник носителя, позывной отряда)
     * @param pos             координаты точки
     * @param cooldownSeconds секунд до готовности на момент отправки; 0 — доступна
     * @param remainingSpawns остаток возрождений (ралли); −1 — не ограничено
     */
    public record Entry(int kind, UUID id, String label, BlockPos pos,
                        int cooldownSeconds, int remainingSpawns) {
        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Entry::kind,
                UUIDUtil.STREAM_CODEC, Entry::id,
                ByteBufCodecs.STRING_UTF8, Entry::label,
                BlockPos.STREAM_CODEC, Entry::pos,
                ByteBufCodecs.VAR_INT, Entry::cooldownSeconds,
                ByteBufCodecs.VAR_INT, Entry::remainingSpawns,
                Entry::new
        );
    }

    public static final Type<DeploymentOptionsPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "deployment_options"));

    public static final StreamCodec<ByteBuf, DeploymentOptionsPacket> STREAM_CODEC =
            StreamCodec.composite(
                    Entry.STREAM_CODEC.apply(ByteBufCodecs.list()), DeploymentOptionsPacket::entries,
                    DeploymentOptionsPacket::new
            );

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
```

- [ ] **Step 2: Создать `DeploymentMarkerSyncPacket`**

```java
package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.List;

/**
 * S→C: точки развёртывания своей фракции в измерении получателя — для карты мира.
 * Переиспользует {@link DeploymentOptionsPacket.Entry}. Врагу не отправляется вовсе.
 */
public record DeploymentMarkerSyncPacket(List<DeploymentOptionsPacket.Entry> markers)
        implements CustomPacketPayload {

    public static final Type<DeploymentMarkerSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "deployment_marker_sync"));

    public static final StreamCodec<ByteBuf, DeploymentMarkerSyncPacket> STREAM_CODEC =
            StreamCodec.composite(
                    DeploymentOptionsPacket.Entry.STREAM_CODEC.apply(ByteBufCodecs.list()),
                    DeploymentMarkerSyncPacket::markers,
                    DeploymentMarkerSyncPacket::new
            );

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
```

- [ ] **Step 3: Переписать `RadioSpawnManager` в чистый учёт слотов**

Оставить без изменений: `MAX_ACTIVE`, `SPAWN_COOLDOWN_SECONDS`, `ENEMY_BLOCK_RADIUS`, `RADIO_ITEM_ID`, `CLAIMS`, `COOLDOWNS`, `isWearingRadio`, `CuriosHolder`, `refresh`, `isActiveCarrier`, `enemyNearby`.

Удалить целиком: `PENDING`, `DEATH_AT`, `onRespawn`, `selectSpawn`, `sendDeathOptions`, `syncMapCarriers`, `activeCarriers`, `activeCarriersOfTeam`, `onLogout`. Аннотацию `@EventBusSubscriber` на классе **оставить** — она нужна для `onServerTick`.

`onServerTick` сокращается до:

```java
    /** Раз в секунду: актуализирует слоты и шлёт actionbar вытесненным носителям. */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (++tickCounter % 20 != 0) return;
        refresh(event.getServer());
    }
```

Добавить единственный отбор носителей — он схлопывает два прежних почти-дубля и **чинит фильтр по измерению**: раньше список на экране смерти его не применял, и рация из другого мира рисовалась по неверным координатам.

```java
    /**
     * Живые активные носители рации команды — единственный отбор на весь мод.
     * Раньше их было два почти одинаковых ({@code activeCarriers} и {@code activeCarriersOfTeam}),
     * и фильтр по измерению был только в одном: рация из другого мира попадала в список
     * развёртывания и рисовалась по координатам текущего.
     *
     * @param exclude          кого не показывать (сам погибший, сам зритель)
     * @param skipEnemyBlocked отбрасывать носителей, рядом с которыми стоит противник
     * @param sameDimensionAs  измерение зрителя; {@code null} — не фильтровать
     */
    public static List<ServerPlayer> activeCarriers(MinecraftServer server, String team,
                                                    @Nullable ServerPlayer exclude,
                                                    boolean skipEnemyBlocked,
                                                    @Nullable ResourceKey<Level> sameDimensionAs) {
        List<ServerPlayer> result = new ArrayList<>();
        if (server == null || team == null || team.isBlank()) return result;
        if (ru.liko.pjmbasemod.common.match.MatchManager.isTeamEliminated(server, team)) return result;
        List<UUID> claims = CLAIMS.getOrDefault(team, List.of());
        for (int i = 0; i < claims.size() && i < MAX_ACTIVE; i++) {
            ServerPlayer p = server.getPlayerList().getPlayer(claims.get(i));
            if (p == null || p == exclude || p.isDeadOrDying() || p.isSpectator()) continue;
            if (sameDimensionAs != null && !p.level().dimension().equals(sameDimensionAs)) continue;
            if (skipEnemyBlocked && enemyNearby(p, team)) continue;
            result.add(p);
        }
        return result;
    }

    /** Секунд до готовности рации носителя; 0 — доступна. */
    public static int cooldownSeconds(MinecraftServer server, UUID carrierId) {
        Long readyAt = COOLDOWNS.get(carrierId);
        if (readyAt == null) return 0;
        long left = readyAt - server.overworld().getGameTime();
        return left <= 0 ? 0 : (int) Math.ceil(left / 20.0);
    }

    /** Годится ли носитель как точка возрождения прямо сейчас. Авторитетная проверка. */
    public static boolean isValidCarrier(MinecraftServer server, String team, UUID carrierId) {
        ServerPlayer carrier = server.getPlayerList().getPlayer(carrierId);
        if (carrier == null || carrier.isDeadOrDying() || carrier.isSpectator()) return false;
        if (!team.equals(Teams.resolvePlayerTeamId(carrier))) return false;
        if (!isWearingRadio(carrier) || !isActiveCarrier(team, carrierId)) return false;
        if (cooldownSeconds(server, carrierId) > 0) return false;
        return !enemyNearby(carrier, team);
    }

    /** Позиция носителя для телепорта; {@code null} — носитель исчез. */
    @Nullable
    public static ServerPlayer carrier(MinecraftServer server, UUID carrierId) {
        return server.getPlayerList().getPlayer(carrierId);
    }

    /** После возрождения на рации: кулдаун носителю и XP за помощь. */
    public static void markSpawned(MinecraftServer server, ServerPlayer respawned, UUID carrierId) {
        COOLDOWNS.put(carrierId, server.overworld().getGameTime() + SPAWN_COOLDOWN_SECONDS * 20L);
        ServerPlayer carrier = server.getPlayerList().getPlayer(carrierId);
        if (carrier == null) return;
        int carrierXp = ru.liko.pjmbasemod.common.rank.RankRegistry.get().config().radioSpawnXp();
        RankService.addXp(carrier, carrierXp, "radio_spawn");
        carrier.sendSystemMessage(Component.literal(respawned.getGameProfile().getName()
                + " возродился на вашей рации"
                + (carrierXp > 0 ? " (+" + carrierXp + " XP)" : "") + ".").withStyle(ChatFormatting.YELLOW));
    }

    /** Сброс сессионного состояния между раундами: очередь слотов и кулдауны не переезжают. */
    public static void clearSession() {
        CLAIMS.clear();
        COOLDOWNS.clear();
    }
```

`handleDeploy` — **починить гейты**: раньше он не смотрел ни на кулдаун, ни на задержку, и живой игрок телепортировался к носителю неограниченно часто. Заменить блок проверок носителя (`:242-254`) на:

```java
        if (!isValidCarrier(server, team, carrierId)) {
            player.sendSystemMessage(Component.literal("Носитель рации недоступен.")
                    .withStyle(ChatFormatting.RED));
            return;
        }
        ServerPlayer carrier = carrier(server, carrierId);
        if (carrier == null || carrier == player) return;
```

и после успешного телепорта добавить постановку кулдауна, чтобы десант не был бесплатным:

```java
        COOLDOWNS.put(carrierId, server.overworld().getGameTime() + SPAWN_COOLDOWN_SECONDS * 20L);
```

Новые импорты в `RadioSpawnManager`: `net.minecraft.resources.ResourceKey`, `net.minecraft.world.level.Level`, `javax.annotation.Nullable`.

- [ ] **Step 4: Достроить `DeploymentService` — ветка RADIO, сборка и рассылка вариантов**

В `DeploymentService.onRespawn` заменить блок `if (choice.kind() != DeploymentKind.BASE)` на:

```java
        if (choice.kind() == DeploymentKind.RADIO && deployToRadio(player, choice.id())) return;
        deployToBase(player);
```

и добавить метод:

```java
    /** Возрождение на рации. {@code false} — носитель отвалился, зовущий откатит на базу. */
    private static boolean deployToRadio(ServerPlayer player, UUID carrierId) {
        MinecraftServer server = player.getServer();
        String team = Teams.resolvePlayerTeamId(player);
        if (server == null || team == null || team.isBlank()) return false;
        if (!RadioSpawnManager.isValidCarrier(server, team, carrierId)) {
            player.sendSystemMessage(Component.literal(
                    "Рация недоступна — возрождение на базе.").withStyle(ChatFormatting.RED));
            return false;
        }
        ServerPlayer carrier = RadioSpawnManager.carrier(server, carrierId);
        if (carrier == null) return false;
        player.teleportTo(carrier.serverLevel(), carrier.getX(), carrier.getY(), carrier.getZ(),
                carrier.getYRot(), carrier.getXRot());
        RadioSpawnManager.markSpawned(server, player, carrierId);
        return true;
    }
```

Добавить сборку вариантов и рассылку. Базовая запись строится **на сервере**: раньше клиент подставлял «БАЗА» в координатах (0,0), когда зоны нет.

```java
    /**
     * Точки развёртывания для зрителя. {@code forDeathScreen} — список на экран смерти
     * (враг рядом убирает рацию из вариантов); иначе — маркеры на карту, где то же самое
     * показывается серым, а не исчезает.
     */
    public static List<DeploymentOptionsPacket.Entry> options(ServerPlayer viewer, boolean forDeathScreen) {
        List<DeploymentOptionsPacket.Entry> entries = new ArrayList<>();
        MinecraftServer server = viewer.getServer();
        String team = Teams.resolvePlayerTeamId(viewer);
        if (server == null || team == null || team.isBlank()) return entries;

        BaseZoneManager.SpawnPos base = BaseZoneManager.spawnPos(server, team);
        if (base != null) {
            entries.add(new DeploymentOptionsPacket.Entry(
                    DeploymentKind.BASE.id(), DeploymentSelectPacket.NONE, "БАЗА",
                    BlockPos.containing(base.x(), base.y(), base.z()), 0, -1));
        }
        for (ServerPlayer carrier : RadioSpawnManager.activeCarriers(
                server, team, viewer, forDeathScreen, viewer.level().dimension())) {
            entries.add(new DeploymentOptionsPacket.Entry(
                    DeploymentKind.RADIO.id(), carrier.getUUID(),
                    carrier.getGameProfile().getName(), carrier.blockPosition(),
                    RadioSpawnManager.cooldownSeconds(server, carrier.getUUID()), -1));
        }
        return entries;
    }

    /** Варианты на экран смерти. Зовётся при смерти и раз в секунду, пока игрок мёртв. */
    public static void sendOptions(ServerPlayer victim) {
        PjmNetworking.sendToPlayer(victim, new DeploymentOptionsPacket(options(victim, true)));
    }
```

В `onServerTick`, внутри существующего блока `% 20`, перед проверкой авто-респавна добавить рассылку каждому:

```java
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isDeadOrDying()) sendOptions(player);
            PjmNetworking.sendToPlayer(player,
                    new DeploymentMarkerSyncPacket(options(player, false)));
        }
```

Новые импорты: `net.minecraft.core.BlockPos`, `ru.liko.pjmbasemod.common.network.PjmNetworking`, `...packet.DeploymentOptionsPacket`, `...packet.DeploymentMarkerSyncPacket`, `...packet.DeploymentSelectPacket`, `ru.liko.pjmbasemod.common.radiospawn.RadioSpawnManager`, `java.util.ArrayList`, `java.util.List`.

- [ ] **Step 5: Заменить старые пакеты новыми в сети**

Удалить файлы:

```bash
git rm src/main/java/ru/liko/pjmbasemod/common/network/packet/RadioSpawnListPacket.java \
       src/main/java/ru/liko/pjmbasemod/common/network/packet/RadioCarrierSyncPacket.java \
       src/main/java/ru/liko/pjmbasemod/common/network/packet/RadioSpawnSelectPacket.java \
       src/client/java/ru/liko/pjmbasemod/client/radiospawn/ClientRadioCarrierState.java
```

В `PjmNetworking`: удалить три строки регистрации (`:108` `RadioCarrierSyncPacket`, `:116` `RadioSpawnListPacket`, `:124` `RadioSpawnSelectPacket`) и добавить две S→C:

```java
        r.playToClient(DeploymentOptionsPacket.TYPE, DeploymentOptionsPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.deploymentOptions(p)));
        r.playToClient(DeploymentMarkerSyncPacket.TYPE, DeploymentMarkerSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.deploymentMarkerSync(p)));
```

Бампнуть версию (`PjmNetworking.java:36`) и добавить строку истории **сверху** над блоком комментариев:

```java
    // 86 — спавн-сеть: RadioSpawnList/RadioCarrierSync/RadioSpawnSelect заменены на
    //      DeploymentOptions/DeploymentMarkerSync/DeploymentSelect с тегом источника.
```
```java
    public static final String VERSION = "86";
```

Счётчик в логе (`:133`) **уже неверен независимо от этой работы**: в строке стоит `86`, а
фактических регистраций на момент написания плана — `76`. Не выводить новое число арифметикой
от `86`, а пересчитать:

```bash
grep -c "r.playToServer\|r.playToClient" src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java
```

и вписать полученное число в строку `Pjmbasemod.LOGGER.info("PJM-BaseMod: registered {} network payloads.", N);`.

В `ClientPacketProxy` удалить `radioCarrierSync` (`:74`) и `radioSpawnList` (`:81`), добавить перед закрывающей скобкой:

```java
    default void deploymentOptions(ru.liko.pjmbasemod.common.network.packet.DeploymentOptionsPacket payload) {}

    default void deploymentMarkerSync(ru.liko.pjmbasemod.common.network.packet.DeploymentMarkerSyncPacket payload) {}
```

- [ ] **Step 6: Клиентское зеркало и экраны**

Создать `src/client/java/ru/liko/pjmbasemod/client/deploy/ClientDeploymentState.java`:

```java
package ru.liko.pjmbasemod.client.deploy;

import ru.liko.pjmbasemod.common.network.packet.DeploymentMarkerSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.DeploymentOptionsPacket;

import java.util.List;

/** Клиентское зеркало точек развёртывания своей команды — для карты мира. */
public final class ClientDeploymentState {

    private static volatile List<DeploymentOptionsPacket.Entry> markers = List.of();

    private ClientDeploymentState() {}

    public static List<DeploymentOptionsPacket.Entry> markers() {
        return markers;
    }

    public static void update(DeploymentMarkerSyncPacket packet) {
        markers = List.copyOf(packet.markers());
    }

    public static void reset() {
        markers = List.of();
    }
}
```

В `ClientPacketHandlersImpl` заменить `radioCarrierSync` (`:223-226`) и `radioSpawnList` (`:322-325`) на:

```java
    @Override
    public void deploymentMarkerSync(ru.liko.pjmbasemod.common.network.packet.DeploymentMarkerSyncPacket payload) {
        ru.liko.pjmbasemod.client.deploy.ClientDeploymentState.update(payload);
    }

    @Override
    public void deploymentOptions(DeploymentOptionsPacket payload) {
        PjmDeathScreen.setDeploymentOptions(payload.entries());
    }
```

Импорт `RadioSpawnListPacket` заменить на `DeploymentOptionsPacket`.

В `PjmDeathScreen` переименовать поле и методы: `radioOptions` → `deploymentOptions`, `setRadioOptions` → `setDeploymentOptions`, `radioOptions()` → `deploymentOptions()`, `radioOptionsAt()` → `deploymentOptionsAt()`; тип элемента `RadioSpawnListPacket.Entry` → `DeploymentOptionsPacket.Entry`. Тела не меняются.

В `DeploymentMapScreen` заменить `spawnPoints()` (`:111-123`) — список теперь целиком приходит с сервера:

```java
    private List<SpawnPoint> spawnPoints() {
        List<SpawnPoint> points = new ArrayList<>();
        for (DeploymentOptionsPacket.Entry e : PjmDeathScreen.deploymentOptions()) {
            String label = DeploymentKind.byId(e.kind()) == DeploymentKind.BASE
                    ? e.label()
                    : "Рация: " + e.label();
            points.add(new SpawnPoint(label, e.pos().getX(), e.pos().getZ(), e));
        }
        return points;
    }
```

и объявление записи (`:19`):

```java
    /** Точка спавна на карте: база, рация или ралли. */
    private record SpawnPoint(String label, int x, int z, DeploymentOptionsPacket.Entry entry) {}
```

Во всём файле заменить `p.radio()` на проверку вида. `deploy()` из шага 5 задачи 2 переписывается в:

```java
    private void deploy(SpawnPoint p) {
        if (deployed || minecraft == null || minecraft.player == null) return;
        if (respawnDelayLeft(p) > 0 || cooldownLeft(p.entry()) > 0) return;
        PjmNetworking.sendToServer(new DeploymentSelectPacket(p.entry().kind(), p.entry().id()));
        // Респавн инициирует сервер: только он знает, истекла ли задержка.
        deployed = true;
    }
```

`cooldownLeft` и `respawnDelayLeft` переписываются под `Entry`:

```java
    /** Отсчёт от момента получения списка, а не от смерти: сервер обновляет его раз в секунду. */
    private int cooldownLeft(DeploymentOptionsPacket.Entry e) {
        if (e.cooldownSeconds() <= 0) return 0;
        long since = Util.getMillis() - PjmDeathScreen.deploymentOptionsAt();
        return Math.max(0, (int) Math.ceil(e.cooldownSeconds() - since / 1000.0));
    }

    private int respawnDelayLeft(SpawnPoint p) {
        int delay = DeploymentKind.byId(p.entry().kind()) == DeploymentKind.BASE
                ? PjmDeathScreen.baseRespawnDelaySeconds()
                : PjmDeathScreen.radioRespawnDelaySeconds();
        if (delay <= 0) return 0;
        long elapsed = (Util.getMillis() - PjmDeathScreen.deathAtMs()) / 1000L;
        return (int) Math.max(0, delay - elapsed);
    }

    private int markerCooldown(SpawnPoint p) {
        return Math.max(cooldownLeft(p.entry()), respawnDelayLeft(p));
    }
```

В `render` и `pointAtScreen` убрать фильтр `if (p.radio() == null && base == null) continue;` — базовой записи без зоны сервер теперь не присылает вовсе, фильтр стал мёртвым. Вызов `pointAtScreen(points, mouseX, mouseY, ownBase() != null)` заменить на `pointAtScreen(points, mouseX, mouseY)` и убрать соответствующий параметр из сигнатуры.

В `MapOverlays.java:182` и `MapScreen.java:366/566-569/600` заменить `ClientRadioCarrierState.carriers()` на `ClientDeploymentState.markers()` и тип элемента на `DeploymentOptionsPacket.Entry`; фильтровать рации по `DeploymentKind.byId(e.kind()) == DeploymentKind.RADIO`, чтобы базовая запись не рисовалась маркером рации.

- [ ] **Step 7: Убрать старый вызов из `PjmServerEvents`**

В `onLivingDeath` заменить строку

```java
        ru.liko.pjmbasemod.common.radiospawn.RadioSpawnManager.sendDeathOptions(victim);
```

на

```java
        ru.liko.pjmbasemod.common.deploy.DeploymentService.sendOptions(victim);
```

(строка `DeploymentService.markDeath(victim);` из задачи 2 остаётся и должна идти **до** неё.)

- [ ] **Step 8: Собрать**

Run: `./gradlew compileJava compileClientJava`
Expected: BUILD SUCCESSFUL. Оставшиеся ссылки на удалённые классы искать грепом:

```bash
grep -rn "RadioSpawnListPacket\|RadioCarrierSyncPacket\|RadioSpawnSelectPacket\|ClientRadioCarrierState" src/
```
Ожидается: пусто.

- [ ] **Step 9: Коммит**

```bash
git add -A src/main/java/ru/liko/pjmbasemod src/client/java/ru/liko/pjmbasemod
git commit -m "refactor(deploy): свести рацию и базу к одному механизму развёртывания"
```

---

### Task 4: `RallyRules` — чистые правила ралли (TDD)

Единственный класс подсистемы, который можно покрыть тестами: без импортов Minecraft.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/rally/RallyRules.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/rally/RallyRulesTest.java`

**Interfaces:**
- Consumes: ничего.
- Produces:
  - `RallyRules.accumulateEnemySeconds(int current, boolean enemyPresent)` → `int`
  - `RallyRules.destroyedByEnemy(int enemySeconds, int destroySeconds)` → `boolean`
  - `RallyRules.tooClose(int x1, int z1, int x2, int z2, int minDistance)` → `boolean`
  - `RallyRules.available(int remainingSpawns, int cooldownSecondsLeft, boolean enemyNearby)` → `boolean`

- [ ] **Step 1: Написать падающий тест**

Создать `src/test/java/ru/liko/pjmbasemod/common/rally/RallyRulesTest.java`:

```java
package ru.liko.pjmbasemod.common.rally;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Чистая арифметика ралли: расход возрождений, накопление присутствия врага
 * и отбор доступных точек. Всё, что можно проверить без сервера.
 */
class RallyRulesTest {

    // ------------------------------------------------- присутствие врага

    @Test
    void enemySecondsGrowWhileEnemyStands() {
        assertEquals(1, RallyRules.accumulateEnemySeconds(0, true));
        assertEquals(2, RallyRules.accumulateEnemySeconds(1, true));
    }

    @Test
    void enemySecondsResetWhenEnemyLeaves() {
        // Ключевое: счётчик именно непрерывный. Иначе ралли снёс бы любой проход мимо,
        // растянутый на всю битву.
        assertEquals(0, RallyRules.accumulateEnemySeconds(29, false));
    }

    @Test
    void destroyedOnlyWhenThresholdReached() {
        assertFalse(RallyRules.destroyedByEnemy(29, 30));
        assertTrue(RallyRules.destroyedByEnemy(30, 30));
        assertTrue(RallyRules.destroyedByEnemy(31, 30));
    }

    @Test
    void zeroThresholdNeverDestroys() {
        // 0 в конфиге = механика выключена, а не «сносится мгновенно».
        assertFalse(RallyRules.destroyedByEnemy(999, 0));
    }

    // ------------------------------------------------- дистанция между ралли

    @Test
    void tooCloseUsesPlanarDistance() {
        assertTrue(RallyRules.tooClose(0, 0, 50, 0, 100));
        assertFalse(RallyRules.tooClose(0, 0, 100, 0, 100));
        assertFalse(RallyRules.tooClose(0, 0, 101, 0, 100));
    }

    @Test
    void tooCloseIsDiagonalAware() {
        // 71,71 по диагонали — это ~100.4 блока, ограничение в 100 пройдено.
        assertFalse(RallyRules.tooClose(0, 0, 71, 71, 100));
        // 70,70 — это ~99.0, слишком близко.
        assertTrue(RallyRules.tooClose(0, 0, 70, 70, 100));
    }

    @Test
    void zeroMinDistanceAllowsAnything() {
        assertFalse(RallyRules.tooClose(0, 0, 0, 0, 0));
    }

    // ------------------------------------------------- доступность точки

    @Test
    void availableWhenSpawnsLeftAndNoEnemyAndNoCooldown() {
        assertTrue(RallyRules.available(9, 0, false));
    }

    @Test
    void exhaustedRallyIsUnavailable() {
        assertFalse(RallyRules.available(0, 0, false));
    }

    @Test
    void cooldownBlocksAvailability() {
        assertFalse(RallyRules.available(9, 5, false));
    }

    @Test
    void enemyNearbyBlocksAvailability() {
        assertFalse(RallyRules.available(9, 0, true));
    }
}
```

- [ ] **Step 2: Запустить тест и убедиться, что он падает**

Run: `./gradlew test --tests 'ru.liko.pjmbasemod.common.rally.RallyRulesTest'`
Expected: FAIL — `cannot find symbol: class RallyRules` на этапе `compileTestJava`.

- [ ] **Step 3: Написать минимальную реализацию**

Создать `src/main/java/ru/liko/pjmbasemod/common/rally/RallyRules.java`:

```java
package ru.liko.pjmbasemod.common.rally;

/**
 * Чистые правила ралли — без единого импорта Minecraft, чтобы покрываться юнит-тестами.
 * Вся арифметика точки живёт здесь; {@code RallyManager} только подставляет данные мира.
 */
public final class RallyRules {

    private RallyRules() {}

    /**
     * Накопление присутствия врага у точки, шаг — одна секунда.
     * Счётчик именно непрерывный: тик без врага обнуляет его, иначе ралли снёс бы
     * любой проход мимо, растянутый на всю битву.
     */
    public static int accumulateEnemySeconds(int current, boolean enemyPresent) {
        return enemyPresent ? current + 1 : 0;
    }

    /** Снесено ли ралли простоявшим рядом врагом. {@code destroySeconds <= 0} — механика выключена. */
    public static boolean destroyedByEnemy(int enemySeconds, int destroySeconds) {
        return destroySeconds > 0 && enemySeconds >= destroySeconds;
    }

    /** Ближе ли две точки, чем разрешено. Расстояние плоское, по X/Z. */
    public static boolean tooClose(int x1, int z1, int x2, int z2, int minDistance) {
        if (minDistance <= 0) return false;
        long dx = (long) x1 - x2;
        long dz = (long) z1 - z2;
        return dx * dx + dz * dz < (long) minDistance * minDistance;
    }

    /** Можно ли возродиться на точке прямо сейчас. */
    public static boolean available(int remainingSpawns, int cooldownSecondsLeft, boolean enemyNearby) {
        return remainingSpawns > 0 && cooldownSecondsLeft <= 0 && !enemyNearby;
    }
}
```

- [ ] **Step 4: Запустить тест и убедиться, что он проходит**

Run: `./gradlew test --tests 'ru.liko.pjmbasemod.common.rally.RallyRulesTest'`
Expected: PASS, 11 тестов.

- [ ] **Step 5: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/rally/RallyRules.java src/test/java/ru/liko/pjmbasemod/common/rally/RallyRulesTest.java
git commit -m "feat(rally): чистые правила ралли под юнит-тесты"
```

---

### Task 5: Персистентность ралли

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/rally/Rally.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/rally/RallySavedData.java`
- Test: нет (`SavedData` требует Minecraft).

**Interfaces:**
- Consumes: `Teams.normalize(String)`.
- Produces:
  - `Rally` — mutable-класс с полями `UUID id`, `String teamId`, `int squadId`, `String dimension`, `BlockPos pos`, `int remainingSpawns`, `int enemySeconds`, `long readyAtTick`; геттеры одноимённые, сеттеры `setRemainingSpawns/setEnemySeconds/setReadyAtTick`; `CompoundTag save()`, `static Rally load(CompoundTag)`.
  - `RallySavedData.get(MinecraftServer)`; `.all()` → `Collection<Rally>`; `.ofTeam(String)` → `List<Rally>`; `.byId(UUID)` → `@Nullable Rally`; `.ofSquad(String team, int squadId)` → `@Nullable Rally`; `.put(Rally)`; `.remove(UUID)` → `boolean`; `.clearAll()`.

- [ ] **Step 1: Создать `Rally`**

```java
package ru.liko.pjmbasemod.common.rally;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.UUID;

/**
 * Точка сбора отряда. Источник истины — эта запись, а не сущность в мире:
 * сущность живёт вместе с чанком, и ралли в выгруженном чанке пропало бы
 * из экрана развёртывания и из подсчёта «одна на отряд».
 *
 * <p>{@code id} — это UUID сущности {@code RallyEntity}, а не отдельный ключ. Так связь
 * держится в одну сторону и без лишнего поля: сущность находится точечно через
 * {@code ServerLevel.getEntity(id)}, а не перебором всех сущностей мира.</p>
 */
public final class Rally {

    /** Равен UUID сущности-визуализации: см. javadoc класса. */
    private final UUID id;
    private final String teamId;
    private final int squadId;
    private final String dimension;
    private final BlockPos pos;

    private int remainingSpawns;
    /** Секунд непрерывного присутствия врага рядом; сбрасывается, как только враг ушёл. */
    private int enemySeconds;
    /** Игровой тик, начиная с которого точка снова доступна. */
    private long readyAtTick;

    public Rally(UUID id, String teamId, int squadId, String dimension, BlockPos pos, int remainingSpawns) {
        this.id = id;
        this.teamId = Teams.normalize(teamId);
        this.squadId = squadId;
        this.dimension = dimension;
        this.pos = pos;
        this.remainingSpawns = remainingSpawns;
    }

    public UUID id() { return id; }
    public String teamId() { return teamId; }
    public int squadId() { return squadId; }
    public String dimension() { return dimension; }
    public BlockPos pos() { return pos; }
    public int remainingSpawns() { return remainingSpawns; }
    public int enemySeconds() { return enemySeconds; }
    public long readyAtTick() { return readyAtTick; }

    public void setRemainingSpawns(int value) { this.remainingSpawns = Math.max(0, value); }
    public void setEnemySeconds(int value) { this.enemySeconds = Math.max(0, value); }
    public void setReadyAtTick(long value) { this.readyAtTick = value; }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Team", teamId);
        tag.putInt("Squad", squadId);
        tag.putString("Dim", dimension);
        tag.putInt("X", pos.getX());
        tag.putInt("Y", pos.getY());
        tag.putInt("Z", pos.getZ());
        tag.putInt("Spawns", remainingSpawns);
        tag.putLong("ReadyAt", readyAtTick);
        // enemySeconds не сохраняется: счётчик непрерывного присутствия врага
        // теряет смысл через перезагрузку — там перерыв по определению.
        return tag;
    }

    /** {@code null} — битая запись; загрузка мира от неё падать не должна. */
    public static Rally load(CompoundTag tag) {
        if (!tag.hasUUID("Id")) return null;
        String team = Teams.normalize(tag.getString("Team"));
        String dim = tag.getString("Dim");
        if (team.isBlank() || dim.isBlank()) return null;
        Rally rally = new Rally(tag.getUUID("Id"), team, tag.getInt("Squad"), dim,
                new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z")),
                tag.getInt("Spawns"));
        rally.setReadyAtTick(tag.getLong("ReadyAt"));
        return rally;
    }
}
```

- [ ] **Step 2: Создать `RallySavedData`**

```java
package ru.liko.pjmbasemod.common.rally;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Точки сбора отрядов: id → {@link Rally}. Чистится сбросом раунда. */
public final class RallySavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_rallies";
    private static final SavedData.Factory<RallySavedData> FACTORY = new SavedData.Factory<>(
            RallySavedData::new,
            RallySavedData::load
    );

    private final Map<UUID, Rally> rallies = new LinkedHashMap<>();

    public static RallySavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static RallySavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        RallySavedData data = new RallySavedData();
        ListTag list = tag.getList("rallies", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            Rally rally = Rally.load(list.getCompound(i));
            if (rally != null) data.rallies.put(rally.id(), rally);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Rally rally : rallies.values()) list.add(rally.save());
        tag.put("rallies", list);
        return tag;
    }

    public Collection<Rally> all() {
        return rallies.values();
    }

    public List<Rally> ofTeam(String teamId) {
        String team = Teams.normalize(teamId);
        List<Rally> result = new ArrayList<>();
        for (Rally rally : rallies.values()) {
            if (rally.teamId().equals(team)) result.add(rally);
        }
        return result;
    }

    @Nullable
    public Rally byId(UUID id) {
        return rallies.get(id);
    }

    /** Ралли отряда, если оно есть: их не бывает больше одного. */
    @Nullable
    public Rally ofSquad(String teamId, int squadId) {
        String team = Teams.normalize(teamId);
        for (Rally rally : rallies.values()) {
            if (rally.squadId() == squadId && rally.teamId().equals(team)) return rally;
        }
        return null;
    }

    public void put(Rally rally) {
        rallies.put(rally.id(), rally);
        setDirty();
    }

    public boolean remove(UUID id) {
        if (rallies.remove(id) == null) return false;
        setDirty();
        return true;
    }

    public void clearAll() {
        if (rallies.isEmpty()) return;
        rallies.clear();
        setDirty();
    }

    /** Мутаторы полей записи не проходят через этот класс — помечать грязным приходится извне. */
    public void markDirty() {
        setDirty();
    }
}
```

- [ ] **Step 3: Собрать**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/rally
git commit -m "feat(rally): персистентность точек сбора"
```

---

### Task 6: Регистрация подсистемы — сущность, звук, рендерер, конфиг

Ассеты уже лежат в репозитории: `geo/entity/rally_point.geo.json`, `animations/entity/rally_point.animation.json` (единственная анимация `animation.rally_point.static`, loop), `textures/entity/rally_point.png`, `sounds.json:169` → `rally.place`. Java к ним нет.

Конфиг спавн-сети заводится в этой же задаче, потому что задача 7 (`RallyManager`) читает его геттеры с первой строки.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/entity/RallyEntity.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/init/PjmEntities.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/init/PjmSounds.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/Config.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/radiospawn/RadioSpawnManager.java:54-59` (три константы → конфиг)
- Create: `src/client/java/ru/liko/pjmbasemod/client/renderer/entity/RallyModel.java`
- Create: `src/client/java/ru/liko/pjmbasemod/client/renderer/entity/RallyRenderer.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/renderer/PjmEntityRenderers.java`
- Modify: пять файлов `lang/*.json`
- Test: нет.

**Interfaces:**
- Consumes: `RallySavedData.get(MinecraftServer)` и `.byId(UUID)` (Task 5) — для самоочистки осиротевшей сущности.
- Produces:
  - `RallyEntity` — публичных методов не добавляет: связь с записью держится равенством `Rally.id() == entity.getUUID()`.
  - `PjmEntities.RALLY` — `DeferredHolder<EntityType<?>, EntityType<RallyEntity>>`.
  - `PjmSounds.RALLY_PLACE` — `DeferredHolder<SoundEvent, SoundEvent>`.
  - `Config.isRallyEnabled()`, `getRallySpawns()`, `getRallyCooldownSeconds()`, `getRallyEnemyBlockRadius()`, `getRallyEnemyDestroySeconds()`, `getRallyMinDistance()`.
  - `Config.getRadioSpawnMaxActive()`, `getRadioSpawnCooldownSeconds()`, `getRadioSpawnEnemyBlockRadius()`.

- [ ] **Step 1: Создать `RallyEntity`**

```java
package ru.liko.pjmbasemod.common.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.common.rally.RallySavedData;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;

/**
 * Визуализация точки сбора. Состояния не держит вовсе: источник истины — запись в
 * {@code RallySavedData}, и её id равен UUID этой сущности, так что связь двусторонняя
 * без единого поля — запись находит сущность через {@code ServerLevel.getEntity(UUID)}.
 * Живёт и умирает по команде {@code RallyManager}.
 */
public class RallyEntity extends Entity implements GeoEntity {

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.rally_point.static");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    /** Якорь: сущность возвращается сюда, если её сдвинули взрывом или крючком. */
    @Nullable
    private Vec3 anchor;

    public RallyEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = false;
        this.blocksBuilding = false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        // нет синхронизируемых полей
    }

    @Override
    public void tick() {
        // Осиротевшая сущность убирает себя сама: запись могли снести, пока чанк был выгружен,
        // а сущность выгруженного чанка не существует в памяти и снаружи её не достать.
        // Раз в секунду, а не каждый тик: это страховка, а не горячий путь.
        if (!level().isClientSide() && tickCount % 20 == 0 && level().getServer() != null
                && RallySavedData.get(level().getServer()).byId(getUUID()) == null) {
            discard();
            return;
        }
        if (anchor == null) anchor = position();
        this.setDeltaMovement(0, 0, 0);
        if (getX() != anchor.x || getY() != anchor.y || getZ() != anchor.z) {
            this.setPos(anchor.x, anchor.y, anchor.z);
        }
        super.tick();
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("FacingYaw")) {
            float yaw = tag.getFloat("FacingYaw");
            this.setYRot(yaw);
            this.yRotO = yaw;
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("FacingYaw", this.getYRot());
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected boolean canRide(Entity vehicle) {
        return false;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "idle", 0, state -> state.setAndContinue(IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
```

- [ ] **Step 2: Зарегистрировать тип сущности и звук**

В `PjmEntities` добавить после `NOTEBOOK` (импорт `ru.liko.pjmbasemod.common.entity.RallyEntity`):

```java
    public static final DeferredHolder<EntityType<?>, EntityType<RallyEntity>> RALLY =
            ENTITIES.register("rally", () -> EntityType.Builder.<RallyEntity>of(RallyEntity::new, MobCategory.MISC)
                    .sized(0.8F, 1.2F)
                    .clientTrackingRange(16)
                    .updateInterval(20)
                    .build("rally"));
```

В `PjmSounds` добавить рядом с остальными:

```java
    public static final DeferredHolder<SoundEvent, SoundEvent> RALLY_PLACE = reg("rally.place");
```

- [ ] **Step 3: Модель и рендерер**

`src/client/java/ru/liko/pjmbasemod/client/renderer/entity/RallyModel.java`:

```java
package ru.liko.pjmbasemod.client.renderer.entity;

import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * GeckoLib-модель точки сбора. Авто-резолвит ресурсы по пути {@code pjmbasemod:rally_point}:
 * geo/entity/rally_point.geo.json, textures/entity/rally_point.png,
 * animations/entity/rally_point.animation.json.
 */
public class RallyModel extends DefaultedEntityGeoModel<RallyEntity> {

    public RallyModel() {
        super(ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "rally_point"));
    }
}
```

`src/client/java/ru/liko/pjmbasemod/client/renderer/entity/RallyRenderer.java`:

```java
package ru.liko.pjmbasemod.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class RallyRenderer extends GeoEntityRenderer<RallyEntity> {

    public RallyRenderer(EntityRendererProvider.Context context) {
        super(context, new RallyModel());
    }

    @Override
    public void render(RallyEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        poseStack.pushPose();
        float yaw = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        poseStack.popPose();
    }
}
```

В `PjmEntityRenderers.onRegisterRenderers` добавить строку и импорт `RallyRenderer`:

```java
        event.registerEntityRenderer(PjmEntities.RALLY.get(), RallyRenderer::new);
```

- [ ] **Step 4: Локализация имени сущности**

Добавить ключ `"entity.pjmbasemod.rally"` во все пять файлов `src/client/resources/assets/pjmbasemod/lang/`:

| Файл | Значение |
|---|---|
| `ru_ru.json` | `"Точка сбора"` |
| `en_us.json` | `"Rally Point"` |
| `uk_ua.json` | `"Точка збору"` |
| `de_de.json` | `"Sammelpunkt"` |
| `zh_cn.json` | `"集结点"` |

- [ ] **Step 5: Секции конфига `rally` и `radioSpawn`**

Конфиг заводится здесь, **до** `RallyManager` (задача 7): иначе тот пришлось бы писать на
литералах и менять их обратно, а магические числа в промежуточном коммите — дефект, который
ревью справедливо поймает.

Добавить два класса секций рядом с классом `Match` (`Config.java:873`):

```java
    /**
     * Точки сбора отрядов. {@code enabled=false} прячет пункт радиалки, отбивает
     * постановку на сервере и сносит уже стоящие точки — путь отката подсистемы.
     */
    static final class Rally {
        boolean enabled = true;
        /** Возрождений на одну точку; исчерпалась — исчезает. */
        int spawns = 9;
        /** Кулдаун между возрождениями на одной точке, секунды. */
        int cooldownSeconds = 20;
        /** Радиус, в котором живой противник блокирует возрождение и постановку. */
        double enemyBlockRadius = 15.0;
        /** Сколько секунд НЕПРЕРЫВНО противник должен простоять рядом, чтобы снести точку; 0 — не сносится. */
        int enemyDestroySeconds = 30;
        /** Минимум между двумя точками одной фракции, блоки. */
        int minDistance = 100;

        void normalize() {
            spawns = clamp(spawns, 1, 1000);
            cooldownSeconds = clamp(cooldownSeconds, 0, 3600);
            enemyBlockRadius = Math.min(Math.max(enemyBlockRadius, 0.0), 512.0);
            enemyDestroySeconds = clamp(enemyDestroySeconds, 0, 3600);
            minDistance = clamp(minDistance, 0, 10_000);
        }
    }

    /**
     * Спавн на радио-рюкзаках. Значения раньше были константами в {@code RadioSpawnManager};
     * рядом с настраиваемым ралли хардкод выглядел бы произволом.
     */
    static final class RadioSpawn {
        /** Максимум активных раций на фракцию. */
        int maxActive = 3;
        /** Перезарядка рации после возрождения на ней, секунды. */
        int cooldownSeconds = 20;
        /** Радиус, в котором противник блокирует возрождение на рации. */
        double enemyBlockRadius = 15.0;

        void normalize() {
            maxActive = clamp(maxActive, 0, 64);
            cooldownSeconds = clamp(cooldownSeconds, 0, 3600);
            enemyBlockRadius = Math.min(Math.max(enemyBlockRadius, 0.0), 512.0);
        }
    }
```

В `ConfigData` (`Config.java:384-407`) добавить после `Match match = new Match();`:

```java
        Rally rally = new Rally();
        RadioSpawn radioSpawn = new RadioSpawn();
```

В `ConfigData.normalize()` рядом с `match.normalize();` (`:492-493`):

```java
            if (rally == null) rally = new Rally();
            rally.normalize();

            if (radioSpawn == null) radioSpawn = new RadioSpawn();
            radioSpawn.normalize();
```

Геттеры — в блок рядом с match-группой (`Config.java:220-234`):

```java
    public static boolean isRallyEnabled()                 { return data().rally.enabled; }
    public static int     getRallySpawns()                 { return data().rally.spawns; }
    public static int     getRallyCooldownSeconds()        { return data().rally.cooldownSeconds; }
    public static double  getRallyEnemyBlockRadius()       { return data().rally.enemyBlockRadius; }
    public static int     getRallyEnemyDestroySeconds()    { return data().rally.enemyDestroySeconds; }
    public static int     getRallyMinDistance()            { return data().rally.minDistance; }

    public static int     getRadioSpawnMaxActive()         { return data().radioSpawn.maxActive; }
    public static int     getRadioSpawnCooldownSeconds()   { return data().radioSpawn.cooldownSeconds; }
    public static double  getRadioSpawnEnemyBlockRadius()  { return data().radioSpawn.enemyBlockRadius; }
```

Чтения JSON руками писать не надо: Gson десериализует `ConfigData` целиком, новые секции
домёрдживаются в существующий файл при следующей загрузке.

- [ ] **Step 6: Убрать хардкод из `RadioSpawnManager`**

Удалить константы `MAX_ACTIVE`, `SPAWN_COOLDOWN_SECONDS`, `ENEMY_BLOCK_RADIUS` (`:54-59`) и
заменить каждое употребление геттером: `MAX_ACTIVE` → `Config.getRadioSpawnMaxActive()`,
`SPAWN_COOLDOWN_SECONDS` → `Config.getRadioSpawnCooldownSeconds()`, `ENEMY_BLOCK_RADIUS` →
`Config.getRadioSpawnEnemyBlockRadius()`.

Найти все:
```bash
grep -n "MAX_ACTIVE\|SPAWN_COOLDOWN_SECONDS\|ENEMY_BLOCK_RADIUS" src/main/java/ru/liko/pjmbasemod/common/radiospawn/RadioSpawnManager.java
```

Строка actionbar вытесненным носителям подставляет `MAX_ACTIVE` в текст — там тоже геттер.
Импорт `ru.liko.pjmbasemod.Config` в `RadioSpawnManager` уже есть.

- [ ] **Step 7: Собрать и проверить JSON**

Run:
```bash
./gradlew compileJava compileClientJava
for f in src/client/resources/assets/pjmbasemod/lang/*.json; do python3 -m json.tool "$f" > /dev/null && echo "OK $f"; done
```
Expected: BUILD SUCCESSFUL и пять строк `OK`.

- [ ] **Step 8: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/entity/RallyEntity.java src/main/java/ru/liko/pjmbasemod/common/init src/main/java/ru/liko/pjmbasemod/Config.java src/main/java/ru/liko/pjmbasemod/common/radiospawn/RadioSpawnManager.java src/client/java/ru/liko/pjmbasemod/client/renderer src/client/resources/assets/pjmbasemod/lang
git commit -m "feat(rally): сущность точки сбора и конфиг спавн-сети"
```

---

### Task 7: `RallyManager` — постановка, тик, возрождение

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/rally/RallyManager.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/PlaceRallyPacket.java`
- Modify: `PjmNetworking.java`, `PjmServerEvents.java` (тик), `DeploymentService.java` (ветка RALLY, варианты)
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/RadialMenuScreen.java`
- Modify: пять файлов `lang/*.json`
- Test: нет (`RallyRules` уже покрыт задачей 4).

**Interfaces:**
- Consumes: `RallyRules` (Task 4), `Rally`/`RallySavedData` (Task 5), `RallyEntity`/`PjmEntities.RALLY`/`PjmSounds.RALLY_PLACE`/конфиг-геттеры `Config.getRally*` (Task 6), `DeploymentKind`/`DeploymentService` (Tasks 2-3), `SquadManager.squadOf`/`isSquadLeader`, `BaseZoneSavedData.findZoneAt`.
- Produces:
  - `RallyManager.handlePlace(ServerPlayer)` — обработчик C→S.
  - `RallyManager.onServerTick(MinecraftServer)`.
  - `RallyManager.available(MinecraftServer, Rally)` → `boolean`.
  - `RallyManager.cooldownSeconds(MinecraftServer, Rally)` → `int`.
  - `RallyManager.consumeSpawn(MinecraftServer, Rally)`.
  - `RallyManager.clearAll(MinecraftServer)`.

- [ ] **Step 1: Создать `PlaceRallyPacket`**

```java
package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: поставить точку сбора под ноги. Все проверки — на сервере. */
public record PlaceRallyPacket() implements CustomPacketPayload {

    public static final PlaceRallyPacket INSTANCE = new PlaceRallyPacket();

    public static final Type<PlaceRallyPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "place_rally"));

    public static final StreamCodec<ByteBuf, PlaceRallyPacket> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
```

- [ ] **Step 2: Создать `RallyManager`**

Конфиг-геттеры (`Config.isRallyEnabled`, `getRallySpawns`, `getRallyCooldownSeconds`,
`getRallyEnemyBlockRadius`, `getRallyEnemyDestroySeconds`, `getRallyMinDistance`) заведены
задачей 6 и уже существуют — литералов в коде быть не должно.

```java
package ru.liko.pjmbasemod.common.rally;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.basezone.BaseZoneSavedData;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.init.PjmSounds;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.squad.Squad;
import ru.liko.pjmbasemod.common.squad.SquadManager;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Точки сбора отрядов. Ставит лидер отряда, возрождается вся фракция; одна точка
 * на отряд, новая сносит старую. Точка исчерпывается счётчиком возрождений и
 * сносится противником, простоявшим рядом.
 *
 * <p>Тик идёт по записям {@link RallySavedData}, а не по сущностям в мире: врага
 * без загруженного чанка не бывает, так что проверка ничего не теряет и не требует
 * держать чанк загруженным.</p>
 */
public final class RallyManager {

    private static int tickCounter;

    private RallyManager() {}

    // ---------------------------------------------------------------- постановка

    /** Обработчик {@code PlaceRallyPacket}. */
    public static void handlePlace(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) return;
        if (!Config.isRallyEnabled()) {
            deny(player, "Точки сбора отключены.");
            return;
        }
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) return;

        Squad squad = SquadManager.squadOf(player);
        if (squad == null || !SquadManager.isSquadLeader(player)) {
            deny(player, "Точку сбора ставит только лидер отряда.");
            return;
        }
        if (!player.onGround() || player.isPassenger() || player.isInWater()) {
            deny(player, "Точку сбора можно поставить только стоя на земле.");
            return;
        }

        ServerLevel level = player.serverLevel();
        String dim = level.dimension().location().toString();
        BlockPos pos = player.blockPosition();
        if (BaseZoneSavedData.get(server).findZoneAt(dim, pos) != null) {
            deny(player, "В зоне базы точку сбора не поставить.");
            return;
        }
        if (enemyNearPos(level, pos, team)) {
            deny(player, "Рядом противник — точку сбора не поставить.");
            return;
        }

        RallySavedData data = RallySavedData.get(server);
        int minDistance = Config.getRallyMinDistance();
        for (Rally other : data.ofTeam(team)) {
            if (other.squadId() == squad.id()) continue;
            if (!other.dimension().equals(dim)) continue;
            if (RallyRules.tooClose(pos.getX(), pos.getZ(), other.pos().getX(), other.pos().getZ(), minDistance)) {
                deny(player, "Слишком близко к другой точке сбора (минимум " + minDistance + " блоков).");
                return;
            }
        }

        // Одна точка на отряд: старая уходит вместе с сущностью.
        Rally previous = data.ofSquad(team, squad.id());
        if (previous != null) removeRally(server, data, previous);

        // Сущность конструируется первой — её UUID становится идентификатором записи, — но
        // в мир добавляется ПОСЛЕДНЕЙ: её tick сносит себя, если записи ещё нет, и обратный
        // порядок убил бы точку в первый же тик.
        RallyEntity entity = PjmEntities.RALLY.get().create(level);
        if (entity == null) return;
        entity.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, player.getYRot(), 0F);
        entity.yRotO = player.getYRot();

        data.put(new Rally(entity.getUUID(), team, squad.id(), dim, pos, Config.getRallySpawns()));
        level.addFreshEntity(entity);
        level.playSound(null, pos, PjmSounds.RALLY_PLACE.get(), SoundSource.BLOCKS, 1.0F, 1.0F);
        broadcastToTeam(server, team, "Отряд " + squad.callsign() + " развернул точку сбора.");
    }

    /** Живой противник рядом с точкой размещения. */
    private static boolean enemyNearPos(ServerLevel level, BlockPos pos, String team) {
        double radius = Config.getRallyEnemyBlockRadius();
        double r2 = radius * radius;
        for (ServerPlayer other : level.players()) {
            if (other.isSpectator() || other.isDeadOrDying()) continue;
            String otherTeam = Teams.resolvePlayerTeamId(other);
            if (otherTeam == null || otherTeam.isBlank() || otherTeam.equals(team)) continue;
            if (other.distanceToSqr(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5) <= r2) return true;
        }
        return false;
    }

    private static void deny(ServerPlayer player, String reason) {
        player.sendSystemMessage(Component.literal(reason).withStyle(ChatFormatting.RED));
    }

    private static void broadcastToTeam(MinecraftServer server, String team, String message) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (team.equals(Teams.resolvePlayerTeamId(p))) {
                p.sendSystemMessage(Component.literal(message).withStyle(ChatFormatting.GREEN));
            }
        }
    }

    // ---------------------------------------------------------------- сущность

    /** Измерение записи; {@code null} — мир не загружен (переименовали дименшен). */
    @Nullable
    public static ServerLevel levelOf(MinecraftServer server, Rally rally) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(rally.dimension())) return level;
        }
        return null;
    }

    /**
     * Снести и запись, и сущность. Сущность ищется точечно: {@code Rally.id()} и есть её UUID.
     * Сущность в выгруженном чанке не найдётся — запись всё равно удаляется, а осиротевшая
     * сущность снесёт себя сама при загрузке чанка (см. {@code RallyEntity.tick}). Убрать её
     * иначе нельзя: сущности выгруженного чанка не существует в памяти.
     */
    private static void removeRally(MinecraftServer server, RallySavedData data, Rally rally) {
        ServerLevel level = levelOf(server, rally);
        if (level != null && level.getEntity(rally.id()) instanceof RallyEntity entity) {
            entity.discard();
        }
        data.remove(rally.id());
    }

    // ---------------------------------------------------------------- тик

    /** Раз в секунду: присутствие врага, снос простоявшим врагом. */
    public static void onServerTick(MinecraftServer server) {
        if (server == null || !Config.isRallyEnabled()) return;
        if (++tickCounter % 20 != 0) return;

        RallySavedData data = RallySavedData.get(server);
        int destroySeconds = Config.getRallyEnemyDestroySeconds();
        List<Rally> doomed = new ArrayList<>();
        for (Rally rally : data.all()) {
            boolean enemy = enemyNearby(server, rally);
            rally.setEnemySeconds(RallyRules.accumulateEnemySeconds(rally.enemySeconds(), enemy));
            if (RallyRules.destroyedByEnemy(rally.enemySeconds(), destroySeconds)) doomed.add(rally);
        }
        for (Rally rally : doomed) {
            removeRally(server, data, rally);
            broadcastToTeam(server, rally.teamId(), "Точка сбора уничтожена противником.");
        }
        if (!doomed.isEmpty()) data.markDirty();
    }

    /** Живой противник в радиусе блокировки от точки. */
    public static boolean enemyNearby(MinecraftServer server, Rally rally) {
        ServerLevel level = levelOf(server, rally);
        return level != null && enemyNearPos(level, rally.pos(), rally.teamId());
    }

    // ---------------------------------------------------------------- возрождение

    public static int cooldownSeconds(MinecraftServer server, Rally rally) {
        long left = rally.readyAtTick() - server.overworld().getGameTime();
        return left <= 0 ? 0 : (int) Math.ceil(left / 20.0);
    }

    public static boolean available(MinecraftServer server, Rally rally) {
        return RallyRules.available(rally.remainingSpawns(), cooldownSeconds(server, rally),
                enemyNearby(server, rally));
    }

    /**
     * Списание возрождения. Зовётся ПОСЛЕ успешного телепорта: отменённый откатом на базу
     * выбор не должен съедать возрождение.
     */
    public static void consumeSpawn(MinecraftServer server, Rally rally) {
        RallySavedData data = RallySavedData.get(server);
        rally.setRemainingSpawns(rally.remainingSpawns() - 1);
        rally.setReadyAtTick(server.overworld().getGameTime() + Config.getRallyCooldownSeconds() * 20L);
        if (rally.remainingSpawns() <= 0) {
            removeRally(server, data, rally);
            broadcastToTeam(server, rally.teamId(), "Точка сбора исчерпана.");
            return;
        }
        data.markDirty();
    }

    /** Снести все точки: сброс раунда или выключение подсистемы. */
    public static void clearAll(MinecraftServer server) {
        RallySavedData data = RallySavedData.get(server);
        for (Rally rally : new ArrayList<>(data.all())) removeRally(server, data, rally);
        data.clearAll();
    }
}
```

Импорт `javax.annotation.Nullable` нужен для `levelOf`. Импорт `net.minecraft.world.entity.Entity` не нужен — перебора сущностей нет.

Сигнатуры отряда проверены заранее и совпадают: `Squad.id()` → `int` (`Squad.java:44`), `Squad.callsign()` → `String` (`Squad.java:46`), `SquadManager.squadOf(ServerPlayer)` → `@Nullable Squad`, `SquadManager.isSquadLeader(ServerPlayer)` → `boolean`.

- [ ] **Step 3: Подключить ралли к `DeploymentService`**

В `DeploymentService.onRespawn` заменить строку выбора источника на:

```java
        if (choice.kind() == DeploymentKind.RADIO && deployToRadio(player, choice.id())) return;
        if (choice.kind() == DeploymentKind.RALLY && deployToRally(player, choice.id())) return;
        deployToBase(player);
```

Добавить метод:

```java
    /** Возрождение на точке сбора. {@code false} — точка пропала, зовущий откатит на базу. */
    private static boolean deployToRally(ServerPlayer player, UUID rallyId) {
        MinecraftServer server = player.getServer();
        String team = Teams.resolvePlayerTeamId(player);
        if (server == null || team == null || team.isBlank()) return false;
        Rally rally = RallySavedData.get(server).byId(rallyId);
        if (rally == null || !rally.teamId().equals(team) || !RallyManager.available(server, rally)) {
            player.sendSystemMessage(Component.literal(
                    "Точка сбора недоступна — возрождение на базе.").withStyle(ChatFormatting.RED));
            return false;
        }
        ServerLevel level = RallyManager.levelOf(server, rally);
        if (level == null) return false;
        player.teleportTo(level, rally.pos().getX() + 0.5, rally.pos().getY(), rally.pos().getZ() + 0.5,
                player.getYRot(), player.getXRot());
        // Списываем только после успешного телепорта.
        RallyManager.consumeSpawn(server, rally);
        return true;
    }
```

В `DeploymentService.options` добавить перед `return entries;`:

```java
        for (Rally rally : RallySavedData.get(server).ofTeam(team)) {
            if (!rally.dimension().equals(viewer.level().dimension().location().toString())) continue;
            boolean blocked = RallyManager.enemyNearby(server, rally);
            if (forDeathScreen && blocked) continue;
            entries.add(new DeploymentOptionsPacket.Entry(
                    DeploymentKind.RALLY.id(), rally.id(),
                    "Точка сбора", rally.pos(),
                    RallyManager.cooldownSeconds(server, rally), rally.remainingSpawns()));
        }
```

Импорты: `net.minecraft.server.level.ServerLevel`, `ru.liko.pjmbasemod.common.rally.Rally`, `...RallyManager`, `...RallySavedData`.

- [ ] **Step 4: Зарегистрировать пакет и тик**

В `PjmNetworking`, блок C→S:

```java
        r.playToServer(PlaceRallyPacket.TYPE, PlaceRallyPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.rally.RallyManager.handlePlace((ServerPlayer) ctx.player())));
```

Пересчитать счётчик пакетов в логе (`:133`) тем же грепом, что в задаче 3.

В `PjmServerEvents.onServerTick` добавить рядом с `DeploymentService.onServerTick`:

```java
        ru.liko.pjmbasemod.common.rally.RallyManager.onServerTick(event.getServer());
```

- [ ] **Step 5: Пункт радиального меню**

В `RadialMenuScreen.buildMainActions()` добавить сразу после блока «Отряд» (`if (ClientSquadState.enabled())`, `:133-143`). Право не нужно синхронизировать отдельно: `ClientSquadState.amLeader()` уже приходит с сервера в `SquadSyncPacket` и используется пунктом «Командование».

```java
        // Точку сбора ставит только лидер отряда — рядовому пункт не показываем вовсе.
        if (ClientSquadState.enabled() && ClientSquadState.amLeader()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.rally"),
                    0xFF7FC8D8,
                    new ItemStack(Items.BEACON),
                    null,
                    null,
                    null,
                    true,
                    p -> PjmNetworking.sendToServer(
                            ru.liko.pjmbasemod.common.network.packet.PlaceRallyPacket.INSTANCE)));
        }
```

**Без каста в `(SubmenuAction)`** — пункт выполняет действие и закрывает радиалку, а не открывает подменю.

- [ ] **Step 6: Локализация пункта**

Ключ `"gui.pjmbasemod.radial.rally"` во все пять файлов:

| Файл | Значение |
|---|---|
| `ru_ru.json` | `"Точка сбора"` |
| `en_us.json` | `"Rally Point"` |
| `uk_ua.json` | `"Точка збору"` |
| `de_de.json` | `"Sammelpunkt"` |
| `zh_cn.json` | `"集结点"` |

- [ ] **Step 7: Собрать**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL, `RallyRulesTest` зелёный.

- [ ] **Step 8: Коммит**

```bash
git add -A src/main src/client
git commit -m "feat(rally): постановка лидером отряда, снос противником, возрождение фракции"
```

---

### Task 8: Сброс раунда и документация

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/wipe/WipeService.java:46-66`
- Create: `docs/SPAWN_NETWORK.md`
- Modify: `docs/BASE_ZONE.md`, `docs/MATCH.md`, `CLAUDE.md`
- Test: нет.

**Interfaces:**
- Consumes: `RallyManager.clearAll` (Task 7), `RadioSpawnManager.clearSession` (Task 3), `DeploymentService.clearSession` (Task 2).
- Produces: ничего — это завершающая задача, кода наружу не отдаёт.

- [ ] **Step 1: Сброс раунда**

В `WipeService.resetForRound` (`:55-69`) добавить перед `resyncAll(server);`:

```java
        ru.liko.pjmbasemod.common.rally.RallyManager.clearAll(server);
        // Сессионное состояние спавна: очередь слотов раций и кулдауны в новый раунд не переезжают.
        ru.liko.pjmbasemod.common.radiospawn.RadioSpawnManager.clearSession();
        ru.liko.pjmbasemod.common.deploy.DeploymentService.clearSession();
```

- [ ] **Step 2: Документация**

Создать `docs/SPAWN_NETWORK.md` с разделами: три источника и общий механизм `DeploymentService`; почему респавн инициирует сервер (авторитетная задержка) и страховка `AUTO_RESPAWN_SECONDS`; таблица правил ралли; секции конфига `rally` и `radioSpawn`; что делает сброс раунда.

В `docs/BASE_ZONE.md` добавить раздел «База как точка возрождения»: `BaseZoneManager.spawnPos`, поведение при отсутствии зоны.

В `docs/MATCH.md` переписать раздел «Задержка респавна» (строки 133-149): обе задержки теперь авторитетны, оговорка «Задержка на базе — клиентский гейт» и абзац про модифицированный клиент **удаляются**.

В `CLAUDE.md` заменить раздел `### radiospawn` на `### deploy` с описанием трёх источников и ссылкой на `docs/SPAWN_NETWORK.md`; добавить `docs/SPAWN_NETWORK.md` в таблицу документации; в разделе «Сетевой слой» обновить номер `VERSION`.

- [ ] **Step 3: Полная верификация**

Run:
```bash
./gradlew compileJava compileClientJava test
for f in src/client/resources/assets/pjmbasemod/lang/*.json; do python3 -m json.tool "$f" > /dev/null && echo "OK $f"; done
```
Expected: BUILD SUCCESSFUL, все тесты зелёные, пять строк `OK`.

- [ ] **Step 4: Коммит**

```bash
git add -A
git commit -m "feat(spawn): конфиг спавн-сети, очистка на сбросе раунда, документация"
```

---

## Внутриигровая проверка (выполняет пользователь)

`runClient`/`runServer` из этого каталога не работают — проверка из пути без `!`.

1. Умереть без ралли и раций → возрождение в центре своей зоны базы, не на мировом спавне.
2. При `match.enabled=true` кнопка «БАЗА» гаснет на `respawnDelaySecondsBase`; сервер отбивает ранний выбор.
3. Не выбирать ничего 60 секунд → сервер возрождает на базе сам (страховка).
4. Поставить ралли не лидером отряда → отказ; лидером в зоне базы → отказ; лидером в поле → успех и звук.
5. Возродиться на ралли игроком **другого отряда** той же фракции → успех (ралли фракционное).
6. Исчерпать счётчик возрождений → ралли исчезает, фракции уходит сообщение.
7. Подойти врагом на 15 блоков → ралли пропало из вариантов; простоять 30 секунд → уничтожено.
8. Поставить второе ралли тем же отрядом → первое исчезло; другим отрядом ближе 100 блоков → отказ.
9. Рация из другого измерения не появляется в списке развёртывания.
10. Сбросить раунд (`/pjm match end`, дождаться RESULTS) → ралли снесены, кулдауны раций обнулены.

---

## Self-review

**Покрытие спеки.** Все разделы дизайна имеют задачу: ядро `DeploymentService` — задачи 2-3; база — задача 1; ралли (состояние, правила, сущность, постановка) — задачи 4-7; рюкзак и три починки — задача 3; сеть и экран — задача 3 (+7 для ралли); конфиг обеих секций — задача 8; сброс раунда — задача 8; локализация — задачи 6 и 7; документация — задача 8.

**Расхождение со спекой, внесённое сознательно.** Спека говорила «гейт задержки переезжает в `DeploymentService`», не уточняя механизм. При проверке выяснилось, что задержку на базе нельзя сделать авторитетной, пока респавн инициирует клиент: ванильный путь не отменяем. Поэтому респавн инициирует сервер через `PlayerList.respawn(ServerPlayer, boolean, Entity.RemovalReason)` (сигнатура проверена в исходниках 1.21.1, возвращает **нового** `ServerPlayer`). Отсюда же появилась страховка `AUTO_RESPAWN_SECONDS = 60`: без неё потерянный пакет запирал бы игрока на экране смерти навсегда.

**Идентификатор ралли — UUID сущности.** Спека этого не фиксировала. Два решения подряд:
UUID вместо int — чтобы `DeploymentOptionsPacket.Entry` держал один идентификатор на все три
источника (`StreamCodec.composite` берёт максимум 6 пар, и `Entry` занимает ровно 6, отдельное
поле под int-id туда не поместилось бы); а сам UUID берётся у сущности — тогда запись находит
свою сущность через `ServerLevel.getEntity(UUID)` (сигнатура проверена), а не перебором
`getAllEntities()`, и полю-ссылке в `RallyEntity` не остаётся работы.

**Осиротевшие сущности.** Следствие предыдущего: сущность в выгруженном чанке не существует в
памяти, и снести её снаружи нечем. Поэтому `RallyEntity.tick` раз в секунду проверяет, есть ли
ещё его запись, и убирает себя сам. Отсюда же порядок в `handlePlace`: запись кладётся **до**
`addFreshEntity`, иначе точка снесла бы себя в первый же тик.

**Правки после первичного прогона self-review.** Из плана убраны два фрагмента, где код
содержал несуществующие имена (`RadioSpawnEnemyCheck`, `NotificationPacketStub`,
`DeploymentSelectPacketNone`), исправленные следом прозой: такой шаг заставляет исполнителя
собирать финальный код из двух мест. Теперь во всех шагах написан сразу тот код, который
компилируется. Заодно снят неиспользуемый `String team` в `deployToBase` и дублирующая
реализация проверки врага (`enemyNearby` теперь выражен через `enemyNearPos`).

**Согласованность типов.** `DeploymentOptionsPacket.Entry` объявлен в задаче 3 и используется в задачах 3 и 7 в одном составе полей. `BaseZoneManager.SpawnPos` объявлен в задаче 1, потребляется в задачах 2 и 3. `RallyRules` (задача 4) потребляется только `RallyManager` (задача 7) — сигнатуры совпадают. `RadioSpawnManager.activeCarriers` переписан в задаче 3 и там же единственный потребитель.

**Правки после пред-полётного скана (перед запуском исполнения).** Две задачи мандатили то,
что ревью справедливо назвало бы дефектом:

- Задача 7 читала конфиг-геттеры, которых на её момент не существовало, и предлагала
  временные литералы с обратной заменой в задаче 8. Магические числа в промежуточном коммите —
  дефект, а не компромисс. Обе секции конфига (`rally`, `radioSpawn`) и снятие хардкода
  из `RadioSpawnManager` переехали в задачу 6, до первого их чтения; задача 8 осталась
  сбросом раунда и документацией.
- Задача 2 переводила на новый серверный путь **обе** кнопки, но её сервер знал только `BASE`:
  промежуточный коммит вырождал возрождение на рации в возрождение на базе. Теперь задача 2
  трогает только базу, а путь рации остаётся прежним до задачи 3, которая переносит его целиком.

**Порядок задач жёсткий:** 1 → 2 → 3 → 4 → 5 → 6 → 7 → 8. Задача 3 опирается на
`DeploymentService` из задачи 2, задача 7 — на конфиг и сущность из задачи 6, задача 8 — на
`RallyManager.clearAll` из задачи 7.
