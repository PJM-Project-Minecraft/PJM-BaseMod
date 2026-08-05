# Личный счёт и экраны итогов матча (этап B) — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Во время боя действия копят личный счёт раунда и статистику, а в фазе итогов открывается экран из трёх страниц: ВАШ ПРОГРЕСС с анимацией прибавления XP к званию, ЛУЧШИЕ ИГРОКИ с карточками топ-3 и ИТОГИ МАТЧА с полной таблицей.

**Architecture:** Вся арифметика — чистые функции в `MatchRules` под юнит-тестами. Состояние раунда (`RoundStat` по UUID) живёт в `MatchSavedData`; единственный гейт стоит в `RankService.addXp`, поэтому ни один из семи источников XP не правится. Конвертация счёта в XP и рассылка адресного `MatchResultsPacket` — в `MatchManager.finishRound`. Клиент рисует `MatchResultsScreen extends PjmBaseScreen`.

**Tech Stack:** Minecraft 1.21.1, NeoForge 21.1.172, Java 21, JUnit 5, Gson.

**Спека:** [`docs/superpowers/specs/2026-08-05-match-ui-design.md`](../specs/2026-08-05-match-ui-design.md), часть B.
**Предшествующий этап:** [`2026-08-05-match-hud.md`](./2026-08-05-match-hud.md) (этап A, влит в `main`).

## Global Constraints

- Minecraft 1.21.1 / NeoForge 21.1.172 / Java 21. Комментарии и сообщения — на русском.
- `src/main` (common) **никогда** не импортирует `src/client`. S→C идёт через `ClientPacketProxy`.
- `runClient` / `runServer` из этого каталога не работают. Проверка — `./gradlew compileJava`, `./gradlew compileClientJava`, `./gradlew test`.
- Новый ключ локализации добавляется во **все пять** файлов: `ru_ru`, `en_us`, `uk_ua`, `de_de`, `zh_cn`.
- `PjmNetworking.VERSION` на момент старта этапа — `"85"`; этап поднимает до `"86"`.
- Цвета и примитивы — только из `PjmGuiUtils`.
- Осознанные упрощения с известным потолком помечаются комментарием `ponytail:`.
- Начисление XP не должно уменьшать накопленное: итог раунда клампится к нулю.

## File Structure

| Файл | Ответственность |
|---|---|
| `common/match/MatchRules.java` | **Modify.** + `scoreToXp`, `rankStepIndex` — вся арифметика этапа |
| `test/.../common/match/MatchRulesTest.java` | **Modify.** + тесты обеих функций |
| `Config.java` | **Modify.** + `match.scoreToXpMultiplier` |
| `common/match/MatchSavedData.java` | **Modify.** + `RoundStat` по UUID, NBT, очистка в `beginRound` |
| `common/match/MatchManager.java` | **Modify.** + `record*`-хелперы, конвертация и рассылка итогов в `finishRound` |
| `common/rank/RankService.java` | **Modify.** Гейт в `addXp`, новые `addXpDirect` и `addXpOffline` |
| `common/event/PjmServerEvents.java` | **Modify.** Одна строка — учёт убийства |
| `common/command/PjmCommands.java` | **Modify.** `/pjm rank addxp\|setxp` → прямой путь |
| `common/network/packet/MatchResultsPacket.java` | **Create.** S→C итоги, адресный |
| `common/network/PjmNetworking.java` | **Modify.** Регистрация пакета, `VERSION` `"85"` → `"86"` |
| `common/network/ClientPacketProxy.java` | **Modify.** + `matchResults` |
| `client/network/ClientPacketHandlersImpl.java` | **Modify.** + открытие экрана |
| `client/gui/screen/MatchResultsScreen.java` | **Create.** Три страницы, автолистание, пропуск |
| `client/gui/overlay/MatchHudOverlay.java` | **Modify.** Скрыть ленту в RESULTS — теперь есть чем заменить |
| `lang/*.json` (5 шт.) | **Modify.** Заголовки страниц и подписи |
| `docs/MATCH.md`, `CLAUDE.md` | **Modify.** |

Порядок задач: арифметика → состояние → гейт и хуки → конвертация и пакет → экран → документация.

---

### Task 1: Арифметика итогов (`MatchRules`, конфиг)

Обе функции чистые и покрываются тестами — это единственное, что в этом этапе проверяется без запуска игры.

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/match/MatchRules.java`
- Modify: `src/test/java/ru/liko/pjmbasemod/common/match/MatchRulesTest.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/Config.java`

**Interfaces:**
- Consumes: ничего.
- Produces:
  - `public static int MatchRules.scoreToXp(int score, double multiplier)`
  - `public static int MatchRules.rankStepIndex(int[] stepMinXp, int xp)`
  - `public static double Config.getMatchScoreToXpMultiplier()`

- [ ] **Step 1: Написать падающие тесты**

Добавь в `MatchRulesTest` перед закрывающей скобкой класса:

```java
    // ------------------------------------------------------- счёт раунда → XP

    @Test
    void scoreToXpKeepsValueAtUnitMultiplier() {
        assertEquals(137, MatchRules.scoreToXp(137, 1.0));
    }

    @Test
    void scoreToXpRoundsHalfUp() {
        assertEquals(69, MatchRules.scoreToXp(137, 0.5));
    }

    @Test
    void scoreToXpClampsNegativeToZero() {
        // Тимкиллы и штраф raid_loss могут увести счёт в минус: раунд имеет право
        // не дать ничего, но не имеет права съесть накопленное звание.
        assertEquals(0, MatchRules.scoreToXp(-500, 1.0));
    }

    @Test
    void scoreToXpZeroMultiplierDisablesConversion() {
        assertEquals(0, MatchRules.scoreToXp(1000, 0.0));
    }

    // ------------------------------------------------------- ступень звания

    @Test
    void rankStepIndexFindsLastReachedStep() {
        int[] steps = {0, 500, 1500, 4000};
        assertEquals(0, MatchRules.rankStepIndex(steps, 0));
        assertEquals(1, MatchRules.rankStepIndex(steps, 500));
        assertEquals(1, MatchRules.rankStepIndex(steps, 1499));
        assertEquals(3, MatchRules.rankStepIndex(steps, 999_999));
    }

    @Test
    void rankStepIndexHandlesEmptyAndBelowFirst() {
        assertEquals(-1, MatchRules.rankStepIndex(new int[0], 100));
        assertEquals(-1, MatchRules.rankStepIndex(null, 100));
        // Лестница может начинаться не с нуля — тогда ниже первого порога ступени нет.
        assertEquals(-1, MatchRules.rankStepIndex(new int[]{100, 200}, 50));
    }
```

- [ ] **Step 2: Запустить тесты и убедиться, что они падают**

Run: `./gradlew test --tests '*MatchRulesTest*'`
Expected: FAIL — `cannot find symbol: method scoreToXp(int,double)` и `rankStepIndex(int[],int)`.

- [ ] **Step 3: Реализовать функции**

Добавь в `MatchRules` перед закрывающей скобкой класса:

```java
    /**
     * Личный счёт раунда → XP. Отрицательный итог (тимкиллы, штраф {@code raid_loss})
     * клампится к нулю: раунд может не дать ничего, но не может съесть накопленное
     * звание — ранги персистентны и раунд их не трогает.
     */
    public static int scoreToXp(int score, double multiplier) {
        if (score <= 0 || multiplier <= 0.0) return 0;
        return (int) Math.round(score * multiplier);
    }

    /**
     * Индекс ступени звания для набранного XP — последняя ступень, чей порог не выше
     * {@code xp}. Пороги обязаны идти по возрастанию, именно так их отдаёт
     * {@code ranks.json} после нормализации.
     *
     * <p>Нужен анимации на экране итогов: полоса едет от старого XP к новому и обязана
     * менять иконку и название прямо в кадре, когда пересекает порог.</p>
     *
     * @return индекс ступени или {@code -1}, если лестница пуста либо {@code xp} ниже первого порога
     */
    public static int rankStepIndex(int[] stepMinXp, int xp) {
        if (stepMinXp == null || stepMinXp.length == 0) return -1;
        int found = -1;
        for (int i = 0; i < stepMinXp.length; i++) {
            if (stepMinXp[i] > xp) break;
            found = i;
        }
        return found;
    }
```

- [ ] **Step 4: Запустить тесты и убедиться, что они проходят**

Run: `./gradlew test --tests '*MatchRulesTest*'`
Expected: PASS.

- [ ] **Step 5: Добавить настройку множителя**

В `src/main/java/ru/liko/pjmbasemod/Config.java` в классе `Match` (рядом с `winnerXpBonus`) добавь поле:

```java
        /**
         * Множитель личного счёта раунда при конвертации в XP. При 1.0 суммарный XP за
         * раунд ровно такой же, как давала мгновенная модель — меняется только момент выдачи.
         */
        double scoreToXpMultiplier = 1.0;
```

В методе `Match.normalize()` рядом с клампом `winnerXpBonus` добавь:

```java
            scoreToXpMultiplier = scoreToXpMultiplier < 0.0
                    ? 0.0 : Math.min(scoreToXpMultiplier, 100.0);
```

Рядом с `getMatchWinnerXpBonus()` добавь геттер:

```java
    public static double  getMatchScoreToXpMultiplier()     { return data().match.scoreToXpMultiplier; }
```

- [ ] **Step 6: Собрать и прогнать тесты**

Run: `./gradlew compileJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Коммит**

```bash
git add -- src/main/java/ru/liko/pjmbasemod/common/match/MatchRules.java src/test/java/ru/liko/pjmbasemod/common/match/MatchRulesTest.java src/main/java/ru/liko/pjmbasemod/Config.java
git commit -m "feat(match): арифметика конвертации счёта в XP и ступеней звания"
```

---

### Task 2: Статистика раунда в `MatchSavedData`

Личный счёт и три счётчика хранятся по UUID, а не по игроку: итоговая таблица показывает и тех, кто вышел до конца раунда, а конвертация обязана достаться им тоже.

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/match/MatchSavedData.java`

**Interfaces:**
- Consumes: ничего.
- Produces:
  - `public static final class MatchSavedData.RoundStat` с полями `String name`, `String teamId`, `int score`, `int kills`, `int deaths`, `int captures`
  - `public void addScore(UUID playerId, String name, String teamId, int delta)`
  - `public void addKill(UUID playerId, String name, String teamId)`
  - `public void addDeath(UUID playerId, String name, String teamId)`
  - `public void addCapture(UUID playerId, String name, String teamId)`
  - `public Map<UUID, RoundStat> stats()`
  - `public void clearStats()`

- [ ] **Step 1: Добавить модель и поле**

В `MatchSavedData` после объявления `startingOwners` добавь поле:

```java
    private final Map<UUID, RoundStat> stats = new LinkedHashMap<>();
```

и перед методом `get(...)` — вложенный класс:

```java
    /**
     * Личный итог игрока за раунд. Мутабельный намеренно: значения накапливаются
     * десятками обращений за бой, и пересоздавать record на каждое убийство незачем.
     *
     * <p>{@code name} и {@code teamId} хранятся рядом со счётом, потому что итоговая
     * таблица показывает и офлайн-игроков: в фазе итогов ник вышедшего взять уже неоткуда.</p>
     */
    public static final class RoundStat {
        public String name = "";
        public String teamId = "";
        public int score;
        public int kills;
        public int deaths;
        public int captures;
    }
```

Добавь импорт `java.util.UUID` (проверь, нет ли уже).

- [ ] **Step 2: Читать и писать статистику в NBT**

В `load(...)` после блока `startingOwners` добавь:

```java
        CompoundTag stats = tag.getCompound("stats");
        for (String key : stats.getAllKeys()) {
            UUID playerId;
            try {
                playerId = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue; // мусорный ключ из чужой правки файла не должен ронять загрузку мира
            }
            CompoundTag entry = stats.getCompound(key);
            RoundStat stat = new RoundStat();
            stat.name = entry.getString("name");
            stat.teamId = entry.getString("team");
            stat.score = entry.getInt("score");
            stat.kills = entry.getInt("kills");
            stat.deaths = entry.getInt("deaths");
            stat.captures = entry.getInt("captures");
            data.stats.put(playerId, stat);
        }
```

В `save(...)` перед `return tag;` добавь:

```java
        CompoundTag statsTag = new CompoundTag();
        stats.forEach((playerId, stat) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("name", stat.name);
            entry.putString("team", stat.teamId);
            entry.putInt("score", stat.score);
            entry.putInt("kills", stat.kills);
            entry.putInt("deaths", stat.deaths);
            entry.putInt("captures", stat.captures);
            statsTag.put(playerId.toString(), entry);
        });
        tag.put("stats", statsTag);
```

- [ ] **Step 3: Добавить API накопления**

Вставь новую секцию перед `// ------------------------------------------------------------ новый раунд`:

```java
    // ------------------------------------------------------- статистика раунда

    /**
     * Запись игрока, создавая её при первом обращении. Ник и фракция перезаписываются
     * при каждом обновлении: игрок может сменить сторону в середине раунда, а таблица
     * должна показать ту, за которую он закончил.
     */
    private RoundStat stat(UUID playerId, String name, String teamId) {
        RoundStat stat = stats.computeIfAbsent(playerId, id -> new RoundStat());
        if (name != null && !name.isBlank()) stat.name = name;
        if (teamId != null && !teamId.isBlank()) stat.teamId = teamId;
        return stat;
    }

    public void addScore(UUID playerId, String name, String teamId, int delta) {
        if (playerId == null || delta == 0) return;
        stat(playerId, name, teamId).score += delta;
        setDirty();
    }

    public void addKill(UUID playerId, String name, String teamId) {
        if (playerId == null) return;
        stat(playerId, name, teamId).kills++;
        setDirty();
    }

    public void addDeath(UUID playerId, String name, String teamId) {
        if (playerId == null) return;
        stat(playerId, name, teamId).deaths++;
        setDirty();
    }

    public void addCapture(UUID playerId, String name, String teamId) {
        if (playerId == null) return;
        stat(playerId, name, teamId).captures++;
        setDirty();
    }

    /**
     * Снимок статистики. Сама карта неизменяема, но {@link RoundStat} мутабелен —
     * единственный потребитель, {@code MatchManager.awardAndAnnounceResults}, только читает.
     */
    public Map<UUID, RoundStat> stats() {
        return Map.copyOf(stats);
    }

    public void clearStats() {
        if (stats.isEmpty()) return;
        stats.clear();
        setDirty();
    }
```

- [ ] **Step 4: Чистить статистику на старте раунда**

В `beginRound(...)` добавь очистку рядом с очисткой тикетов:

```java
    /** Новый раунд: тикеты по стартовому пулу, выбывшие очищены, дренаж и статистика с нуля. */
    public void beginRound(long nowMs, Map<String, Integer> startTickets) {
        ticketsByTeam.clear();
        if (startTickets != null) ticketsByTeam.putAll(startTickets);
        eliminated.clear();
        stats.clear();
        lastDrainAtMs = nowMs;
        setDirty();
    }
```

- [ ] **Step 5: Собрать**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Коммит**

```bash
git add -- src/main/java/ru/liko/pjmbasemod/common/match/MatchSavedData.java
git commit -m "feat(match): личный счёт и статистика раунда в состоянии матча"
```

---

### Task 3: Гейт в `RankService` и четыре хука

Единственная точка, где XP превращается в счёт. Ни один из семи источников XP не правится — все они уже идут через `addXp`.

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/rank/RankService.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java:137`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java:1250`

**Interfaces:**
- Consumes: `MatchSavedData.addScore/addKill/addDeath/addCapture` (Task 2); `MatchManager.isBattle(MinecraftServer)` (существует, публичный).
- Produces:
  - `public static void MatchManager.recordScore(ServerPlayer player, int delta)`
  - `public static void MatchManager.onPlayerKill(@Nullable ServerPlayer killer, ServerPlayer victim)`
  - `public static void MatchManager.recordCapture(ServerPlayer player)`
  - `public static void RankService.addXpDirect(ServerPlayer player, int delta, String reason)`
  - `public static void RankService.addXpOffline(MinecraftServer server, UUID playerId, int delta, String reason)`

- [ ] **Step 1: Добавить хелперы записи в `MatchManager`**

Вставь новую секцию перед `// --------------------------------------------------------------- тикеты`:

```java
    // ------------------------------------------------- статистика раунда

    /**
     * Копить статистику имеет смысл только в бою: вне его действия идут прямо в XP,
     * а счёт раунда не существует.
     */
    private static boolean recording(@Nullable ServerPlayer player) {
        return player != null && player.getServer() != null
                && Config.isMatchEnabled() && isBattle(player.getServer());
    }

    private static String teamOf(ServerPlayer player) {
        String team = Teams.resolvePlayerTeamId(player);
        return team == null ? "" : team;
    }

    /** Личный счёт: вызывается из единственного гейта в {@code RankService.addXp}. */
    public static void recordScore(ServerPlayer player, int delta) {
        if (!recording(player) || delta == 0) return;
        MatchSavedData.get(player.getServer()).addScore(player.getUUID(),
                player.getGameProfile().getName(), teamOf(player), delta);
    }

    /**
     * Учёт убийства. Считается только убийство врага: тимкилл уже наказан отрицательным
     * счётом и раздувать им колонку убийств незачем. Живёт здесь, а не в
     * {@code RankService}, чтобы статистика не зависела от того, включены ли ранги.
     */
    public static void onPlayerKill(@Nullable ServerPlayer killer, ServerPlayer victim) {
        if (killer == null || victim == null || killer == victim || !recording(killer)) return;
        String killerTeam = teamOf(killer);
        String victimTeam = teamOf(victim);
        if (killerTeam.isEmpty() || victimTeam.isEmpty() || killerTeam.equals(victimTeam)) return;
        MatchSavedData.get(killer.getServer()).addKill(killer.getUUID(),
                killer.getGameProfile().getName(), killerTeam);
    }

    /**
     * Учёт захвата точки. ponytail: вызывается там же, где начисляется XP за захват,
     * поэтому при {@code ranks.json → sectorCaptureXp = 0} колонка захватов останется
     * нулевой. Апгрейд — собственный обход полигона в {@code CapturePointManager},
     * если счётчик понадобится независимо от наград.
     */
    public static void recordCapture(ServerPlayer player) {
        if (!recording(player)) return;
        MatchSavedData.get(player.getServer()).addCapture(player.getUUID(),
                player.getGameProfile().getName(), teamOf(player));
    }
```

Добавь импорт `javax.annotation.Nullable`, если его ещё нет.

- [ ] **Step 2: Учитывать смерть в уже существующем хуке**

`MatchManager.onPlayerDeath` уже вызывается из `PjmServerEvents.onLivingDeath` на каждую смерть игрока. Добавь в начало его тела, до списания тикета:

```java
        if (recording(victim)) {
            MatchSavedData.get(victim.getServer()).addDeath(victim.getUUID(),
                    victim.getGameProfile().getName(), teamOf(victim));
        }
```

- [ ] **Step 3: Разделить `addXp` на гейт и прямой путь**

В `RankService` замени метод `addXp` на пару:

```java
    /**
     * XP за действие. В фазе боя дельта уходит в личный счёт раунда, а не в звание:
     * XP выдаётся один раз, в фазе итогов ({@code MatchManager.finishRound}). Вне боя
     * и при выключенных матчах поведение прежнее — начисление сразу.
     *
     * <p>Гейт стоит здесь, потому что здесь сходятся все семь источников XP; ни один
     * вызывающий про матч не знает и знать не должен.</p>
     */
    public static void addXp(ServerPlayer player, int delta, String reason) {
        if (player == null || player.getServer() == null) return;
        RankConfig config = RankRegistry.get().config();
        if (!config.enabled() || delta == 0) return;

        delta = applyOrderZoneBonus(player, delta, reason);

        if (Config.isMatchEnabled() && MatchManager.isBattle(player.getServer())) {
            MatchManager.recordScore(player, delta);
            return;
        }
        addXpDirect(player, delta, reason);
    }

    /**
     * Прямой путь в XP мимо счёта раунда. Ровно два потребителя: админ-команды
     * {@code /pjm rank addxp|setxp} и конвертация счёта в фазе итогов — ни то, ни другое
     * не должно зависеть от фазы матча.
     *
     * <p>Множитель зоны приказа здесь <b>не</b> применяется: он часть веса действия и
     * уже учтён в {@link #addXp}, повторное умножение накладывало бы бонус на бонус.</p>
     */
    public static void addXpDirect(ServerPlayer player, int delta, String reason) {
        if (player == null || player.getServer() == null || delta == 0) return;
        RankConfig config = RankRegistry.get().config();
        if (!config.enabled()) return;

        RankSavedData data = RankSavedData.get(player.getServer());
        int oldXp = data.xp(player.getUUID());
        RankDefinition oldRank = RankRegistry.get().rankForXp(oldXp);
        int newXp = oldXp + delta;
        if (delta < 0 && !config.allowDemotion()) {
            newXp = Math.max(oldRank.minXp(), newXp);
        }
        setXpInternal(player, data, oldXp, Math.max(0, newXp), delta, reason, true);
    }

    /**
     * Начисление XP офлайн-игроку по UUID — нужно конвертации счёта: выход из игры
     * до конца раунда заработанного не сжигает. Пакетов и обновления TAB нет:
     * их некому получать, а {@code RankSavedData} работает по UUID и присутствия
     * игрока не требует.
     */
    public static void addXpOffline(MinecraftServer server, java.util.UUID playerId,
                                    int delta, String reason) {
        if (server == null || playerId == null || delta == 0) return;
        if (!RankRegistry.get().config().enabled()) return;
        RankSavedData data = RankSavedData.get(server);
        int oldXp = data.xp(playerId);
        data.setXp(playerId, Math.max(0, oldXp + delta));
        Pjmbasemod.LOGGER.debug("Rank XP (offline): {} {} -> {} ({}, delta={})",
                playerId, oldXp, Math.max(0, oldXp + delta), reason, delta);
    }
```

Добавь импорт `ru.liko.pjmbasemod.common.match.MatchManager`, если его нет.

- [ ] **Step 4: Подключить учёт убийства и захвата**

В `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java` сразу после строки `RankService.handlePlayerKill(killer, victim);` добавь:

```java
        ru.liko.pjmbasemod.common.match.MatchManager.onPlayerKill(killer, victim);
```

В `RankService.rewardCapturePoint` внутри цикла, сразу после `addXp(player, config.sectorCaptureXp(), "capture_point");`, добавь:

```java
            MatchManager.recordCapture(player);
```

- [ ] **Step 5: Увести админ-команды на прямой путь**

В `src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java:1250` замени

```java
        RankService.addXp(target, amount, "admin");
```

на

```java
        // Прямой путь: выдача админом не должна превращаться в счёт раунда и ждать его конца.
        RankService.addXpDirect(target, amount, "admin");
```

`/pjm rank setxp` уже идёт через `RankService.setXp`, который счёта не касается — его не трогаем.

- [ ] **Step 6: Собрать и прогнать тесты**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Коммит**

```bash
git add -- src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java src/main/java/ru/liko/pjmbasemod/common/rank/RankService.java src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java
git commit -m "feat(match): в бою действия копят личный счёт вместо мгновенного XP"
```

---

### Task 4: Конвертация счёта и пакет итогов

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/MatchResultsPacket.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/ClientPacketProxy.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java`

**Interfaces:**
- Consumes: `MatchRules.scoreToXp` (Task 1); `MatchSavedData.stats()` (Task 2); `RankService.addXpDirect/addXpOffline` (Task 3).
- Produces:
  - `MatchResultsPacket(String winnerTeamId, String winnerDisplayName, int winnerColor, List<TeamResult> teams, List<PlayerResult> players, int xpBefore, int xpEarned, List<RankStep> ladder, int durationSeconds)`
  - `TeamResult(String teamId, String displayName, int color, int tickets, int points, boolean eliminated)`
  - `PlayerResult(UUID uuid, String name, String teamId, int color, int score, int kills, int deaths, int captures)`
  - `RankStep(int minXp, String displayName, String icon, int accentColor)`
  - `ClientPacketProxy.matchResults(MatchResultsPacket payload)`

- [ ] **Step 1: Создать пакет**

Создай `src/main/java/ru/liko/pjmbasemod/common/network/packet/MatchResultsPacket.java`:

```java
package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * S→C: итоги раунда для экрана {@code MatchResultsScreen}. Адресный —
 * {@code xpBefore} и {@code xpEarned} персональны получателю.
 *
 * <p>{@code ladder} — лестница званий целиком. {@code RankSyncPacket} несёт лишь текущее
 * и следующее звание, а анимация обязана переваливать через порог со сменой иконки и
 * названия прямо в кадре; десяток записей дешевле любой альтернативы.</p>
 */
public record MatchResultsPacket(
        String winnerTeamId,
        String winnerDisplayName,
        int winnerColor,
        List<TeamResult> teams,
        List<PlayerResult> players,
        int xpBefore,
        int xpEarned,
        List<RankStep> ladder,
        int durationSeconds
) implements CustomPacketPayload {

    public record TeamResult(String teamId, String displayName, int color,
                             int tickets, int points, boolean eliminated) {}

    /**
     * Строка итоговой таблицы; {@code players} приходит отсортированным по счёту убыв.
     * Звание везётся строкой и путём иконки, а не XP: клиент не обязан знать чужой XP,
     * а лестница в пакете нужна только для анимации собственного прогресса.
     */
    public record PlayerResult(UUID uuid, String name, String teamId, int color,
                               int score, int kills, int deaths, int captures,
                               String rankName, String rankIcon) {}

    public record RankStep(int minXp, String displayName, String icon, int accentColor) {}

    public static final Type<MatchResultsPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "match_results"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MatchResultsPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, packet) -> {
                        buf.writeUtf(packet.winnerTeamId());
                        buf.writeUtf(packet.winnerDisplayName());
                        buf.writeVarInt(packet.winnerColor());
                        buf.writeVarInt(packet.teams().size());
                        for (TeamResult team : packet.teams()) {
                            buf.writeUtf(team.teamId());
                            buf.writeUtf(team.displayName());
                            buf.writeVarInt(team.color());
                            buf.writeVarInt(team.tickets());
                            buf.writeVarInt(team.points());
                            buf.writeBoolean(team.eliminated());
                        }
                        buf.writeVarInt(packet.players().size());
                        for (PlayerResult player : packet.players()) {
                            buf.writeUUID(player.uuid());
                            buf.writeUtf(player.name());
                            buf.writeUtf(player.teamId());
                            buf.writeVarInt(player.color());
                            buf.writeInt(player.score());
                            buf.writeVarInt(player.kills());
                            buf.writeVarInt(player.deaths());
                            buf.writeVarInt(player.captures());
                            buf.writeUtf(player.rankName());
                            buf.writeUtf(player.rankIcon());
                        }
                        buf.writeInt(packet.xpBefore());
                        buf.writeInt(packet.xpEarned());
                        buf.writeVarInt(packet.ladder().size());
                        for (RankStep step : packet.ladder()) {
                            buf.writeVarInt(step.minXp());
                            buf.writeUtf(step.displayName());
                            buf.writeUtf(step.icon());
                            buf.writeVarInt(step.accentColor());
                        }
                        buf.writeVarInt(packet.durationSeconds());
                    },
                    buf -> {
                        String winnerTeamId = buf.readUtf();
                        String winnerDisplayName = buf.readUtf();
                        int winnerColor = buf.readVarInt();

                        int teamCount = buf.readVarInt();
                        List<TeamResult> teams = new ArrayList<>(teamCount);
                        for (int i = 0; i < teamCount; i++) {
                            teams.add(new TeamResult(buf.readUtf(), buf.readUtf(), buf.readVarInt(),
                                    buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
                        }

                        int playerCount = buf.readVarInt();
                        List<PlayerResult> players = new ArrayList<>(playerCount);
                        for (int i = 0; i < playerCount; i++) {
                            players.add(new PlayerResult(buf.readUUID(), buf.readUtf(), buf.readUtf(),
                                    buf.readVarInt(), buf.readInt(), buf.readVarInt(),
                                    buf.readVarInt(), buf.readVarInt(),
                                    buf.readUtf(), buf.readUtf()));
                        }

                        int xpBefore = buf.readInt();
                        int xpEarned = buf.readInt();

                        int stepCount = buf.readVarInt();
                        List<RankStep> ladder = new ArrayList<>(stepCount);
                        for (int i = 0; i < stepCount; i++) {
                            ladder.add(new RankStep(buf.readVarInt(), buf.readUtf(),
                                    buf.readUtf(), buf.readVarInt()));
                        }

                        int durationSeconds = buf.readVarInt();
                        return new MatchResultsPacket(winnerTeamId, winnerDisplayName, winnerColor,
                                List.copyOf(teams), List.copyOf(players), xpBefore, xpEarned,
                                List.copyOf(ladder), durationSeconds);
                    }
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
```

- [ ] **Step 2: Зарегистрировать пакет и поднять версию**

В `PjmNetworking` рядом с регистрацией `MatchSyncPacket` добавь:

```java
        r.playToClient(MatchResultsPacket.TYPE, MatchResultsPacket.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> CLIENT.matchResults(payload)));
```

Скопируй форму вызова у соседнего `MatchSyncPacket` — если там используется другой хелпер, повтори его один в один. Добавь импорт `ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket`.

Замени `public static final String VERSION = "85";` на `"86"`.

- [ ] **Step 3: Добавить метод в прокси и реализацию**

В `ClientPacketProxy` рядом с `matchSync`:

```java
    default void matchResults(ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket payload) {}
```

В `ClientPacketHandlersImpl` рядом с `matchSync`:

```java
    @Override
    public void matchResults(ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket payload) {
        net.minecraft.client.Minecraft.getInstance().setScreen(
                new ru.liko.pjmbasemod.client.gui.screen.MatchResultsScreen(payload));
    }
```

Экран появится в Task 5 — на этом шаге клиент не соберётся; это ожидаемо, сборка проверяется в конце Task 5.

- [ ] **Step 4: Конвертация и рассылка в `MatchManager`**

Замени тело `finishRound` (блок начисления `winnerXpBonus` уходит целиком — его заменяет конвертация):

```java
    /** Финал раунда: объявление победителя, фаза RESULTS, конвертация счёта в XP и итоги. */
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

        awardAndAnnounceResults(server, data, winner);
    }

    /**
     * Личный счёт → XP, затем адресная рассылка итогов.
     *
     * <p>Порядок обязателен: {@code xpBefore} снимается до начислений, иначе полоса на
     * экране итогов стартовала бы уже с конечного значения и анимации не было бы.</p>
     */
    private static void awardAndAnnounceResults(MinecraftServer server, MatchSavedData data,
                                                @Nullable String winner) {
        double multiplier = Config.getMatchScoreToXpMultiplier();
        int winnerBonus = Config.getMatchWinnerXpBonus();
        Map<UUID, MatchSavedData.RoundStat> stats = data.stats();
        RankSavedData ranks = RankSavedData.get(server);

        // Получатели — все, кто набрал счёт (в том числе вышедшие), плюс все онлайн:
        // член победившей фракции без единого очка бонус всё равно заслужил.
        Set<UUID> recipients = new LinkedHashSet<>(stats.keySet());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            recipients.add(player.getUUID());
        }

        Map<UUID, Integer> xpBefore = new LinkedHashMap<>();
        Map<UUID, Integer> earned = new LinkedHashMap<>();
        for (UUID id : recipients) {
            MatchSavedData.RoundStat stat = stats.get(id);
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            String team = online != null ? teamOf(online) : (stat == null ? "" : stat.teamId);

            int gain = MatchRules.scoreToXp(stat == null ? 0 : stat.score, multiplier);
            if (winner != null && winner.equals(team)) gain += winnerBonus;

            xpBefore.put(id, ranks.xp(id));
            earned.put(id, gain);
        }

        for (Map.Entry<UUID, Integer> entry : earned.entrySet()) {
            int gain = entry.getValue();
            if (gain <= 0) continue;
            ServerPlayer online = server.getPlayerList().getPlayer(entry.getKey());
            if (online != null) {
                ru.liko.pjmbasemod.common.rank.RankService.addXpDirect(online, gain, "match_score");
            } else {
                ru.liko.pjmbasemod.common.rank.RankService.addXpOffline(
                        server, entry.getKey(), gain, "match_score");
            }
        }

        List<MatchResultsPacket.TeamResult> teams = new java.util.ArrayList<>();
        Map<String, Integer> points = pointsByTeam(server, data);
        for (Config.ConfiguredTeam team : Teams.all()) {
            teams.add(new MatchResultsPacket.TeamResult(
                    team.id(), Teams.displayName(server, team.id()), Teams.color(server, team.id()),
                    data.tickets(team.id()), points.getOrDefault(team.id(), 0),
                    data.isEliminated(team.id())));
        }

        List<MatchResultsPacket.PlayerResult> rows = new java.util.ArrayList<>();
        for (UUID id : recipients) {
            MatchSavedData.RoundStat stat = stats.get(id);
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            String name = online != null ? online.getGameProfile().getName()
                    : (stat == null ? "" : stat.name);
            if (name.isBlank()) continue; // ник неизвестен — строку рисовать нечем
            String team = online != null ? teamOf(online) : (stat == null ? "" : stat.teamId);
            // Звание берётся уже ПОСЛЕ начисления: таблица показывает итоговое,
            // а не то, с которым игрок входил в раунд.
            ru.liko.pjmbasemod.common.rank.RankDefinition rank =
                    ru.liko.pjmbasemod.common.rank.RankRegistry.get().rankForXp(ranks.xp(id));
            rows.add(new MatchResultsPacket.PlayerResult(id, name, team,
                    Teams.color(server, team),
                    stat == null ? 0 : stat.score,
                    stat == null ? 0 : stat.kills,
                    stat == null ? 0 : stat.deaths,
                    stat == null ? 0 : stat.captures,
                    rank.displayName(), rank.icon()));
        }
        rows.sort(java.util.Comparator
                .comparingInt(MatchResultsPacket.PlayerResult::score).reversed()
                .thenComparing(MatchResultsPacket.PlayerResult::name));

        List<MatchResultsPacket.RankStep> ladder = new java.util.ArrayList<>();
        for (ru.liko.pjmbasemod.common.rank.RankDefinition rank
                : ru.liko.pjmbasemod.common.rank.RankRegistry.get().config().ranks()) {
            ladder.add(new MatchResultsPacket.RankStep(
                    rank.minXp(), rank.displayName(), rank.icon(), rank.accentColorRgb()));
        }

        int duration = Config.getMatchResultsSeconds();
        String winnerId = winner == null ? "" : winner;
        String winnerName = winner == null ? "" : Teams.displayName(server, winner);
        int winnerColor = winner == null ? 0 : Teams.color(server, winner);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            ru.liko.pjmbasemod.common.network.PjmNetworking.sendToPlayer(player,
                    new MatchResultsPacket(winnerId, winnerName, winnerColor,
                            List.copyOf(teams), List.copyOf(rows),
                            xpBefore.getOrDefault(id, 0), earned.getOrDefault(id, 0),
                            List.copyOf(ladder), duration));
        }
    }
```

Добавь недостающие импорты в `MatchManager`: `java.util.LinkedHashSet`, `java.util.Set`, `java.util.UUID`, `ru.liko.pjmbasemod.common.rank.RankSavedData`, `ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket`, `javax.annotation.Nullable`.

- [ ] **Step 5: Собрать common**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL. `compileClientJava` пока падает — экрана нет, он в Task 5.

- [ ] **Step 6: Коммит**

```bash
git add -- src/main/java/ru/liko/pjmbasemod/common/network/packet/MatchResultsPacket.java src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java src/main/java/ru/liko/pjmbasemod/common/network/ClientPacketProxy.java src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java
git commit -m "feat(match): конвертация счёта в XP и пакет итогов раунда"
```

---

### Task 5: Экран итогов — каркас и страница «ВАШ ПРОГРЕСС»

**Files:**
- Create: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/MatchResultsScreen.java`

**Interfaces:**
- Consumes: `MatchResultsPacket` со всеми вложенными записями (Task 4); `MatchRules.rankStepIndex(int[], int)` (Task 1); `ClientMatchState.phase()`; `PjmGuiUtils`.
- Produces: `public MatchResultsScreen(MatchResultsPacket results)` — конструктор, который вызывает `ClientPacketHandlersImpl`.

- [ ] **Step 1: Создать экран с каркасом и первой страницей**

Создай `src/client/java/ru/liko/pjmbasemod/client/gui/screen/MatchResultsScreen.java`:

```java
package ru.liko.pjmbasemod.client.gui.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.overlay.RankHudOverlay;
import ru.liko.pjmbasemod.client.match.ClientMatchState;
import ru.liko.pjmbasemod.common.match.MatchRules;
import ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket;

import java.util.Locale;

/**
 * Итоги раунда: три страницы с автолистанием — ВАШ ПРОГРЕСС (анимация прибавления XP
 * к званию), ЛУЧШИЕ ИГРОКИ (карточки топ-3) и ИТОГИ МАТЧА (полная таблица).
 *
 * <p>Экран блокирующий, но не ставит игру на паузу ({@link #isPauseScreen} → {@code false}):
 * сервер продолжает тикать, фаза итогов идёт своим чередом. Закрывается по последней
 * странице, по Esc и при выходе фазы из RESULTS — раунд может закончить админ командой.</p>
 */
public class MatchResultsScreen extends PjmBaseScreen {

    private static final int GUI_W = 420;
    private static final int GUI_H = 240;
    private static final int PAGES = 3;

    /** Минимум на страницу: при коротком {@code match.resultsSeconds} листать быстрее бессмысленно. */
    private static final long MIN_PAGE_MS = 3_000L;
    private static final long XP_DELAY_MS = 500L;
    private static final long XP_RUN_MS = 2_500L;

    private final MatchResultsPacket results;
    private final long openedAtMs = System.currentTimeMillis();
    private final int[] ladderMinXp;

    private int page;
    private long pageStartedAtMs = openedAtMs;

    public MatchResultsScreen(MatchResultsPacket results) {
        super(Component.translatable("gui.pjmbasemod.match.results.title"), GUI_W, GUI_H);
        this.results = results;
        this.ladderMinXp = new int[results.ladder().size()];
        for (int i = 0; i < ladderMinXp.length; i++) {
            ladderMinXp[i] = results.ladder().get(i).minXp();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private long pageDurationMs() {
        return Math.max(MIN_PAGE_MS, results.durationSeconds() * 1000L / PAGES);
    }

    @Override
    public void tick() {
        // Раунд мог кончиться досрочно (/pjm match start поверх итогов) — экран не должен висеть.
        if (!"RESULTS".equals(ClientMatchState.phase())) {
            onClose();
            return;
        }
        if (System.currentTimeMillis() - pageStartedAtMs < pageDurationMs()) return;
        advance();
    }

    private void advance() {
        if (page >= PAGES - 1) {
            onClose();
            return;
        }
        page++;
        pageStartedAtMs = System.currentTimeMillis();
    }

    @Override
    protected void renderScaled(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        String title = switch (page) {
            case 0 -> Component.translatable("gui.pjmbasemod.match.results.progress").getString();
            case 1 -> Component.translatable("gui.pjmbasemod.match.results.top").getString();
            default -> Component.translatable("gui.pjmbasemod.match.results.summary").getString();
        };
        String header = title.toUpperCase(Locale.ROOT);
        int titleX = (GUI_W - font.width(header)) / 2;
        PjmGuiUtils.drawOutlinedString(g, font, header, titleX, 10, PjmGuiUtils.TEXT_PRIMARY);
        PjmGuiUtils.drawAccentLine(g, 40, 24, GUI_W - 80);

        // Отсчёт до конца фазы слева вверху и «Пропустить» справа внизу — одинаковы на всех страницах.
        String left = formatTime(ClientMatchState.secondsRemaining());
        g.drawString(font, left, 10, 10, PjmGuiUtils.TEXT_GOLD, false);
        String skip = Component.translatable("gui.pjmbasemod.match.results.skip").getString();
        g.drawString(font, skip, GUI_W - 10 - font.width(skip), GUI_H - 16,
                PjmGuiUtils.TEXT_MUTED, false);

        switch (page) {
            case 0 -> renderProgress(g);
            case 1 -> renderTopPlayers(g, mouseX, mouseY);
            default -> renderSummary(g);
        }
    }

    // ------------------------------------------------------ страница 1: прогресс

    /**
     * Полоса едет от {@code xpBefore} к {@code xpBefore + xpEarned}. Звание ищется по
     * лестнице на каждом кадре — поэтому переход через порог сам меняет иконку, название
     * и акцент, а полоса начинает следующий отрезок с нуля.
     */
    private void renderProgress(GuiGraphics g) {
        long elapsed = System.currentTimeMillis() - pageStartedAtMs - XP_DELAY_MS;
        float t = results.xpEarned() <= 0 ? 1f
                : Mth.clamp(elapsed / (float) XP_RUN_MS, 0f, 1f);
        float eased = 1f - (1f - t) * (1f - t) * (1f - t);
        int shownXp = results.xpBefore() + Math.round(results.xpEarned() * eased);
        int shownGain = Math.round(results.xpEarned() * eased);

        int index = MatchRules.rankStepIndex(ladderMinXp, shownXp);
        MatchResultsPacket.RankStep step = index < 0 ? null : results.ladder().get(index);
        MatchResultsPacket.RankStep next = index >= 0 && index + 1 < results.ladder().size()
                ? results.ladder().get(index + 1) : null;

        int panelX = 40;
        int panelY = 80;
        int panelW = GUI_W - 80;
        int panelH = 52;
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, PjmGuiUtils.SCREEN_HEADER);
        PjmGuiUtils.drawBorder(g, panelX, panelY, panelW, panelH, PjmGuiUtils.SCREEN_BORDER);

        int accent = step == null ? PjmGuiUtils.ACCENT : 0xFF000000 | (step.accentColor() & 0xFFFFFF);
        if (step != null) {
            ResourceLocation icon = RankHudOverlay.icon(step.icon());
            PjmGuiUtils.drawSmoothIcon(g, icon, panelX + 10, panelY + 14, 24, 24);
        }

        String rankName = (step == null ? "" : step.displayName()).toUpperCase(Locale.ROOT);
        PjmGuiUtils.drawOutlinedString(g, font, rankName,
                panelX + 44 + (panelW - 54 - font.width(rankName)) / 2, panelY + 12, accent);

        int barX = panelX + 44;
        int barY = panelY + 28;
        int barW = panelW - 54;
        int barH = 8;
        g.fill(barX, barY, barX + barW, barY + barH, 0xC0121212);
        PjmGuiUtils.drawBorder(g, barX, barY, barW, barH, 0x66000000);

        // Доля внутри текущей ступени; у последней ступени полоса остаётся полной.
        float ratio = 1f;
        if (step != null && next != null && next.minXp() > step.minXp()) {
            ratio = Mth.clamp((shownXp - step.minXp()) / (float) (next.minXp() - step.minXp()), 0f, 1f);
        }
        g.fill(barX, barY, barX + Math.round(barW * ratio), barY + barH, accent);

        int textX = barX;
        int textY = panelY + panelH + 6;
        drawStat(g, textX, textY, shownXp, "gui.pjmbasemod.match.results.xp_current", PjmGuiUtils.TEXT_GOLD);
        drawStat(g, textX + 120, textY, shownGain, "gui.pjmbasemod.match.results.xp_earned", 0xFF6ED86A);
        int remaining = next == null ? 0 : Math.max(0, next.minXp() - shownXp);
        drawStat(g, textX + 240, textY, remaining, "gui.pjmbasemod.match.results.xp_remaining",
                PjmGuiUtils.TEXT_MUTED);
    }

    private void drawStat(GuiGraphics g, int x, int y, int value, String labelKey, int color) {
        String number = value + " EXP";
        PjmGuiUtils.drawOutlinedString(g, font, number, x, y, color);
        String label = Component.translatable(labelKey).getString().toUpperCase(Locale.ROOT);
        g.drawString(font, label, x, y + 10, PjmGuiUtils.TEXT_LABEL, false);
    }

    // ------------------------------------------------ страницы 2 и 3 (Task 6)

    private void renderTopPlayers(GuiGraphics g, int mouseX, int mouseY) {
    }

    private void renderSummary(GuiGraphics g) {
    }

    // ------------------------------------------------------------------ ввод

    @Override
    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        if (button == 0 && mouseY >= GUI_H - 20 && mouseX >= GUI_W - 80) {
            advance();
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 257 || keyCode == 32) { // Enter, Space — пролистать
            advance();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static String formatTime(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
```

Пустые `renderTopPlayers` и `renderSummary` заполняются в Task 6 — это единственная задача плана, где метод остаётся заглушкой между коммитами, и она следующая.

- [ ] **Step 2: Проверить, что `RankHudOverlay.icon` публичен**

Run: `grep -n "public static ResourceLocation icon" src/client/java/ru/liko/pjmbasemod/client/gui/overlay/RankHudOverlay.java`
Expected: строка найдена. Если метод не публичный — сделай публичным, он резолвит путь иконки звания с фоллбэком и дублировать его незачем.

- [ ] **Step 3: Собрать**

Run: `./gradlew compileJava compileClientJava`
Expected: BUILD SUCCESSFUL (ключи локализации ещё не добавлены — на компиляцию это не влияет).

- [ ] **Step 4: Коммит**

```bash
git add -- src/client/java/ru/liko/pjmbasemod/client/gui/screen/MatchResultsScreen.java src/client/java/ru/liko/pjmbasemod/client/gui/overlay/RankHudOverlay.java
git commit -m "feat(match): экран итогов раунда и страница личного прогресса"
```

---

### Task 6: Страницы «ЛУЧШИЕ ИГРОКИ» и «ИТОГИ МАТЧА»

**Files:**
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/MatchResultsScreen.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/overlay/MatchHudOverlay.java`

**Interfaces:**
- Consumes: `MatchResultsPacket.PlayerResult` (Task 4).
- Produces: ничего наружу.

- [ ] **Step 1: Заполнить страницу топ-3**

Замени пустой `renderTopPlayers` на:

```java
    /**
     * Три карточки по центру. Модель строится из {@link RemotePlayer} по профилю, а не
     * берётся из мира: в фазе итогов игроки разбросаны по измерениям и у клиента чаще
     * всего не загружены, а карточки обязаны выглядеть одинаково независимо от этого.
     * Снаряжения на модели нет — данных о нём в пакете нет и слать их ради декорации не будем.
     */
    private void renderTopPlayers(GuiGraphics g, int mouseX, int mouseY) {
        int count = Math.min(3, results.players().size());
        if (count == 0) {
            String empty = Component.translatable("gui.pjmbasemod.match.results.no_players").getString();
            g.drawString(font, empty, (GUI_W - font.width(empty)) / 2, GUI_H / 2,
                    PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        int cardW = 96;
        int cardH = 150;
        int gap = 12;
        int totalW = count * cardW + (count - 1) * gap;
        int startX = (GUI_W - totalW) / 2;
        int y = 44;

        for (int i = 0; i < count; i++) {
            MatchResultsPacket.PlayerResult row = results.players().get(i);
            int x = startX + i * (cardW + gap);
            int color = 0xFF000000 | (row.color() & 0xFFFFFF);

            g.fill(x, y, x + cardW, y + cardH, PjmGuiUtils.SCREEN_ROW);
            PjmGuiUtils.drawBorder(g, x, y, cardW, cardH, i == 0 ? PjmGuiUtils.ACCENT : PjmGuiUtils.SCREEN_BORDER);

            drawPlayerModel(g, x, y + 6, cardW, cardH - 46, row);

            String name = PjmGuiUtils.ellipsize(font, row.name().toUpperCase(Locale.ROOT), cardW - 8);
            PjmGuiUtils.drawOutlinedString(g, font, name,
                    x + (cardW - font.width(name)) / 2, y + cardH - 40, color);

            String rank = PjmGuiUtils.ellipsize(font, row.rankName(), cardW - 8);
            g.drawString(font, rank, x + (cardW - font.width(rank)) / 2, y + cardH - 29,
                    PjmGuiUtils.TEXT_MUTED, false);

            // Иконка звания слева, счёт справа — как жетоны под именем на карточке.
            PjmGuiUtils.drawSmoothIcon(g, RankHudOverlay.icon(row.rankIcon()),
                    x + cardW / 2 - 26, y + cardH - 18, 16, 16);
            String score = String.valueOf(row.score());
            PjmGuiUtils.drawOutlinedString(g, font, score,
                    x + cardW / 2 + 6, y + cardH - 14, PjmGuiUtils.TEXT_GOLD);

            if (i == 0) {
                g.fill(x - 4, y - 4, x + 12, y + 12, PjmGuiUtils.ACCENT);
                PjmGuiUtils.drawOutlinedString(g, font, "1", x + 2, y, 0xFF000000);
            }
        }
    }

    /**
     * Кэш моделей на время жизни экрана: карточек три, пересоздавать сущность каждый
     * кадр незачем. В мир они не добавляются — только рисуются.
     */
    private final java.util.Map<java.util.UUID, net.minecraft.client.player.RemotePlayer> models =
            new java.util.HashMap<>();

    private void drawPlayerModel(GuiGraphics g, int x, int y, int w, int h,
                                 MatchResultsPacket.PlayerResult row) {
        if (minecraft == null || minecraft.level == null) return;
        net.minecraft.client.player.RemotePlayer model = models.get(row.uuid());
        if (model == null) {
            try {
                model = new net.minecraft.client.player.RemotePlayer(minecraft.level,
                        new com.mojang.authlib.GameProfile(row.uuid(), row.name()));
                models.put(row.uuid(), model);
            } catch (RuntimeException | LinkageError e) {
                ru.liko.pjmbasemod.Pjmbasemod.LOGGER.warn(
                        "Итоги матча: не удалось построить модель игрока {}", row.name(), e);
                return;
            }
        }

        float yaw = 180f;
        model.yBodyRot = yaw;
        model.setYRot(yaw);
        model.setXRot(0f);
        model.yHeadRot = yaw;
        model.yHeadRotO = yaw;
        float scale = (h - 10f) / 1.8f / model.getScale();
        g.enableScissor(x, y, x + w, y + h);
        try {
            net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventory(
                    g, x + w / 2f, y + h / 2f, scale,
                    new org.joml.Vector3f(0f, model.getBbHeight() / 2f, 0f),
                    new org.joml.Quaternionf().rotateZ((float) Math.PI),
                    new org.joml.Quaternionf(), model);
        } catch (RuntimeException | LinkageError e) {
            ru.liko.pjmbasemod.Pjmbasemod.LOGGER.warn(
                    "Итоги матча: не удалось нарисовать модель игрока {}", row.name(), e);
        } finally {
            g.disableScissor();
        }
    }
```

- [ ] **Step 2: Заполнить страницу полной таблицы**

Замени пустой `renderSummary` на:

```java
    /** Победитель, счёт по фракциям и таблица игроков; своя строка подсвечена. */
    private void renderSummary(GuiGraphics g) {
        String winner = results.winnerTeamId().isEmpty()
                ? Component.translatable("gui.pjmbasemod.match.results.no_winner").getString()
                : Component.translatable("gui.pjmbasemod.match.results.winner",
                        results.winnerDisplayName()).getString();
        int winnerColor = results.winnerTeamId().isEmpty()
                ? PjmGuiUtils.TEXT_MUTED : 0xFF000000 | (results.winnerColor() & 0xFFFFFF);
        PjmGuiUtils.drawOutlinedString(g, font, winner,
                (GUI_W - font.width(winner)) / 2, 32, winnerColor);

        int y = 48;
        for (MatchResultsPacket.TeamResult team : results.teams()) {
            String line = team.displayName() + " — " + team.tickets() + " / " + team.points();
            int color = team.eliminated() ? PjmGuiUtils.TEXT_MUTED
                    : 0xFF000000 | (team.color() & 0xFFFFFF);
            g.drawString(font, line, 40, y, color, false);
            y += 10;
        }

        y += 6;
        g.drawString(font, "#", 40, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, Component.translatable("gui.pjmbasemod.match.results.col_player").getString(),
                70, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, Component.translatable("gui.pjmbasemod.match.results.col_score").getString(),
                240, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, Component.translatable("gui.pjmbasemod.match.results.col_kd").getString(),
                300, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, Component.translatable("gui.pjmbasemod.match.results.col_captures").getString(),
                350, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;

        java.util.UUID self = minecraft == null || minecraft.player == null
                ? null : minecraft.player.getUUID();
        int maxRows = (GUI_H - 20 - y) / 11;
        int shown = Math.min(maxRows, results.players().size());
        for (int i = 0; i < shown; i++) {
            MatchResultsPacket.PlayerResult row = results.players().get(i);
            boolean isSelf = self != null && self.equals(row.uuid());
            if (isSelf) g.fill(36, y - 1, GUI_W - 36, y + 9, PjmGuiUtils.SCREEN_SELECT);
            int color = 0xFF000000 | (row.color() & 0xFFFFFF);
            g.drawString(font, String.valueOf(i + 1), 40, y, PjmGuiUtils.TEXT_MUTED, false);
            PjmGuiUtils.drawSmoothIcon(g, RankHudOverlay.icon(row.rankIcon()), 56, y - 1, 9, 9);
            g.drawString(font, PjmGuiUtils.ellipsize(font, row.name(), 160), 70, y, color, false);
            g.drawString(font, String.valueOf(row.score()), 240, y, PjmGuiUtils.TEXT_GOLD, false);
            g.drawString(font, row.kills() + "/" + row.deaths(), 300, y, PjmGuiUtils.TEXT_DIM, false);
            g.drawString(font, String.valueOf(row.captures()), 350, y, PjmGuiUtils.TEXT_DIM, false);
            y += 11;
        }
        // Обрезание вниз — осознанное: скролл на экране с автолистанием только мешает.
        if (results.players().size() > shown) {
            String more = Component.translatable("gui.pjmbasemod.match.results.more",
                    results.players().size() - shown).getString();
            g.drawString(font, more, 58, y, PjmGuiUtils.TEXT_MUTED, false);
        }
    }
```

- [ ] **Step 3: Скрыть ленту HUD в фазе итогов**

Теперь ленту есть чем заменить. В `MatchHudOverlay.render` замени блок

```java
        // В фазе RESULTS лента остаётся на экране: заменить её должен экран итогов
        // (этап B), а пока его нет, скрытие давало бы пустой HUD на последние
        // resultsSeconds раунда — хуже, чем показать финальный счёт.
        String phase = ClientMatchState.phase();
```

на

```java
        // В фазе итогов ленту заменяет MatchResultsScreen — рисовать обе разом незачем.
        String phase = ClientMatchState.phase();
        if ("RESULTS".equals(phase)) return;
```

и верни в javadoc класса абзац:

```java
 * <p>Лента не рисуется в фазе RESULTS — там её место занимает экран итогов.</p>
```

- [ ] **Step 4: Собрать**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Коммит**

```bash
git add -- src/client/java/ru/liko/pjmbasemod/client/gui/screen/MatchResultsScreen.java src/client/java/ru/liko/pjmbasemod/client/gui/overlay/MatchHudOverlay.java
git commit -m "feat(match): страницы лучших игроков и итоговой таблицы"
```

---

### Task 7: Локализация и документация

**Files:**
- Modify: `src/client/resources/assets/pjmbasemod/lang/ru_ru.json`, `en_us.json`, `uk_ua.json`, `de_de.json`, `zh_cn.json`
- Modify: `docs/MATCH.md`, `CLAUDE.md`

**Interfaces:**
- Consumes: ключи, использованные в `MatchResultsScreen`.
- Produces: ничего.

- [ ] **Step 1: Добавить ключи в русский файл**

В `ru_ru.json` рядом с существующими `gui.pjmbasemod.match.*` добавь:

```json
  "gui.pjmbasemod.match.results.title": "Итоги раунда",
  "gui.pjmbasemod.match.results.progress": "Ваш прогресс",
  "gui.pjmbasemod.match.results.top": "Лучшие игроки",
  "gui.pjmbasemod.match.results.summary": "Итоги матча",
  "gui.pjmbasemod.match.results.skip": "Пропустить >>",
  "gui.pjmbasemod.match.results.xp_current": "Текущий",
  "gui.pjmbasemod.match.results.xp_earned": "Получено",
  "gui.pjmbasemod.match.results.xp_remaining": "До следующего",
  "gui.pjmbasemod.match.results.winner": "Победа: %s",
  "gui.pjmbasemod.match.results.no_winner": "Раунд без победителя",
  "gui.pjmbasemod.match.results.no_players": "Никто не набрал очков",
  "gui.pjmbasemod.match.results.col_player": "Игрок",
  "gui.pjmbasemod.match.results.col_score": "Счёт",
  "gui.pjmbasemod.match.results.col_kd": "У/С",
  "gui.pjmbasemod.match.results.col_captures": "Захваты",
  "gui.pjmbasemod.match.results.more": "… и ещё %s"
```

- [ ] **Step 2: Перевести те же ключи в остальные четыре файла**

Английский:

```json
  "gui.pjmbasemod.match.results.title": "Round Results",
  "gui.pjmbasemod.match.results.progress": "Your Progress",
  "gui.pjmbasemod.match.results.top": "Top Players",
  "gui.pjmbasemod.match.results.summary": "Match Summary",
  "gui.pjmbasemod.match.results.skip": "Skip >>",
  "gui.pjmbasemod.match.results.xp_current": "Current",
  "gui.pjmbasemod.match.results.xp_earned": "Earned",
  "gui.pjmbasemod.match.results.xp_remaining": "Remaining",
  "gui.pjmbasemod.match.results.winner": "Victory: %s",
  "gui.pjmbasemod.match.results.no_winner": "No winner this round",
  "gui.pjmbasemod.match.results.no_players": "No one scored",
  "gui.pjmbasemod.match.results.col_player": "Player",
  "gui.pjmbasemod.match.results.col_score": "Score",
  "gui.pjmbasemod.match.results.col_kd": "K/D",
  "gui.pjmbasemod.match.results.col_captures": "Captures",
  "gui.pjmbasemod.match.results.more": "… and %s more"
```

Для `uk_ua`, `de_de` и `zh_cn` переведи те же шестнадцать строк, сохраняя `%s` на месте.

- [ ] **Step 3: Проверить паритет пяти файлов**

Run:
```bash
python3 - <<'PY'
import json
base = set(json.load(open('src/client/resources/assets/pjmbasemod/lang/ru_ru.json')))
print('ru_ru:', len(base))
for f in ('en_us','uk_ua','de_de','zh_cn'):
    other = set(json.load(open(f'src/client/resources/assets/pjmbasemod/lang/{f}.json')))
    print(f, len(other))
    if base - other: print('   нет ключей:', sorted(base - other))
    if other - base: print('   лишние ключи:', sorted(other - base))
PY
```
Expected: пять одинаковых чисел, расхождений нет.

- [ ] **Step 4: Обновить `docs/MATCH.md`**

Замени раздел про начисление XP (если он есть) и добавь перед разделом «Команды»:

```markdown
## Личный счёт раунда

Во время боя действия не начисляют XP напрямую — они копят **личный счёт раунда**
(`MatchSavedData.RoundStat`). Гейт стоит в единственном месте, `RankService.addXp`, поэтому
все семь источников XP (убийство, техника, захват, спавн на рации, подъём из нока, приказ,
ивенты) работают без правок. Вне фазы боя и при `match.enabled = false` XP начисляется сразу,
как раньше.

Помимо счёта копятся убийства (только врагов), смерти и захваты точек.

В фазе итогов счёт конвертируется: `XP = round(max(0, счёт) × match.scoreToXpMultiplier)`,
победителям добавляется `match.winnerXpBonus`. Отрицательный итог клампится к нулю — раунд
может не дать ничего, но не может съесть накопленное звание. Конвертация идёт по UUID,
поэтому достаётся и тем, кто вышел до конца раунда.

Прямой путь в XP мимо счёта — `RankService.addXpDirect`; им пользуются только
`/pjm rank addxp` и сама конвертация.

## Экран итогов

В фазе итогов открывается `MatchResultsScreen` — три страницы с автолистанием
(`match.resultsSeconds` делится поровну, минимум 3 с на страницу), кнопка «Пропустить»,
Enter и Пробел листают вручную, Esc закрывает:

| Страница | Содержимое |
|---|---|
| Ваш прогресс | иконка и название звания, полоса XP с анимацией прибавления; при переходе порога иконка и название меняются в кадре. Цифры: текущий / получено / до следующего |
| Лучшие игроки | топ-3 по счёту: модель игрока, ник, счёт, У/С |
| Итоги матча | победитель, тикеты и точки по фракциям, таблица игроков (ник, счёт, У/С, захваты); своя строка подсвечена |

Лента боевого HUD в этой фазе не рисуется — её заменяет экран.

Модели на карточках строятся из профиля (`RemotePlayer`), а не берутся из мира: в фазе итогов
игроки разбросаны по измерениям и у клиента чаще всего не загружены. Снаряжения на модели нет.
```

В таблицу настроек добавь строку:

```markdown
| `scoreToXpMultiplier` | `1.0` | множитель личного счёта при конвертации в XP; `1.0` — суммарный XP за раунд как в мгновенной модели |
```

- [ ] **Step 5: Обновить `CLAUDE.md`**

Поставь `VERSION` в `86`. В секции `### match` допиши:

```
Личный счёт раунда: в фазе BATTLE `RankService.addXp` кладёт дельту в `MatchSavedData.RoundStat`
(счёт + убийства/смерти/захваты) вместо XP; в фазе RESULTS `MatchManager.finishRound`
конвертирует счёт (`MatchRules.scoreToXp`, множитель `match.scoreToXpMultiplier`), добавляет
`match.winnerXpBonus` победителям и шлёт адресный `MatchResultsPacket` → `MatchResultsScreen`
(три страницы: прогресс с анимацией XP, топ-3, итоговая таблица). Прямой путь мимо счёта —
`RankService.addXpDirect` (админ-команды и сама конвертация), для офлайн-игроков —
`addXpOffline`.
```

В секции `### rank` в таблице «За что дают XP» замени вводную на: источники в фазе боя копят
личный счёт раунда, XP по ним выдаётся один раз в фазе итогов; строку `match_win` дополни
строкой `match_score` (`config.json` → `match.scoreToXpMultiplier`).

- [ ] **Step 6: Финальная проверка**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Коммит**

```bash
git add -- src/client/resources/assets/pjmbasemod/lang/ docs/MATCH.md CLAUDE.md
git commit -m "docs(match): личный счёт раунда и экран итогов"
```

---

## Проверка после всех задач

```bash
./gradlew compileJava
./gradlew compileClientJava
./gradlew test
```

Внутриигровая проверка пользователем из пути без `!`:

1. `/pjm match on`, `/pjm match start`, убить кого-нибудь — XP-попап **не** появляется, звание не растёт.
2. `/pjm match end` — открывается экран итогов, полоса XP едет от старого значения к новому.
3. Набрать счёт, перекрывающий порог звания, — на первой странице иконка и название меняются прямо в анимации.
4. Проверить, что «Пропустить», Enter и Пробел листают, Esc закрывает, а по истечении `match.resultsSeconds` экран закрывается сам.
5. Выйти в середине раунда и зайти после его конца — `/pjm rank` показывает, что XP за раунд начислен.
6. `ranks.json → enabled = false` — счёт не копится, экран итогов открывается с нулями и не падает.
