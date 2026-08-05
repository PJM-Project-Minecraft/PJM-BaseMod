# Каркас раундовых матчей (этап 1) — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Заменить недельную вайповую кампанию машиной фаз раунда с тикетами как ресурсом респавнов, сохранив ранги и XP персистентными.

**Architecture:** Новая подсистема `common/match/` по шаблону мода: чистые правила (`MatchRules`, покрыты юнит-тестами) + состояние (`MatchSavedData extends SavedData`) + оркестратор (`MatchManager`, тик раз в секунду из `PjmServerEvents.onServerTick`). Кампания и союзы удаляются целиком. Клиент получает `MatchSyncPacket` через существующий прокси `ClientPacketProxy`.

**Tech Stack:** Java 21, Minecraft 1.21.1, NeoForge 21.1.172, JUnit 5 (`src/test/java`), Gson.

## Global Constraints

- Основной язык кода, комментариев и коммитов — **русский**.
- `src/main` **никогда** не импортирует `src/client`. S→C идёт через `ClientPacketProxy`.
- Три боевые фракции — основной режим, не крайний случай. Вся логика считается для N сторон.
- `runClient` / `runServer` из этого каталога не работают (символ `!` в пути). Верификация — только `./gradlew compileJava compileClientJava test`.
- Юнит-тесты возможны **только** для классов без импортов Minecraft (`src/test/java` компилируется без Minecraft classpath). Поэтому вся арифметика правил живёт в `MatchRules`.
- Новые ключи локализации добавляются **во все пять** языков: `ru_ru`, `en_us`, `uk_ua`, `de_de`, `zh_cn`.
- `PjmNetworking.VERSION` — сейчас `"76"`, бампается до `"77"` ровно один раз (задача 7).
- Спецификация: `docs/superpowers/specs/2026-08-05-match-round-system-design.md`.
- **Никогда `git add -A` и `git add .`.** В рабочем дереве лежит чужой незакоммиченный WIP
  (`TacticalTabOverlay.java`, `ChatService.java`, `MapMarkerManager.java`,
  `META-INF/neoforge.mods.toml`, удалённые `textures/icon/*.png`, `textures/skins/skin_emr_desert.png`,
  два спека в `docs/superpowers/specs/`). Стадия 1 ни один из этих файлов не трогает —
  стейджить строго пути из блока **Files:** своей задачи. Чужие изменения не коммитить,
  не откатывать и не «чинить».

## File Structure

**Создаются:**

| Файл | Ответственность |
|---|---|
| `src/main/java/ru/liko/pjmbasemod/common/match/MatchPhase.java` | Enum фаз + переход к следующей |
| `src/main/java/ru/liko/pjmbasemod/common/match/MatchRules.java` | Чистая арифметика: дренаж, строгий лидер, победитель по таймауту |
| `src/main/java/ru/liko/pjmbasemod/common/match/MatchSavedData.java` | Персистентное состояние раунда |
| `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java` | Машина фаз, тикеты, старт/конец/сброс раунда |
| `src/main/java/ru/liko/pjmbasemod/common/network/packet/MatchSyncPacket.java` | S→C снапшот для HUD |
| `src/client/java/ru/liko/pjmbasemod/client/match/ClientMatchState.java` | Клиентское зеркало |
| `src/client/java/ru/liko/pjmbasemod/client/gui/overlay/MatchHudOverlay.java` | HUD: тикеты, точки, таймер фазы |
| `src/test/java/ru/liko/pjmbasemod/common/match/MatchRulesTest.java` | Тесты правил |
| `src/test/java/ru/liko/pjmbasemod/common/match/MatchPhaseTest.java` | Тесты цикла фаз |
| `docs/MATCH.md` | Документация подсистемы |

**Удаляются:**

`common/campaign/CampaignManager.java`, `common/campaign/CampaignSavedData.java`,
`common/alliance/Alliances.java`, `common/alliance/AllianceSavedData.java`,
`common/network/packet/CampaignSyncPacket.java`,
`client/campaign/ClientCampaignState.java`, `client/gui/overlay/CampaignHudOverlay.java`.

**Изменяются:** `Config.java`, `PjmServerEvents.java`, `CapturePointManager.java`, `BaseZoneManager.java`, `RadioSpawnManager.java`, `LobbyService.java`, `WipeService.java`, `FactionMenuService.java`, `PjmCommands.java`, `PjmNetworking.java`, `ClientPacketProxy.java`, `ClientPacketHandlersImpl.java`, `ClientOverlays.java`, `SbwVehicleDestroyMixin.java`, `DeathScreenPacket.java`, `PjmDeathScreen.java`, `DeploymentMapScreen.java`, пять файлов `lang/*.json`, `CLAUDE.md`.

**Порядок задач:** 1 (правила) → 2 (снять союзы) → 3 (конфиг, снять кампанию) → 4 (состояние) → 5 (фазы) → 6 (тикеты) → 7 (сброс) → 8 (сеть и HUD) → 9 (команды и доки) → 10 (гейты фаз) → 11 (задержка респавна). Задачи 2 и 3 — чистые вырезки, они идут первыми, чтобы новый код не рождался знающим про кампанию и союзы.

---

### Task 1: Чистые правила матча (`MatchPhase`, `MatchRules`)

Фундамент без зависимостей от Minecraft — единственная часть, которую можно покрыть юнит-тестами. Всё остальное строится поверх.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/match/MatchPhase.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/match/MatchRules.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/match/MatchPhaseTest.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/match/MatchRulesTest.java`

**Interfaces:**
- Consumes: ничего.
- Produces:
  - `MatchPhase` — enum `LOBBY, STAGING, BATTLE, RESULTS`; `MatchPhase next()`; `static MatchPhase byName(String)`.
  - `MatchRules.drain(Map<String,Integer> pointsByTeam, int perPointBehind) -> Map<String,Integer>`
  - `MatchRules.strictLeader(Map<String,Integer> byTeam) -> String` (nullable)
  - `MatchRules.timeoutWinner(Map<String,Integer> points, Map<String,Integer> tickets) -> String` (nullable)

- [ ] **Step 1: Написать падающие тесты фаз**

Создай `src/test/java/ru/liko/pjmbasemod/common/match/MatchPhaseTest.java`:

```java
package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Цикл фаз раунда: LOBBY → STAGING → BATTLE → RESULTS → LOBBY. */
class MatchPhaseTest {

    @Test
    void nextWalksTheCycle() {
        assertEquals(MatchPhase.STAGING, MatchPhase.LOBBY.next());
        assertEquals(MatchPhase.BATTLE, MatchPhase.STAGING.next());
        assertEquals(MatchPhase.RESULTS, MatchPhase.BATTLE.next());
    }

    @Test
    void cycleWrapsBackToLobby() {
        assertEquals(MatchPhase.LOBBY, MatchPhase.RESULTS.next());
    }

    @Test
    void byNameIsCaseInsensitive() {
        assertEquals(MatchPhase.BATTLE, MatchPhase.byName("battle"));
        assertEquals(MatchPhase.BATTLE, MatchPhase.byName("BATTLE"));
        assertEquals(MatchPhase.RESULTS, MatchPhase.byName("Results"));
    }

    @Test
    void byNameFallsBackToLobbyOnGarbage() {
        assertEquals(MatchPhase.LOBBY, MatchPhase.byName(""));
        assertEquals(MatchPhase.LOBBY, MatchPhase.byName("nonsense"));
        assertEquals(MatchPhase.LOBBY, MatchPhase.byName(null));
    }
}
```

- [ ] **Step 2: Написать падающие тесты правил**

Создай `src/test/java/ru/liko/pjmbasemod/common/match/MatchRulesTest.java`:

```java
package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Чистая арифметика матча. Три фракции — основной случай, поэтому почти каждый
 * тест проверяет именно трёхстороннюю расстановку, а не дуэль.
 */
class MatchRulesTest {

    private static Map<String, Integer> map(String a, int av, String b, int bv) {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put(a, av);
        m.put(b, bv);
        return m;
    }

    private static Map<String, Integer> map(String a, int av, String b, int bv, String c, int cv) {
        Map<String, Integer> m = map(a, av, b, bv);
        m.put(c, cv);
        return m;
    }

    // ------------------------------------------------------------------ дренаж

    @Test
    void leaderDoesNotDrain() {
        Map<String, Integer> drain = MatchRules.drain(map("t1", 3, "t2", 1), 2);
        assertNull(drain.get("t1"));
    }

    @Test
    void thirdPlaceDrainsFasterThanSecond() {
        // t1 лидер (3), t2 отстаёт на 1, t3 отстаёт на 3
        Map<String, Integer> drain = MatchRules.drain(map("t1", 3, "t2", 2, "t3", 0), 2);
        assertEquals(2, drain.get("t2"));   // 1 точка отставания * 2
        assertEquals(6, drain.get("t3"));   // 3 точки отставания * 2
    }

    @Test
    void tieAtTheTopMeansNobodyDrains() {
        Map<String, Integer> drain = MatchRules.drain(map("t1", 2, "t2", 2), 2);
        assertTrue(drain.isEmpty());
    }

    @Test
    void zeroRateDisablesDrainEntirely() {
        assertTrue(MatchRules.drain(map("t1", 5, "t2", 0), 0).isEmpty());
    }

    @Test
    void drainOfEmptyInputIsEmpty() {
        assertTrue(MatchRules.drain(Map.of(), 2).isEmpty());
    }

    // ------------------------------------------------------------- строгий лидер

    @Test
    void strictLeaderRequiresBeingAboveSecondPlace() {
        assertEquals("t1", MatchRules.strictLeader(map("t1", 5, "t2", 3, "t3", 1)));
    }

    @Test
    void strictLeaderIsNullOnTieAtTheTop() {
        assertNull(MatchRules.strictLeader(map("t1", 5, "t2", 5, "t3", 1)));
    }

    @Test
    void strictLeaderOfSingleSurvivorIsThatSurvivor() {
        assertEquals("t1", MatchRules.strictLeader(Map.of("t1", 0)));
    }

    @Test
    void strictLeaderOfEmptyIsNull() {
        assertNull(MatchRules.strictLeader(Map.of()));
    }

    // ---------------------------------------------------------- победа по таймауту

    @Test
    void timeoutPrefersPoints() {
        String winner = MatchRules.timeoutWinner(
                map("t1", 4, "t2", 2, "t3", 1),
                map("t1", 10, "t2", 300, "t3", 250));
        assertEquals("t1", winner);
    }

    @Test
    void timeoutFallsBackToTicketsWhenPointsTie() {
        String winner = MatchRules.timeoutWinner(
                map("t1", 3, "t2", 3, "t3", 1),
                map("t1", 120, "t2", 200, "t3", 90));
        assertEquals("t2", winner);
    }

    @Test
    void timeoutHasNoWinnerWhenBothMetricsTie() {
        assertNull(MatchRules.timeoutWinner(
                map("t1", 3, "t2", 3),
                map("t1", 100, "t2", 100)));
    }
}
```

- [ ] **Step 3: Запустить тесты — должны упасть на компиляции**

Run: `./gradlew test --tests 'ru.liko.pjmbasemod.common.match.*'`
Expected: FAIL — `cannot find symbol: class MatchPhase` / `class MatchRules`.

- [ ] **Step 4: Реализовать `MatchPhase`**

Создай `src/main/java/ru/liko/pjmbasemod/common/match/MatchPhase.java`:

```java
package ru.liko.pjmbasemod.common.match;

import javax.annotation.Nullable;

/**
 * Фаза раунда. Порядок объявления — порядок цикла: после RESULTS снова LOBBY.
 *
 * <p>LOBBY — все в лобби-дименшене, выбор фракции; STAGING — на базах, выход заблокирован;
 * BATTLE — идёт захват и текут тикеты; RESULTS — итоги, затем сброс раунда.</p>
 */
public enum MatchPhase {
    LOBBY,
    STAGING,
    BATTLE,
    RESULTS;

    /** Следующая фаза по кругу. */
    public MatchPhase next() {
        return values()[(ordinal() + 1) % values().length];
    }

    /** Разбор имени из NBT или команды; мусор и null — LOBBY (безопасный старт). */
    public static MatchPhase byName(@Nullable String name) {
        if (name == null) return LOBBY;
        for (MatchPhase phase : values()) {
            if (phase.name().equalsIgnoreCase(name)) return phase;
        }
        return LOBBY;
    }
}
```

- [ ] **Step 5: Реализовать `MatchRules`**

Создай `src/main/java/ru/liko/pjmbasemod/common/match/MatchRules.java`:

```java
package ru.liko.pjmbasemod.common.match;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Чистые правила матча — без единого импорта Minecraft, чтобы покрываться юнит-тестами.
 * Вся арифметика раунда живёт здесь; {@code MatchManager} только подставляет данные мира.
 *
 * <p>Всё считается для произвольного числа сторон: сервер сконфигурирован на три
 * фракции, и дуэль — частный случай, а не наоборот.</p>
 */
public final class MatchRules {

    private MatchRules() {}

    /**
     * Пассивный дренаж тикетов: сторона теряет {@code perPointBehind} за каждую точку
     * отставания от лидера. Лидер (и все, кто с ним вровень) не течёт.
     *
     * <p>При трёх фракциях это то, что вообще завершает раунд: в патовом треугольнике
     * никто никого не додавливает, и без дренажа бой шёл бы вечно. Третье место течёт
     * пропорционально глубже второго.</p>
     *
     * @return списание по фракциям; фракции без отставания в карту не попадают
     */
    public static Map<String, Integer> drain(Map<String, Integer> pointsByTeam, int perPointBehind) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (perPointBehind <= 0 || pointsByTeam.isEmpty()) return result;
        int leader = Collections.max(pointsByTeam.values());
        for (Map.Entry<String, Integer> entry : pointsByTeam.entrySet()) {
            int behind = leader - entry.getValue();
            if (behind > 0) result.put(entry.getKey(), behind * perPointBehind);
        }
        return result;
    }

    /**
     * Обладатель максимума, <b>строго большего</b> второго места. Ничья наверху — {@code null}.
     * Строгость принципиальна: при трёх сторонах равенство двух лидеров не должно
     * произвольно отдавать победу тому, кто первым попался в итерации.
     */
    @Nullable
    public static String strictLeader(Map<String, Integer> byTeam) {
        String best = null;
        int bestValue = Integer.MIN_VALUE;
        int secondValue = Integer.MIN_VALUE;
        for (Map.Entry<String, Integer> entry : byTeam.entrySet()) {
            int value = entry.getValue();
            if (value > bestValue) {
                secondValue = bestValue;
                bestValue = value;
                best = entry.getKey();
            } else if (value > secondValue) {
                secondValue = value;
            }
        }
        return bestValue > secondValue ? best : null;
    }

    /**
     * Победитель по истечении времени боя: сначала по числу удерживаемых точек,
     * при неопределённости — по остатку тикетов. Ничья и там — победителя нет.
     */
    @Nullable
    public static String timeoutWinner(Map<String, Integer> pointsByTeam,
                                       Map<String, Integer> ticketsByTeam) {
        String byPoints = strictLeader(pointsByTeam);
        return byPoints != null ? byPoints : strictLeader(ticketsByTeam);
    }
}
```

- [ ] **Step 6: Запустить тесты — должны пройти**

Run: `./gradlew test --tests 'ru.liko.pjmbasemod.common.match.*'`
Expected: PASS, 16 тестов.

- [ ] **Step 7: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/match/MatchPhase.java \
        src/main/java/ru/liko/pjmbasemod/common/match/MatchRules.java \
        src/test/java/ru/liko/pjmbasemod/common/match/
git commit -m "feat(match): чистые правила матча и цикл фаз"
```

---

### Task 2: Удаление союзов

Механическая вырезка. Делается до всего остального, потому что `MatchManager` не должен родиться уже знающим про союзы.

**Files:**
- Delete: `src/main/java/ru/liko/pjmbasemod/common/alliance/Alliances.java`
- Delete: `src/main/java/ru/liko/pjmbasemod/common/alliance/AllianceSavedData.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/basezone/BaseZoneManager.java:69,107,167`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/radiospawn/RadioSpawnManager.java:173,236`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java:324,460`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/capturepoint/CapturePointManager.java:79,85,249,261-262,297,374,414`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/campaign/CampaignManager.java:99-102,160,374`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java:84,872-960`

**Interfaces:**
- Consumes: ничего.
- Produces: ничего нового. Семантика `Alliances.friendly(server, a, b)` заменяется на `a.equals(b)` при непустом `a`.

- [ ] **Step 1: Заменить проверки дружественности в `BaseZoneManager`**

Три вызова. Замени `Alliances.friendly(server, zone.owner(), team)` на сравнение строк — союзов больше нет, дружественна только своя фракция:

```java
// было: if (Alliances.friendly(server, zone.owner(), team)) { clear(player); return; }
if (!zone.owner().isBlank() && zone.owner().equals(team)) { clear(player); return; }
```

```java
// было: return Alliances.friendly(server, zone.owner(), team);
return !zone.owner().isBlank() && zone.owner().equals(team);
```

```java
// было: return zone != null && Alliances.friendly(server, zone.owner(), victimTeam);
return zone != null && !zone.owner().isBlank() && zone.owner().equals(victimTeam);
```

Удали импорт `ru.liko.pjmbasemod.common.alliance.Alliances`.

- [ ] **Step 2: Заменить проверки в `RadioSpawnManager`**

```java
// строка 173, было:
//   if (otherTeam.equals(team) || Alliances.friendly(carrier.server, otherTeam, team)) continue;
if (otherTeam.equals(team)) continue;
```

```java
// строка 236, было:
//   if (zone == null || !(zone.owner().equals(team) || Alliances.friendly(server, zone.owner(), team))) {
if (zone == null || !zone.owner().equals(team)) {
```

Удали импорт `Alliances`.

- [ ] **Step 3: Заменить проверки в `PjmServerEvents`**

В `onIncomingDamage` (строки 322-327) весь блок существовал только ради союзников — своей фракцией заведует ванильный `friendlyFire`. Удали его целиком:

```java
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) return;
        if (BaseZoneManager.shouldCancelPlayerDamage(event.getSource().getEntity(), victim)) {
            event.setCanceled(true);
            return;
        }
```

Строка 460 — удали строку `ru.liko.pjmbasemod.common.alliance.Alliances.onServerTick(event.getServer());` из `onServerTick`.

- [ ] **Step 4: Заменить проверки в `CapturePointManager`**

Строка 79 — подмена лидера на владельца при союзнике. Удали блок целиком:

```java
// удалить:
// if (leader != null && Alliances.friendly(server, leader, entry.ownerTeamId)) {
//     leader = entry.ownerTeamId;
// }
```

Строки 249, 261-262, 297 — в `canAttack` и `ownsAnyPoint` замени `Alliances.friendly(server, team, X)` на `team.equals(X)`:

```java
// canAttack, ветка links:
if (neighbor != null && team.equals(neighbor.ownerTeamId)) return true;
```

```java
// canAttack, fallback по order:
return (prev != null && team.equals(prev.ownerTeamId))
        || (next != null && team.equals(next.ownerTeamId));
```

```java
// ownsAnyPoint:
if (e.dimension.equals(dimension) && team.equals(e.ownerTeamId)) return true;
```

Строка 374 — `Alliances.sideName(server, entry.ownerTeamId)` → `Teams.displayName(server, entry.ownerTeamId)`.
Строка 414 — `!Alliances.friendly(server, playerTeam, inside.ownerTeamId)` → `!playerTeam.equals(inside.ownerTeamId)`.

Удали импорт `Alliances`.

- [ ] **Step 5: Убрать союзы из `CampaignManager`**

`CampaignManager` в задаче 3 будет удалён целиком, но сейчас он должен компилироваться. Строки 99-102: удали `winnerAlly` и добавление его членов. Строка 160: удали `AllianceSavedData.get(server).clearAll();`. Строка 374 обрабатывается шагом 4 (это `CapturePointManager`). Замени `Alliances.sideName(server, winner)` на `Teams.displayName(server, winner)`.

- [ ] **Step 6: Удалить ветку `/pjm alliance`**

В `PjmCommands.java` удали строку 84 (`.then(allianceCommand())`) и весь блок методов союзов — строки 872-960: `allianceCommand`, `requireAllianceAuthority`, `allianceOffer`, `allianceRespond`, `allianceBreak`, `allianceList`, `report`.

Метод `report(CommandSourceStack, Alliances.Result)` вызывается только из трёх методов союзов (строки 915, 924, 934) и удаляется вместе с ними. После удаления убедись: `grep -n "report(" src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java` → пусто.

- [ ] **Step 7: Удалить пакет союзов**

```bash
git rm -r src/main/java/ru/liko/pjmbasemod/common/alliance/
```

- [ ] **Step 8: Проверить, что ссылок не осталось**

Run: `grep -rn "alliance\|Alliance" src/main src/client --include='*.java'`
Expected: пусто.

- [ ] **Step 9: Собрать**

Run: `./gradlew compileJava compileClientJava`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 10: Коммит**

```bash
git add <только пути из блока **Files:** этой задачи>
git commit -m "refactor: удалить систему союзов фракций"
```

---

### Task 3: Конфиг `match` и удаление кампании

Вырезаем кампанию целиком (common + client + команда + пакет) и ставим на её место секцию конфига. После этой задачи в моде нет ни кампании, ни матча — только конфиг, ждущий менеджера.

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/Config.java` (секции `Campaign`, `CapturePoints`, `Balancer`, `Data`, геттеры)
- Delete: `src/main/java/ru/liko/pjmbasemod/common/campaign/CampaignManager.java`
- Delete: `src/main/java/ru/liko/pjmbasemod/common/campaign/CampaignSavedData.java`
- Delete: `src/main/java/ru/liko/pjmbasemod/common/network/packet/CampaignSyncPacket.java`
- Delete: `src/client/java/ru/liko/pjmbasemod/client/campaign/ClientCampaignState.java`
- Delete: `src/client/java/ru/liko/pjmbasemod/client/gui/overlay/CampaignHudOverlay.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/capturepoint/CapturePointManager.java` (удалить `evaluateSchedule`)
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java:459`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java:107`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/ClientPacketProxy.java:20,80`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java:187-189`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/overlay/ClientOverlays.java:38`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java:99,2090+`

**Interfaces:**
- Consumes: ничего.
- Produces: геттеры конфига, используемые задачами 4-8:
  - `Config.isMatchEnabled() -> boolean`, `Config.setMatchEnabled(boolean)`
  - `Config.getMatchLobbySeconds() -> int`, `getMatchStagingSeconds()`, `getMatchBattleMinutes()`, `getMatchResultsSeconds()`
  - `Config.getMatchMinPlayers() -> int`, `getMatchStartTickets()`
  - `Config.getMatchTicketsPerDeath()`, `getMatchTicketsPerPointLoss()`, `getMatchVehicleTicketMultiplier() -> double`
  - `Config.getMatchDrainIntervalSeconds()`, `getMatchDrainPerPointBehind()`
  - `Config.getMatchWinnerXpBonus()`, `isMatchClearEntitiesOnReset() -> boolean`
  - `Config.getMatchScheduleWindows() -> List<Config.ScheduleWindow>`

- [ ] **Step 1: Заменить класс `Campaign` на `Match` в `Config.java`**

Найди `static final class Campaign` (около строки 962) и замени класс целиком вместе с его javadoc:

```java
    /**
     * Раундовые матчи: LOBBY → STAGING → BATTLE → RESULTS. Тикеты — ресурс респавнов
     * фракции; на нуле фракция выбывает. Заменяет недельную вайповую кампанию.
     * Расписание переехало сюда из {@code capturePoints}: вне окон раунд не стартует,
     * матч сидит в лобби.
     */
    static final class Match {
        boolean enabled = false;
        int lobbySeconds = 120;
        int stagingSeconds = 180;
        /** Длительность боя; сценарии этапа 2 смогут переопределять её на раунд. */
        int battleMinutes = 60;
        int resultsSeconds = 20;
        /** Всего боевых игроков онлайн, ниже которого раунд не стартует. 0 — не ждать. */
        int minPlayers = 0;
        /** Стартовый пул тикетов стороны. */
        int startTickets = 300;
        int ticketsPerDeath = 1;
        int ticketsPerPointLoss = 20;
        /** Множитель к supplyCost техники при её уничтожении. */
        double vehicleTicketMultiplier = 1.0;
        int drainIntervalSeconds = 60;
        /**
         * Списание за каждую точку отставания от лидера. При трёх фракциях выключать
         * нельзя: только дренаж завершает патовый треугольник.
         */
        int drainPerPointBehind = 2;
        int respawnDelaySecondsBase = 10;
        int respawnDelaySecondsRadio = 20;
        /** XP каждому члену победившей фракции; складывается с накопленным (ранги персистентны). */
        int winnerXpBonus = 500;
        /** Удалять технику и лежащие предметы при сбросе раунда. */
        boolean clearEntitiesOnReset = true;
        List<ScheduleWindowData> scheduleWindows = new ArrayList<>();

        void normalize() {
            lobbySeconds = clamp(lobbySeconds, 0, 3600);
            stagingSeconds = clamp(stagingSeconds, 0, 3600);
            battleMinutes = clamp(battleMinutes, 1, 1440);
            resultsSeconds = clamp(resultsSeconds, 1, 300);
            minPlayers = clamp(minPlayers, 0, 1000);
            startTickets = clamp(startTickets, 1, 100_000);
            ticketsPerDeath = clamp(ticketsPerDeath, 0, 10_000);
            ticketsPerPointLoss = clamp(ticketsPerPointLoss, 0, 10_000);
            vehicleTicketMultiplier = vehicleTicketMultiplier < 0.0
                    ? 0.0 : Math.min(vehicleTicketMultiplier, 100.0);
            drainIntervalSeconds = clamp(drainIntervalSeconds, 1, 3600);
            drainPerPointBehind = clamp(drainPerPointBehind, 0, 10_000);
            respawnDelaySecondsBase = clamp(respawnDelaySecondsBase, 0, 300);
            respawnDelaySecondsRadio = clamp(respawnDelaySecondsRadio, 0, 300);
            winnerXpBonus = clamp(winnerXpBonus, 0, 1_000_000);
            if (scheduleWindows == null) scheduleWindows = new ArrayList<>();
            for (ScheduleWindowData w : scheduleWindows) w.normalize();
        }
    }
```

- [ ] **Step 2: Заменить поле и нормализацию в `Data`**

Строка ~472: `Campaign campaign = new Campaign();` → `Match match = new Match();`

Строки ~562-563 в `normalize()`:
```java
            if (match == null) match = new Match();
            match.normalize();
```

- [ ] **Step 3: Вычистить расписание из секции `CapturePoints`**

В `static final class CapturePoints` удали поля `scheduleEnabled`, `autoEnableMinPlayers`, `autoEnableIgnoreTeam`, `scheduleLastState`, `scheduleWindows`, а из `normalize()` — строки, которые их зажимают (`autoEnableMinPlayers`, `autoEnableIgnoreTeam`, цикл по `scheduleWindows`).

**Не удаляй** классы `ScheduleWindow` (record) и `ScheduleWindowData` — они объявлены вне `CapturePoints` и теперь принадлежат секции `match`.

- [ ] **Step 4: Понизить порог балансера**

В `static final class Balancer` (строка ~622):

```java
        /**
         * Команда не может превышать этот % от всех боевых игроков онлайн.
         * При трёх фракциях паритет — 33%, поэтому порог 60 (рассчитанный на две команды)
         * почти ничего не ограничивал. Правило подстройки: 100 / N + 12.
         */
        int maxSharePercent = 45;
```

- [ ] **Step 5: Заменить геттеры**

Удали шесть геттеров `isCampaignEnabled/getCampaignDurationDays/getCampaignVpIntervalMinutes/getCampaignVpPerPoint/getCampaignWinnerXpBonus/isCampaignWipeClearEntities`, `setCampaignEnabled`, а также `isCapturePointScheduleEnabled`, `getCapturePointAutoEnableMinPlayers`, `getCapturePointAutoEnableIgnoreTeam`, `getCapturePointScheduleWindows`, `getCapturePointScheduleLastState`, `setCapturePointScheduleLastState`. На их место:

```java
    public static boolean isMatchEnabled()                 { return data().match.enabled; }
    public static int     getMatchLobbySeconds()           { return data().match.lobbySeconds; }
    public static int     getMatchStagingSeconds()         { return data().match.stagingSeconds; }
    public static int     getMatchBattleMinutes()          { return data().match.battleMinutes; }
    public static int     getMatchResultsSeconds()         { return data().match.resultsSeconds; }
    public static int     getMatchMinPlayers()             { return data().match.minPlayers; }
    public static int     getMatchStartTickets()           { return data().match.startTickets; }
    public static int     getMatchTicketsPerDeath()        { return data().match.ticketsPerDeath; }
    public static int     getMatchTicketsPerPointLoss()    { return data().match.ticketsPerPointLoss; }
    public static double  getMatchVehicleTicketMultiplier() { return data().match.vehicleTicketMultiplier; }
    public static int     getMatchDrainIntervalSeconds()   { return data().match.drainIntervalSeconds; }
    public static int     getMatchDrainPerPointBehind()    { return data().match.drainPerPointBehind; }
    public static int     getMatchRespawnDelaySecondsBase()  { return data().match.respawnDelaySecondsBase; }
    public static int     getMatchRespawnDelaySecondsRadio() { return data().match.respawnDelaySecondsRadio; }
    public static int     getMatchWinnerXpBonus()          { return data().match.winnerXpBonus; }
    public static boolean isMatchClearEntitiesOnReset()    { return data().match.clearEntitiesOnReset; }

    public static synchronized void setMatchEnabled(boolean enabled) {
        data().match.enabled = enabled;
        persist();
    }

    /** Окна расписания матчей в неизменяемом виде (внутренняя модель наружу не отдаётся). */
    public static List<ScheduleWindow> getMatchScheduleWindows() {
        List<ScheduleWindow> result = new ArrayList<>();
        for (ScheduleWindowData w : data().match.scheduleWindows) {
            result.add(new ScheduleWindow(w.startHour, w.startMinute, w.endHour, w.endMinute));
        }
        return result;
    }
```

- [ ] **Step 6: Удалить `evaluateSchedule` из `CapturePointManager`**

Удали методы `evaluateSchedule` (строки 114-154) и `withinScheduleWindow` (156-161), а также вызов `evaluateSchedule(server);` в начале `onServerTick` (строка 47). Метод `setEnabled` остаётся — им будет управлять `MatchManager`.

- [ ] **Step 7: Удалить кампанию из тика и сети**

`PjmServerEvents.java:459` — удали строку `ru.liko.pjmbasemod.common.campaign.CampaignManager.onServerTick(event.getServer());`.

`PjmNetworking.java:107` — удали строку регистрации `CampaignSyncPacket` и её импорт.

`ClientPacketProxy.java` — удали импорт (строка 20) и метод `default void campaignSync(CampaignSyncPacket payload) {}` (строка 80).

`ClientPacketHandlersImpl.java:187-189` — удали метод `campaignSync` вместе с `@Override`.

`ClientOverlays.java:38` — удали строку регистрации `campaign_hud`.

- [ ] **Step 8: Удалить ветку `/pjm campaign`**

`PjmCommands.java:99` — удали `.then(campaignCommand())`. Затем удали блок начиная с комментария `// --------- campaign (недельная кампания)` (строка ~2090) и все методы `campaignCommand`, `campaignStatus` и остальные `campaign*` до конца блока.

- [ ] **Step 9: Удалить файлы**

```bash
git rm -r src/main/java/ru/liko/pjmbasemod/common/campaign/ \
          src/client/java/ru/liko/pjmbasemod/client/campaign/
git rm src/main/java/ru/liko/pjmbasemod/common/network/packet/CampaignSyncPacket.java \
       src/client/java/ru/liko/pjmbasemod/client/gui/overlay/CampaignHudOverlay.java
```

- [ ] **Step 10: Проверить, что ссылок не осталось**

Run: `grep -rn "campaign\|Campaign" src/main src/client --include='*.java'`
Expected: пусто.

- [ ] **Step 11: Собрать и прогнать тесты**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 12: Коммит**

```bash
git add <только пути из блока **Files:** этой задачи>
git commit -m "feat(match): секция конфига match, удалить недельную кампанию

Расписание и порог онлайна переехали из capturePoints в match.
Балансер: maxSharePercent 60 -> 45, порог был рассчитан на две
команды и при трёх почти не ограничивал."
```

---

### Task 4: Состояние раунда (`MatchSavedData`)

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/match/MatchSavedData.java`

**Interfaces:**
- Consumes: `MatchPhase` (задача 1).
- Produces:
  - `static MatchSavedData get(MinecraftServer) -> MatchSavedData`
  - `MatchPhase phase()`, `long phaseEndsAtMs()`, `void setPhase(MatchPhase, long endsAtMs)`
  - `int tickets(String teamId)`, `void setTickets(String teamId, int value)`, `int addTickets(String teamId, int delta)`, `Map<String,Integer> ticketsByTeam()`
  - `boolean isEliminated(String teamId)`, `void eliminate(String teamId)`, `Set<String> eliminated()`
  - `Map<String,String> startingOwners()`, `void captureStartingOwners(Map<String,String>)`
  - `long lastDrainAtMs()`, `void markDrain(long nowMs)`
  - `void beginRound(long nowMs, Map<String,Integer> startTickets)`

- [ ] **Step 1: Реализовать `MatchSavedData`**

Создай `src/main/java/ru/liko/pjmbasemod/common/match/MatchSavedData.java`:

```java
package ru.liko.pjmbasemod.common.match;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Состояние текущего раунда: фаза и её дедлайн (реальное время, переживает рестарт),
 * тикеты по фракциям, выбывшие фракции и стартовая расстановка владельцев точек.
 *
 * <p>Стартовая расстановка снимается один раз — при первом старте матча — и служит
 * пресетом для сброса раунда. На этапе 2 её заменит сценарий.</p>
 */
public final class MatchSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_match";
    private static final SavedData.Factory<MatchSavedData> FACTORY = new SavedData.Factory<>(
            MatchSavedData::new,
            MatchSavedData::load
    );

    private MatchPhase phase = MatchPhase.LOBBY;
    private long phaseEndsAtMs;
    private long lastDrainAtMs;
    private final Map<String, Integer> ticketsByTeam = new LinkedHashMap<>();
    private final Set<String> eliminated = new LinkedHashSet<>();
    private final Map<String, String> startingOwners = new LinkedHashMap<>();

    public static MatchSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static MatchSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        MatchSavedData data = new MatchSavedData();
        data.phase = MatchPhase.byName(tag.getString("phase"));
        data.phaseEndsAtMs = tag.getLong("phaseEndsAt");
        data.lastDrainAtMs = tag.getLong("lastDrain");

        CompoundTag tickets = tag.getCompound("tickets");
        for (String team : tickets.getAllKeys()) {
            data.ticketsByTeam.put(team, tickets.getInt(team));
        }
        CompoundTag out = tag.getCompound("eliminated");
        for (String team : out.getAllKeys()) {
            if (out.getBoolean(team)) data.eliminated.add(team);
        }
        CompoundTag owners = tag.getCompound("startingOwners");
        for (String pointId : owners.getAllKeys()) {
            data.startingOwners.put(pointId, owners.getString(pointId));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("phase", phase.name());
        tag.putLong("phaseEndsAt", phaseEndsAtMs);
        tag.putLong("lastDrain", lastDrainAtMs);

        CompoundTag tickets = new CompoundTag();
        ticketsByTeam.forEach(tickets::putInt);
        tag.put("tickets", tickets);

        CompoundTag out = new CompoundTag();
        for (String team : eliminated) out.putBoolean(team, true);
        tag.put("eliminated", out);

        CompoundTag owners = new CompoundTag();
        startingOwners.forEach(owners::putString);
        tag.put("startingOwners", owners);
        return tag;
    }

    // ------------------------------------------------------------------ фаза

    public MatchPhase phase() { return phase; }

    public long phaseEndsAtMs() { return phaseEndsAtMs; }

    /** @param endsAtMs 0 — фаза без дедлайна (лобби ждёт выполнения условий старта). */
    public void setPhase(MatchPhase phase, long endsAtMs) {
        this.phase = phase == null ? MatchPhase.LOBBY : phase;
        this.phaseEndsAtMs = Math.max(0L, endsAtMs);
        setDirty();
    }

    // ---------------------------------------------------------------- тикеты

    public int tickets(String teamId) {
        return ticketsByTeam.getOrDefault(teamId, 0);
    }

    public void setTickets(String teamId, int value) {
        if (teamId == null || teamId.isBlank()) return;
        ticketsByTeam.put(teamId, Math.max(0, value));
        setDirty();
    }

    /** @return остаток после изменения (не опускается ниже нуля). */
    public int addTickets(String teamId, int delta) {
        if (teamId == null || teamId.isBlank()) return 0;
        int updated = Math.max(0, tickets(teamId) + delta);
        ticketsByTeam.put(teamId, updated);
        setDirty();
        return updated;
    }

    public Map<String, Integer> ticketsByTeam() { return Map.copyOf(ticketsByTeam); }

    // -------------------------------------------------------------- выбывание

    public boolean isEliminated(String teamId) { return eliminated.contains(teamId); }

    public void eliminate(String teamId) {
        if (teamId == null || teamId.isBlank()) return;
        if (eliminated.add(teamId)) setDirty();
    }

    public Set<String> eliminated() { return Set.copyOf(eliminated); }

    // ------------------------------------------------- стартовая расстановка

    public Map<String, String> startingOwners() { return Map.copyOf(startingOwners); }

    public void captureStartingOwners(Map<String, String> owners) {
        startingOwners.clear();
        if (owners != null) startingOwners.putAll(owners);
        setDirty();
    }

    // ---------------------------------------------------------------- дренаж

    public long lastDrainAtMs() { return lastDrainAtMs; }

    public void markDrain(long nowMs) {
        lastDrainAtMs = nowMs;
        setDirty();
    }

    // ------------------------------------------------------------ новый раунд

    /** Новый раунд: тикеты по стартовому пулу, выбывшие очищены, дренаж с нуля. */
    public void beginRound(long nowMs, Map<String, Integer> startTickets) {
        ticketsByTeam.clear();
        if (startTickets != null) ticketsByTeam.putAll(startTickets);
        eliminated.clear();
        lastDrainAtMs = nowMs;
        setDirty();
    }
}
```

- [ ] **Step 2: Собрать**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 3: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/match/MatchSavedData.java
git commit -m "feat(match): персистентное состояние раунда"
```

---

### Task 5: Машина фаз (`MatchManager`)

Оркестратор без тикетов: фазы, дедлайны, телепорты, включение захвата. Тикеты и конец раунда — задача 6.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java` (`onServerTick`)

**Interfaces:**
- Consumes: `MatchPhase`, `MatchRules`, `MatchSavedData` (задачи 1, 4); `Config.getMatch*` (задача 3).
- Produces:
  - `static void onServerTick(MinecraftServer)`
  - `static MatchPhase phase(MinecraftServer) -> MatchPhase`
  - `static boolean isBattle(MinecraftServer) -> boolean`
  - `static Map<String,Integer> pointsByTeam(MinecraftServer, MatchSavedData) -> Map<String,Integer>`
  - `static void startRound(MinecraftServer, String reason)`

- [ ] **Step 1: Реализовать `MatchManager` (фазы)**

Создай `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java`:

```java
package ru.liko.pjmbasemod.common.match;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.basezone.BaseZone;
import ru.liko.pjmbasemod.common.basezone.BaseZoneSavedData;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointManager;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointSavedData;
import ru.liko.pjmbasemod.common.logging.LogCategory;
import ru.liko.pjmbasemod.common.logging.PjmActionLogger;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Машина фаз раунда: LOBBY → STAGING → BATTLE → RESULTS → LOBBY.
 * Тикается раз в секунду из {@code PjmServerEvents.onServerTick}.
 *
 * <p>При {@code match.enabled = false} не делает ничего: захват точек остаётся под
 * ручным управлением {@code /pjm capturepoint}, мод работает как до перехода на матчи.</p>
 */
public final class MatchManager {

    private static int tickCounter;

    private MatchManager() {}

    public static void onServerTick(MinecraftServer server) {
        if (server == null || !Config.isMatchEnabled()) return;
        if (++tickCounter < 20) return; // раз в секунду: фазы меряются реальным временем
        tickCounter = 0;

        MatchSavedData data = MatchSavedData.get(server);
        long now = System.currentTimeMillis();

        switch (data.phase()) {
            case LOBBY -> tickLobby(server, data, now);
            case STAGING -> tickStaging(server, data, now);
            case BATTLE -> tickBattle(server, data, now);
            case RESULTS -> tickResults(server, data, now);
        }
    }

    // ------------------------------------------------------------------ фазы

    /**
     * Лобби ждёт три условия сразу: окно расписания, порог онлайна и собственный отсчёт.
     * Отсчёт запускается только когда первые два выполнены, и сбрасывается, если условия
     * отвалились — иначе раунд стартовал бы на опустевшем сервере.
     */
    private static void tickLobby(MinecraftServer server, MatchSavedData data, long now) {
        boolean ready = withinSchedule() && combatOnline(server) >= Config.getMatchMinPlayers();
        if (!ready) {
            if (data.phaseEndsAtMs() != 0L) data.setPhase(MatchPhase.LOBBY, 0L);
            return;
        }
        if (data.phaseEndsAtMs() == 0L) {
            data.setPhase(MatchPhase.LOBBY, now + Config.getMatchLobbySeconds() * 1000L);
            return;
        }
        if (now >= data.phaseEndsAtMs()) startRound(server, "условия лобби выполнены");
    }

    private static void tickStaging(MinecraftServer server, MatchSavedData data, long now) {
        if (now < data.phaseEndsAtMs()) return;
        data.setPhase(MatchPhase.BATTLE, now + Config.getMatchBattleMinutes() * 60_000L);
        data.markDrain(now);
        CapturePointManager.setEnabled(server, true);
        broadcast(server, "Бой начался.");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE, "матч: фаза BATTLE");
    }

    /** Тело боя (тикеты, выбывание, финал) добавляется задачей 6. */
    private static void tickBattle(MinecraftServer server, MatchSavedData data, long now) {
        // Заглушка фазы: пока только таймаут боя, чтобы цикл был замкнут и проверяем.
        if (now >= data.phaseEndsAtMs()) {
            finishRound(server, data, MatchRules.timeoutWinner(
                    pointsByTeam(server, data), data.ticketsByTeam()), "время боя вышло");
        }
    }

    private static void tickResults(MinecraftServer server, MatchSavedData data, long now) {
        if (now < data.phaseEndsAtMs()) return;
        // Сброс раунда добавляется задачей 7; пока просто возвращаемся в лобби.
        data.setPhase(MatchPhase.LOBBY, 0L);
    }

    // -------------------------------------------------------- старт и финал

    /** Старт раунда: тикеты по стартовому пулу, все на базы, фаза STAGING. */
    public static void startRound(MinecraftServer server, String reason) {
        MatchSavedData data = MatchSavedData.get(server);
        long now = System.currentTimeMillis();

        if (data.startingOwners().isEmpty()) captureStartingOwners(server, data);

        Map<String, Integer> start = new LinkedHashMap<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            start.put(team.id(), Config.getMatchStartTickets());
        }
        data.beginRound(now, start);
        data.setPhase(MatchPhase.STAGING, now + Config.getMatchStagingSeconds() * 1000L);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            teleportToOwnBase(server, player);
        }
        broadcast(server, "Подготовка к бою: " + Config.getMatchStagingSeconds() + " сек.");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: раунд начат (" + reason + ")");
    }

    /** Финал раунда: объявление победителя, фаза RESULTS. Сброс — задача 7. */
    static void finishRound(MinecraftServer server, MatchSavedData data, String winner, String reason) {
        CapturePointManager.setEnabled(server, false);
        data.setPhase(MatchPhase.RESULTS,
                System.currentTimeMillis() + Config.getMatchResultsSeconds() * 1000L);

        String announcement = winner == null
                ? "Раунд окончен (" + reason + ") — без победителя."
                : "Раунд окончен (" + reason + "). Победитель: "
                        + Teams.displayName(server, winner) + ".";
        broadcast(server, announcement);
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE, "матч: " + announcement);
    }

    // ------------------------------------------------------------ помощники

    public static MatchPhase phase(MinecraftServer server) {
        if (server == null || !Config.isMatchEnabled()) return MatchPhase.LOBBY;
        return MatchSavedData.get(server).phase();
    }

    public static boolean isBattle(MinecraftServer server) {
        return Config.isMatchEnabled() && phase(server) == MatchPhase.BATTLE;
    }

    /**
     * Число удерживаемых точек по невыбывшим фракциям. Фракции без точек присутствуют
     * с нулём — иначе дренаж не увидел бы того, у кого отобрали всё.
     */
    public static Map<String, Integer> pointsByTeam(MinecraftServer server, MatchSavedData data) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            if (!data.isEliminated(team.id())) counts.put(team.id(), 0);
        }
        for (CapturePointSavedData.Entry entry : CapturePointSavedData.get(server).entries()) {
            if (entry.ownerTeamId.isEmpty()) continue;
            counts.computeIfPresent(entry.ownerTeamId, (id, count) -> count + 1);
        }
        return counts;
    }

    /** Снимок текущих владельцев точек — пресет для сброса раунда (до сценариев этапа 2). */
    private static void captureStartingOwners(MinecraftServer server, MatchSavedData data) {
        Map<String, String> owners = new LinkedHashMap<>();
        for (CapturePointSavedData.Entry entry : CapturePointSavedData.get(server).entries()) {
            owners.put(entry.id, entry.ownerTeamId);
        }
        data.captureStartingOwners(owners);
    }

    /** Онлайн боевых игроков всего сервера (спектейторы не в счёт). */
    private static int combatOnline(MinecraftServer server) {
        int count = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator()) continue;
            String team = Teams.resolvePlayerTeamId(player);
            if (team != null && Teams.isCombatTeam(team)) count++;
        }
        return count;
    }

    /** Пустой список окон означает «расписания нет» — раунды идут круглосуточно. */
    private static boolean withinSchedule() {
        List<Config.ScheduleWindow> windows = Config.getMatchScheduleWindows();
        if (windows.isEmpty()) return true;
        LocalTime now = LocalTime.now();
        int nowMinutes = now.getHour() * 60 + now.getMinute();
        for (Config.ScheduleWindow w : windows) {
            int start = w.startTotalMinutes();
            int end = w.endTotalMinutes();
            if (start == end) return true;
            boolean inside = start < end
                    ? nowMinutes >= start && nowMinutes < end
                    : nowMinutes >= start || nowMinutes < end;
            if (inside) return true;
        }
        return false;
    }

    /** Телепорт в центр зоны базы своей фракции; без зоны или без фракции — не трогаем. */
    private static void teleportToOwnBase(MinecraftServer server, ServerPlayer player) {
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) return;
        for (BaseZone zone : BaseZoneSavedData.get(server).zones()) {
            if (!zone.isComplete() || !zone.owner().equals(team)) continue;
            ServerLevel level = levelByName(server, zone.dimension());
            if (level == null) return;
            double x = (zone.minX() + zone.maxX()) / 2.0 + 0.5;
            double z = (zone.minZ() + zone.maxZ()) / 2.0 + 0.5;
            double y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (int) Math.floor(x), (int) Math.floor(z));
            player.teleportTo(level, x, Math.max(y, zone.minY()), z, player.getYRot(), player.getXRot());
            return;
        }
    }

    private static ServerLevel levelByName(MinecraftServer server, String dimension) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(dimension)) return level;
        }
        return null;
    }

    private static void broadcast(MinecraftServer server, String message) {
        server.getPlayerList().broadcastSystemMessage(Component.literal(message), false);
    }
}
```

- [ ] **Step 2: Подключить тик**

В `PjmServerEvents.onServerTick` (строка ~457, сразу после `CapturePointManager.onServerTick`) добавь:

```java
        ru.liko.pjmbasemod.common.match.MatchManager.onServerTick(event.getServer());
```

- [ ] **Step 3: Собрать**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java \
        src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java
git commit -m "feat(match): машина фаз раунда"
```

---

### Task 6: Тикеты — четыре стока, выбывание, конец раунда

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java` (`onLivingDeath`)
- Modify: `src/main/java/ru/liko/pjmbasemod/common/capturepoint/CapturePointManager.java` (`onServerTick`)
- Modify: `src/main/java/ru/liko/pjmbasemod/mixin/SbwVehicleDestroyMixin.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/radiospawn/RadioSpawnManager.java`

**Interfaces:**
- Consumes: `MatchRules.drain`, `MatchRules.strictLeader`, `MatchSavedData`, `MatchManager.pointsByTeam` (задачи 1, 4, 5).
- Produces:
  - `static void spendTickets(MinecraftServer, String teamId, int amount, String reason)`
  - `static void refundTickets(MinecraftServer, String teamId, int amount, String reason)`
  - `static void onPlayerDeath(ServerPlayer victim)`
  - `static void onPointLost(MinecraftServer, String previousOwner, String pointDisplayName)`
  - `static void onVehicleDestroyed(net.minecraft.world.entity.Entity vehicle)`
  - `static boolean isTeamEliminated(MinecraftServer, String teamId) -> boolean`

- [ ] **Step 1: Добавить операции с тикетами в `MatchManager`**

Вставь в `MatchManager` перед разделом «помощники»:

```java
    // --------------------------------------------------------------- тикеты

    /**
     * Единственная точка списания тикетов. Здесь же ловится выбывание — иначе его
     * пришлось бы проверять у каждого стока отдельно и один из них рано или поздно забыли бы.
     */
    public static void spendTickets(MinecraftServer server, String teamId, int amount, String reason) {
        if (server == null || !isBattle(server) || teamId == null || teamId.isBlank() || amount <= 0) return;
        MatchSavedData data = MatchSavedData.get(server);
        if (data.isEliminated(teamId)) return;

        int left = data.addTickets(teamId, -amount);
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: " + teamId + " −" + amount + " тикетов (" + reason + "), осталось " + left);
        if (left <= 0) eliminateTeam(server, data, teamId);
    }

    /** Возврат тикетов (отменённая сборка гаража на этапе 3). */
    public static void refundTickets(MinecraftServer server, String teamId, int amount, String reason) {
        if (server == null || !isBattle(server) || teamId == null || teamId.isBlank() || amount <= 0) return;
        MatchSavedData data = MatchSavedData.get(server);
        if (data.isEliminated(teamId)) return;
        data.addTickets(teamId, amount);
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: " + teamId + " +" + amount + " тикетов (" + reason + ")");
    }

    public static boolean isTeamEliminated(MinecraftServer server, String teamId) {
        if (server == null || !Config.isMatchEnabled() || teamId == null || teamId.isBlank()) return false;
        return MatchSavedData.get(server).isEliminated(teamId);
    }

    /**
     * Фракция выбыла: её точки в нейтраль, игроки в лобби. Со scoreboard-команды их не
     * снимаем — иначе выбывание обходилось бы переходом в живую фракцию.
     */
    private static void eliminateTeam(MinecraftServer server, MatchSavedData data, String teamId) {
        data.eliminate(teamId);

        CapturePointSavedData points = CapturePointSavedData.get(server);
        boolean changed = false;
        for (CapturePointSavedData.Entry entry : points.entries()) {
            if (!teamId.equals(entry.ownerTeamId)) continue;
            entry.ownerTeamId = "";
            entry.ownerColor = Teams.NEUTRAL_COLOR;
            entry.captureTeamId = "";
            entry.progressTicks = 0;
            changed = true;
        }
        if (changed) {
            points.setDirty();
            CapturePointManager.broadcastMapSync(server, points, "match_elimination");
        }

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (teamId.equals(Teams.resolvePlayerTeamId(player))) {
                ru.liko.pjmbasemod.common.dimension.LobbyService.sendToLobby(player);
            }
        }

        broadcast(server, "Фракция " + Teams.displayName(server, teamId) + " выбыла: тикеты кончились.");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE, "матч: выбыла фракция " + teamId);

        checkLastSurvivor(server, data);
    }

    /** Осталась одна невыбывшая фракция — она победитель, раунд заканчивается. */
    private static void checkLastSurvivor(MinecraftServer server, MatchSavedData data) {
        String survivor = null;
        int alive = 0;
        for (Config.ConfiguredTeam team : Teams.all()) {
            if (data.isEliminated(team.id())) continue;
            alive++;
            survivor = team.id();
        }
        if (alive <= 1) finishRound(server, data, survivor, "осталась одна фракция");
    }

    // ------------------------------------------------------ четыре стока тикетов

    /** Сток 1: смерть игрока. Списывается на смерть, а не на респавн — иначе «умер и вышел» бесплатен. */
    public static void onPlayerDeath(ServerPlayer victim) {
        if (victim == null || victim.getServer() == null) return;
        String team = Teams.resolvePlayerTeamId(victim);
        spendTickets(victim.getServer(), team, Config.getMatchTicketsPerDeath(), "смерть");
    }

    /** Сток 2: точка нейтрализована — платит тот, у кого её отобрали. */
    public static void onPointLost(MinecraftServer server, String previousOwner, String pointDisplayName) {
        spendTickets(server, previousOwner, Config.getMatchTicketsPerPointLoss(),
                "потеряна точка «" + pointDisplayName + "»");
    }

    /** Сток 3: уничтожена техника — платит её фракция по supplyCost из каталога. */
    public static void onVehicleDestroyed(net.minecraft.world.entity.Entity vehicle) {
        if (vehicle == null || vehicle.getServer() == null) return;
        MinecraftServer server = vehicle.getServer();
        var record = ru.liko.pjmbasemod.common.fleet.VehicleFleetSavedData.get(server)
                .find(vehicle.getUUID());
        if (record == null || record.teamId.isBlank()) return;
        var definition = ru.liko.pjmbasemod.common.garage.VehicleRegistry.get().get(record.defId);
        if (definition == null) return;
        int cost = (int) Math.round(definition.supplyCost() * Config.getMatchVehicleTicketMultiplier());
        spendTickets(server, record.teamId, cost, "уничтожена техника " + record.defId);
    }

    /** Сток 4: пассивный дренаж отстающих. Вызывается из тика фазы боя. */
    private static void applyDrain(MinecraftServer server, MatchSavedData data, long now) {
        if (now < data.lastDrainAtMs() + Config.getMatchDrainIntervalSeconds() * 1000L) return;
        data.markDrain(now);
        Map<String, Integer> losses = MatchRules.drain(
                pointsByTeam(server, data), Config.getMatchDrainPerPointBehind());
        losses.forEach((team, amount) -> spendTickets(server, team, amount, "отставание по точкам"));
    }
```

- [ ] **Step 2: Заменить заглушку `tickBattle`**

```java
    private static void tickBattle(MinecraftServer server, MatchSavedData data, long now) {
        applyDrain(server, data, now);
        // applyDrain мог завершить раунд через выбывание — второй раз финал не объявляем.
        if (data.phase() != MatchPhase.BATTLE) return;
        if (now >= data.phaseEndsAtMs()) {
            finishRound(server, data, MatchRules.timeoutWinner(
                    pointsByTeam(server, data), data.ticketsByTeam()), "время боя вышло");
        }
    }
```

- [ ] **Step 3: Добавить `LobbyService.sendToLobby`**

`MatchManager.eliminateTeam` вызывает метод, которого ещё нет. В `src/main/java/ru/liko/pjmbasemod/common/dimension/LobbyService.java` добавь публичный метод рядом с `returnToOverworld`:

```java
    /**
     * Безусловный телепорт в лобби: выбывшая фракция, конец раунда. В отличие от
     * {@link #onPlayerTick}, не смотрит на то, выбрана ли фракция.
     */
    public static void sendToLobby(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        ServerLevel lobby = player.getServer().getLevel(PjmDimensions.LOBBY);
        if (lobby == null) return;
        ensurePlatform(lobby);
        player.setInvulnerable(true);
        player.teleportTo(lobby, SPAWN_X, SPAWN_Y, SPAWN_Z, 0.0F, 0.0F);
    }
```

- [ ] **Step 4: Подключить сток смерти**

В `PjmServerEvents.onLivingDeath`, последней строкой метода (после `RadioSpawnManager.sendDeathOptions(victim);`):

```java
        ru.liko.pjmbasemod.common.match.MatchManager.onPlayerDeath(victim);
```

- [ ] **Step 5: Подключить сток потери точки**

В `CapturePointManager.onServerTick` найди блок вызова `applyTick` (строка ~88) и замени на:

```java
            // Владельца надо запомнить ДО тика: нейтрализация обнуляет ownerTeamId прямо
            // в applyTick, и к handleCaptureComplete прежний владелец уже неизвестен.
            String ownerBefore = entry.ownerTeamId;
            boolean changed = applyTick(entry, leader, teamsInside >= 2, contestedFreeze, interval, decayTicks, requiredTicks);
            if (changed) {
                anyChanged = true;
                if (!ownerBefore.isEmpty() && entry.ownerTeamId.isEmpty()) {
                    ru.liko.pjmbasemod.common.match.MatchManager.onPointLost(
                            server, ownerBefore, entry.displayName);
                }
                handleCaptureComplete(server, entry, requiredTicks);
            }
```

- [ ] **Step 6: Подключить сток техники**

В `SbwVehicleDestroyMixin.pjm_onVehicleDestroy`, перед вызовом `VehicleFleetManager.unregister` (запись флота нужна для резолва фракции и цены, а `unregister` её удаляет):

```java
        ru.liko.pjmbasemod.common.match.MatchManager.onVehicleDestroyed(self);
        // Снимаем запись из учёта флота при уничтожении техники
        if (self.getServer() != null) {
            ru.liko.pjmbasemod.common.fleet.VehicleFleetManager.unregister(self.getServer(), self.getUUID());
        }
```

- [ ] **Step 7: Исключить рации выбывшей фракции**

В `RadioSpawnManager.activeCarriers` (строка ~154) добавь ранний выход в начале метода — у выбывшей фракции точек возрождения нет вообще:

```java
    /** Живые активные носители рации фракции, кроме самого погибшего и заблокированных врагом. */
    private static List<ServerPlayer> activeCarriers(ServerPlayer victim, String team) {
        List<ServerPlayer> result = new ArrayList<>();
        // Выбывшая фракция не возрождается: рации гаснут вместе с её тикетами.
        if (ru.liko.pjmbasemod.common.match.MatchManager.isTeamEliminated(victim.server, team)) return result;
        List<UUID> claims = CLAIMS.getOrDefault(team, List.of());
```

Остальное тело метода не меняется.

- [ ] **Step 8: Собрать и прогнать тесты**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL, тесты `MatchRulesTest`/`MatchPhaseTest` зелёные.

- [ ] **Step 9: Коммит**

```bash
git add <только пути из блока **Files:** этой задачи>
git commit -m "feat(match): тикеты, выбывание фракции и конец раунда

Четыре стока: смерть, потеря точки, уничтожение техники, дренаж
по отставанию. Списание идёт одной точкой spendTickets, там же
ловится выбывание."
```

---

### Task 7: Сброс раунда

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/wipe/WipeService.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java` (`tickResults`)

**Interfaces:**
- Consumes: `MatchSavedData`, `MatchManager.finishRound` (задачи 4-6).
- Produces:
  - `WipeService.resetForRound(MinecraftServer)` — заменяет `wipeAll`
  - `MatchManager.resetRound(MinecraftServer, MatchSavedData)` (private)

- [ ] **Step 1: Переименовать `wipeAll` в `resetForRound` и убрать сброс рангов**

В `WipeService.java` замени метод:

```java
    /**
     * Сброс поля боя между раундами. Ранги и XP НЕ трогаются: прогресс игрока
     * персистентен и раунды переживает — этим сброс раунда отличается от вайпа сезона.
     * Админ-разметка (зоны, терминалы, скины, баны) сохраняется.
     */
    public static void resetForRound(MinecraftServer server) {
        GarageSavedData.get(server).clearVehicles();
        VehicleFleetSavedData.get(server).clearAll();
        FactionSelectionSavedData.get(server).clearAll();
        FactionCommanderSavedData.get(server).clearAll();
        FactionDeputySavedData.get(server).clearAll();
        FactionOrderSavedData.get(server).clearAll();
        BrigSavedData.get(server).clearAll();
        RoleSavedData.get(server).clearAll();
        ru.liko.pjmbasemod.common.squad.SquadManager.clearAll(server);
        ru.liko.pjmbasemod.common.mapmarker.MapMarkerManager.clearAll(server);
        ru.liko.pjmbasemod.common.missile.MissileStrikeManager.clearAll(server);
        resyncAll(server);
    }
```

Строка `RankSavedData.get(server).clearAll();` из метода **удаляется**. Импорт `RankSavedData` остаётся — он нужен методам `wipeRanks`/`wipeRanksForTeam`, которые не меняются (админ-команда `/pjm rank wipe`).

- [ ] **Step 2: Проверить вызывающих `wipeAll`**

Run: `grep -rn "wipeAll" src/main src/client --include='*.java'`
Expected: единственный вызов был в удалённом `CampaignManager`. Если grep что-то нашёл — замени на `resetForRound`.

- [ ] **Step 3: Реализовать сброс раунда в `MatchManager`**

Замени `tickResults` и добавь `resetRound`:

```java
    private static void tickResults(MinecraftServer server, MatchSavedData data, long now) {
        if (now < data.phaseEndsAtMs()) return;
        resetRound(server, data);
        data.setPhase(MatchPhase.LOBBY, 0L);
        broadcast(server, "Новый раунд: выбирайте фракцию.");
    }

    /**
     * Сброс поля боя: прогресс раунда, точки в стартовую расстановку, снятие со
     * scoreboard-команд, очистка техники и предметов, все в лобби.
     */
    private static void resetRound(MinecraftServer server, MatchSavedData data) {
        ru.liko.pjmbasemod.common.wipe.WipeService.resetForRound(server);

        CapturePointSavedData points = CapturePointSavedData.get(server);
        Map<String, String> startingOwners = data.startingOwners();
        for (CapturePointSavedData.Entry entry : points.entries()) {
            String owner = startingOwners.getOrDefault(entry.id, "");
            entry.ownerTeamId = owner;
            entry.ownerColor = owner.isEmpty() ? Teams.NEUTRAL_COLOR : Teams.color(server, owner);
            entry.captureTeamId = "";
            entry.progressTicks = 0;
        }
        points.setDirty();
        CapturePointManager.broadcastMapSync(server, points, "match_reset");

        int unteamed = 0;
        for (Config.ConfiguredTeam team : Teams.all()) {
            net.minecraft.world.scores.PlayerTeam scoreboardTeam =
                    server.getScoreboard().getPlayerTeam(team.id());
            if (scoreboardTeam == null) continue;
            for (String name : List.copyOf(scoreboardTeam.getPlayers())) {
                server.getScoreboard().removePlayerFromTeam(name, scoreboardTeam);
                unteamed++;
            }
        }

        int cleared = Config.isMatchClearEntitiesOnReset() ? clearBattlefieldEntities(server) : 0;

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ru.liko.pjmbasemod.common.dimension.LobbyService.sendToLobby(player);
        }

        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: раунд сброшен — снято со scoreboard-команд " + unteamed
                        + ", удалено entity " + cleared);
    }

    /** Удаляет технику SBW и лежащие предметы во всех измерениях. */
    private static int clearBattlefieldEntities(MinecraftServer server) {
        int removed = 0;
        for (ServerLevel level : server.getAllLevels()) {
            java.util.List<net.minecraft.world.entity.Entity> toRemove = new java.util.ArrayList<>();
            for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
                if (entity instanceof net.minecraft.world.entity.item.ItemEntity
                        || ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier.isVehicleEntity(entity)) {
                    toRemove.add(entity);
                }
            }
            for (net.minecraft.world.entity.Entity entity : toRemove) entity.discard();
            removed += toRemove.size();
        }
        return removed;
    }
```

- [ ] **Step 4: Начислить XP победителю в `finishRound`**

В `finishRound`, после объявления победителя:

```java
        int bonus = Config.getMatchWinnerXpBonus();
        if (winner != null && bonus > 0) {
            // addXp, а не setXp: ранги персистентны, бонус складывается с накопленным.
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (winner.equals(Teams.resolvePlayerTeamId(player))) {
                    ru.liko.pjmbasemod.common.rank.RankService.addXp(player, bonus, "match_win");
                }
            }
        }
```

- [ ] **Step 5: Собрать и прогнать тесты**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Коммит**

```bash
git add <только пути из блока **Files:** этой задачи>
git commit -m "feat(match): сброс раунда, ранги переживают его

WipeService.wipeAll -> resetForRound без сброса рангов: прогресс
игрока персистентен, сбрасывается только поле боя."
```

---

### Task 8: Сеть и HUD

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/MatchSyncPacket.java`
- Create: `src/client/java/ru/liko/pjmbasemod/client/match/ClientMatchState.java`
- Create: `src/client/java/ru/liko/pjmbasemod/client/gui/overlay/MatchHudOverlay.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java` (`VERSION`, регистрация)
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/ClientPacketProxy.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/overlay/ClientOverlays.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java` (рассылка)
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java` (`onLogin`)
- Modify: пять файлов `src/client/resources/assets/pjmbasemod/lang/*.json`

**Interfaces:**
- Consumes: `MatchPhase`, `MatchSavedData`, `MatchManager.pointsByTeam` (задачи 1, 4, 5).
- Produces:
  - `MatchSyncPacket(boolean active, String phase, int secondsLeft, List<TeamLine> teams)`
  - `MatchSyncPacket.TeamLine(String displayName, int color, int tickets, int points, boolean eliminated)`
  - `MatchSyncPacket.empty() -> MatchSyncPacket`
  - `ClientMatchState.update(MatchSyncPacket)`, `.reset()`, `.teams()`, `.phase()`, `.secondsRemaining()`
  - `MatchManager.syncAll(MinecraftServer)`, `MatchManager.sendInitialSync(ServerPlayer)`

- [ ] **Step 1: Создать пакет**

Создай `src/main/java/ru/liko/pjmbasemod/common/network/packet/MatchSyncPacket.java`:

```java
package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.List;

/**
 * S→C: снимок матча для HUD. {@code secondsLeft} — остаток текущей фазы, клиент
 * досчитывает его локально от момента получения (как приказ фракции).
 */
public record MatchSyncPacket(
        boolean active,
        String phase,
        int secondsLeft,
        List<TeamLine> teams
) implements CustomPacketPayload {

    /** Строка счёта одной фракции. */
    public record TeamLine(String displayName, int color, int tickets, int points, boolean eliminated) {}

    public static final Type<MatchSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "match_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MatchSyncPacket> STREAM_CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeBoolean(packet.active());
                buf.writeUtf(packet.phase());
                buf.writeInt(packet.secondsLeft());
                buf.writeVarInt(packet.teams().size());
                for (TeamLine line : packet.teams()) {
                    buf.writeUtf(line.displayName());
                    buf.writeVarInt(line.color());
                    buf.writeVarInt(line.tickets());
                    buf.writeVarInt(line.points());
                    buf.writeBoolean(line.eliminated());
                }
            },
            buf -> {
                boolean active = buf.readBoolean();
                String phase = buf.readUtf();
                int secondsLeft = buf.readInt();
                int count = buf.readVarInt();
                List<TeamLine> teams = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    teams.add(new TeamLine(buf.readUtf(), buf.readVarInt(),
                            buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
                }
                return new MatchSyncPacket(active, phase, secondsLeft, List.copyOf(teams));
            }
    );

    public static MatchSyncPacket empty() {
        return new MatchSyncPacket(false, "LOBBY", 0, List.of());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
```

- [ ] **Step 2: Зарегистрировать пакет и бампнуть версию**

В `PjmNetworking.java`: строка 23 `VERSION = "76"` → `VERSION = "77"`. Рядом с местом, где была регистрация `CampaignSyncPacket`:

```java
        r.playToClient(MatchSyncPacket.TYPE, MatchSyncPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.matchSync(p)));
```

Добавь импорт `ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket`.

- [ ] **Step 3: Добавить метод в прокси**

В `ClientPacketProxy.java` — импорт `MatchSyncPacket` и метод рядом с остальными:

```java
    default void matchSync(MatchSyncPacket payload) {}
```

- [ ] **Step 4: Реализовать обработчик на клиенте**

В `ClientPacketHandlersImpl.java`:

```java
    @Override
    public void matchSync(ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket payload) {
        ru.liko.pjmbasemod.client.match.ClientMatchState.update(payload);
    }
```

- [ ] **Step 5: Создать клиентское зеркало**

Создай `src/client/java/ru/liko/pjmbasemod/client/match/ClientMatchState.java`:

```java
package ru.liko.pjmbasemod.client.match;

import ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket;

import javax.annotation.Nullable;
import java.util.List;

/** Клиентское зеркало матча. Остаток фазы досчитывается локально от момента получения. */
public final class ClientMatchState {

    private static volatile MatchSyncPacket state = MatchSyncPacket.empty();
    private static volatile long receivedAtMs;

    private ClientMatchState() {}

    public static void update(MatchSyncPacket packet) {
        state = packet;
        receivedAtMs = System.currentTimeMillis();
    }

    public static void reset() {
        state = MatchSyncPacket.empty();
        receivedAtMs = 0L;
    }

    /** Строки счёта или null, если матч выключен. */
    @Nullable
    public static List<MatchSyncPacket.TeamLine> teams() {
        return state.active() ? state.teams() : null;
    }

    public static String phase() {
        return state.phase();
    }

    public static long secondsRemaining() {
        long elapsed = (System.currentTimeMillis() - receivedAtMs) / 1000L;
        return Math.max(0, state.secondsLeft() - elapsed);
    }
}
```

- [ ] **Step 6: Создать HUD-оверлей**

Создай `src/client/java/ru/liko/pjmbasemod/client/gui/overlay/MatchHudOverlay.java`:

```java
package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.network.chat.Component;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.match.ClientMatchState;
import ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket;

/**
 * Счёт матча вверху по центру: «ВСУ 280·3 · РФ 240·2 · Бой 24:15».
 * Формат строки фракции — «имя тикеты·точки»; выбывшая рисуется серым.
 */
public final class MatchHudOverlay {

    public static final LayeredDraw.Layer OVERLAY = (graphics, deltaTracker) -> render(graphics);

    private static final int PAD_X = 8;
    private static final int TOP = 4;
    private static final int HEIGHT = 14;
    private static final String SEP = " · ";
    private static final int ELIMINATED_COLOR = 0xFF6B6B6B;

    private MatchHudOverlay() {}

    private static void render(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;

        List<MatchSyncPacket.TeamLine> teams = ClientMatchState.teams();
        if (teams == null || teams.isEmpty()) return;

        Font font = mc.font;
        String phaseText = Component.translatable(phaseKey(ClientMatchState.phase())).getString()
                + " " + formatTime(ClientMatchState.secondsRemaining());

        int contentW = font.width(phaseText);
        for (MatchSyncPacket.TeamLine line : teams) {
            contentW += font.width(label(line)) + font.width(SEP);
        }
        int width = PAD_X + contentW + PAD_X;
        int x = (graphics.guiWidth() - width) / 2;

        PjmGuiUtils.pushHudScale(graphics, graphics.guiWidth() / 2f, 0);
        RenderSystem.enableBlend();
        try {
            graphics.fill(x, TOP, x + width, TOP + HEIGHT, PjmGuiUtils.SCREEN_HEADER);
            PjmGuiUtils.drawBorder(graphics, x, TOP, width, HEIGHT, PjmGuiUtils.SCREEN_BORDER);

            int textX = x + PAD_X;
            int textY = TOP + 3;
            for (MatchSyncPacket.TeamLine line : teams) {
                String label = label(line);
                int color = line.eliminated()
                        ? ELIMINATED_COLOR
                        : 0xFF000000 | (line.color() & 0xFFFFFF);
                PjmGuiUtils.drawOutlinedString(graphics, font, label, textX, textY, color);
                textX += font.width(label);
                graphics.drawString(font, SEP, textX, textY, PjmGuiUtils.TEXT_MUTED, false);
                textX += font.width(SEP);
            }
            graphics.drawString(font, phaseText, textX, textY, PjmGuiUtils.TEXT_GOLD, false);
        } finally {
            RenderSystem.disableBlend();
            graphics.pose().popPose();
        }
    }

    private static String label(MatchSyncPacket.TeamLine line) {
        return line.displayName() + " " + line.tickets() + "·" + line.points();
    }

    private static String phaseKey(String phase) {
        return "gui.pjmbasemod.match.phase." + phase.toLowerCase(Locale.ROOT);
    }

    /** «24:15» — фазы короткие, единиц крупнее минут не бывает. */
    private static String formatTime(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
```

- [ ] **Step 7: Зарегистрировать оверлей**

В `ClientOverlays.java`, там, где была строка `campaign_hud`:

```java
        e.registerAbove(VanillaGuiLayers.HOTBAR, id("match_hud"), MatchHudOverlay.OVERLAY);
```

- [ ] **Step 8: Добавить рассылку в `MatchManager`**

Вставь в `MatchManager` раздел синхронизации:

```java
    // -------------------------------------------------------- синхронизация

    public static void sendInitialSync(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        ru.liko.pjmbasemod.common.network.PjmNetworking.sendToPlayer(player, buildSync(player.getServer()));
    }

    public static void syncAll(MinecraftServer server) {
        if (server == null) return;
        ru.liko.pjmbasemod.common.network.PjmNetworking.sendToAll(server, buildSync(server));
    }

    private static ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket buildSync(MinecraftServer server) {
        if (!Config.isMatchEnabled()) {
            return ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.empty();
        }
        MatchSavedData data = MatchSavedData.get(server);
        Map<String, Integer> points = pointsByTeam(server, data);

        // Порядок строк — порядок объявления фракций в конфиге, чтобы HUD не прыгал.
        List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.TeamLine> lines = new java.util.ArrayList<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            lines.add(new ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.TeamLine(
                    Teams.displayName(server, team.id()),
                    Teams.color(server, team.id()),
                    data.tickets(team.id()),
                    points.getOrDefault(team.id(), 0),
                    data.isEliminated(team.id())));
        }

        long secondsLeft = data.phaseEndsAtMs() <= 0 ? 0
                : Math.max(0L, (data.phaseEndsAtMs() - System.currentTimeMillis()) / 1000L);
        return new ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket(
                true, data.phase().name(), (int) Math.min(Integer.MAX_VALUE, secondsLeft), List.copyOf(lines));
    }
```

- [ ] **Step 9: Вызвать рассылку каждый тик и на логине**

В `MatchManager.onServerTick`, последней строкой метода (после `switch`):

```java
        syncAll(server);
```

В `PjmServerEvents.onLogin`, рядом с остальными первичными синхронизациями:

```java
        ru.liko.pjmbasemod.common.match.MatchManager.sendInitialSync(player);
```

- [ ] **Step 10: Добавить ключи локализации во все пять языков**

В каждый из файлов `src/client/resources/assets/pjmbasemod/lang/{ru_ru,en_us,uk_ua,de_de,zh_cn}.json` добавь четыре ключа. Русский:

```json
  "gui.pjmbasemod.match.phase.lobby": "Лобби",
  "gui.pjmbasemod.match.phase.staging": "Подготовка",
  "gui.pjmbasemod.match.phase.battle": "Бой",
  "gui.pjmbasemod.match.phase.results": "Итоги",
```

Английский:

```json
  "gui.pjmbasemod.match.phase.lobby": "Lobby",
  "gui.pjmbasemod.match.phase.staging": "Staging",
  "gui.pjmbasemod.match.phase.battle": "Battle",
  "gui.pjmbasemod.match.phase.results": "Results",
```

Украинский:

```json
  "gui.pjmbasemod.match.phase.lobby": "Лобі",
  "gui.pjmbasemod.match.phase.staging": "Підготовка",
  "gui.pjmbasemod.match.phase.battle": "Бій",
  "gui.pjmbasemod.match.phase.results": "Підсумки",
```

Немецкий:

```json
  "gui.pjmbasemod.match.phase.lobby": "Lobby",
  "gui.pjmbasemod.match.phase.staging": "Vorbereitung",
  "gui.pjmbasemod.match.phase.battle": "Gefecht",
  "gui.pjmbasemod.match.phase.results": "Ergebnisse",
```

Китайский:

```json
  "gui.pjmbasemod.match.phase.lobby": "大厅",
  "gui.pjmbasemod.match.phase.staging": "准备",
  "gui.pjmbasemod.match.phase.battle": "战斗",
  "gui.pjmbasemod.match.phase.results": "结算",
```

Также удали из всех пяти файлов ключ `gui.pjmbasemod.campaign.time_left` — оверлей кампании удалён.

- [ ] **Step 11: Проверить валидность JSON**

Run: `for f in src/client/resources/assets/pjmbasemod/lang/*.json; do python3 -m json.tool "$f" > /dev/null && echo "OK $f"; done`
Expected: пять строк `OK`.

- [ ] **Step 12: Собрать и прогнать тесты**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 13: Коммит**

```bash
git add <только пути из блока **Files:** этой задачи>
git commit -m "feat(match): пакет синхронизации и HUD матча

MatchSyncPacket несёт фазу, таймер и построчный счёт фракций
(тикеты, точки, выбывание). VERSION 76 -> 77."
```

---

### Task 9: Команды `/pjm match` и документация

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java`
- Create: `docs/MATCH.md`
- Modify: `CLAUDE.md`

**Interfaces:**
- Consumes: `MatchManager`, `MatchSavedData`, `Config.setMatchEnabled` (задачи 3-8).
- Produces: команды `/pjm match status|on|off|start|end`.

- [ ] **Step 1: Добавить ветку команд**

В `PjmCommands.java`, там, где была `.then(campaignCommand())`, поставь `.then(matchCommand())` и добавь методы:

```java
    // --------------------------------------------------------------- match (раундовые матчи)

    private static LiteralArgumentBuilder<CommandSourceStack> matchCommand() {
        return Commands.literal("match")
                .requires(source -> source.hasPermission(2))
                .executes(ctx -> matchStatus(ctx.getSource()))
                .then(Commands.literal("status")
                        .executes(ctx -> matchStatus(ctx.getSource())))
                .then(Commands.literal("on")
                        .executes(ctx -> matchToggle(ctx.getSource(), true)))
                .then(Commands.literal("off")
                        .executes(ctx -> matchToggle(ctx.getSource(), false)))
                .then(Commands.literal("start")
                        .executes(ctx -> matchStart(ctx.getSource())))
                .then(Commands.literal("end")
                        .executes(ctx -> matchEnd(ctx.getSource())));
    }

    private static int matchStatus(CommandSourceStack source) {
        if (!Config.isMatchEnabled()) {
            source.sendSuccess(() -> Component.literal("Матчи выключены (match.enabled = false)."), false);
            return 1;
        }
        MinecraftServer server = source.getServer();
        var data = ru.liko.pjmbasemod.common.match.MatchSavedData.get(server);
        long secondsLeft = data.phaseEndsAtMs() <= 0 ? 0
                : Math.max(0L, (data.phaseEndsAtMs() - System.currentTimeMillis()) / 1000L);
        source.sendSuccess(() -> Component.literal(
                "Фаза: " + data.phase().name() + ", осталось " + secondsLeft + " сек"), false);
        for (Config.ConfiguredTeam team : Teams.all()) {
            String suffix = data.isEliminated(team.id()) ? " (выбыла)" : "";
            source.sendSuccess(() -> Component.literal("  " + Teams.displayName(server, team.id())
                    + ": " + data.tickets(team.id()) + " тикетов" + suffix), false);
        }
        return 1;
    }

    private static int matchToggle(CommandSourceStack source, boolean enabled) {
        Config.setMatchEnabled(enabled);
        ru.liko.pjmbasemod.common.match.MatchManager.syncAll(source.getServer());
        source.sendSuccess(() -> Component.literal(
                enabled ? "Матчи включены." : "Матчи выключены."), true);
        return 1;
    }

    private static int matchStart(CommandSourceStack source) {
        if (!Config.isMatchEnabled()) {
            source.sendFailure(Component.literal("Матчи выключены — сначала /pjm match on."));
            return 0;
        }
        ru.liko.pjmbasemod.common.match.MatchManager.startRound(source.getServer(), "команда админа");
        source.sendSuccess(() -> Component.literal("Раунд запущен принудительно."), true);
        return 1;
    }

    private static int matchEnd(CommandSourceStack source) {
        if (!Config.isMatchEnabled()) {
            source.sendFailure(Component.literal("Матчи выключены — сначала /pjm match on."));
            return 0;
        }
        ru.liko.pjmbasemod.common.match.MatchManager.endRoundByCommand(source.getServer());
        source.sendSuccess(() -> Component.literal("Раунд завершён принудительно."), true);
        return 1;
    }
```

- [ ] **Step 2: Добавить `endRoundByCommand` в `MatchManager`**

`finishRound` — package-private и требует `MatchSavedData`; команде нужен публичный вход:

```java
    /** Принудительный финал раунда админом: победитель считается как по таймауту. */
    public static void endRoundByCommand(MinecraftServer server) {
        MatchSavedData data = MatchSavedData.get(server);
        if (data.phase() != MatchPhase.BATTLE) {
            data.setPhase(MatchPhase.RESULTS,
                    System.currentTimeMillis() + Config.getMatchResultsSeconds() * 1000L);
            return;
        }
        finishRound(server, data, MatchRules.timeoutWinner(
                pointsByTeam(server, data), data.ticketsByTeam()), "команда админа");
    }
```

- [ ] **Step 3: Написать `docs/MATCH.md`**

Создай `docs/MATCH.md` со следующими разделами (наполнение бери из спеки `docs/superpowers/specs/2026-08-05-match-round-system-design.md`, разделы «Архитектура», «Тикеты», «Три фракции»):

- **Фазы** — таблица LOBBY/STAGING/BATTLE/RESULTS: что происходит и условие выхода.
- **Тикеты** — таблица четырёх стоков с настройками; формула дренажа; правило «списание на смерть, а не на респавн».
- **Выбывание и победа** — ноль тикетов, поведение при трёх фракциях, победа по таймауту (точки → тикеты, строго больше второго).
- **Сброс раунда** — что сбрасывается, что переживает (ранги и XP — переживают).
- **Конфиг `match`** — таблица всех ключей с дефолтами.
- **Команды** — `/pjm match status|on|off|start|end`.
- **Три фракции** — почему дренаж обязателен, почему балансер понижен до 45.
- **Что дальше** — этапы 1б (личный счёт), 2 (сценарии), 2б (Invasion), 3 (гараж за тикеты).

- [ ] **Step 4: Обновить `CLAUDE.md`**

Три правки:

1. В строке про сетевой слой: `**`VERSION` (сейчас 72)` → `**`VERSION` (сейчас 77)`.
2. Секцию `### campaign` заменить на `### match` с кратким описанием: фазы, тикеты, выбывание, `MatchManager`/`MatchSavedData`/`MatchRules`, ссылка на `docs/MATCH.md`.
3. Из секции `### teams` и из списка подсистем убрать упоминания союзов (`Alliances`), если они там есть. Проверь: `grep -n "союз\|Alliance" CLAUDE.md`.
4. В таблицу документации добавить строку `| [docs/MATCH.md](./docs/MATCH.md) | Раундовые матчи: фазы, тикеты, выбывание, конфиг match. |`.

- [ ] **Step 5: Собрать и прогнать тесты**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Коммит**

```bash
git add <только пути из блока **Files:** этой задачи>
git commit -m "feat(match): команды /pjm match и документация подсистемы"
```

---

### Task 10: Гейты фазы — база в подготовке и выбывшая фракция

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java` (`tickStaging`)
- Modify: `src/main/java/ru/liko/pjmbasemod/common/faction/FactionMenuService.java` (`handleSelection`)
- Modify: пять файлов `src/client/resources/assets/pjmbasemod/lang/*.json`

**Interfaces:**
- Consumes: `MatchManager.isTeamEliminated`, `MatchManager.phase` (задачи 5, 6); `BaseZoneManager.isInsideOwnZone` (существует).
- Produces: ничего нового наружу.

**Замечание к спеке:** спека приписывала гейт зоны базы классу `BaseZoneManager`. Реализуется он в `MatchManager.tickStaging` — так `BaseZoneManager` не узнаёт про фазы матча, а `MatchManager` переиспользует уже написанный им `teleportToOwnBase` и существующий `BaseZoneManager.isInsideOwnZone`. Меньше связей и меньше кода.

- [ ] **Step 1: Удерживать игроков в зоне базы в фазе подготовки**

Замени `tickStaging` в `MatchManager`:

```java
    private static void tickStaging(MinecraftServer server, MatchSavedData data, long now) {
        // Подготовка = все сидят на своих базах. Вышедшего возвращаем: иначе можно
        // занять точки до сигнала к бою.
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || player.isCreative()) continue;
            String team = Teams.resolvePlayerTeamId(player);
            if (team == null || team.isBlank()) continue;
            if (ru.liko.pjmbasemod.common.basezone.BaseZoneManager.isInsideOwnZone(player)) continue;
            teleportToOwnBase(server, player);
            player.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.match.staging_locked"), true);
        }

        if (now < data.phaseEndsAtMs()) return;
        data.setPhase(MatchPhase.BATTLE, now + Config.getMatchBattleMinutes() * 60_000L);
        data.markDrain(now);
        CapturePointManager.setEnabled(server, true);
        broadcast(server, "Бой начался.");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE, "матч: фаза BATTLE");
    }
```

- [ ] **Step 2: Запретить вход в выбывшую фракцию**

В `FactionMenuService.handleSelection`, сразу после блока `lockedFor` (строки 124-129) и **до** проверки балансера:

```java
        if (ru.liko.pjmbasemod.common.match.MatchManager.isTeamEliminated(server, team)) {
            player.displayClientMessage(Component.translatable(
                    "gui.pjmbasemod.match.faction_eliminated",
                    Teams.displayName(server, team)), true);
            openSelection(player);
            return;
        }
```

- [ ] **Step 3: Добавить ключи локализации во все пять языков**

Русский:

```json
  "gui.pjmbasemod.match.staging_locked": "Подготовка: выход с базы закрыт",
  "gui.pjmbasemod.match.faction_eliminated": "Фракция %s выбыла из раунда",
```

Английский:

```json
  "gui.pjmbasemod.match.staging_locked": "Staging: leaving the base is locked",
  "gui.pjmbasemod.match.faction_eliminated": "Faction %s is out of the round",
```

Украинский:

```json
  "gui.pjmbasemod.match.staging_locked": "Підготовка: вихід з бази закрито",
  "gui.pjmbasemod.match.faction_eliminated": "Фракція %s вибула з раунду",
```

Немецкий:

```json
  "gui.pjmbasemod.match.staging_locked": "Vorbereitung: Verlassen der Basis gesperrt",
  "gui.pjmbasemod.match.faction_eliminated": "Fraktion %s ist aus der Runde ausgeschieden",
```

Китайский:

```json
  "gui.pjmbasemod.match.staging_locked": "准备阶段：禁止离开基地",
  "gui.pjmbasemod.match.faction_eliminated": "%s 阵营已被淘汰",
```

- [ ] **Step 4: Собрать и проверить JSON**

Run: `./gradlew compileJava compileClientJava test && for f in src/client/resources/assets/pjmbasemod/lang/*.json; do python3 -m json.tool "$f" > /dev/null && echo "OK $f"; done`
Expected: BUILD SUCCESSFUL и пять строк `OK`.

- [ ] **Step 5: Коммит**

```bash
git add <только пути из блока **Files:** этой задачи>
git commit -m "feat(match): гейт базы в подготовке и блокировка выбывшей фракции"
```

---

### Task 11: Задержка респавна

Экран смерти в моде уже полностью свой, и обе кнопки возрождения (база и рация) проходят через `DeploymentMapScreen.deploy` — единственная точка, где ставится гейт.

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/packet/DeathScreenPacket.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java` (`sendDeathScreen`)
- Modify: `src/main/java/ru/liko/pjmbasemod/common/radiospawn/RadioSpawnManager.java` (`sendDeathOptions`, `selectSpawn`)
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/PjmDeathScreen.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/DeploymentMapScreen.java`

**Interfaces:**
- Consumes: `Config.getMatchRespawnDelaySecondsBase/Radio` (задача 3).
- Produces:
  - `DeathScreenPacket(Component message, ItemStack icon, String vehicleId, float distance, int baseDelaySeconds, int radioDelaySeconds)`
  - `PjmDeathScreen.deathAtMs()`, `.baseRespawnDelaySeconds()`, `.radioRespawnDelaySeconds()`

- [ ] **Step 1: Расширить `DeathScreenPacket`**

```java
public record DeathScreenPacket(Component message, ItemStack icon, String vehicleId, float distance,
                                int baseDelaySeconds, int radioDelaySeconds)
        implements CustomPacketPayload {

    public static final Type<DeathScreenPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "death_screen"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DeathScreenPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ComponentSerialization.STREAM_CODEC, DeathScreenPacket::message,
                    ItemStack.OPTIONAL_STREAM_CODEC, DeathScreenPacket::icon,
                    ByteBufCodecs.STRING_UTF8, DeathScreenPacket::vehicleId,
                    ByteBufCodecs.FLOAT, DeathScreenPacket::distance,
                    ByteBufCodecs.VAR_INT, DeathScreenPacket::baseDelaySeconds,
                    ByteBufCodecs.VAR_INT, DeathScreenPacket::radioDelaySeconds,
                    DeathScreenPacket::new
            );

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
```

Обнови javadoc: две новые задержки — секунды ожидания перед возрождением на базе и на рации, 0 при выключенных матчах.

- [ ] **Step 2: Заполнить задержки на сервере**

В `PjmServerEvents.sendDeathScreen`, в конструкторе пакета:

```java
        int baseDelay = Config.isMatchEnabled() ? Config.getMatchRespawnDelaySecondsBase() : 0;
        int radioDelay = Config.isMatchEnabled() ? Config.getMatchRespawnDelaySecondsRadio() : 0;
        PjmNetworking.sendToPlayer(victim,
                new DeathScreenPacket(message, icon, vehicleId, distance, baseDelay, radioDelay));
```

- [ ] **Step 3: Запомнить момент смерти на сервере**

В `RadioSpawnManager` добавь поле рядом с `COOLDOWNS` и запись в `sendDeathOptions`:

```java
    /** Момент смерти игрока, мс — от него отсчитывается задержка респавна на рации. */
    private static final Map<UUID, Long> DEATH_AT = new java.util.concurrent.ConcurrentHashMap<>();
```

Первой строкой тела `sendDeathOptions(ServerPlayer victim)`:

```java
        DEATH_AT.put(victim.getUUID(), System.currentTimeMillis());
```

- [ ] **Step 4: Проверить задержку авторитетно в `selectSpawn`**

В начало `RadioSpawnManager.selectSpawn(ServerPlayer player, UUID radioId)` (строка ~274):

```java
        // Клиент гасит кнопку сам, но выбор рации — серверный путь, и здесь проверка авторитетна.
        int delay = Config.isMatchEnabled() ? Config.getMatchRespawnDelaySecondsRadio() : 0;
        Long diedAt = DEATH_AT.get(player.getUUID());
        if (delay > 0 && diedAt != null && System.currentTimeMillis() - diedAt < delay * 1000L) return;
```

- [ ] **Step 5: Сохранить задержки на клиенте**

В `PjmDeathScreen` добавь два статических поля рядом с `distance` и расширь `trigger`:

```java
    private static int baseDelaySeconds = 0;
    private static int radioDelaySeconds = 0;

    public static void trigger(Component deathMessage, ItemStack weaponIcon, String vehicle,
                               float killDistance, int baseDelay, int radioDelay) {
        // ... существующее тело без изменений ...
        baseDelaySeconds = Math.max(0, baseDelay);
        radioDelaySeconds = Math.max(0, radioDelay);
        triggerTime = Util.getMillis();
    }

    /** Момент смерти (появления экрана), мс — база отсчёта задержки респавна. */
    public static long deathAtMs() { return triggerTime; }

    public static int baseRespawnDelaySeconds() { return baseDelaySeconds; }

    public static int radioRespawnDelaySeconds() { return radioDelaySeconds; }
```

Внимание: `baseDelaySeconds`/`radioDelaySeconds` присваиваются **до** `triggerTime` — иначе между установкой времени и задержек мог бы попасть кадр рендера со старым значением.

- [ ] **Step 6: Прокинуть новые поля в обработчике пакета**

В `ClientPacketHandlersImpl.deathScreen` (строка ~324):

```java
        PjmDeathScreen.trigger(payload.message(), payload.icon(), payload.vehicleId(),
                payload.distance(), payload.baseDelaySeconds(), payload.radioDelaySeconds());
```

- [ ] **Step 7: Гасить кнопки развёртывания до истечения задержки**

В `DeploymentMapScreen` замени `deploy` и добавь помощник:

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

    /**
     * Секунд до готовности этой точки: задержка матча, отсчитываемая от момента смерти.
     * Отдельная от кулдауна рации — тот блокирует саму рацию после чужого возрождения,
     * а эта задерживает конкретно этого игрока.
     */
    private int respawnDelayLeft(SpawnPoint p) {
        int delay = p.radio() != null
                ? PjmDeathScreen.radioRespawnDelaySeconds()
                : PjmDeathScreen.baseRespawnDelaySeconds();
        if (delay <= 0) return 0;
        long elapsed = (Util.getMillis() - PjmDeathScreen.deathAtMs()) / 1000L;
        return (int) Math.max(0, delay - elapsed);
    }
```

Там, где строка точки рисуется серой по `cooldownLeft`, добавь в то же условие `respawnDelayLeft(p) > 0` и покажи большее из двух чисел отсчётом — визуально это один и тот же «ещё не готово».

- [ ] **Step 8: Собрать и прогнать тесты**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 9: Коммит**

```bash
git add <только пути из блока **Files:** этой задачи>
git commit -m "feat(match): задержка респавна на базе и на рации

Дедлайн едет в DeathScreenPacket, кнопки гаснут на карте
развёртывания. Выбор рации проверяется ещё и на сервере."
```

---

## Проверка после всех задач

- [ ] `./gradlew compileJava compileClientJava test` — зелено.
- [ ] `grep -rn "campaign\|Campaign\|alliance\|Alliance" src/main src/client --include='*.java'` — пусто.
- [ ] `./gradlew build` — три JAR собираются.
- [ ] Все пять `lang/*.json` валидны и содержат шесть ключей: четыре `gui.pjmbasemod.match.phase.*`, `gui.pjmbasemod.match.staging_locked`, `gui.pjmbasemod.match.faction_eliminated`.
- [ ] `grep -rn "gui.pjmbasemod.campaign" src/client/resources` — пусто.

**Внутриигровая проверка (выполняет пользователь из пути без `!`):**

1. `/pjm match on` → HUD появляется, фаза LOBBY.
2. Дождаться `lobbySeconds` → всех телепортирует на базы, фаза STAGING, захват выключен.
3. Дождаться `stagingSeconds` → фаза BATTLE, захват включён, тикеты видны.
4. Умереть → тикеты фракции уменьшились на `ticketsPerDeath`.
5. Отдать точку врагу → у прежнего владельца минус `ticketsPerPointLoss`.
6. Подождать `drainIntervalSeconds` с отставанием по точкам → дренаж сработал, отстающий на третьем месте течёт быстрее второго.
7. В фазе STAGING выйти за границу своей зоны базы → возвращает назад с сообщением.
8. Умереть в фазе BATTLE → кнопки на карте развёртывания серые `respawnDelaySecondsBase` секунд.
9. Довести тикеты одной фракции до нуля (`/pjm match` не даёт задать напрямую — убивать) → фракция выбыла, её точки нейтральны, игроки в лобби, вход в неё на экране выбора заблокирован.
10. `/pjm match end` → фаза RESULTS, объявлен победитель, победившим начислен XP.
11. Дождаться `resultsSeconds` → точки вернулись в стартовую расстановку, все в лобби, ранги **не** сброшены.
