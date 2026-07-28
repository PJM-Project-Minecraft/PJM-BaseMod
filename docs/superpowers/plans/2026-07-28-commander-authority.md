# Власть командира: план реализации

> **Для агентов:** ОБЯЗАТЕЛЬНЫЙ СУБ-СКИЛЛ: используй superpowers:subagent-driven-development
> (рекомендуется) или superpowers:executing-plans, чтобы выполнять план задача за задачей.
> Шаги размечены чекбоксами (`- [ ]`).

**Цель:** дать командиру фракции три реальных рычага — множитель XP в зоне приказа, одобрение
дорогого снабжения, гауптвахта до 15 минут.

**Архитектура:** новых подсистем нет. Заявки и талоны живут в памяти (`SupplyApprovalManager`),
гауптвахта — в `SavedData` (`BrigSavedData` + `BrigService`). Всё вешается на уже работающие
хуки: `RankService.addXp`, `GarageManager.garageActionDenied`, `WarehouseManager.handleWithdraw`,
`PjmServerEvents.onPlayerTick/onLogin/onServerTick`, `PlayerEvent.PlayerRespawnEvent`.

**Стек:** Minecraft 1.21.1, NeoForge 21.1.172, Java 21, Gson, ванильный `SavedData`.

Спека: [`docs/superpowers/specs/2026-07-28-commander-authority-design.md`](../specs/2026-07-28-commander-authority-design.md)

## Глобальные ограничения

- Язык кода, комментариев и коммитов — **русский**.
- `src/main` **никогда** не импортирует `src/client`. S→C только через `ClientPacketProxy`.
- **Тестового фреймворка в проекте нет.** Верификация каждой задачи — `./gradlew compileJava` и
  `./gradlew compileClientJava` (+ валидация JSON, где он менялся). `runClient`/`runServer` из
  этого каталога не работают: путь содержит `!`. Игровые сценарии проверяет пользователь.
  Это отклонение от TDD-шагов скилла продиктовано `CLAUDE.md` и перекрывает его.
- Новый ключ локализации добавляется **сразу во все 5 файлов** `src/client/resources/assets/pjmbasemod/lang/`:
  `ru_ru.json`, `en_us.json`, `uk_ua.json`, `de_de.json`, `zh_cn.json`.
- `PjmNetworking.VERSION` сейчас `65`. Бампится **один раз**, в задаче 9.
- Свободные биты `DeputyPermission`: последний занятый — `LAUNCH_MISSILE(32)`.
  `APPROVE_SUPPLY = 64`, `BRIG = 128`.
- Коммиты — после каждой задачи, в формате `feat(faction): ...` / `feat(brig): ...`.
  Стейджить **только файлы своей задачи**: в рабочем дереве есть посторонний WIP.

---

## Обзор файлов

**Создаются:**

| Файл | Ответственность |
|---|---|
| `common/faction/SupplyApprovalManager.java` | Заявки и талоны на дорогое снабжение (в памяти) |
| `common/faction/BrigSavedData.java` | Персистентно: камеры фракций + активные приговоры |
| `common/faction/BrigService.java` | Логика гауптвахты: приговор, удержание, освобождение |
| `common/network/packet/ManageFactionSupplyPacket.java` | C→S: одобрить/отклонить заявку |
| `common/network/packet/ManageFactionBrigPacket.java` | C→S: посадить/освободить |

**Правятся:** `Config`, `RankService`, `DeputyPermission`, `VehicleDefinition`,
`WarehouseItemDefinition`, `GarageManager`, `WarehouseManager`, `FactionMenuService`,
`FactionManagementSnapshot`, `PjmServerEvents`, `PjmNetworking`, `ServerPacketHandlers`,
`PjmCommands`, `WipeService`, `FactionManagementScreen`, 5 файлов локализации,
`docs/FACTION_MANAGEMENT.md`, `CLAUDE.md`.

---

### Задача 1: Конфиг — семь ключей секции `faction`

**Файлы:**
- Изменить: `src/main/java/ru/liko/pjmbasemod/Config.java`

**Интерфейсы:**
- Отдаёт: `Config.getFactionOrderZoneXpMultiplier()` → `double`,
  `getFactionApprovalCostThreshold()`, `getFactionApprovalTtlMinutes()`,
  `getFactionApprovalAutoMinutes()`, `getFactionBrigMaxMinutes()`,
  `getFactionBrigCooldownMinutes()`, `getFactionBrigMinPlaytimeMinutes()` → `int`

- [ ] **Шаг 1: Добавить поля в класс `Faction`**

Найди `static final class Faction {` (около строки 648) и добавь поля перед
`missileDeniedPlayers`:

```java
        /** Множитель XP, пока игрок в зоне активного боевого приказа своей фракции; 1.0 = выключено. */
        double orderZoneXpMultiplier = 1.5;
        /** Цена, начиная с которой снабжение требует санкции командира; 0 = проверка по цене выключена. */
        int approvalCostThreshold = 0;
        /** Сколько живёт неотвеченная заявка на снабжение, минуты. */
        int approvalTtlMinutes = 10;
        /** Авто-одобрение заявки, если никого с правом нет онлайн, минуты; 0 = никогда. */
        int approvalAutoMinutes = 5;
        /** Потолок срока гауптвахты, минуты. */
        int brigMaxMinutes = 15;
        /** Пауза перед повторной посадкой того же игрока, минуты; 0 = без паузы. */
        int brigCooldownMinutes = 15;
        /** Иммунитет новичка: наиграно меньше — посадить нельзя, минуты; 0 = иммунитета нет. */
        int brigMinPlaytimeMinutes = 60;
```

- [ ] **Шаг 2: Добавить зажимы в `normalize()`**

После строки `faction.orderCompleteXp = clamp(faction.orderCompleteXp, 0, 100_000);` (около 502)
добавь:

```java
            faction.orderZoneXpMultiplier = Math.max(1.0, Math.min(10.0, faction.orderZoneXpMultiplier));
            faction.approvalCostThreshold = clamp(faction.approvalCostThreshold, 0, 1_000_000);
            faction.approvalTtlMinutes = clamp(faction.approvalTtlMinutes, 1, 120);
            faction.approvalAutoMinutes = clamp(faction.approvalAutoMinutes, 0, 120);
            faction.brigMaxMinutes = clamp(faction.brigMaxMinutes, 1, 60);
            faction.brigCooldownMinutes = clamp(faction.brigCooldownMinutes, 0, 1_440);
            faction.brigMinPlaytimeMinutes = clamp(faction.brigMinPlaytimeMinutes, 0, 10_080);
```

`orderZoneXpMultiplier` зажимается через `Math.min/max`, а не через `clamp`: тот работает с `int`.

- [ ] **Шаг 3: Добавить геттеры**

После строки `public static int getFactionOrderCompleteXp() { return data().faction.orderCompleteXp; }`
(около 127) добавь:

```java
    public static double getFactionOrderZoneXpMultiplier()  { return data().faction.orderZoneXpMultiplier; }
    public static int getFactionApprovalCostThreshold()     { return data().faction.approvalCostThreshold; }
    public static int getFactionApprovalTtlMinutes()        { return data().faction.approvalTtlMinutes; }
    public static int getFactionApprovalAutoMinutes()       { return data().faction.approvalAutoMinutes; }
    public static int getFactionBrigMaxMinutes()            { return data().faction.brigMaxMinutes; }
    public static int getFactionBrigCooldownMinutes()       { return data().faction.brigCooldownMinutes; }
    public static int getFactionBrigMinPlaytimeMinutes()    { return data().faction.brigMinPlaytimeMinutes; }
```

- [ ] **Шаг 4: Проверить сборку**

Запусти: `./gradlew compileJava`
Ожидается: `BUILD SUCCESSFUL`.

- [ ] **Шаг 5: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/Config.java
git commit -m "feat(faction): ключи конфига для зоны приказа, заявок и гауптвахты"
```

---

### Задача 2: Множитель XP в зоне приказа

**Файлы:**
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/rank/RankService.java:82`

**Интерфейсы:**
- Потребляет: `Config.getFactionOrderZoneXpMultiplier()` (задача 1),
  `FactionOrderManager.activeCombatOrder(MinecraftServer, String)` →
  `@Nullable FactionOrderSavedData.OrderEntry`,
  `FactionOrderManager.inOrderZone(ServerPlayer, @Nullable FactionOrderSavedData.OrderEntry)` → `boolean`
- Отдаёт: ничего наружу; поведение `addXp` меняется

Это самостоятельный рычаг: после задачи 2 он уже работает в игре.

- [ ] **Шаг 1: Добавить импорты в `RankService`**

```java
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.faction.FactionOrderManager;
import ru.liko.pjmbasemod.common.faction.FactionOrderSavedData;
```

Если `Config` или `Teams` уже импортированы — не дублируй.

- [ ] **Шаг 2: Врезать множитель в `addXp`**

Замени тело `addXp` (строка 82) так, чтобы `delta` проходил через бонус:

```java
    public static void addXp(ServerPlayer player, int delta, String reason) {
        if (player == null || player.getServer() == null) return;
        RankConfig config = RankRegistry.get().config();
        if (!config.enabled() || delta == 0) return;

        delta = applyOrderZoneBonus(player, delta, reason);

        RankSavedData data = RankSavedData.get(player.getServer());
        int oldXp = data.xp(player.getUUID());
        RankDefinition oldRank = RankRegistry.get().rankForXp(oldXp);
        int newXp = oldXp + delta;
        if (delta < 0 && !config.allowDemotion()) {
            newXp = Math.max(oldRank.minXp(), newXp);
        }
        setXpInternal(player, data, oldXp, Math.max(0, newXp), delta, reason, true);
    }
```

- [ ] **Шаг 3: Добавить метод бонуса**

Сразу после `addXp`:

```java
    /**
     * Множитель XP за игру в зоне активного боевого приказа своей фракции — главный
     * стимул выполнять приказ. Штрафы (отрицательная дельта) не умножаются: невыполнение
     * приказа не наказывается, оно просто не приносит бонуса.
     *
     * <p>Исключены причины {@code order_complete} (награда за выполнение приказа, иначе бонус
     * наложится сам на себя) и {@code admin} (ручная выдача не должна зависеть от того, где
     * стоит игрок).</p>
     */
    private static int applyOrderZoneBonus(ServerPlayer player, int delta, String reason) {
        double multiplier = Config.getFactionOrderZoneXpMultiplier();
        if (multiplier <= 1.0 || delta <= 0) return delta;
        if ("order_complete".equals(reason) || "admin".equals(reason)) return delta;

        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) return delta;

        FactionOrderSavedData.OrderEntry order =
                FactionOrderManager.activeCombatOrder(player.getServer(), team);
        if (order == null || !FactionOrderManager.inOrderZone(player, order)) return delta;

        return (int) Math.round(delta * multiplier);
    }
```

- [ ] **Шаг 4: Проверить сборку**

Запусти: `./gradlew compileJava`
Ожидается: `BUILD SUCCESSFUL`. Если ругается на `Teams` — добавь
`import ru.liko.pjmbasemod.common.teams.Teams;`.

- [ ] **Шаг 5: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/rank/RankService.java
git commit -m "feat(faction): множитель XP в зоне боевого приказа"
```

---

### Задача 3: Флаг `requiresApproval` в каталогах

**Файлы:**
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/garage/VehicleDefinition.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/warehouse/WarehouseItemDefinition.java`

**Интерфейсы:**
- Отдаёт: `VehicleDefinition.requiresApproval()` → `boolean`,
  `WarehouseItemDefinition.requiresApproval()` → `boolean`

- [ ] **Шаг 1: Поле и геттер в `VehicleDefinition`**

Рядом с полем `private int supplyCost;` (строка 36) добавь:

```java
    /** Требует санкции командира независимо от порога цены; отсутствие ключа в JSON = false. */
    private boolean requiresApproval;
```

Рядом с `public int supplyCost()` (строка 91) добавь:

```java
    public boolean requiresApproval() { return requiresApproval; }
```

- [ ] **Шаг 2: Поле и геттер в `WarehouseItemDefinition`**

Рядом с `private String minRank;` (строка 58) добавь то же поле с тем же комментарием, а рядом с
`public String minRank()` (строка 293) — тот же геттер.

- [ ] **Шаг 3: Проверить сборку**

Запусти: `./gradlew compileJava`
Ожидается: `BUILD SUCCESSFUL`.

Gson оставляет отсутствующее в JSON поле в значении по умолчанию (`false`), поэтому существующие
каталоги в `config/pjmbasemod/` менять не нужно и обратная совместимость сохраняется.

- [ ] **Шаг 4: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/garage/VehicleDefinition.java \
        src/main/java/ru/liko/pjmbasemod/common/warehouse/WarehouseItemDefinition.java
git commit -m "feat(faction): флаг requiresApproval в каталогах техники и склада"
```

---

### Задача 4: Ядро заявок на снабжение

**Файлы:**
- Создать: `src/main/java/ru/liko/pjmbasemod/common/faction/SupplyApprovalManager.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/faction/DeputyPermission.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/faction/FactionMenuService.java:283-305`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/garage/GarageManager.java:476`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/warehouse/WarehouseManager.java:77`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java:449`

**Интерфейсы:**
- Потребляет: `Config.getFactionApproval*` (задача 1), `requiresApproval()` (задача 3)
- Отдаёт:
  - `SupplyApprovalManager.Kind` — enum `GARAGE_CRAFT`, `WAREHOUSE_WITHDRAW`
  - `SupplyApprovalManager.Request` — record `(UUID id, UUID playerId, String playerName,
    String teamId, Kind kind, String defId, String displayName, int cost, long createdMs)`
  - `SupplyApprovalManager.gate(ServerPlayer player, Kind kind, String defId, String displayName,
    int cost, boolean flagged)` → `boolean` (**true = действие заблокировано, выдавать нельзя**)
  - `SupplyApprovalManager.approve(MinecraftServer, UUID requestId, ServerPlayer approver)` → `boolean`
  - `SupplyApprovalManager.deny(MinecraftServer, UUID requestId, ServerPlayer approver)` → `boolean`
  - `SupplyApprovalManager.forTeam(String teamId)` → `List<Request>`
  - `SupplyApprovalManager.onServerTick(MinecraftServer)`, `onPlayerLogout(UUID)`
  - `FactionMenuService.Authority.canApproveSupply()` → `boolean`
  - `DeputyPermission.APPROVE_SUPPLY`

- [ ] **Шаг 1: Добавить право `APPROVE_SUPPLY`**

В `DeputyPermission` после `LAUNCH_MISSILE(32),`:

```java
    APPROVE_SUPPLY(64),
```

- [ ] **Шаг 2: Расширить `Authority`**

В `FactionMenuService.authority(...)` (строка 283) после строки
`boolean kick = full || DeputyPermission.has(perms, DeputyPermission.KICK);` добавь:

```java
        boolean approveSupply = full || DeputyPermission.has(perms, DeputyPermission.APPROVE_SUPPLY);
```

и поменяй возврат на:

```java
        return new Authority(team, open, roles, order, full, invite, kick, approveSupply);
```

Расширь сам record и его константу `NONE`:

```java
    public record Authority(String teamId, boolean canOpen, boolean canAssignRoles,
                            boolean canSetOrder, boolean canManageDeputies, boolean canInvite,
                            boolean canKick, boolean canApproveSupply) {
        public static final Authority NONE =
                new Authority("", false, false, false, false, false, false, false);

        public boolean valid() {
            return teamId != null && !teamId.isBlank();
        }
    }
```

Компилятор укажет остальные места конструирования `Authority` — поправь их, дописав аргумент.

- [ ] **Шаг 3: Написать `SupplyApprovalManager`**

Создай `src/main/java/ru/liko/pjmbasemod/common/faction/SupplyApprovalManager.java`:

```java
package ru.liko.pjmbasemod.common.faction;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Заявки на дорогое снабжение: техника и предметы дороже порога (или помеченные
 * {@code requiresApproval}) выдаются только с санкции командира или зама с правом
 * {@link DeputyPermission#APPROVE_SUPPLY}.
 *
 * <p>Одобрение не доигрывает действие за игрока, а выдаёт <b>талон</b>: игрок повторяет то же
 * действие обычным путём, талон гасится. Это избавляет от повторного входа в выдачу и от случая,
 * когда экран склада уже закрыт ({@code WarehouseManager.handleWithdraw} работает только при
 * открытой сессии).</p>
 *
 * <p>Состояние живёт в памяти: заявка, пережившая рестарт сервера, — мусор, а не ценность.</p>
 */
public final class SupplyApprovalManager {

    private static final long NOTIFY_DURATION_MS = 5000L;

    public enum Kind { GARAGE_CRAFT, WAREHOUSE_WITHDRAW }

    /** Заявка, ждущая решения командира. */
    public record Request(UUID id, UUID playerId, String playerName, String teamId,
                          Kind kind, String defId, String displayName, int cost, long createdMs) {}

    private static final Map<UUID, Request> REQUESTS = new LinkedHashMap<>();
    /** Выданные талоны: ключ «игрок|вид|позиция» → момент истечения в мс эпохи. */
    private static final Map<String, Long> TOKENS = new LinkedHashMap<>();
    private static int tickCounter;

    private SupplyApprovalManager() {}

    private static String tokenKey(UUID playerId, Kind kind, String defId) {
        return playerId + "|" + kind.name() + "|" + defId;
    }

    /** Нужна ли санкция на эту позицию: дороже порога либо помечена флагом в JSON. */
    public static boolean needsApproval(int cost, boolean flagged) {
        if (flagged) return true;
        int threshold = Config.getFactionApprovalCostThreshold();
        return threshold > 0 && cost >= threshold;
    }

    /**
     * Шлюз перед выдачей. Возвращает {@code true}, если действие выполнять нельзя: либо санкции
     * не требуется и метод пропускает ({@code false}), либо талон есть и гасится ({@code false}),
     * либо создана заявка и игрок ждёт ({@code true}).
     *
     * <p>Талон гасится здесь, а не по факту успешной выдачи: протаскивать его через весь путь
     * выдачи дороже, чем редкий повтор заявки.</p>
     * ponytail: талон гасится до выдачи; если после этого выдача сорвётся по очкам склада, нужна новая заявка
     */
    public static boolean gate(ServerPlayer player, Kind kind, String defId, String displayName,
            int cost, boolean flagged) {
        if (player == null || player.getServer() == null) return false;
        if (!needsApproval(cost, flagged)) return false;
        if (player.hasPermissions(2)) return false;

        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) return false;

        long now = System.currentTimeMillis();
        String key = tokenKey(player.getUUID(), kind, defId);
        Long expires = TOKENS.get(key);
        if (expires != null && expires > now) {
            TOKENS.remove(key);
            return false;
        }
        TOKENS.remove(key);

        // Повторное нажатие не плодит заявки: у игрока на позицию висит ровно одна.
        for (Request existing : REQUESTS.values()) {
            if (existing.playerId().equals(player.getUUID()) && existing.kind() == kind
                    && existing.defId().equals(defId)) {
                player.displayClientMessage(
                        Component.translatable("gui.pjmbasemod.supply.request_pending"), true);
                return true;
            }
        }

        Request request = new Request(UUID.randomUUID(), player.getUUID(),
                player.getName().getString(), team, kind, defId, displayName, cost, now);
        REQUESTS.put(request.id(), request);

        player.displayClientMessage(Component.translatable("gui.pjmbasemod.supply.request_sent"), true);
        notifyApprovers(player.getServer(), request);
        return true;
    }

    /** Заявки команды, свежие первыми снизу — порядок вставки. */
    public static List<Request> forTeam(String teamId) {
        List<Request> result = new ArrayList<>();
        if (teamId == null || teamId.isBlank()) return result;
        for (Request request : REQUESTS.values()) {
            if (teamId.equals(request.teamId())) result.add(request);
        }
        return result;
    }

    public static boolean approve(MinecraftServer server, UUID requestId, ServerPlayer approver) {
        Request request = REQUESTS.get(requestId);
        if (server == null || request == null) return false;
        if (approver != null && !canApprove(approver, request.teamId())) return false;

        REQUESTS.remove(requestId);
        TOKENS.put(tokenKey(request.playerId(), request.kind(), request.defId()),
                System.currentTimeMillis() + ttlMs());
        notifyRequester(server, request, true);
        return true;
    }

    public static boolean deny(MinecraftServer server, UUID requestId, ServerPlayer approver) {
        Request request = REQUESTS.get(requestId);
        if (server == null || request == null) return false;
        if (approver != null && !canApprove(approver, request.teamId())) return false;

        REQUESTS.remove(requestId);
        notifyRequester(server, request, false);
        return true;
    }

    /** Раз в секунду: истечение заявок и талонов, авто-одобрение без командира онлайн. */
    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        if (++tickCounter < 20) return;
        tickCounter = 0;

        long now = System.currentTimeMillis();
        TOKENS.entrySet().removeIf(entry -> entry.getValue() <= now);

        long autoMs = (long) Config.getFactionApprovalAutoMinutes() * 60_000L;
        List<UUID> autoApprove = new ArrayList<>();
        for (Iterator<Map.Entry<UUID, Request>> it = REQUESTS.entrySet().iterator(); it.hasNext(); ) {
            Request request = it.next().getValue();
            long age = now - request.createdMs();

            if (age >= ttlMs()) {
                it.remove();
                notifyExpired(server, request);
                continue;
            }
            // Авто-одобрение только когда решать реально некому: иначе командира просто обходят.
            if (autoMs > 0 && age >= autoMs && !hasApproverOnline(server, request.teamId())) {
                autoApprove.add(request.id());
            }
        }
        for (UUID id : autoApprove) {
            approve(server, id, null);
        }
    }

    /** Игрок вышел — его заявки снимаются: выдавать технику отсутствующему бессмысленно. */
    public static void onPlayerLogout(UUID playerId) {
        if (playerId == null) return;
        REQUESTS.entrySet().removeIf(entry -> entry.getValue().playerId().equals(playerId));
        TOKENS.keySet().removeIf(key -> key.startsWith(playerId + "|"));
    }

    private static long ttlMs() {
        return (long) Config.getFactionApprovalTtlMinutes() * 60_000L;
    }

    private static boolean canApprove(ServerPlayer player, String teamId) {
        FactionMenuService.Authority authority = FactionMenuService.authority(player);
        return authority.valid() && authority.canApproveSupply() && authority.teamId().equals(teamId);
    }

    private static boolean hasApproverOnline(MinecraftServer server, String teamId) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (canApprove(player, teamId)) return true;
        }
        return false;
    }

    private static void notifyApprovers(MinecraftServer server, Request request) {
        Component title = Component.translatable("gui.pjmbasemod.supply.notify_title");
        Component subtitle = Component.translatable("gui.pjmbasemod.supply.notify_body",
                request.playerName(), request.displayName(), request.cost());
        int color = Teams.color(server, request.teamId());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (canApprove(player, request.teamId())) {
                PjmNetworking.sendToPlayer(player,
                        new NotificationPacket(title, subtitle, color, NOTIFY_DURATION_MS));
            }
        }
    }

    private static void notifyRequester(MinecraftServer server, Request request, boolean approved) {
        ServerPlayer player = server.getPlayerList().getPlayer(request.playerId());
        if (player == null) return;
        player.displayClientMessage(Component.translatable(approved
                ? "gui.pjmbasemod.supply.approved"
                : "gui.pjmbasemod.supply.denied", request.displayName()), false);
    }

    private static void notifyExpired(MinecraftServer server, Request request) {
        ServerPlayer player = server.getPlayerList().getPlayer(request.playerId());
        if (player == null) return;
        player.displayClientMessage(
                Component.translatable("gui.pjmbasemod.supply.expired", request.displayName()), false);
    }
}
```

- [ ] **Шаг 4: Врезать шлюз в гараж**

В `GarageManager.handleCraft` (строка 476) — **после** блока `if (!canAfford(player, def))` и
**до** блока со слотами сборки (`List<GarageSavedData.PendingCraft> building = ...`) вставь:

```java
        // Дорогая техника — только с санкции командира. Проверка стоит после canAfford,
        // чтобы игрока не отправляли ждать одобрения ради отказа по ресурсам.
        if (SupplyApprovalManager.gate(player, SupplyApprovalManager.Kind.GARAGE_CRAFT, def.id(),
                def.displayName(), def.supplyCost(), def.requiresApproval())) {
            resync(player);
            return;
        }
```

Добавь импорт `ru.liko.pjmbasemod.common.faction.SupplyApprovalManager`.
`VehicleDefinition.displayName()` (строка 80) уже есть и сам откатывается на `id()`, если имя
пустое.

- [ ] **Шаг 5: Врезать шлюз в склад**

В `WarehouseManager.handleWithdraw` (строка 77) — **после** блока проверки свободного места
(`if (InventoryLimitService.freeSpaceFor(player, template) < amount)`) и **до** блока личного
бюджета (`WarehouseBudgetLimits.Limit limit = ...`) вставь:

```java
        // Дорогая позиция — только с санкции командира. Стоит после проверки места в инвентаре,
        // чтобы не гонять командира ради выдачи, которая всё равно не влезет.
        if (SupplyApprovalManager.gate(player, SupplyApprovalManager.Kind.WAREHOUSE_WITHDRAW,
                def.id(), def.displayName(), cost, def.requiresApproval())) {
            resync(player);
            return;
        }
```

Добавь импорт `ru.liko.pjmbasemod.common.faction.SupplyApprovalManager`.
`WarehouseItemDefinition.displayName()` — строка 156.

- [ ] **Шаг 6: Подключить тик и выход игрока**

В `PjmServerEvents.onServerTick` (строка 449) после `FactionOrderManager.onServerTick(event.getServer());`:

```java
        SupplyApprovalManager.onServerTick(event.getServer());
```

Найди обработчик выхода игрока (`PlayerEvent.PlayerLoggedOutEvent`, рядом вызывается
`BaseZoneManager.onPlayerLogout`) и добавь:

```java
        SupplyApprovalManager.onPlayerLogout(sp.getUUID());
```

Импорт: `ru.liko.pjmbasemod.common.faction.SupplyApprovalManager`.

- [ ] **Шаг 7: Проверить сборку**

Запусти: `./gradlew compileJava`
Ожидается: `BUILD SUCCESSFUL`. Ключи локализации пока не заведены — это нормально, они
добавляются в задаче 9, компиляция от них не зависит.

- [ ] **Шаг 8: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/faction/SupplyApprovalManager.java \
        src/main/java/ru/liko/pjmbasemod/common/faction/DeputyPermission.java \
        src/main/java/ru/liko/pjmbasemod/common/faction/FactionMenuService.java \
        src/main/java/ru/liko/pjmbasemod/common/garage/GarageManager.java \
        src/main/java/ru/liko/pjmbasemod/common/warehouse/WarehouseManager.java \
        src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java
git commit -m "feat(faction): заявки на дорогое снабжение с санкцией командира"
```

---

### Задача 5: Вкладка «Заявки» — пакет, снапшот, экран

**Файлы:**
- Создать: `src/main/java/ru/liko/pjmbasemod/common/network/packet/ManageFactionSupplyPacket.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java:54`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/network/handler/ServerPacketHandlers.java:120`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/faction/FactionManagementSnapshot.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/faction/FactionMenuService.java:340-375`
- Изменить: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/FactionManagementScreen.java:43`

**Интерфейсы:**
- Потребляет: `SupplyApprovalManager.forTeam/approve/deny`, `Authority.canApproveSupply()` (задача 4)
- Отдаёт: `FactionManagementSnapshot.RequestEntry(UUID id, String playerName, String displayName,
  int cost, int secondsRemaining)`, поля снапшота `List<RequestEntry> requests` и
  `boolean viewerCanApprove`; `FactionMenuService.handleSupplyDecision(ServerPlayer, UUID, boolean)`

- [ ] **Шаг 1: Пакет**

Создай `ManageFactionSupplyPacket.java` по образцу `ManageFactionKickPacket`:

```java
package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.UUID;

/** C→S: командир/зам с правом APPROVE_SUPPLY одобряет ({@code approve=true}) или отклоняет заявку. */
public record ManageFactionSupplyPacket(UUID requestId, boolean approve) implements CustomPacketPayload {

    public static final Type<ManageFactionSupplyPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "manage_faction_supply"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ManageFactionSupplyPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8, packet -> packet.requestId().toString(),
                    ByteBufCodecs.BOOL, ManageFactionSupplyPacket::approve,
                    (requestId, approve) -> new ManageFactionSupplyPacket(UUID.fromString(requestId), approve));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
```

- [ ] **Шаг 2: Регистрация и обработчик**

В `PjmNetworking` рядом со строкой 54:

```java
        r.playToServer(ManageFactionSupplyPacket.TYPE, ManageFactionSupplyPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleManageFactionSupply(p, (ServerPlayer) ctx.player())));
```

В `ServerPacketHandlers` рядом со строкой 120:

```java
    public static void handleManageFactionSupply(ManageFactionSupplyPacket p, ServerPlayer player) {
        if (player == null) return;
        FactionMenuService.handleSupplyDecision(player, p.requestId(), p.approve());
    }
```

`VERSION` **не** бампай — это делается один раз в задаче 9.

- [ ] **Шаг 3: Метод в `FactionMenuService`**

```java
    /** Решение по заявке на снабжение из вкладки «Заявки». Права проверяет менеджер. */
    public static void handleSupplyDecision(ServerPlayer actor, UUID requestId, boolean approve) {
        if (actor == null || actor.getServer() == null) return;
        boolean ok = approve
                ? SupplyApprovalManager.approve(actor.getServer(), requestId, actor)
                : SupplyApprovalManager.deny(actor.getServer(), requestId, actor);
        if (!ok) {
            actor.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
        }
        resync(actor);
    }
```

- [ ] **Шаг 4: Расширить снапшот**

В `FactionManagementSnapshot` добавь в конец списка компонентов record'а:

```java
        List<RequestEntry> requests,
        boolean viewerCanApprove
```

и вложенный record рядом с `InviteEntry`:

```java
    /** Заявка на снабжение: что просят, почём и сколько ещё ждёт решения. */
    public record RequestEntry(UUID id, String playerName, String displayName, int cost,
                               int secondsRemaining) {}
```

В `write(...)` после блока приглашений добавь сериализацию:

```java
        buf.writeVarInt(snapshot.requests().size());
        for (RequestEntry request : snapshot.requests()) {
            buf.writeUUID(request.id());
            buf.writeUtf(request.playerName());
            buf.writeUtf(request.displayName());
            buf.writeVarInt(request.cost());
            buf.writeVarInt(request.secondsRemaining());
        }
        buf.writeBoolean(snapshot.viewerCanApprove());
```

В парном методе чтения (ищи `read` / `decode` в том же файле) добавь зеркальный блок **в том же
порядке**: список из `readVarInt()` итераций с `readUUID/readUtf/readUtf/readVarInt/readVarInt`,
затем `readBoolean()`.

- [ ] **Шаг 5: Наполнить снапшот в `FactionMenuService`**

В методе сборки снапшота (около строки 340–375, где формируются `invites`) добавь перед
`return new FactionManagementSnapshot(...)`:

```java
        List<FactionManagementSnapshot.RequestEntry> requests = new ArrayList<>();
        if (authority.canApproveSupply()) {
            long now = System.currentTimeMillis();
            long ttlMs = (long) Config.getFactionApprovalTtlMinutes() * 60_000L;
            for (SupplyApprovalManager.Request request : SupplyApprovalManager.forTeam(authority.teamId())) {
                int left = (int) Math.max(0, (ttlMs - (now - request.createdMs())) / 1000L);
                requests.add(new FactionManagementSnapshot.RequestEntry(request.id(),
                        request.playerName(), request.displayName(), request.cost(), left));
            }
        }
```

и допиши в конструктор снапшота два аргумента: `List.copyOf(requests), authority.canApproveSupply()`.

- [ ] **Шаг 6: Вкладка в экране**

В `FactionManagementScreen` (строка 43) расширь enum:

```java
    private enum Tab { ROLE, DEPUTY, ORDER, INVITE, SUPPLY }
```

После строки `if (snapshot.inviteOnly() && snapshot.viewerCanInvite()) tabs.add(Tab.INVITE);`
(строка 148):

```java
        if (snapshot.viewerCanApprove()) tabs.add(Tab.SUPPLY);
```

Добавь ветки по образцу существующих вкладок:
- в отрисовку содержимого (строки 276–283): `else if (activeTab == Tab.SUPPLY) { renderSupply(...); }`
- в обработку кликов (строки 732–735): `if (activeTab == Tab.SUPPLY) return supplyClick(left, top, mouseX, mouseY);`

`renderSupply` рисует по строке на заявку: `playerName`, `displayName`, `cost`, остаток
`secondsRemaining` в формате `мм:сс` и две кнопки — «Одобрить» / «Отклонить». `supplyClick`
шлёт `new ManageFactionSupplyPacket(entry.id(), true/false)` через существующий в этом экране
способ отправки (посмотри, как это делает `inviteClick`, и повтори один в один).

- [ ] **Шаг 7: Проверить сборку**

Запусти: `./gradlew compileJava && ./gradlew compileClientJava`
Ожидается: `BUILD SUCCESSFUL` в обоих.

- [ ] **Шаг 8: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/network/packet/ManageFactionSupplyPacket.java \
        src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java \
        src/main/java/ru/liko/pjmbasemod/common/network/handler/ServerPacketHandlers.java \
        src/main/java/ru/liko/pjmbasemod/common/faction/FactionManagementSnapshot.java \
        src/main/java/ru/liko/pjmbasemod/common/faction/FactionMenuService.java \
        src/client/java/ru/liko/pjmbasemod/client/gui/screen/FactionManagementScreen.java
git commit -m "feat(faction): вкладка «Заявки» в экране управления фракцией"
```

---

### Задача 6: Ядро гауптвахты

**Файлы:**
- Создать: `src/main/java/ru/liko/pjmbasemod/common/faction/BrigSavedData.java`
- Создать: `src/main/java/ru/liko/pjmbasemod/common/faction/BrigService.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/faction/DeputyPermission.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/faction/FactionMenuService.java:283-305`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java:81,271`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/garage/GarageManager.java:130`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/warehouse/WarehouseManager.java:77`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/wipe/WipeService.java:54`

**Интерфейсы:**
- Потребляет: `Config.getFactionBrig*` (задача 1)
- Отдаёт:
  - `BrigSavedData.get(MinecraftServer)`, `.cell(String teamId)` → `@Nullable Cell`,
    `.setCell(String teamId, Cell cell)`, `.sentence(UUID)` → `@Nullable Sentence`,
    `.put(UUID, Sentence)`, `.release(UUID playerId, long cooldownUntilMs)` → `boolean`,
    `.cooldownUntil(UUID)` → `long`, `.active()` → `Map<UUID, Sentence>`, `.clearAll()`
  - `BrigSavedData.Cell(String dimension, int x, int y, int z, int radius)`
  - `BrigSavedData.Sentence(String teamId, long releaseAtMs, String reason, String author)`
  - `BrigService.sentence(ServerPlayer actor, ServerPlayer target, int minutes, String reason)` → `Result`
  - `BrigService.Result` — enum `OK`, `NO_ACCESS`, `NO_CELL`, `OFFLINE`, `ROOKIE`, `COOLDOWN`,
    `BAD_TARGET`, `BAD_DURATION`, `NO_REASON`
  - `BrigService.release(MinecraftServer, UUID)` → `boolean`
  - `BrigService.isJailed(ServerPlayer)` → `boolean`
  - `BrigService.onPlayerTick(ServerPlayer)`, `.onLogin(ServerPlayer)`,
    `.onTeamChanged(MinecraftServer, UUID, @Nullable String newTeam)`
  - `FactionMenuService.Authority.canBrig()` → `boolean`
  - `DeputyPermission.BRIG`

- [ ] **Шаг 1: Право `BRIG` и `Authority.canBrig`**

В `DeputyPermission` после `APPROVE_SUPPLY(64),`:

```java
    BRIG(128),
```

В `FactionMenuService.authority(...)` добавь:

```java
        boolean brig = full || DeputyPermission.has(perms, DeputyPermission.BRIG);
```

Расширь record `Authority` ещё одним компонентом `boolean canBrig` (последним), обнови `NONE`
и все места конструирования.

- [ ] **Шаг 2: `BrigSavedData`**

Создай `src/main/java/ru/liko/pjmbasemod/common/faction/BrigSavedData.java`:

```java
package ru.liko.pjmbasemod.common.faction;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Персистентное состояние гауптвахты: камера на фракцию и активные приговоры.
 *
 * <p>Время — эпоха в мс, как в {@code ModerationSavedData}: срок идёт и когда игрок оффлайн.
 * Кулдаун переживает освобождение, поэтому хранится отдельной картой и не чистится вместе
 * с приговором.</p>
 */
public final class BrigSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_brig";

    private static final SavedData.Factory<BrigSavedData> FACTORY = new SavedData.Factory<>(
            BrigSavedData::new, BrigSavedData::load);

    /** Камера фракции: точка и радиус удержания. Постройку делает билдер, код блоки не ставит. */
    public record Cell(String dimension, int x, int y, int z, int radius) {}

    /** Активный приговор. */
    public record Sentence(String teamId, long releaseAtMs, String reason, String author) {}

    private final Map<String, Cell> cells = new LinkedHashMap<>();
    private final Map<UUID, Sentence> sentences = new LinkedHashMap<>();
    private final Map<UUID, Long> cooldowns = new LinkedHashMap<>();

    public static BrigSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static BrigSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        BrigSavedData data = new BrigSavedData();

        ListTag cellList = tag.getList("Cells", Tag.TAG_COMPOUND);
        for (int i = 0; i < cellList.size(); i++) {
            CompoundTag e = cellList.getCompound(i);
            data.cells.put(e.getString("Team"), new Cell(e.getString("Dim"),
                    e.getInt("X"), e.getInt("Y"), e.getInt("Z"), e.getInt("Radius")));
        }

        ListTag sentenceList = tag.getList("Sentences", Tag.TAG_COMPOUND);
        for (int i = 0; i < sentenceList.size(); i++) {
            CompoundTag e = sentenceList.getCompound(i);
            if (!e.hasUUID("Id")) continue;
            data.sentences.put(e.getUUID("Id"), new Sentence(e.getString("Team"),
                    e.getLong("ReleaseAt"), e.getString("Reason"), e.getString("Author")));
        }

        ListTag cooldownList = tag.getList("Cooldowns", Tag.TAG_COMPOUND);
        for (int i = 0; i < cooldownList.size(); i++) {
            CompoundTag e = cooldownList.getCompound(i);
            if (!e.hasUUID("Id")) continue;
            data.cooldowns.put(e.getUUID("Id"), e.getLong("Until"));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag cellList = new ListTag();
        for (Map.Entry<String, Cell> entry : cells.entrySet()) {
            CompoundTag e = new CompoundTag();
            e.putString("Team", entry.getKey());
            e.putString("Dim", entry.getValue().dimension());
            e.putInt("X", entry.getValue().x());
            e.putInt("Y", entry.getValue().y());
            e.putInt("Z", entry.getValue().z());
            e.putInt("Radius", entry.getValue().radius());
            cellList.add(e);
        }
        tag.put("Cells", cellList);

        ListTag sentenceList = new ListTag();
        for (Map.Entry<UUID, Sentence> entry : sentences.entrySet()) {
            CompoundTag e = new CompoundTag();
            e.putUUID("Id", entry.getKey());
            e.putString("Team", entry.getValue().teamId());
            e.putLong("ReleaseAt", entry.getValue().releaseAtMs());
            e.putString("Reason", entry.getValue().reason());
            e.putString("Author", entry.getValue().author());
            sentenceList.add(e);
        }
        tag.put("Sentences", sentenceList);

        ListTag cooldownList = new ListTag();
        for (Map.Entry<UUID, Long> entry : cooldowns.entrySet()) {
            CompoundTag e = new CompoundTag();
            e.putUUID("Id", entry.getKey());
            e.putLong("Until", entry.getValue());
            cooldownList.add(e);
        }
        tag.put("Cooldowns", cooldownList);
        return tag;
    }

    @Nullable
    public Cell cell(String teamId) {
        return teamId == null ? null : cells.get(teamId);
    }

    public void setCell(String teamId, Cell cell) {
        if (teamId == null || cell == null) return;
        cells.put(teamId, cell);
        setDirty();
    }

    @Nullable
    public Sentence sentence(UUID playerId) {
        return playerId == null ? null : sentences.get(playerId);
    }

    public Map<UUID, Sentence> active() {
        return Map.copyOf(sentences);
    }

    public void put(UUID playerId, Sentence sentence) {
        if (playerId == null || sentence == null) return;
        sentences.put(playerId, sentence);
        setDirty();
    }

    /** Снимает приговор и ставит кулдаун на повторную посадку. */
    public boolean release(UUID playerId, long cooldownUntilMs) {
        if (playerId == null || sentences.remove(playerId) == null) return false;
        if (cooldownUntilMs > 0) cooldowns.put(playerId, cooldownUntilMs);
        setDirty();
        return true;
    }

    public long cooldownUntil(UUID playerId) {
        Long until = playerId == null ? null : cooldowns.get(playerId);
        return until == null ? 0L : until;
    }

    public void clearAll() {
        sentences.clear();
        cooldowns.clear();
        setDirty();
    }
}
```

Камеры в `clearAll()` намеренно **не** чистятся: постройка переживает вайп сезона, чистить надо
приговоры и кулдауны.

- [ ] **Шаг 3: `BrigService`**

Создай `src/main/java/ru/liko/pjmbasemod/common/faction/BrigService.java`:

```java
package ru.liko.pjmbasemod.common.faction;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.logging.LogCategory;
import ru.liko.pjmbasemod.common.logging.PjmActionLogger;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;

/**
 * Гауптвахта: командир или зам с правом {@link DeputyPermission#BRIG} сажает члена фракции
 * до {@code faction.brigMaxMinutes} с обязательной причиной.
 *
 * <p>Удержание — не своя геометрия, а три вставки в уже работающие хуки: тик игрока возвращает
 * вышедшего за радиус, {@code PlayerRespawnEvent} возвращает умершего, логин возвращает
 * вернувшегося. {@code BaseZone} не переиспользуется: он решает обратную задачу — не пускать
 * чужих внутрь, а не удерживать своего.</p>
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class BrigService {

    private static final long NOTIFY_DURATION_MS = 6000L;

    /** Причина отказа в приговоре — переводится в сообщение вызывающим кодом. */
    public enum Result { OK, NO_ACCESS, NO_CELL, OFFLINE, ROOKIE, COOLDOWN, BAD_TARGET, BAD_DURATION, NO_REASON }

    private BrigService() {}

    // ------------------------------------------------------------------ приговор

    public static Result sentence(ServerPlayer actor, @Nullable ServerPlayer target,
            int minutes, String reason) {
        if (actor == null || actor.getServer() == null) return Result.NO_ACCESS;
        MinecraftServer server = actor.getServer();

        FactionMenuService.Authority authority = FactionMenuService.authority(actor);
        if (!authority.valid() || !authority.canBrig()) return Result.NO_ACCESS;

        // Только онлайн: отсчёт идёт в actionbar, сажать того, кого нет на сервере, нечем.
        if (target == null) return Result.OFFLINE;
        if (target.getUUID().equals(actor.getUUID())) return Result.BAD_TARGET;

        String team = authority.teamId();
        if (!team.equals(Teams.resolvePlayerTeamId(target))) return Result.BAD_TARGET;
        // Командира фракции сажать нельзя: иначе зам с правом BRIG свергает начальство.
        if (team.equals(FactionCommanderService.activeCommanderTeam(target))) return Result.BAD_TARGET;
        if (target.hasPermissions(2)) return Result.BAD_TARGET;

        String text = reason == null ? "" : reason.trim();
        if (text.isBlank()) return Result.NO_REASON;
        int maxLen = Config.getFactionOrderMaxLength();
        if (text.length() > maxLen) text = text.substring(0, maxLen);

        if (minutes < 1 || minutes > Config.getFactionBrigMaxMinutes()) return Result.BAD_DURATION;

        if (isRookie(target)) return Result.ROOKIE;

        BrigSavedData data = BrigSavedData.get(server);
        if (data.cell(team) == null) return Result.NO_CELL;

        long now = System.currentTimeMillis();
        if (data.cooldownUntil(target.getUUID()) > now) return Result.COOLDOWN;

        data.put(target.getUUID(), new BrigSavedData.Sentence(team, now + minutes * 60_000L,
                text, actor.getName().getString()));
        teleportToCell(target, data.cell(team));

        announce(server, team, target.getName().getString(), minutes, text);
        PjmActionLogger.instance().logSubsystem(LogCategory.FACTION, String.format(
                "BRIG %s -> %s, %d мин, причина: %s",
                actor.getName().getString(), target.getName().getString(), minutes, text));
        return Result.OK;
    }

    /**
     * Новичок сервера неприкосновенен. Мерило — ванильная статистика наигранного времени:
     * своего хранилища не требует и считает суммарный онлайн, а не время в текущей фракции.
     */
    public static boolean isRookie(ServerPlayer player) {
        int minMinutes = Config.getFactionBrigMinPlaytimeMinutes();
        if (minMinutes <= 0) return false;
        int playedTicks = player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
        return playedTicks < minMinutes * 60 * 20;
    }

    public static boolean release(MinecraftServer server, UUID playerId) {
        if (server == null || playerId == null) return false;
        long cooldownUntil = System.currentTimeMillis()
                + (long) Config.getFactionBrigCooldownMinutes() * 60_000L;
        if (!BrigSavedData.get(server).release(playerId, cooldownUntil)) return false;

        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (player != null) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.brig.released"), false);
        }
        return true;
    }

    // ------------------------------------------------------------------ удержание

    public static boolean isJailed(ServerPlayer player) {
        if (player == null || player.getServer() == null) return false;
        return activeSentence(player) != null;
    }

    @Nullable
    private static BrigSavedData.Sentence activeSentence(ServerPlayer player) {
        BrigSavedData.Sentence sentence = BrigSavedData.get(player.getServer()).sentence(player.getUUID());
        if (sentence == null) return null;
        if (System.currentTimeMillis() >= sentence.releaseAtMs()) return null;
        return sentence;
    }

    /** Тик игрока: истечение срока, возврат в камеру, отсчёт в actionbar раз в секунду. */
    public static void onPlayerTick(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        MinecraftServer server = player.getServer();
        BrigSavedData data = BrigSavedData.get(server);

        BrigSavedData.Sentence sentence = data.sentence(player.getUUID());
        if (sentence == null) return;

        long now = System.currentTimeMillis();
        if (now >= sentence.releaseAtMs()) {
            release(server, player.getUUID());
            return;
        }

        BrigSavedData.Cell cell = data.cell(sentence.teamId());
        if (cell == null) return; // камеру снесли — держать негде, срок просто дотикает

        if (outsideCell(player, cell)) {
            teleportToCell(player, cell);
        }

        // Отсчёт раз в секунду: серверный тик — 20 раз в секунду, чаще actionbar не нужен.
        if (player.tickCount % 20 != 0) return;
        long secondsLeft = Math.max(0, (sentence.releaseAtMs() - now) / 1000L);
        player.displayClientMessage(Component.translatable("gui.pjmbasemod.brig.actionbar",
                secondsLeft / 60, String.format("%02d", secondsLeft % 60), sentence.reason()), true);
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        BrigSavedData.Sentence sentence = activeSentence(player);
        if (sentence == null) return;
        BrigSavedData.Cell cell = BrigSavedData.get(player.getServer()).cell(sentence.teamId());
        if (cell != null) teleportToCell(player, cell);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        onLogin(player);
    }

    /** Смена фракции снимает приговор: иначе игрок застрянет в камере чужой команды. */
    public static void onTeamChanged(MinecraftServer server, UUID playerId, @Nullable String newTeam) {
        if (server == null || playerId == null) return;
        BrigSavedData.Sentence sentence = BrigSavedData.get(server).sentence(playerId);
        if (sentence == null) return;
        if (newTeam == null || !sentence.teamId().equals(newTeam)) {
            release(server, playerId);
        }
    }

    private static boolean outsideCell(ServerPlayer player, BrigSavedData.Cell cell) {
        if (!player.level().dimension().location().toString().equals(cell.dimension())) return true;
        double dx = player.getX() - (cell.x() + 0.5);
        double dz = player.getZ() - (cell.z() + 0.5);
        double dy = player.getY() - cell.y();
        return dx * dx + dy * dy + dz * dz > (double) cell.radius() * cell.radius();
    }

    private static void teleportToCell(ServerPlayer player, @Nullable BrigSavedData.Cell cell) {
        if (cell == null) return;
        ServerLevel level = player.getServer().getLevel(ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION,
                ResourceLocation.parse(cell.dimension())));
        if (level == null) return;
        player.teleportTo(level, cell.x() + 0.5, cell.y(), cell.z() + 0.5,
                player.getYRot(), player.getXRot());
    }

    private static void announce(MinecraftServer server, String team, String targetName,
            int minutes, String reason) {
        Component title = Component.translatable("gui.pjmbasemod.brig.notify_title");
        Component subtitle = Component.translatable("gui.pjmbasemod.brig.notify_body",
                targetName, minutes, reason);
        int color = Teams.color(server, team);
        for (ServerPlayer member : server.getPlayerList().getPlayers()) {
            if (team.equals(Teams.resolvePlayerTeamId(member))) {
                PjmNetworking.sendToPlayer(member,
                        new NotificationPacket(title, subtitle, color, NOTIFY_DURATION_MS));
            }
        }
    }
}
```

Сигнатура логгера сверена по коду: `PjmActionLogger.instance().logSubsystem(LogCategory, String)`
(`PjmActionLogger.java:129`).

- [ ] **Шаг 4: Подключить хуки**

В `PjmServerEvents.onPlayerTick` (строка 271) после `BaseZoneManager.onPlayerTick(player);`:

```java
        BrigService.onPlayerTick(player);
```

В `PjmServerEvents.onLogin` (строка 81) в конце метода:

```java
        BrigService.onLogin(sp);
```

Импорт: `ru.liko.pjmbasemod.common.faction.BrigService`.

- [ ] **Шаг 5: Заблокировать склад и гараж**

В `GarageManager.garageActionDenied` (строка 130) в самое начало:

```java
        if (BrigService.isJailed(player)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.brig.blocked"));
            return true;
        }
```

Это единый шлюз всех действий гаража, поэтому одна вставка закрывает сборку, спавн, сдачу и ремонт.

В `WarehouseManager.handleWithdraw` сразу после проверки прав `WarehousePermissions.can(...)`:

```java
        if (BrigService.isJailed(player)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.brig.blocked"), true);
            return;
        }
```

- [ ] **Шаг 6: Чистка при вайпе**

В `WipeService.wipeAll` (строка 54) рядом с остальными `clearAll()`:

```java
        BrigSavedData.get(server).clearAll();
```

Импорт: `ru.liko.pjmbasemod.common.faction.BrigSavedData`.

- [ ] **Шаг 7: Снимать приговор при выходе из фракции**

Без этого игрок, покинувший фракцию, останется заперт в чужой камере. Оба места — в
`FactionMenuService`.

В `handleSelection` (строка 113) сразу после
`FactionSelectionSavedData.get(server).markComplete(...)` (строка 170):

```java
        BrigService.onTeamChanged(server, player.getUUID(), team);
```

В `handleManageKick` (строка 424) сразу после `FactionSelectionSavedData.get(server).clear(targetId);`
(строка 494):

```java
        BrigService.onTeamChanged(server, targetId, null);
```

Если в `handleManageKick` локальной переменной `server` нет — возьми `actor.getServer()`.

- [ ] **Шаг 8: Проверить сборку**

Запусти: `./gradlew compileJava`
Ожидается: `BUILD SUCCESSFUL`.

- [ ] **Шаг 9: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/faction/BrigSavedData.java \
        src/main/java/ru/liko/pjmbasemod/common/faction/BrigService.java \
        src/main/java/ru/liko/pjmbasemod/common/faction/DeputyPermission.java \
        src/main/java/ru/liko/pjmbasemod/common/faction/FactionMenuService.java \
        src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java \
        src/main/java/ru/liko/pjmbasemod/common/garage/GarageManager.java \
        src/main/java/ru/liko/pjmbasemod/common/warehouse/WarehouseManager.java \
        src/main/java/ru/liko/pjmbasemod/common/wipe/WipeService.java
git commit -m "feat(brig): гауптвахта фракции — приговор, удержание, освобождение"
```

---

### Задача 7: Команды `/pjm brig`

**Файлы:**
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java`

**Интерфейсы:**
- Потребляет: `BrigService.sentence/release/Result`, `BrigSavedData.get/setCell/active` (задача 6)

- [ ] **Шаг 1: Собрать ветку команды**

Рядом с методом, который строит ветку `basezone` (строка 1452), добавь по тому же образцу:

```java
    private static LiteralArgumentBuilder<CommandSourceStack> brigNode() {
        return Commands.literal("brig")
                .then(Commands.literal("set")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("team", StringArgumentType.word())
                                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 128))
                                        .executes(ctx -> setCell(ctx,
                                                StringArgumentType.getString(ctx, "team"),
                                                IntegerArgumentType.getInteger(ctx, "radius"))))
                                .executes(ctx -> setCell(ctx,
                                        StringArgumentType.getString(ctx, "team"), 8))))
                .then(Commands.literal("release")
                        .then(Commands.argument("target", EntityArgument.player())
                                .executes(ctx -> releaseTarget(ctx,
                                        EntityArgument.getPlayer(ctx, "target")))))
                .then(Commands.literal("list")
                        .executes(PjmCommands::listBrig))
                .then(Commands.argument("target", EntityArgument.player())
                        .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 60))
                                .then(Commands.argument("reason", StringArgumentType.greedyString())
                                        .executes(ctx -> sentenceTarget(ctx,
                                                EntityArgument.getPlayer(ctx, "target"),
                                                IntegerArgumentType.getInteger(ctx, "minutes"),
                                                StringArgumentType.getString(ctx, "reason"))))));
    }
```

Подключи ветку к корню `/pjm` там же, где подключены `basezone` и `faction`.

- [ ] **Шаг 2: Реализовать обработчики**

```java
    private static int setCell(CommandContext<CommandSourceStack> ctx, String team, int radius)
            throws CommandSyntaxException {
        ServerPlayer actor = ctx.getSource().getPlayerOrException();
        BrigSavedData.get(actor.server).setCell(team, new BrigSavedData.Cell(
                actor.level().dimension().location().toString(),
                actor.getBlockX(), actor.getBlockY(), actor.getBlockZ(), radius));
        ctx.getSource().sendSuccess(() -> Component.translatable(
                "commands.pjmbasemod.brig.cell_set", team, radius), true);
        return 1;
    }

    private static int releaseTarget(CommandContext<CommandSourceStack> ctx, ServerPlayer target) {
        boolean ok = BrigService.release(ctx.getSource().getServer(), target.getUUID());
        ctx.getSource().sendSuccess(() -> Component.translatable(ok
                ? "commands.pjmbasemod.brig.released"
                : "commands.pjmbasemod.brig.not_jailed", target.getName().getString()), true);
        return ok ? 1 : 0;
    }

    private static int sentenceTarget(CommandContext<CommandSourceStack> ctx, ServerPlayer target,
            int minutes, String reason) throws CommandSyntaxException {
        ServerPlayer actor = ctx.getSource().getPlayerOrException();
        BrigService.Result result = BrigService.sentence(actor, target, minutes, reason);
        if (result != BrigService.Result.OK) {
            ctx.getSource().sendFailure(Component.translatable(
                    "commands.pjmbasemod.brig.fail." + result.name().toLowerCase(java.util.Locale.ROOT)));
            return 0;
        }
        return 1;
    }

    private static int listBrig(CommandContext<CommandSourceStack> ctx) {
        MinecraftServer server = ctx.getSource().getServer();
        long now = System.currentTimeMillis();
        Map<UUID, BrigSavedData.Sentence> active = BrigSavedData.get(server).active();
        if (active.isEmpty()) {
            ctx.getSource().sendSuccess(
                    () -> Component.translatable("commands.pjmbasemod.brig.list_empty"), false);
            return 0;
        }
        for (Map.Entry<UUID, BrigSavedData.Sentence> entry : active.entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            String name = player == null ? entry.getKey().toString() : player.getName().getString();
            long left = Math.max(0, (entry.getValue().releaseAtMs() - now) / 60_000L);
            ctx.getSource().sendSuccess(() -> Component.translatable(
                    "commands.pjmbasemod.brig.list_entry", name, left, entry.getValue().reason()), false);
        }
        return active.size();
    }
```

Импорты добавь по факту ошибок компилятора; шаблон импортов возьми у соседних команд в этом же файле.

- [ ] **Шаг 3: Проверить сборку**

Запусти: `./gradlew compileJava`
Ожидается: `BUILD SUCCESSFUL`.

- [ ] **Шаг 4: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java
git commit -m "feat(brig): команды /pjm brig set|release|list"
```

---

### Задача 8: Вкладка «Гауптвахта»

**Файлы:**
- Создать: `src/main/java/ru/liko/pjmbasemod/common/network/packet/ManageFactionBrigPacket.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/network/handler/ServerPacketHandlers.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/faction/FactionManagementSnapshot.java`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/faction/FactionMenuService.java`
- Изменить: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/FactionManagementScreen.java`

**Интерфейсы:**
- Потребляет: `BrigService.sentence/release/Result/isRookie` (задача 6),
  `Authority.canBrig()` (задача 6)
- Отдаёт: `FactionManagementSnapshot.BrigEntry(UUID playerId, String name, int secondsRemaining,
  String reason)`, поля снапшота `List<BrigEntry> jailed`, `boolean viewerCanBrig`,
  `int brigMaxMinutes`; `FactionMenuService.handleBrig(ServerPlayer, UUID, int, String)`

- [ ] **Шаг 1: Пакет**

```java
package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.UUID;

/** C→S: посадить на гауптвахту ({@code minutes > 0}) или освободить ({@code minutes = 0}). */
public record ManageFactionBrigPacket(UUID targetId, int minutes, String reason)
        implements CustomPacketPayload {

    public static final Type<ManageFactionBrigPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "manage_faction_brig"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ManageFactionBrigPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8, packet -> packet.targetId().toString(),
                    ByteBufCodecs.VAR_INT, ManageFactionBrigPacket::minutes,
                    ByteBufCodecs.STRING_UTF8, ManageFactionBrigPacket::reason,
                    (targetId, minutes, reason) ->
                            new ManageFactionBrigPacket(UUID.fromString(targetId), minutes, reason));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
```

- [ ] **Шаг 2: Регистрация и обработчик**

В `PjmNetworking` рядом с регистрацией `ManageFactionSupplyPacket`:

```java
        r.playToServer(ManageFactionBrigPacket.TYPE, ManageFactionBrigPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleManageFactionBrig(p, (ServerPlayer) ctx.player())));
```

В `ServerPacketHandlers`:

```java
    public static void handleManageFactionBrig(ManageFactionBrigPacket p, ServerPlayer player) {
        if (player == null) return;
        FactionMenuService.handleBrig(player, p.targetId(), p.minutes(), p.reason());
    }
```

- [ ] **Шаг 3: Метод в `FactionMenuService`**

```java
    /** Посадка ({@code minutes > 0}) или освобождение ({@code minutes = 0}) из вкладки «Гауптвахта». */
    public static void handleBrig(ServerPlayer actor, UUID targetId, int minutes, String reason) {
        if (actor == null || actor.getServer() == null) return;
        Authority authority = authority(actor);
        if (!authority.valid() || !authority.canBrig()) {
            actor.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.faction.manage.no_access"), true);
            return;
        }
        if (minutes <= 0) {
            BrigService.release(actor.getServer(), targetId);
            resync(actor);
            return;
        }
        ServerPlayer target = actor.getServer().getPlayerList().getPlayer(targetId);
        BrigService.Result result = BrigService.sentence(actor, target, minutes, reason);
        if (result != BrigService.Result.OK) {
            actor.displayClientMessage(Component.translatable(
                    "gui.pjmbasemod.brig.fail." + result.name().toLowerCase(java.util.Locale.ROOT)), true);
        }
        resync(actor);
    }
```

- [ ] **Шаг 4: Расширить снапшот**

Добавь в record компоненты `List<BrigEntry> jailed`, `boolean viewerCanBrig`, `int brigMaxMinutes`
и вложенный record:

```java
    /** Сидящий на гауптвахте: остаток срока и причина. */
    public record BrigEntry(UUID playerId, String name, int secondsRemaining, String reason) {}
```

В `write(...)` после блока заявок:

```java
        buf.writeVarInt(snapshot.jailed().size());
        for (BrigEntry entry : snapshot.jailed()) {
            buf.writeUUID(entry.playerId());
            buf.writeUtf(entry.name());
            buf.writeVarInt(entry.secondsRemaining());
            buf.writeUtf(entry.reason());
        }
        buf.writeBoolean(snapshot.viewerCanBrig());
        buf.writeVarInt(snapshot.brigMaxMinutes());
```

В парном методе чтения — зеркальный блок в том же порядке.

- [ ] **Шаг 5: Наполнить снапшот**

В `FactionMenuService` рядом со сборкой `requests`:

```java
        List<FactionManagementSnapshot.BrigEntry> jailed = new ArrayList<>();
        if (authority.canBrig()) {
            long now = System.currentTimeMillis();
            for (Map.Entry<UUID, BrigSavedData.Sentence> entry :
                    BrigSavedData.get(actor.getServer()).active().entrySet()) {
                BrigSavedData.Sentence sentence = entry.getValue();
                if (!authority.teamId().equals(sentence.teamId())) continue;
                int left = (int) Math.max(0, (sentence.releaseAtMs() - now) / 1000L);
                ServerPlayer jailedPlayer = actor.getServer().getPlayerList().getPlayer(entry.getKey());
                String name = jailedPlayer == null
                        ? entry.getKey().toString() : jailedPlayer.getName().getString();
                jailed.add(new FactionManagementSnapshot.BrigEntry(
                        entry.getKey(), name, left, sentence.reason()));
            }
        }
```

и допиши в конструктор снапшота: `List.copyOf(jailed), authority.canBrig(), Config.getFactionBrigMaxMinutes()`.

- [ ] **Шаг 6: Вкладка в экране**

Расширь enum: `private enum Tab { ROLE, DEPUTY, ORDER, INVITE, SUPPLY, BRIG }`.

После добавления вкладки `SUPPLY`:

```java
        if (snapshot.viewerCanBrig()) tabs.add(Tab.BRIG);
```

Ветки отрисовки и кликов — по образцу `INVITE` (там уже есть `EditBox` для ника, повтори схему
для причины). Вкладка показывает:
- список членов фракции с кнопкой «Посадить» — недоступные (оффлайн, `secondsRemaining > 0`)
  рисуются неактивными;
- поле причины (`EditBox`, лимит символов — как у `orderEditBox`);
- поле минут с зажимом `1..snapshot.brigMaxMinutes()`;
- ниже — список `snapshot.jailed()` с остатком `мм:сс` и кнопкой «Освободить».

Клик «Посадить» шлёт `new ManageFactionBrigPacket(memberId, minutes, reasonText)`,
«Освободить» — `new ManageFactionBrigPacket(jailedId, 0, "")`.

Обработку ввода в поле причины добавь туда же, где уже обрабатываются `orderEditBox` и
`inviteBox` (строки 950 и 960).

- [ ] **Шаг 7: Проверить сборку**

Запусти: `./gradlew compileJava && ./gradlew compileClientJava`
Ожидается: `BUILD SUCCESSFUL` в обоих.

- [ ] **Шаг 8: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/network/packet/ManageFactionBrigPacket.java \
        src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java \
        src/main/java/ru/liko/pjmbasemod/common/network/handler/ServerPacketHandlers.java \
        src/main/java/ru/liko/pjmbasemod/common/faction/FactionManagementSnapshot.java \
        src/main/java/ru/liko/pjmbasemod/common/faction/FactionMenuService.java \
        src/client/java/ru/liko/pjmbasemod/client/gui/screen/FactionManagementScreen.java
git commit -m "feat(brig): вкладка «Гауптвахта» в экране управления фракцией"
```

---

### Задача 9: Локализация, бамп версии, документация

**Файлы:**
- Изменить: `src/client/resources/assets/pjmbasemod/lang/{ru_ru,en_us,uk_ua,de_de,zh_cn}.json`
- Изменить: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java:19`
- Изменить: `docs/FACTION_MANAGEMENT.md`
- Изменить: `CLAUDE.md`

- [ ] **Шаг 1: Добавить ключи во все 5 файлов локализации**

Русские значения (в остальных четырёх файлах — переводы с теми же плейсхолдерами и в том же
порядке аргументов):

```json
  "gui.pjmbasemod.supply.request_sent": "Заявка отправлена командиру",
  "gui.pjmbasemod.supply.request_pending": "Заявка уже на рассмотрении",
  "gui.pjmbasemod.supply.notify_title": "Заявка на снабжение",
  "gui.pjmbasemod.supply.notify_body": "%s просит %s (%d очков)",
  "gui.pjmbasemod.supply.approved": "Снабжение одобрено: %s — повтори выдачу",
  "gui.pjmbasemod.supply.denied": "Отказано в снабжении: %s",
  "gui.pjmbasemod.supply.expired": "Заявка истекла: %s",
  "gui.pjmbasemod.supply.tab": "Заявки",
  "gui.pjmbasemod.supply.approve": "Одобрить",
  "gui.pjmbasemod.supply.deny": "Отклонить",
  "gui.pjmbasemod.supply.empty": "Заявок нет",
  "gui.pjmbasemod.brig.tab": "Гауптвахта",
  "gui.pjmbasemod.brig.notify_title": "Гауптвахта",
  "gui.pjmbasemod.brig.notify_body": "%s — %d мин. Причина: %s",
  "gui.pjmbasemod.brig.actionbar": "Гауптвахта: %d:%s — %s",
  "gui.pjmbasemod.brig.released": "Ты освобождён с гауптвахты",
  "gui.pjmbasemod.brig.blocked": "На гауптвахте снабжение недоступно",
  "gui.pjmbasemod.brig.sentence": "Посадить",
  "gui.pjmbasemod.brig.release": "Освободить",
  "gui.pjmbasemod.brig.reason": "Причина",
  "gui.pjmbasemod.brig.minutes": "Минут",
  "gui.pjmbasemod.brig.empty": "На гауптвахте никого",
  "gui.pjmbasemod.brig.fail.no_access": "Нет прав сажать на гауптвахту",
  "gui.pjmbasemod.brig.fail.no_cell": "Гауптвахта фракции не настроена",
  "gui.pjmbasemod.brig.fail.offline": "Игрок не в сети",
  "gui.pjmbasemod.brig.fail.rookie": "Новичка сажать нельзя",
  "gui.pjmbasemod.brig.fail.cooldown": "Этот игрок недавно отсидел",
  "gui.pjmbasemod.brig.fail.bad_target": "Неподходящая цель",
  "gui.pjmbasemod.brig.fail.bad_duration": "Недопустимый срок",
  "gui.pjmbasemod.brig.fail.no_reason": "Нужна причина",
  "commands.pjmbasemod.brig.cell_set": "Гауптвахта фракции %s задана, радиус %d",
  "commands.pjmbasemod.brig.released": "%s освобождён",
  "commands.pjmbasemod.brig.not_jailed": "%s не на гауптвахте",
  "commands.pjmbasemod.brig.list_empty": "На гауптвахте никого",
  "commands.pjmbasemod.brig.list_entry": "%s — %d мин, причина: %s",
  "commands.pjmbasemod.brig.fail.no_access": "Нет прав сажать на гауптвахту",
  "commands.pjmbasemod.brig.fail.no_cell": "Гауптвахта фракции не настроена",
  "commands.pjmbasemod.brig.fail.offline": "Игрок не в сети",
  "commands.pjmbasemod.brig.fail.rookie": "Новичка сажать нельзя",
  "commands.pjmbasemod.brig.fail.cooldown": "Этот игрок недавно отсидел",
  "commands.pjmbasemod.brig.fail.bad_target": "Неподходящая цель",
  "commands.pjmbasemod.brig.fail.bad_duration": "Недопустимый срок",
  "commands.pjmbasemod.brig.fail.no_reason": "Нужна причина",
```

- [ ] **Шаг 2: Проверить синтаксис JSON**

```bash
for f in src/client/resources/assets/pjmbasemod/lang/*.json; do python3 -m json.tool "$f" > /dev/null || echo "СЛОМАН: $f"; done
```

Ожидается: пустой вывод.

- [ ] **Шаг 3: Бампнуть `VERSION`**

В `PjmNetworking` строка 19: `"65"` → `"66"`. Состав пакетов изменился на два — бамп обязателен.

- [ ] **Шаг 4: Обновить документацию**

В `docs/FACTION_MANAGEMENT.md` добавь разделы про заявки на снабжение и гауптвахту: права
`APPROVE_SUPPLY` и `BRIG`, 7 новых ключей конфига с дефолтами, команды `/pjm brig`,
поведение талона и авто-одобрения, иммунитет новичка.

В `CLAUDE.md` в разделе `### faction` добавь строки про `SupplyApprovalManager`, `BrigService`,
`BrigSavedData` и допиши новые права в перечисление `DeputyPermission`. Обнови упомянутый там
номер `VERSION` на `66`.

- [ ] **Шаг 5: Финальная проверка**

```bash
./gradlew compileJava && ./gradlew compileClientJava
```

Ожидается: `BUILD SUCCESSFUL` в обоих.

- [ ] **Шаг 6: Коммит**

```bash
git add src/client/resources/assets/pjmbasemod/lang/*.json \
        src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java \
        docs/FACTION_MANAGEMENT.md CLAUDE.md
git commit -m "feat(faction): локализация власти командира, бамп протокола, доки"
```

---

## Проверка в игре (делает пользователь из пути без `!`)

1. Приказ «Захватить» на точку → килл внутри зоны даёт в 1.5 раза больше XP, чем такой же снаружи.
2. `faction.approvalCostThreshold = 50`, техника дороже → вместо сборки заявка; командир видит её
   во вкладке «Заявки»; одобрение позволяет собрать со второго нажатия; отказ — нет.
3. Никого с правом одобрения онлайн → заявка проходит сама через `approvalAutoMinutes`.
4. `/pjm brig set <фракция> 8` в построенной камере, затем посадка через вкладку: телепорт в
   камеру, выход за радиус возвращает, смерть возвращает, релог возвращает, actionbar тикает,
   склад и гараж отказывают, по истечении срока освобождает.
5. Оффлайн-игрока посадить нельзя; новичка с наигранным меньше часа — нельзя; сразу после отсидки
   повторно — нельзя.
