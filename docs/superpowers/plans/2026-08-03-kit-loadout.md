# Система китов (loadout) — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Дать игроку настраиваемый боевой набор, привязанный к его роли: основное оружие TACZ + пистолет с обвесами, выбор в Battlefield-подобном меню внутри своей зоны базы, автовыдача на респавне.

**Architecture:** Новая подсистема `common/kit/` по шаблону мода (Manager + Registry + Store + Snapshot + Permissions + пакеты + экраны). Вся логика модели и валидации вынесена в чистые Java-классы без импортов Minecraft — они покрыты юнит-тестами; MC-зависимые обёртки поверх них не тестируются. Оружейные данные (слоты обвесов, совместимость, патрон, ёмкость магазина, статы) берутся у TACZ через существующий compat-мост, а не описываются в конфиге.

**Tech Stack:** Java 21, Minecraft 1.21.1, NeoForge 21.1.172, Gson 2.10.1, JUnit 5 (junit-bom 5.10.2), TACZ (compileOnly, локальный jar).

**Спека:** `docs/superpowers/specs/2026-08-03-kit-loadout-design.md`

## Global Constraints

- Язык комментариев и javadoc — **русский**. Имена классов/методов — английские.
- `src/main` (common) **никогда** не импортирует `src/client`. Развязка через `PjmNetworking.CLIENT` (`ClientPacketProxy`).
- Весь код TACZ вызывается только за гейтом `TaczCompat.isLoaded()`. Мод обязан грузиться без TACZ.
- Всё состояние китов хранится **только в JSON** в `config/pjmbasemod/kits/`. `SavedData`/`.dat` не использовать.
- `PjmNetworking.VERSION` поднять с `"71"` до `"72"` (ровно один раз, в задаче 7).
- Новые строки интерфейса — ключами во **все пять** языковых файлов: `ru_ru.json`, `en_us.json`, `uk_ua.json`, `de_de.json`, `zh_cn.json`.
- Юнит-тесты не должны импортировать классы Minecraft — иначе они не запустятся в `src/test`.
- Проверка после каждой задачи: `./gradlew compileJava` и `./gradlew compileClientJava` и `./gradlew test`.
- `runClient`/`runServer` из этого каталога **не работают** (путь содержит `!`). Внутриигровую проверку выполняет пользователь.
- Слоты обвесов TACZ (`AttachmentType`, нижний регистр): `scope`, `muzzle`, `stock`, `grip`, `laser`, `extended_mag`.
- Роли (`CombatRole`): `assault`, `machine_gunner`, `sniper`, `medic`, `pilot`, `crew`.

## File Structure

**Создаются — чистая модель (без Minecraft, покрыта тестами):**

| Файл | Ответственность |
|---|---|
| `common/kit/KitAttachment.java` | record: разрешённый обвес (id, имя, минимальное звание) |
| `common/kit/KitWeapon.java` | record: запись оружия в пуле слота |
| `common/kit/KitFixedItem.java` | record: невыбираемый предмет кита |
| `common/kit/KitDefinition.java` | record: кит одной роли (пулы primary/sidearm + fixed) |
| `common/kit/Loadout.java` | record: выбор игрока (id записей + карты обвесов) |
| `common/kit/KitConfig.java` | Gson-модель файла `kits.json` + нормализация |
| `common/kit/KitAccess.java` | интерфейс проверок доступа (звание/фракция/совместимость) |
| `common/kit/LoadoutValidator.java` | ревалидация лоадаута против кита и доступа |
| `common/kit/KitLoadoutStore.java` | Gson-хранилище `loadouts.json` |

**Создаются — MC-зависимые:**

| Файл | Ответственность |
|---|---|
| `common/kit/KitRegistry.java` | загрузка/сохранение `kits.json`, TACZ-фильтрация, синглтон |
| `common/kit/KitPermissions.java` | нода `pjmbasemod.kit.admin` |
| `common/kit/KitManager.java` | выдача кита, гейты меню, построение снапшота |
| `common/kit/KitSnapshot.java` | снапшот для экрана игрока + кодек |
| `common/kit/KitAdminSnapshot.java` | снапшот для экрана админа + кодек |
| `common/kit/KitAdminService.java` | применение действий редактора |
| `common/network/packet/RequestKitPacket.java` | C→S: нажат бинд |
| `common/network/packet/OpenKitPacket.java` | S→C: открыть экран |
| `common/network/packet/KitApplyPacket.java` | C→S: применить лоадаут |
| `common/network/packet/KitSyncPacket.java` | S→C: обновить экран |
| `common/network/packet/KitAdminActionPacket.java` | C→S: действие редактора |
| `common/network/packet/KitAdminSyncPacket.java` | S→C: снапшот редактора |
| `client/kit/ClientKitState.java` | клиентское зеркало снапшота + черновик |
| `client/gui/EntityPreview.java` | рендер сущности в GUI (вынос из `GarageScreen`) |
| `client/gui/screen/KitScreen.java` | экран игрока |
| `client/gui/screen/KitAdminScreen.java` | экран администратора |

**Модифицируются:**

| Файл | Что |
|---|---|
| `common/compat/TaczWarehouseCompat.java` → `TaczCompat.java` | переименование + методы индекса |
| `common/compat/TaczWarehouseIntegration.java` → `TaczIntegration.java` | переименование + реализация методов |
| `client/gui/GuiItemIcons.java:8,19` | новое имя класса |
| `common/inventory/WeaponLimitService.java:8,37,40` | новое имя класса |
| `common/inventory/AttachmentLockService.java:20` | javadoc |
| `common/event/PjmServerEvents.java:154` | новое имя класса |
| `common/event/PjmServerEvents.java` | reload реестра, хук респавна |
| `common/basezone/BaseZoneManager.java` | публичный `isInsideOwnZone` |
| `common/network/PjmNetworking.java` | 6 пакетов, `VERSION` → 72 |
| `common/network/ClientPacketProxy.java` | 3 метода S→C |
| `client/network/ClientPacketHandlersImpl.java` | реализация 3 методов |
| `client/input/ModKeyBindings.java` | бинд `OPEN_KIT` (`K`) |
| `client/event/ClientEvents.java` | обработка бинда, сброс стейта |
| `client/gui/screen/GarageScreen.java` | переход на `EntityPreview` |
| `common/command/PjmCommands.java` | `/pjm kit`, секция `kits` в reload |
| 5 языковых файлов | новые ключи |
| `CLAUDE.md`, `docs/` | документация подсистемы |

---

### Task 1: Переименование TACZ-моста и методы индекса

Мост называется `TaczWarehouse*` со времён вырезанного склада. Переименовываем и добавляем методы, которые понадобятся китам: перечень стволов, слоты обвесов, совместимость, патрон, ёмкость магазина, режимы огня.

**Files:**
- Rename: `src/main/java/ru/liko/pjmbasemod/common/compat/TaczWarehouseCompat.java` → `TaczCompat.java`
- Rename: `src/main/java/ru/liko/pjmbasemod/common/compat/TaczWarehouseIntegration.java` → `TaczIntegration.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/GuiItemIcons.java:8,19`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/inventory/WeaponLimitService.java:8,37,40`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/inventory/AttachmentLockService.java:20`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java:154`

**Interfaces:**
- Consumes: ничего (первая задача).
- Produces: класс `TaczCompat` со всеми прежними статическими методами (`isLoaded`, `canResolve`, `createStack`, `matches`, `isGun`, `gunType`, `captureSimpleTaczId`, `captureGun`, `createGun`, record `CapturedGun`) плюс новые:
  - `static List<String> allGunIds()`
  - `static List<String> allAttachmentIds()`
  - `static List<String> attachmentSlots(String gunId)`
  - `static boolean attachmentFits(String gunId, String attachmentId)`
  - `static int magazineSize(String gunId)`
  - `static String ammoId(String gunId)`
  - `static List<String> fireModes(String gunId)`
  - `static String gunTypeById(String gunId)`

- [ ] **Step 1: Переименовать файлы через git**

```bash
cd src/main/java/ru/liko/pjmbasemod/common/compat
git mv TaczWarehouseCompat.java TaczCompat.java
git mv TaczWarehouseIntegration.java TaczIntegration.java
```

- [ ] **Step 2: Переименовать классы внутри файлов**

В `TaczCompat.java` заменить все вхождения `TaczWarehouseCompat` → `TaczCompat` и `TaczWarehouseIntegration` → `TaczIntegration`. В `TaczIntegration.java` — то же самое. Обновить javadoc класса `TaczCompat`:

```java
/** Безопасный опциональный мост к TACZ: сборка и опознание стволов, индекс ганпака. */
public final class TaczCompat {
```

И в `TaczIntegration.java`:

```java
/** Actual TACZ calls. Only touch this class after confirming the TACZ mod is loaded. */
final class TaczIntegration {
```

- [ ] **Step 3: Обновить четыре места вызова**

`GuiItemIcons.java` — строка 8 и 19:

```java
import ru.liko.pjmbasemod.common.compat.TaczCompat;
...
            ItemStack taczStack = id == null ? ItemStack.EMPTY : TaczCompat.createStack(id, 1);
```

`WeaponLimitService.java` — строки 8, 37, 40:

```java
import ru.liko.pjmbasemod.common.compat.TaczCompat;
...
        if (TaczCompat.isGun(stack)) {
            // gunType == null (ганпак не отдал индекс) — считаем основным: строгий вариант,
            // иначе неопознанный ствол ездил бы в слоте вторички без ограничения.
            return Config.isSecondaryGunType(TaczCompat.gunType(stack))
```

`AttachmentLockService.java` — строка 20 (только javadoc):

```java
 * ({@code TaczCompat.createGun}) слоты, которые он заполнил сам, пишутся в
```

`PjmServerEvents.java` — строка 154:

```java
            ItemStack gun = ru.liko.pjmbasemod.common.compat.TaczCompat.createGun(
```

- [ ] **Step 4: Проверить, что переименование полное**

Run: `grep -rn "TaczWarehouse" --include="*.java" src/`
Expected: пусто (нет вывода).

- [ ] **Step 5: Добавить методы индекса в `TaczIntegration`**

Дописать в конец класса `TaczIntegration` (перед закрывающей скобкой), добавив импорты `com.tacz.guns.util.AllowAttachmentTagMatcher`, `com.tacz.guns.resource.index.CommonGunIndex`, `com.tacz.guns.api.item.gun.FireMode`:

```java
    static List<String> allGunIds() {
        List<String> result = new ArrayList<>();
        for (Map.Entry<ResourceLocation, CommonGunIndex> entry : TimelessAPI.getAllCommonGunIndex()) {
            result.add(entry.getKey().toString());
        }
        result.sort(String::compareTo);
        return result;
    }

    static List<String> allAttachmentIds() {
        List<String> result = new ArrayList<>();
        for (var entry : TimelessAPI.getAllCommonAttachmentIndex()) {
            result.add(entry.getKey().toString());
        }
        result.sort(String::compareTo);
        return result;
    }

    /** Слоты обвесов, которые ствол вообще принимает (нижний регистр имён {@link AttachmentType}). */
    static List<String> attachmentSlots(String gunIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        if (gunId == null) return List.of();
        return TimelessAPI.getCommonGunIndex(gunId).map(index -> {
            List<AttachmentType> allowed = index.getGunData().getAllowAttachments();
            if (allowed == null) return List.<String>of();
            List<String> slots = new ArrayList<>();
            for (AttachmentType type : allowed) {
                if (type == AttachmentType.NONE) continue;
                slots.add(type.name().toLowerCase(Locale.ROOT));
            }
            return slots;
        }).orElse(List.of());
    }

    static boolean attachmentFits(String gunIdStr, String attachmentIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        ResourceLocation attachmentId = ResourceLocation.tryParse(attachmentIdStr);
        if (gunId == null || attachmentId == null) return false;
        return AllowAttachmentTagMatcher.match(gunId, attachmentId);
    }

    /** Ёмкость магазина ствола; 0 — ствол неизвестен. */
    static int magazineSize(String gunIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        if (gunId == null) return 0;
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> index.getGunData().getAmmoAmount()).orElse(0);
    }

    /** TACZ-id патрона этого ствола; пусто — ствол неизвестен. */
    static String ammoId(String gunIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        if (gunId == null) return "";
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> {
                    ResourceLocation ammo = index.getGunData().getAmmoId();
                    return ammo == null ? "" : ammo.toString();
                }).orElse("");
    }

    /** Режимы огня ствола в верхнем регистре (AUTO/SEMI/BURST). */
    static List<String> fireModes(String gunIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        if (gunId == null) return List.of();
        return TimelessAPI.getCommonGunIndex(gunId).map(index -> {
            List<String> modes = new ArrayList<>();
            for (FireMode mode : index.getGunData().getFireModeSet()) {
                if (mode == null || mode == FireMode.UNKNOWN) continue;
                modes.add(mode.name());
            }
            return modes;
        }).orElse(List.of());
    }

    /** Тип ствола из ганпака (rifle/pistol/smg/...); пусто — неизвестен. */
    static String gunTypeById(String gunIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        if (gunId == null) return "";
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> index.getType() == null ? "" : index.getType().toLowerCase(Locale.ROOT))
                .orElse("");
    }
```

- [ ] **Step 6: Пробросить методы через `TaczCompat`**

Дописать в конец класса `TaczCompat` (перед закрывающей скобкой). Каждый метод обязан быть безопасен без TACZ — отсюда `isLoaded()`:

```java
    /** Все id стволов ганпака, отсортированные. Пусто, если TACZ не установлен. */
    public static List<String> allGunIds() {
        return isLoaded() ? TaczIntegration.allGunIds() : List.of();
    }

    /** Все id обвесов ганпака, отсортированные. Пусто, если TACZ не установлен. */
    public static List<String> allAttachmentIds() {
        return isLoaded() ? TaczIntegration.allAttachmentIds() : List.of();
    }

    /** Слоты обвесов, которые принимает ствол (scope/muzzle/stock/grip/laser/extended_mag). */
    public static List<String> attachmentSlots(String gunId) {
        return isLoaded() ? TaczIntegration.attachmentSlots(gunId) : List.of();
    }

    /** Совместим ли обвес с этим стволом по тегам ганпака. */
    public static boolean attachmentFits(String gunId, String attachmentId) {
        return isLoaded() && TaczIntegration.attachmentFits(gunId, attachmentId);
    }

    /** Ёмкость магазина ствола; 0 — ствол неизвестен или TACZ не установлен. */
    public static int magazineSize(String gunId) {
        return isLoaded() ? TaczIntegration.magazineSize(gunId) : 0;
    }

    /** TACZ-id патрона ствола; пусто — ствол неизвестен или TACZ не установлен. */
    public static String ammoId(String gunId) {
        return isLoaded() ? TaczIntegration.ammoId(gunId) : "";
    }

    /** Режимы огня ствола (AUTO/SEMI/BURST). */
    public static List<String> fireModes(String gunId) {
        return isLoaded() ? TaczIntegration.fireModes(gunId) : List.of();
    }

    /** Тип ствола из ганпака (rifle/pistol/...); пусто — неизвестен. */
    public static String gunTypeById(String gunId) {
        return isLoaded() ? TaczIntegration.gunTypeById(gunId) : "";
    }

    /** Известен ли ганпаку такой ствол. */
    public static boolean gunExists(String gunId) {
        return isLoaded() && !TaczIntegration.ammoId(gunId).isEmpty();
    }
```

Добавить в `TaczCompat` импорт `java.util.List`.

- [ ] **Step 7: Собрать**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL, ошибок нет.

- [ ] **Step 8: Обновить упоминание в CLAUDE.md**

Заменить строку в секции `### compat`:

```markdown
`TaczCompat`, `TaczIntegration` — мост к TACZ (сборка стволов, опознание, тип, индекс ганпака). Обвесы,
```

- [ ] **Step 9: Коммит**

```bash
git add -A
git commit -m "refactor(tacz): TaczWarehouseCompat -> TaczCompat + методы индекса ганпака

Имя со складом неверно после его вырезания. Добавлены методы, нужные китам:
перечень стволов и обвесов, слоты обвесов ствола, совместимость по тегам,
патрон, ёмкость магазина, режимы огня, тип ствола."
```

---

### Task 2: Чистая модель китов и парсинг `kits.json`

Модель без единого импорта Minecraft — иначе её нельзя покрыть тестами в `src/test`.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitAttachment.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitWeapon.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitFixedItem.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitDefinition.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/Loadout.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitConfig.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/kit/KitConfigTest.java`

**Interfaces:**
- Consumes: ничего.
- Produces:
  - `record KitAttachment(String id, String displayName, String minRank)`
  - `record KitWeapon(String id, String gunId, String displayName, String minRank, String fireMode, int magazines, List<String> allowedTeams, Map<String, List<KitAttachment>> attachments)`
  - `record KitFixedItem(String itemId, int count)`
  - `record KitDefinition(String roleId, List<KitWeapon> primary, List<KitWeapon> sidearm, List<KitFixedItem> fixed)`
  - `record Loadout(String primaryId, String sidearmId, Map<String,String> primaryAttachments, Map<String,String> sidearmAttachments)` с `static Loadout empty()`
  - `class KitConfig` с полями `int schemaVersion`, `Map<String, KitDefinition> kits`; методами `KitConfig normalized()`, `static KitConfig defaults()`, `static KitConfig fromJson(String)`, `String toJson()`

- [ ] **Step 1: Написать падающий тест**

Создать `src/test/java/ru/liko/pjmbasemod/common/kit/KitConfigTest.java`:

```java
package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitConfigTest {

    @Test
    void parsesMinimalKit() {
        String json = """
                { "schemaVersion": 1,
                  "kits": {
                    "sniper": {
                      "primary": [ { "id": "svd", "gunId": "tacz:svd", "magazines": 4 } ],
                      "sidearm": [ { "id": "pm", "gunId": "tacz:pm" } ],
                      "fixed":   [ { "itemId": "minecraft:bread", "count": 2 } ] } } }
                """;

        KitConfig config = KitConfig.fromJson(json).normalized();
        KitDefinition sniper = config.kits().get("sniper");

        assertNotNull(sniper);
        assertEquals("sniper", sniper.roleId());
        assertEquals(1, sniper.primary().size());
        assertEquals("svd", sniper.primary().getFirst().id());
        assertEquals("tacz:svd", sniper.primary().getFirst().gunId());
        assertEquals(4, sniper.primary().getFirst().magazines());
        assertEquals("pm", sniper.sidearm().getFirst().id());
        assertEquals(2, sniper.fixed().getFirst().count());
    }

    @Test
    void normalizeDropsEntriesWithBlankIdOrGun() {
        String json = """
                { "kits": { "assault": { "primary": [
                    { "id": "", "gunId": "tacz:ak47" },
                    { "id": "ak", "gunId": "" },
                    { "id": "  ", "gunId": "  " },
                    { "id": "good", "gunId": "tacz:ak47" } ] } } }
                """;

        KitDefinition assault = KitConfig.fromJson(json).normalized().kits().get("assault");

        assertEquals(1, assault.primary().size());
        assertEquals("good", assault.primary().getFirst().id());
    }

    @Test
    void normalizeDropsDuplicateIdsKeepingFirst() {
        String json = """
                { "kits": { "assault": { "primary": [
                    { "id": "ak", "gunId": "tacz:ak47", "displayName": "первый" },
                    { "id": "ak", "gunId": "tacz:ak74", "displayName": "второй" } ] } } }
                """;

        KitDefinition assault = KitConfig.fromJson(json).normalized().kits().get("assault");

        assertEquals(1, assault.primary().size());
        assertEquals("первый", assault.primary().getFirst().displayName());
    }

    @Test
    void normalizeClampsMagazinesAndTrimsIds() {
        String json = """
                { "kits": { "medic": { "primary": [
                    { "id": "  AKS  ", "gunId": "  tacz:aks74u  ", "magazines": 99 },
                    { "id": "pp", "gunId": "tacz:pp19", "magazines": -5 } ] } } }
                """;

        KitDefinition medic = KitConfig.fromJson(json).normalized().kits().get("medic");

        assertEquals("aks", medic.primary().getFirst().id());
        assertEquals("tacz:aks74u", medic.primary().getFirst().gunId());
        assertEquals(16, medic.primary().getFirst().magazines());
        assertEquals(0, medic.primary().get(1).magazines());
    }

    @Test
    void normalizeReplacesNullCollectionsWithEmpty() {
        String json = """
                { "kits": { "crew": { "primary": [ { "id": "a", "gunId": "tacz:x" } ] } } }
                """;

        KitDefinition crew = KitConfig.fromJson(json).normalized().kits().get("crew");

        assertNotNull(crew.sidearm());
        assertTrue(crew.sidearm().isEmpty());
        assertNotNull(crew.fixed());
        assertTrue(crew.fixed().isEmpty());
        assertNotNull(crew.primary().getFirst().attachments());
        assertNotNull(crew.primary().getFirst().allowedTeams());
    }

    @Test
    void normalizeKeepsAttachmentsAndLowercasesSlots() {
        String json = """
                { "kits": { "sniper": { "primary": [ { "id": "svd", "gunId": "tacz:svd",
                    "attachments": {
                      "SCOPE": [ { "id": "tacz:pso1" },
                                 { "id": "tacz:thermal", "minRank": "lieutenant" } ] } } ] } } }
                """;

        KitWeapon svd = KitConfig.fromJson(json).normalized().kits().get("sniper").primary().getFirst();

        List<KitAttachment> scope = svd.attachments().get("scope");
        assertNotNull(scope);
        assertEquals(2, scope.size());
        assertEquals("tacz:pso1", scope.getFirst().id());
        assertEquals("lieutenant", scope.get(1).minRank());
    }

    @Test
    void roundTripsThroughJson() {
        KitConfig original = KitConfig.fromJson("""
                { "kits": { "assault": { "primary": [ { "id": "ak", "gunId": "tacz:ak47",
                    "magazines": 3, "allowedTeams": ["team1"],
                    "attachments": { "muzzle": [ { "id": "tacz:silencer", "minRank": "sergeant" } ] } } ] } } }
                """).normalized();

        KitConfig reparsed = KitConfig.fromJson(original.toJson()).normalized();

        KitWeapon ak = reparsed.kits().get("assault").primary().getFirst();
        assertEquals("tacz:ak47", ak.gunId());
        assertEquals(3, ak.magazines());
        assertEquals(List.of("team1"), ak.allowedTeams());
        assertEquals("tacz:silencer", ak.attachments().get("muzzle").getFirst().id());
    }

    @Test
    void fromJsonOnGarbageReturnsEmptyConfig() {
        KitConfig config = KitConfig.fromJson("{ not json at all").normalized();
        assertNotNull(config.kits());
        assertTrue(config.kits().isEmpty());
    }

    @Test
    void defaultsCoverEveryRoleId() {
        KitConfig defaults = KitConfig.defaults().normalized();
        assertEquals(Map.of().getClass().isInstance(defaults.kits()), defaults.kits() != null);
        assertTrue(defaults.kits().containsKey("assault"));
        assertTrue(defaults.kits().containsKey("sniper"));
    }
}
```

- [ ] **Step 2: Запустить тест — убедиться, что падает**

Run: `./gradlew test --tests "ru.liko.pjmbasemod.common.kit.KitConfigTest"`
Expected: FAIL — компиляция не проходит, `KitConfig` не существует.

- [ ] **Step 3: Создать record'ы модели**

`KitAttachment.java`:

```java
package ru.liko.pjmbasemod.common.kit;

/**
 * Обвес, разрешённый на конкретном стволе.
 *
 * @param id         TACZ-id обвеса, напр. {@code tacz:pso1}
 * @param displayName отображаемое имя; пусто — берётся у TACZ на клиенте
 * @param minRank    минимальное звание; пусто — без ограничения
 */
public record KitAttachment(String id, String displayName, String minRank) {

    public KitAttachment {
        id = id == null ? "" : id.trim().toLowerCase(java.util.Locale.ROOT);
        displayName = displayName == null ? "" : displayName.trim();
        minRank = minRank == null ? "" : minRank.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public boolean isValid() {
        return !id.isBlank();
    }
}
```

`KitWeapon.java`:

```java
package ru.liko.pjmbasemod.common.kit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Запись оружия в пуле слота кита.
 *
 * @param id           уникальный внутри слота id записи (ссылка из {@link Loadout})
 * @param gunId        TACZ-id ствола, напр. {@code tacz:svd}
 * @param displayName  отображаемое имя; пусто — берётся у TACZ на клиенте
 * @param minRank      минимальное звание; пусто — без ограничения
 * @param fireMode     режим огня (AUTO/SEMI/BURST); пусто — дефолт ствола
 * @param magazines    число ЗАПАСНЫХ магазинов (сам ствол выдаётся полным)
 * @param allowedTeams id фракций, которым доступна запись; пусто — всем
 * @param attachments  белый список обвесов: слот TACZ → список разрешённых
 */
public record KitWeapon(String id, String gunId, String displayName, String minRank,
                        String fireMode, int magazines, List<String> allowedTeams,
                        Map<String, List<KitAttachment>> attachments) {

    /** Верхняя граница запасных магазинов: больше просто не влезет в инвентарь. */
    public static final int MAX_MAGAZINES = 16;

    public KitWeapon {
        id = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
        gunId = gunId == null ? "" : gunId.trim().toLowerCase(Locale.ROOT);
        displayName = displayName == null ? "" : displayName.trim();
        minRank = minRank == null ? "" : minRank.trim().toLowerCase(Locale.ROOT);
        fireMode = fireMode == null ? "" : fireMode.trim().toUpperCase(Locale.ROOT);
        magazines = Math.max(0, Math.min(MAX_MAGAZINES, magazines));

        List<String> teams = new ArrayList<>();
        if (allowedTeams != null) {
            for (String team : allowedTeams) {
                if (team == null || team.isBlank()) continue;
                teams.add(team.trim().toLowerCase(Locale.ROOT));
            }
        }
        allowedTeams = List.copyOf(teams);

        Map<String, List<KitAttachment>> slots = new LinkedHashMap<>();
        if (attachments != null) {
            attachments.forEach((slot, list) -> {
                if (slot == null || slot.isBlank() || list == null) return;
                List<KitAttachment> valid = new ArrayList<>();
                for (KitAttachment attachment : list) {
                    if (attachment != null && attachment.isValid()) valid.add(attachment);
                }
                if (!valid.isEmpty()) slots.put(slot.trim().toLowerCase(Locale.ROOT), List.copyOf(valid));
            });
        }
        attachments = Map.copyOf(slots);
    }

    public boolean isValid() {
        return !id.isBlank() && !gunId.isBlank();
    }

    /** Разрешена ли запись этой фракции. Пустой список команд — всем. */
    public boolean allowsTeam(String teamId) {
        if (allowedTeams.isEmpty()) return true;
        return teamId != null && allowedTeams.contains(teamId.toLowerCase(Locale.ROOT));
    }

    /** Разрешён ли обвес в этом слоте; {@code null} — не разрешён. */
    public KitAttachment attachment(String slot, String attachmentId) {
        List<KitAttachment> list = attachments.get(slot == null ? "" : slot.toLowerCase(Locale.ROOT));
        if (list == null || attachmentId == null) return null;
        String needle = attachmentId.toLowerCase(Locale.ROOT);
        for (KitAttachment attachment : list) {
            if (attachment.id().equals(needle)) return attachment;
        }
        return null;
    }
}
```

`KitFixedItem.java`:

```java
package ru.liko.pjmbasemod.common.kit;

import java.util.Locale;

/**
 * Невыбираемая часть кита: аптечка, еда, броня, инструмент роли.
 *
 * <p>Патроны сюда не пишутся никогда — они выводятся из {@link KitWeapon#magazines()}
 * и данных ствола, поэтому неверный калибр в конфиге невозможен по построению.</p>
 */
public record KitFixedItem(String itemId, int count) {

    public KitFixedItem {
        itemId = itemId == null ? "" : itemId.trim().toLowerCase(Locale.ROOT);
        count = Math.max(1, Math.min(64, count == 0 ? 1 : count));
    }

    public boolean isValid() {
        return !itemId.isBlank();
    }
}
```

`KitDefinition.java`:

```java
package ru.liko.pjmbasemod.common.kit;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Кит одной боевой роли: пулы выбираемого оружия и фиксированное снаряжение.
 *
 * @param roleId  id роли ({@code CombatRole.id()})
 * @param primary пул основного оружия
 * @param sidearm пул пистолетов
 * @param fixed   невыбираемое снаряжение
 */
public record KitDefinition(String roleId, List<KitWeapon> primary,
                            List<KitWeapon> sidearm, List<KitFixedItem> fixed) {

    public KitDefinition {
        roleId = roleId == null ? "" : roleId.trim().toLowerCase(Locale.ROOT);
        primary = dedupe(primary);
        sidearm = dedupe(sidearm);

        List<KitFixedItem> items = new ArrayList<>();
        if (fixed != null) {
            for (KitFixedItem item : fixed) {
                if (item != null && item.isValid()) items.add(item);
            }
        }
        fixed = List.copyOf(items);
    }

    /** Выкидывает невалидные записи и повторяющиеся id, сохраняя первое вхождение. */
    private static List<KitWeapon> dedupe(List<KitWeapon> source) {
        List<KitWeapon> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (source != null) {
            for (KitWeapon weapon : source) {
                if (weapon == null || !weapon.isValid()) continue;
                if (!seen.add(weapon.id())) continue;
                result.add(weapon);
            }
        }
        return List.copyOf(result);
    }

    /** Пул слота по имени: {@code "primary"} или {@code "sidearm"}. */
    public List<KitWeapon> pool(String slot) {
        return "sidearm".equalsIgnoreCase(slot) ? sidearm : primary;
    }

    /** Запись пула по id; {@code null} — нет такой. */
    public KitWeapon weapon(String slot, String weaponId) {
        if (weaponId == null) return null;
        String needle = weaponId.toLowerCase(Locale.ROOT);
        for (KitWeapon weapon : pool(slot)) {
            if (weapon.id().equals(needle)) return weapon;
        }
        return null;
    }

    public static KitDefinition empty(String roleId) {
        return new KitDefinition(roleId, List.of(), List.of(), List.of());
    }
}
```

`Loadout.java`:

```java
package ru.liko.pjmbasemod.common.kit;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Выбор игрока внутри кита роли: ссылки на id записей пула и выбранные обвесы по слотам.
 * NBT здесь не хранится — стволы собираются заново при каждой выдаче.
 */
public record Loadout(String primaryId, String sidearmId,
                      Map<String, String> primaryAttachments,
                      Map<String, String> sidearmAttachments) {

    public Loadout {
        primaryId = primaryId == null ? "" : primaryId.trim().toLowerCase(Locale.ROOT);
        sidearmId = sidearmId == null ? "" : sidearmId.trim().toLowerCase(Locale.ROOT);
        primaryAttachments = copyLower(primaryAttachments);
        sidearmAttachments = copyLower(sidearmAttachments);
    }

    private static Map<String, String> copyLower(Map<String, String> source) {
        Map<String, String> result = new LinkedHashMap<>();
        if (source != null) {
            source.forEach((slot, id) -> {
                if (slot == null || slot.isBlank() || id == null || id.isBlank()) return;
                result.put(slot.trim().toLowerCase(Locale.ROOT), id.trim().toLowerCase(Locale.ROOT));
            });
        }
        return Map.copyOf(result);
    }

    public static Loadout empty() {
        return new Loadout("", "", Map.of(), Map.of());
    }

    /** Обвесы слота: {@code "primary"} или {@code "sidearm"}. */
    public Map<String, String> attachments(String slot) {
        return "sidearm".equalsIgnoreCase(slot) ? sidearmAttachments : primaryAttachments;
    }

    /** Id записи слота: {@code "primary"} или {@code "sidearm"}. */
    public String weaponId(String slot) {
        return "sidearm".equalsIgnoreCase(slot) ? sidearmId : primaryId;
    }

    public Loadout withWeapon(String slot, String weaponId) {
        return "sidearm".equalsIgnoreCase(slot)
                ? new Loadout(primaryId, weaponId, primaryAttachments, Map.of())
                : new Loadout(weaponId, sidearmId, Map.of(), sidearmAttachments);
    }

    public Loadout withAttachment(String slot, String attachmentSlot, String attachmentId) {
        Map<String, String> updated = new LinkedHashMap<>(attachments(slot));
        if (attachmentId == null || attachmentId.isBlank()) {
            updated.remove(attachmentSlot == null ? "" : attachmentSlot.toLowerCase(Locale.ROOT));
        } else {
            updated.put(attachmentSlot.toLowerCase(Locale.ROOT), attachmentId);
        }
        return "sidearm".equalsIgnoreCase(slot)
                ? new Loadout(primaryId, sidearmId, primaryAttachments, updated)
                : new Loadout(primaryId, sidearmId, updated, sidearmAttachments);
    }
}
```

Обрати внимание: `withWeapon` сбрасывает обвесы своего слота — обвесы старого ствола на новом бессмысленны.

- [ ] **Step 4: Создать `KitConfig`**

```java
package ru.liko.pjmbasemod.common.kit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Gson-модель файла {@code config/pjmbasemod/kits/kits.json}.
 *
 * <p>Класс намеренно не знает про Minecraft: он покрыт юнит-тестами, а всё, что требует
 * загруженного мода (проверка существования ствола в ганпаке), делает {@code KitRegistry}.</p>
 */
public final class KitConfig {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting().disableHtmlEscaping().create();

    private int schemaVersion = 1;
    private Map<String, KitDefinition> kits = new LinkedHashMap<>();

    public KitConfig() {}

    public KitConfig(int schemaVersion, Map<String, KitDefinition> kits) {
        this.schemaVersion = schemaVersion;
        this.kits = kits == null ? new LinkedHashMap<>() : new LinkedHashMap<>(kits);
    }

    public int schemaVersion() { return schemaVersion; }

    public Map<String, KitDefinition> kits() { return kits; }

    /**
     * Возвращает нормализованную копию: ключи ролей в нижнем регистре, {@code roleId} каждого
     * кита проставлен по ключу, невалидные записи и дубликаты id выброшены, null-коллекции
     * заменены пустыми. Сами record'ы нормализуются в своих компактных конструкторах.
     */
    public KitConfig normalized() {
        Map<String, KitDefinition> result = new LinkedHashMap<>();
        if (kits != null) {
            kits.forEach((roleId, definition) -> {
                if (roleId == null || roleId.isBlank()) return;
                String key = roleId.trim().toLowerCase(Locale.ROOT);
                KitDefinition source = definition == null ? KitDefinition.empty(key) : definition;
                // roleId в файле не пишется — он и есть ключ карты; проставляем его здесь.
                result.put(key, new KitDefinition(key, source.primary(), source.sidearm(), source.fixed()));
            });
        }
        return new KitConfig(Math.max(1, schemaVersion), result);
    }

    /** Пустой кит на каждую боевую роль — чтобы файл сразу показывал структуру. */
    public static KitConfig defaults() {
        Map<String, KitDefinition> kits = new LinkedHashMap<>();
        for (String roleId : List.of("assault", "machine_gunner", "sniper", "medic", "pilot", "crew")) {
            kits.put(roleId, KitDefinition.empty(roleId));
        }
        return new KitConfig(1, kits);
    }

    /** Разбор JSON. Битый файл — пустой конфиг, а не исключение: реестр решит, что делать. */
    public static KitConfig fromJson(String json) {
        if (json == null || json.isBlank()) return new KitConfig();
        try {
            KitConfig parsed = GSON.fromJson(json, KitConfig.class);
            return parsed == null ? new KitConfig() : parsed;
        } catch (Exception e) {
            return new KitConfig();
        }
    }

    public String toJson() {
        return GSON.toJson(normalized());
    }
}
```

- [ ] **Step 5: Запустить тест — убедиться, что проходит**

Run: `./gradlew test --tests "ru.liko.pjmbasemod.common.kit.KitConfigTest"`
Expected: PASS, 9 тестов.

- [ ] **Step 6: Собрать целиком**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/kit src/test/java/ru/liko/pjmbasemod/common/kit
git commit -m "feat(kit): модель китов и парсинг kits.json

Чистые record'ы без импортов Minecraft: KitAttachment/KitWeapon/KitFixedItem/
KitDefinition/Loadout + Gson-модель KitConfig с нормализацией. Покрыто
KitConfigTest: отброс невалидных записей и дубликатов id, зажим magazines,
нижний регистр слотов обвесов, round-trip через JSON."
```

---

### Task 3: Ревалидация лоадаута

Сохранённый лоадаут может протухнуть: админ убрал ствол из пула, у игрока сбросилось звание после вайпа, обвес выпал из белого списка. Правило из спеки — молча падать на первую доступную запись, а не отказывать в выдаче.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitAccess.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/LoadoutValidator.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/kit/LoadoutValidationTest.java`

**Interfaces:**
- Consumes: `KitDefinition`, `KitWeapon`, `KitAttachment`, `Loadout` из задачи 2.
- Produces:
  - `interface KitAccess` с методами `boolean rankOk(String minRank)`, `boolean teamOk(KitWeapon weapon)`, `boolean attachmentFits(String gunId, String attachmentId)`
  - `class LoadoutValidator` с `static Loadout validate(KitDefinition kit, Loadout saved, KitAccess access)` и `static KitWeapon firstAvailable(List<KitWeapon> pool, KitAccess access)`

- [ ] **Step 1: Написать падающий тест**

Создать `src/test/java/ru/liko/pjmbasemod/common/kit/LoadoutValidationTest.java`:

```java
package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoadoutValidationTest {

    /** Доступ, у которого разрешено всё, кроме перечисленных званий и фракций. */
    private static KitAccess access(Set<String> deniedRanks, Set<String> deniedTeams) {
        return new KitAccess() {
            @Override public boolean rankOk(String minRank) {
                return minRank == null || minRank.isBlank() || !deniedRanks.contains(minRank);
            }
            @Override public boolean teamOk(KitWeapon weapon) {
                return weapon.allowedTeams().stream().noneMatch(deniedTeams::contains);
            }
            @Override public boolean attachmentFits(String gunId, String attachmentId) {
                return true;
            }
        };
    }

    private static KitAccess allowAll() {
        return access(Set.of(), Set.of());
    }

    private static KitWeapon weapon(String id, String minRank) {
        return new KitWeapon(id, "tacz:" + id, "", minRank, "", 2, List.of(), Map.of());
    }

    private static KitDefinition kit(List<KitWeapon> primary, List<KitWeapon> sidearm) {
        return new KitDefinition("sniper", primary, sidearm, List.of());
    }

    @Test
    void keepsValidSavedChoice() {
        KitDefinition definition = kit(List.of(weapon("svd", ""), weapon("m24", "")),
                                       List.of(weapon("pm", "")));
        Loadout saved = new Loadout("m24", "pm", Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(definition, saved, allowAll());

        assertEquals("m24", result.primaryId());
        assertEquals("pm", result.sidearmId());
    }

    @Test
    void fallsBackWhenSavedWeaponRemovedFromPool() {
        KitDefinition definition = kit(List.of(weapon("svd", "")), List.of(weapon("pm", "")));
        Loadout saved = new Loadout("deleted_gun", "pm", Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(definition, saved, allowAll());

        assertEquals("svd", result.primaryId());
    }

    @Test
    void fallsBackWhenSavedWeaponIsRankLocked() {
        KitDefinition definition = kit(List.of(weapon("svd", ""), weapon("m24", "lieutenant")),
                                       List.of(weapon("pm", "")));
        Loadout saved = new Loadout("m24", "pm", Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(definition, saved, access(Set.of("lieutenant"), Set.of()));

        assertEquals("svd", result.primaryId());
    }

    @Test
    void fallbackSkipsRankLockedAndTeamLockedEntries() {
        KitWeapon locked = weapon("m24", "major");
        KitWeapon foreign = new KitWeapon("mk18", "tacz:mk18", "", "", "", 2, List.of("team2"), Map.of());
        KitWeapon ok = weapon("svd", "");
        KitDefinition definition = kit(List.of(locked, foreign, ok), List.of());

        Loadout result = LoadoutValidator.validate(definition, Loadout.empty(),
                access(Set.of("major"), Set.of("team2")));

        assertEquals("svd", result.primaryId());
    }

    @Test
    void emptyIdWhenNothingAvailable() {
        KitDefinition definition = kit(List.of(weapon("m24", "major")), List.of());

        Loadout result = LoadoutValidator.validate(definition, Loadout.empty(),
                access(Set.of("major"), Set.of()));

        assertTrue(result.primaryId().isEmpty());
        assertTrue(result.sidearmId().isEmpty());
    }

    @Test
    void dropsAttachmentNotInWhitelist() {
        KitWeapon svd = new KitWeapon("svd", "tacz:svd", "", "", "", 2, List.of(),
                Map.of("scope", List.of(new KitAttachment("tacz:pso1", "", ""))));
        Loadout saved = new Loadout("svd", "", Map.of("scope", "tacz:thermal"), Map.of());

        Loadout result = LoadoutValidator.validate(kit(List.of(svd), List.of()), saved, allowAll());

        assertEquals("svd", result.primaryId());
        assertNull(result.primaryAttachments().get("scope"));
    }

    @Test
    void dropsRankLockedAttachment() {
        KitWeapon svd = new KitWeapon("svd", "tacz:svd", "", "", "", 2, List.of(),
                Map.of("scope", List.of(new KitAttachment("tacz:thermal", "", "lieutenant"))));
        Loadout saved = new Loadout("svd", "", Map.of("scope", "tacz:thermal"), Map.of());

        Loadout result = LoadoutValidator.validate(kit(List.of(svd), List.of()), saved,
                access(Set.of("lieutenant"), Set.of()));

        assertNull(result.primaryAttachments().get("scope"));
    }

    @Test
    void keepsAllowedAttachment() {
        KitWeapon svd = new KitWeapon("svd", "tacz:svd", "", "", "", 2, List.of(),
                Map.of("scope", List.of(new KitAttachment("tacz:pso1", "", ""))));
        Loadout saved = new Loadout("svd", "", Map.of("scope", "tacz:pso1"), Map.of());

        Loadout result = LoadoutValidator.validate(kit(List.of(svd), List.of()), saved, allowAll());

        assertEquals("tacz:pso1", result.primaryAttachments().get("scope"));
    }

    @Test
    void dropsAttachmentRejectedByTacz() {
        KitWeapon svd = new KitWeapon("svd", "tacz:svd", "", "", "", 2, List.of(),
                Map.of("scope", List.of(new KitAttachment("tacz:pso1", "", ""))));
        Loadout saved = new Loadout("svd", "", Map.of("scope", "tacz:pso1"), Map.of());

        KitAccess taczRejects = new KitAccess() {
            @Override public boolean rankOk(String minRank) { return true; }
            @Override public boolean teamOk(KitWeapon weapon) { return true; }
            @Override public boolean attachmentFits(String gunId, String attachmentId) { return false; }
        };

        Loadout result = LoadoutValidator.validate(kit(List.of(svd), List.of()), saved, taczRejects);

        assertNull(result.primaryAttachments().get("scope"));
    }

    @Test
    void attachmentsOfReplacedWeaponAreDropped() {
        KitWeapon svd = new KitWeapon("svd", "tacz:svd", "", "", "", 2, List.of(),
                Map.of("scope", List.of(new KitAttachment("tacz:pso1", "", ""))));
        // Сохранён удалённый ствол вместе с его прицелом — прицел не должен переехать на СВД.
        Loadout saved = new Loadout("deleted", "", Map.of("scope", "tacz:pso1"), Map.of());

        Loadout result = LoadoutValidator.validate(kit(List.of(svd), List.of()), saved, allowAll());

        assertEquals("svd", result.primaryId());
        assertTrue(result.primaryAttachments().isEmpty());
    }
}
```

- [ ] **Step 2: Запустить тест — убедиться, что падает**

Run: `./gradlew test --tests "ru.liko.pjmbasemod.common.kit.LoadoutValidationTest"`
Expected: FAIL — `KitAccess` и `LoadoutValidator` не существуют.

- [ ] **Step 3: Создать `KitAccess`**

```java
package ru.liko.pjmbasemod.common.kit;

/**
 * Проверки доступа, которые нужны валидатору лоадаута. Вынесены в интерфейс, чтобы
 * {@link LoadoutValidator} не зависел от Minecraft и покрывался юнит-тестами: на сервере
 * реализация ходит в {@code RankService}, {@code Teams} и {@code TaczCompat}.
 */
public interface KitAccess {

    /** Проходит ли игрок по званию. Пустой id звания — ограничения нет. */
    boolean rankOk(String minRank);

    /** Доступна ли запись фракции игрока. */
    boolean teamOk(KitWeapon weapon);

    /** Совместим ли обвес со стволом по данным ганпака. */
    boolean attachmentFits(String gunId, String attachmentId);
}
```

- [ ] **Step 4: Создать `LoadoutValidator`**

```java
package ru.liko.pjmbasemod.common.kit;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Приводит сохранённый лоадаут в соответствие с текущим китом и правами игрока.
 *
 * <p>Инвариант: реестр — единственный источник правды. Недоступная запись не приводит
 * к отказу в выдаче, а молча заменяется первой доступной. Так админ может резать пул
 * и менять {@code minRank}, не ломая сохранённые лоадауты игроков, а сброс звания после
 * вайпа не оставляет игрока с элитной винтовкой.</p>
 */
public final class LoadoutValidator {

    private LoadoutValidator() {}

    public static Loadout validate(KitDefinition kit, Loadout saved, KitAccess access) {
        Loadout source = saved == null ? Loadout.empty() : saved;
        KitDefinition definition = kit == null ? KitDefinition.empty("") : kit;

        KitWeapon primary = resolve(definition, "primary", source.primaryId(), access);
        KitWeapon sidearm = resolve(definition, "sidearm", source.sidearmId(), access);

        // Обвесы сохраняются только если ствол остался прежним: прицел от удалённого
        // ствола на подставленном по фоллбэку — не то, что игрок выбирал.
        boolean primaryKept = primary != null && primary.id().equals(source.primaryId());
        boolean sidearmKept = sidearm != null && sidearm.id().equals(source.sidearmId());

        return new Loadout(
                primary == null ? "" : primary.id(),
                sidearm == null ? "" : sidearm.id(),
                primaryKept ? validAttachments(primary, source.primaryAttachments(), access) : Map.of(),
                sidearmKept ? validAttachments(sidearm, source.sidearmAttachments(), access) : Map.of());
    }

    /** Сохранённая запись, если она ещё доступна; иначе первая доступная в пуле. */
    private static KitWeapon resolve(KitDefinition kit, String slot, String savedId, KitAccess access) {
        KitWeapon saved = kit.weapon(slot, savedId);
        if (saved != null && available(saved, access)) return saved;
        return firstAvailable(kit.pool(slot), access);
    }

    /** Первая запись пула, доступная игроку; {@code null} — доступных нет. */
    public static KitWeapon firstAvailable(List<KitWeapon> pool, KitAccess access) {
        if (pool == null) return null;
        for (KitWeapon weapon : pool) {
            if (available(weapon, access)) return weapon;
        }
        return null;
    }

    private static boolean available(KitWeapon weapon, KitAccess access) {
        return access.rankOk(weapon.minRank()) && access.teamOk(weapon);
    }

    /** Оставляет только обвесы из белого списка, проходящие по званию и совместимые со стволом. */
    private static Map<String, String> validAttachments(KitWeapon weapon,
                                                        Map<String, String> chosen,
                                                        KitAccess access) {
        Map<String, String> result = new LinkedHashMap<>();
        chosen.forEach((slot, attachmentId) -> {
            KitAttachment attachment = weapon.attachment(slot, attachmentId);
            if (attachment == null) return;
            if (!access.rankOk(attachment.minRank())) return;
            if (!access.attachmentFits(weapon.gunId(), attachment.id())) return;
            result.put(slot, attachment.id());
        });
        return Map.copyOf(result);
    }
}
```

- [ ] **Step 5: Запустить тест — убедиться, что проходит**

Run: `./gradlew test --tests "ru.liko.pjmbasemod.common.kit.LoadoutValidationTest"`
Expected: PASS, 10 тестов.

- [ ] **Step 6: Собрать целиком**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/kit src/test/java/ru/liko/pjmbasemod/common/kit
git commit -m "feat(kit): ревалидация лоадаута против кита и прав игрока

Недоступная запись не отказывает в выдаче, а падает на первую доступную.
Обвесы переносятся только при неизменившемся стволе. Проверки доступа
вынесены в интерфейс KitAccess, чтобы валидатор не знал про Minecraft."
```

---

### Task 4: Хранилище лоадаутов игроков

Спека требует JSON вместо `SavedData`. Класс чистый — файл передаётся параметром, поэтому тестируется на временном каталоге.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitLoadoutStore.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/kit/KitLoadoutStoreTest.java`

**Interfaces:**
- Consumes: `Loadout` из задачи 2.
- Produces: `class KitLoadoutStore` с
  - `KitLoadoutStore(Path file)`
  - `void load()`
  - `void saveIfDirty()`
  - `Loadout get(UUID playerId, String roleId)` — `Loadout.empty()`, если записи нет
  - `void put(UUID playerId, String nick, String roleId, Loadout loadout)`
  - `int playerCount()`

- [ ] **Step 1: Написать падающий тест**

```java
package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitLoadoutStoreTest {

    private static final UUID PLAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void missingFileGivesEmptyLoadout(@TempDir Path dir) {
        KitLoadoutStore store = new KitLoadoutStore(dir.resolve("loadouts.json"));
        store.load();

        assertEquals(Loadout.empty(), store.get(PLAYER, "sniper"));
        assertEquals(0, store.playerCount());
    }

    @Test
    void roundTripsThroughFile(@TempDir Path dir) {
        Path file = dir.resolve("loadouts.json");
        KitLoadoutStore store = new KitLoadoutStore(file);
        store.load();
        store.put(PLAYER, "Likonchik", "sniper",
                new Loadout("svd", "pm", Map.of("scope", "tacz:pso1"), Map.of()));
        store.saveIfDirty();

        assertTrue(Files.exists(file));

        KitLoadoutStore reloaded = new KitLoadoutStore(file);
        reloaded.load();
        Loadout result = reloaded.get(PLAYER, "sniper");

        assertEquals("svd", result.primaryId());
        assertEquals("pm", result.sidearmId());
        assertEquals("tacz:pso1", result.primaryAttachments().get("scope"));
        assertEquals(1, reloaded.playerCount());
    }

    @Test
    void keepsSeparateLoadoutPerRole(@TempDir Path dir) {
        KitLoadoutStore store = new KitLoadoutStore(dir.resolve("loadouts.json"));
        store.load();
        store.put(PLAYER, "Likonchik", "sniper", new Loadout("svd", "pm", Map.of(), Map.of()));
        store.put(PLAYER, "Likonchik", "medic", new Loadout("aks", "pm", Map.of(), Map.of()));

        assertEquals("svd", store.get(PLAYER, "sniper").primaryId());
        assertEquals("aks", store.get(PLAYER, "medic").primaryId());
        assertEquals(1, store.playerCount());
    }

    @Test
    void corruptFileYieldsEmptyStoreInsteadOfThrowing(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("loadouts.json");
        Files.writeString(file, "{ это не json", StandardCharsets.UTF_8);

        KitLoadoutStore store = new KitLoadoutStore(file);
        store.load();

        assertEquals(0, store.playerCount());
        assertEquals(Loadout.empty(), store.get(PLAYER, "sniper"));
    }

    @Test
    void saveIsSkippedWhenNothingChanged(@TempDir Path dir) {
        Path file = dir.resolve("loadouts.json");
        KitLoadoutStore store = new KitLoadoutStore(file);
        store.load();

        store.saveIfDirty();

        assertFalse(Files.exists(file), "чистый стор не должен создавать файл на пустом месте");
    }

    @Test
    void unknownRoleGivesEmptyLoadout(@TempDir Path dir) {
        KitLoadoutStore store = new KitLoadoutStore(dir.resolve("loadouts.json"));
        store.load();
        store.put(PLAYER, "Likonchik", "sniper", new Loadout("svd", "pm", Map.of(), Map.of()));

        assertEquals(Loadout.empty(), store.get(PLAYER, "pilot"));
    }

    @Test
    void nickIsPersistedForHumanReadability(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("loadouts.json");
        KitLoadoutStore store = new KitLoadoutStore(file);
        store.load();
        store.put(PLAYER, "Likonchik", "sniper", new Loadout("svd", "", Map.of(), Map.of()));
        store.saveIfDirty();

        assertTrue(Files.readString(file, StandardCharsets.UTF_8).contains("Likonchik"));
    }
}
```

- [ ] **Step 2: Запустить тест — убедиться, что падает**

Run: `./gradlew test --tests "ru.liko.pjmbasemod.common.kit.KitLoadoutStoreTest"`
Expected: FAIL — `KitLoadoutStore` не существует.

- [ ] **Step 3: Создать `KitLoadoutStore`**

```java
package ru.liko.pjmbasemod.common.kit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Лоадауты игроков в {@code config/pjmbasemod/kits/loadouts.json}.
 *
 * <p>Хранилище именно JSON, а не {@code SavedData}: файл должен читаться и правиться глазами.
 * Запись идёт по флагу «грязно» — лоадаут меняется только при нажатии «Экипировать»,
 * поэтому сохранений мало и батчинг не нужен.</p>
 *
 * <p>Класс не знает про Minecraft: путь к файлу приходит параметром, что делает его
 * тестируемым на временном каталоге.</p>
 */
public final class KitLoadoutStore {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting().disableHtmlEscaping().create();

    /** Gson-модель файла. Поля публичные — их читает и пишет только Gson. */
    private static final class FileModel {
        int schemaVersion = 1;
        Map<String, PlayerEntry> players = new LinkedHashMap<>();
    }

    private static final class PlayerEntry {
        /** Ник в файле кодом не читается — он для того, чтобы файл можно было править глазами. */
        String nick = "";
        Map<String, Loadout> roles = new LinkedHashMap<>();
    }

    private final Path file;
    private final Map<UUID, PlayerEntry> players = new LinkedHashMap<>();
    private boolean dirty;

    public KitLoadoutStore(Path file) {
        this.file = file;
    }

    /** Читает файл. Битый или отсутствующий — пустое хранилище, без исключения. */
    public synchronized void load() {
        players.clear();
        dirty = false;
        if (file == null || !Files.isRegularFile(file)) return;

        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            FileModel model = GSON.fromJson(reader, FileModel.class);
            if (model == null || model.players == null) return;
            model.players.forEach((rawId, entry) -> {
                if (rawId == null || entry == null) return;
                UUID id;
                try {
                    id = UUID.fromString(rawId.trim());
                } catch (IllegalArgumentException e) {
                    return;
                }
                PlayerEntry copy = new PlayerEntry();
                copy.nick = entry.nick == null ? "" : entry.nick;
                if (entry.roles != null) {
                    entry.roles.forEach((roleId, loadout) -> {
                        if (roleId == null || roleId.isBlank() || loadout == null) return;
                        copy.roles.put(roleId.trim().toLowerCase(Locale.ROOT), loadout);
                    });
                }
                players.put(id, copy);
            });
        } catch (Exception e) {
            // Битый файл не должен ронять сервер: игроки просто получат дефолтные лоадауты.
            players.clear();
        }
    }

    /** Пишет файл, если с последней записи что-то менялось. */
    public synchronized void saveIfDirty() {
        if (!dirty || file == null) return;
        FileModel model = new FileModel();
        players.forEach((id, entry) -> model.players.put(id.toString(), entry));
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(model, writer);
            }
            dirty = false;
        } catch (Exception e) {
            // Оставляем dirty — попробуем записать на следующем сохранении.
        }
    }

    /** Сохранённый лоадаут; {@link Loadout#empty()}, если записи нет. */
    public synchronized Loadout get(UUID playerId, String roleId) {
        if (playerId == null || roleId == null || roleId.isBlank()) return Loadout.empty();
        PlayerEntry entry = players.get(playerId);
        if (entry == null) return Loadout.empty();
        Loadout loadout = entry.roles.get(roleId.trim().toLowerCase(Locale.ROOT));
        return loadout == null ? Loadout.empty() : loadout;
    }

    public synchronized void put(UUID playerId, String nick, String roleId, Loadout loadout) {
        if (playerId == null || roleId == null || roleId.isBlank() || loadout == null) return;
        PlayerEntry entry = players.computeIfAbsent(playerId, id -> new PlayerEntry());
        if (nick != null && !nick.isBlank()) entry.nick = nick;
        entry.roles.put(roleId.trim().toLowerCase(Locale.ROOT), loadout);
        dirty = true;
    }

    public synchronized int playerCount() {
        return players.size();
    }
}
```

- [ ] **Step 4: Запустить тест — убедиться, что проходит**

Run: `./gradlew test --tests "ru.liko.pjmbasemod.common.kit.KitLoadoutStoreTest"`
Expected: PASS, 7 тестов.

- [ ] **Step 5: Собрать целиком**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Коммит**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/kit src/test/java/ru/liko/pjmbasemod/common/kit
git commit -m "feat(kit): JSON-хранилище лоадаутов игроков

loadouts.json вместо SavedData — файл должен читаться и правиться глазами.
Запись по флагу «грязно», битый файл не роняет сервер. Путь приходит
параметром, поэтому покрыто тестами на @TempDir."
```

---

### Task 5: Реестр китов и права

MC-зависимая обёртка над `KitConfig`: пути через `FMLPaths`, TACZ-фильтрация неизвестных стволов, логирование.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitRegistry.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitPermissions.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java` (в `onServerStarted`)
- Modify: `src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java` (секция `kits` в reload)

**Interfaces:**
- Consumes: `KitConfig`, `KitDefinition`, `KitWeapon` (задача 2); `TaczCompat` (задача 1).
- Produces:
  - `KitRegistry.get()` → синглтон; `int reload()` → число загруженных китов; `KitDefinition kit(String roleId)`; `KitConfig config()`; `void applyAndSave(KitConfig updated)`; `KitLoadoutStore loadouts()`
  - `KitPermissions.ADMIN` — нода `pjmbasemod.kit.admin`; `boolean can(ServerPlayer, PermissionNode<Boolean>)`

- [ ] **Step 1: Создать `KitPermissions`**

По образцу `GaragePermissions`:

```java
package ru.liko.pjmbasemod.common.kit;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.permission.PermissionReady;

/**
 * Ноды прав системы китов.
 *
 * <ul>
 *   <li>{@code pjmbasemod.kit.admin} — редактор китов (по умолчанию OP&nbsp;2).</li>
 * </ul>
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class KitPermissions {

    public static final PermissionNode<Boolean> ADMIN = new PermissionNode<>(
            Pjmbasemod.MODID, "kit.admin", PermissionTypes.BOOLEAN,
            (player, uuid, ctx) -> player != null && player.hasPermissions(2));

    private KitPermissions() {}

    @SubscribeEvent
    public static void onGatherNodes(PermissionGatherEvent.Nodes event) {
        event.addNodes(ADMIN);
    }

    public static boolean can(ServerPlayer player, PermissionNode<Boolean> node) {
        if (player == null) return false;
        // До PlayerLoggedInEvent capability LuckPerms ещё не инициализирована — откат к дефолту ноды.
        if (!PermissionReady.isReady(player)) {
            return Boolean.TRUE.equals(node.getDefaultResolver().resolve(player, player.getUUID()));
        }
        return Boolean.TRUE.equals(PermissionAPI.getPermission(player, node));
    }
}
```

- [ ] **Step 2: Создать `KitRegistry`**

```java
package ru.liko.pjmbasemod.common.kit;

import net.neoforged.fml.loading.FMLPaths;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.role.CombatRole;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Каталог китов из {@code config/pjmbasemod/kits/kits.json} и хранилище лоадаутов рядом.
 *
 * <p>Разбор и нормализация живут в {@link KitConfig} (без Minecraft, покрыто тестами);
 * этот класс добавляет пути, логирование и TACZ-фильтрацию — выкидывает записи, чьих
 * стволов нет в ганпаке, чтобы игрок не выбирал несуществующее оружие.</p>
 */
public final class KitRegistry {

    private static final KitRegistry INSTANCE = new KitRegistry();

    private volatile KitConfig config = KitConfig.defaults().normalized();
    private final KitLoadoutStore loadouts = new KitLoadoutStore(loadoutsFile());
    private boolean loaded;

    private KitRegistry() {}

    public static KitRegistry get() {
        if (!INSTANCE.loaded) INSTANCE.reload();
        return INSTANCE;
    }

    private static Path directory() {
        return FMLPaths.CONFIGDIR.get().resolve(Pjmbasemod.MODID).resolve("kits");
    }

    private static Path kitsFile() {
        return directory().resolve("kits.json");
    }

    private static Path loadoutsFile() {
        return directory().resolve("loadouts.json");
    }

    /** Перечитывает каталог и лоадауты. Возвращает число китов с хотя бы одной записью оружия. */
    public synchronized int reload() {
        loaded = true;
        Path file = kitsFile();
        try {
            Files.createDirectories(directory());
            if (!Files.isRegularFile(file)) {
                config = KitConfig.defaults().normalized();
                Files.writeString(file, config.toJson(), StandardCharsets.UTF_8);
                Pjmbasemod.LOGGER.info("Киты: создан пустой конфиг {}", file);
            } else {
                String raw = Files.readString(file, StandardCharsets.UTF_8);
                config = filterByTacz(KitConfig.fromJson(raw).normalized());
            }
        } catch (Exception e) {
            // Битый конфиг не роняет сервер: в памяти остаётся предыдущий каталог.
            Pjmbasemod.LOGGER.error("Киты: не удалось загрузить {} — оставлен предыдущий каталог", file, e);
        }

        loadouts.load();

        int filled = 0;
        for (KitDefinition kit : config.kits().values()) {
            if (!kit.primary().isEmpty() || !kit.sidearm().isEmpty()) filled++;
        }
        Pjmbasemod.LOGGER.info("Киты: загружено {} настроенных классов", filled);
        return filled;
    }

    /**
     * Выкидывает записи, чьих стволов нет в ганпаке, и сверяет тип ствола со слотом.
     * Без TACZ фильтрация пропускается целиком — иначе на сервере без мода вычистился бы
     * весь конфиг и админ потерял бы настройки.
     */
    private static KitConfig filterByTacz(KitConfig source) {
        if (!TaczCompat.isLoaded()) return source;

        Map<String, KitDefinition> result = new LinkedHashMap<>();
        source.kits().forEach((roleId, kit) -> result.put(roleId, new KitDefinition(
                roleId,
                filterPool(roleId, "primary", kit.primary()),
                filterPool(roleId, "sidearm", kit.sidearm()),
                kit.fixed())));
        return new KitConfig(source.schemaVersion(), result);
    }

    private static List<KitWeapon> filterPool(String roleId, String slot, List<KitWeapon> pool) {
        List<KitWeapon> result = new ArrayList<>();
        for (KitWeapon weapon : pool) {
            if (!TaczCompat.gunExists(weapon.gunId())) {
                Pjmbasemod.LOGGER.warn("Киты: {}/{}/{} — ствол '{}' не найден в ганпаке, запись пропущена",
                        roleId, slot, weapon.id(), weapon.gunId());
                continue;
            }
            warnOnSlotTypeMismatch(roleId, slot, weapon);
            result.add(filterAttachments(roleId, slot, weapon));
        }
        return result;
    }

    /**
     * Если админ положит в слот пистолета ствол, который TACZ считает основным (или наоборот),
     * {@code WeaponLimitService} начнёт пускать лишний ствол. Не запрещаем — предупреждаем.
     */
    private static void warnOnSlotTypeMismatch(String roleId, String slot, KitWeapon weapon) {
        String type = TaczCompat.gunTypeById(weapon.gunId());
        if (type.isBlank()) return;
        boolean secondaryType = ru.liko.pjmbasemod.Config.isSecondaryGunType(type);
        boolean sidearmSlot = "sidearm".equals(slot);
        if (secondaryType != sidearmSlot) {
            Pjmbasemod.LOGGER.warn("Киты: {}/{}/{} — тип ствола '{}' не совпадает со слотом,"
                            + " лимит переноса оружия может пустить лишний ствол",
                    roleId, slot, weapon.id(), type);
        }
    }

    /** Оставляет только обвесы, которые ганпак считает совместимыми с этим стволом. */
    private static KitWeapon filterAttachments(String roleId, String slot, KitWeapon weapon) {
        Map<String, List<KitAttachment>> slots = new LinkedHashMap<>();
        weapon.attachments().forEach((attachSlot, list) -> {
            List<KitAttachment> valid = new ArrayList<>();
            for (KitAttachment attachment : list) {
                if (TaczCompat.attachmentFits(weapon.gunId(), attachment.id())) {
                    valid.add(attachment);
                } else {
                    Pjmbasemod.LOGGER.warn("Киты: {}/{}/{} — обвес '{}' не подходит к '{}', пропущен",
                            roleId, slot, weapon.id(), attachment.id(), weapon.gunId());
                }
            }
            if (!valid.isEmpty()) slots.put(attachSlot, valid);
        });
        return new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), weapon.minRank(),
                weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), slots);
    }

    /** Кит роли; пустой кит, если роль не настроена. */
    public KitDefinition kit(@Nullable String roleId) {
        if (roleId == null || roleId.isBlank()) return KitDefinition.empty("");
        KitDefinition kit = config.kits().get(roleId.trim().toLowerCase(Locale.ROOT));
        return kit == null ? KitDefinition.empty(roleId) : kit;
    }

    public KitDefinition kit(@Nullable CombatRole role) {
        return kit(role == null ? null : role.id());
    }

    public KitConfig config() {
        return config;
    }

    public KitLoadoutStore loadouts() {
        return loadouts;
    }

    /** Применяет правку редактора и немедленно пишет файл. */
    public synchronized void applyAndSave(KitConfig updated) {
        if (updated == null) return;
        config = updated.normalized();
        try {
            Files.createDirectories(directory());
            Files.writeString(kitsFile(), config.toJson(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Pjmbasemod.LOGGER.error("Киты: не удалось сохранить {}", kitsFile(), e);
        }
    }
}
```

- [ ] **Step 3: Подключить reload на старте сервера**

В `PjmServerEvents.onServerStarted`, рядом с остальными реестрами (после `VehicleRegistry.get().reload();`):

```java
        ru.liko.pjmbasemod.common.kit.KitRegistry.get().reload();
```

- [ ] **Step 4: Добавить секцию `kits` в `/pjm config reload`**

В `PjmCommands` расширить массив секций:

```java
    private static final String[] CONFIG_SECTIONS = {"all", "general", "vehicles", "kits", "ranks", "roles", "inventory", "skins", "events", "missiles"};
```

И добавить блок в `reloadConfig` (после блока `vehicles`):

```java
        if (all || section.equalsIgnoreCase("kits")) {
            int count = ru.liko.pjmbasemod.common.kit.KitRegistry.get().reload();
            report.append("киты: настроенных классов ").append(count).append("; ");
            sections++;
        }
```

Обновить сообщение об ошибке в конце метода:

```java
            source.sendFailure(Component.literal("Неизвестная секция '" + section
                    + "'. Используй all, general, vehicles, kits, ranks, roles, inventory, skins, events или missiles."));
```

И javadoc метода:

```java
     * подсистема (vehicles/kits/ranks/roles/inventory). Зеркалит логику {@code onServerStarted}.
```

- [ ] **Step 5: Собрать**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Коммит**

```bash
git add -A
git commit -m "feat(kit): реестр китов и нода прав редактора

KitRegistry поверх KitConfig: пути, логирование, TACZ-фильтрация (неизвестный
ствол и несовместимый обвес выкидываются с варнингом, несовпадение типа ствола
со слотом — предупреждение). Без TACZ фильтрация пропускается, чтобы не стереть
настройки админа. Секция kits в /pjm config reload."
```

---

### Task 6: Выдача кита

Единственная точка выдачи и оба её вызывателя: хук респавна и (позже) меню.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitManager.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/basezone/BaseZoneManager.java` (публичный `isInsideOwnZone`)
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java` (хук `PlayerRespawnEvent`)

**Interfaces:**
- Consumes: `KitRegistry`, `LoadoutValidator`, `KitAccess`, `Loadout`, `KitDefinition` (задачи 2–5); `TaczCompat` (задача 1).
- Produces:
  - `KitManager.Reason` — enum `RESPAWN`, `MENU`
  - `static void issue(ServerPlayer player, Reason reason)`
  - `static KitAccess accessFor(ServerPlayer player)`
  - `static Loadout currentLoadout(ServerPlayer player)`
  - `static boolean canOpenMenu(ServerPlayer player)`
  - `static Component menuDenialReason(ServerPlayer player)`
  - `static void onRespawn(PlayerEvent.PlayerRespawnEvent event)`
  - `BaseZoneManager.isInsideOwnZone(ServerPlayer)` → boolean

- [ ] **Step 1: Вынести проверку зоны в публичный метод**

В `BaseZoneManager` добавить (рядом с `onPlayerLogout`):

```java
    /**
     * Находится ли игрок внутри зоны базы своей фракции (или союзной).
     *
     * <p>Проверка вхождения нужна не только защите зоны: на ней держится гейт меню кита.
     * Спектейтор и creative считаются внутри, если координаты внутри — экран им не запрещаем.</p>
     */
    public static boolean isInsideOwnZone(ServerPlayer player) {
        if (player == null) return false;
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        String dimension = player.serverLevel().dimension().location().toString();
        BaseZone zone = BaseZoneSavedData.get(server).findZoneAt(dimension, player.blockPosition());
        if (zone == null) return false;
        String team = Teams.resolvePlayerTeamId(player);
        return Alliances.friendly(server, zone.owner(), team);
    }
```

- [ ] **Step 2: Создать `KitManager`**

```java
package ru.liko.pjmbasemod.common.kit;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.basezone.BaseZoneManager;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.faction.BrigService;
import ru.liko.pjmbasemod.common.inventory.InventoryLimitRegistry;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Выдача кита — единственная точка, через которую снаряжение попадает игроку в руки.
 * Оба пути (респавн и меню на базе) идут сюда, чтобы правила не разъезжались.
 */
public final class KitManager {

    /** Зачем выдаём: влияет только на сообщение игроку, набор предметов одинаков. */
    public enum Reason { RESPAWN, MENU }

    private KitManager() {}

    // ---------------------------------------------------------------- доступ

    /** Проверки доступа этого игрока для {@link LoadoutValidator}. */
    public static KitAccess accessFor(ServerPlayer player) {
        String team = Teams.resolvePlayerTeamId(player);
        return new KitAccess() {
            @Override public boolean rankOk(String minRank) {
                return RankService.meetsMinRank(player, minRank);
            }
            @Override public boolean teamOk(KitWeapon weapon) {
                return weapon.allowsTeam(team);
            }
            @Override public boolean attachmentFits(String gunId, String attachmentId) {
                return TaczCompat.attachmentFits(gunId, attachmentId);
            }
        };
    }

    /** Актуальный лоадаут игрока: сохранённый, приведённый к текущему киту и правам. */
    public static Loadout currentLoadout(ServerPlayer player) {
        CombatRole role = RoleService.currentRole(player);
        if (role == null) return Loadout.empty();
        KitDefinition kit = KitRegistry.get().kit(role);
        Loadout saved = KitRegistry.get().loadouts().get(player.getUUID(), role.id());
        return LoadoutValidator.validate(kit, saved, accessFor(player));
    }

    // ---------------------------------------------------------------- гейты меню

    /** Можно ли открыть меню кита прямо сейчас. */
    public static boolean canOpenMenu(ServerPlayer player) {
        return menuDenialReason(player) == null;
    }

    /** Причина отказа в открытии меню; {@code null} — можно открывать. */
    @Nullable
    public static Component menuDenialReason(ServerPlayer player) {
        if (player == null) return Component.translatable("gui.pjmbasemod.kit.denied.generic");
        if (!TaczCompat.isLoaded()) return Component.translatable("gui.pjmbasemod.kit.denied.no_tacz");
        if (RoleService.currentRole(player) == null) {
            return Component.translatable("gui.pjmbasemod.kit.denied.no_faction");
        }
        if (BrigService.isJailed(player)) return Component.translatable("gui.pjmbasemod.brig.blocked");
        if (!BaseZoneManager.isInsideOwnZone(player)) {
            return Component.translatable("gui.pjmbasemod.kit.denied.not_in_base");
        }
        return null;
    }

    // ---------------------------------------------------------------- выдача

    /**
     * Выдаёт кит: чистит инвентарь (кроме предметов из пула {@code deathKeep}) и раскладывает
     * стволы, магазины и фиксированное снаряжение. Молча ничего не делает, если у игрока нет
     * роли — вне фракции кита не существует.
     */
    public static void issue(ServerPlayer player, Reason reason) {
        if (player == null) return;
        CombatRole role = RoleService.currentRole(player);
        if (role == null) return;

        KitDefinition kit = KitRegistry.get().kit(role);
        Loadout loadout = currentLoadout(player);

        clearInventoryKeepingDeathPool(player);

        Inventory inventory = player.getInventory();
        Set<Integer> locked = new HashSet<>(InventoryLimitRegistry.get().config().lockedSlots());

        List<ItemStack> extras = new ArrayList<>();
        placeWeapon(player, inventory, locked, kit, loadout, "primary", 0, extras);
        placeWeapon(player, inventory, locked, kit, loadout, "sidearm", 1, extras);

        for (KitFixedItem item : kit.fixed()) {
            ItemStack stack = resolveFixed(item);
            if (stack.isEmpty()) continue;
            if (equipAsArmor(player, stack)) continue;
            extras.add(stack);
        }

        int dropped = distribute(inventory, locked, extras);
        if (dropped > 0) {
            // Кит, не влезающий в инвентарь, — ошибка конфига, а не игровая ситуация.
            Pjmbasemod.LOGGER.warn("Киты: кит роли '{}' не поместился в инвентарь, {} предмет(ов) отброшено",
                    role.id(), dropped);
        }

        if (reason == Reason.MENU) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.kit.equipped"), true);
        }
    }

    /** Ставит ствол слота в фиксированный слот хотбара; магазины уходят в общий список. */
    private static void placeWeapon(ServerPlayer player, Inventory inventory, Set<Integer> locked,
                                    KitDefinition kit, Loadout loadout, String slot,
                                    int hotbarSlot, List<ItemStack> extras) {
        KitWeapon weapon = kit.weapon(slot, loadout.weaponId(slot));
        if (weapon == null) return;

        Map<String, String> attachments = loadout.attachments(slot);
        int magazineSize = TaczCompat.magazineSize(weapon.gunId());
        ItemStack gun = TaczCompat.createGun(player.registryAccess(), weapon.gunId(), magazineSize,
                weapon.fireMode().isBlank() ? null : weapon.fireMode(), null, attachments, 1);
        if (gun.isEmpty()) return;

        if (locked.contains(hotbarSlot)) {
            extras.add(gun);
        } else {
            inventory.setItem(hotbarSlot, gun);
        }

        // Запасные магазины: патрон и его количество берутся у ствола, а не из конфига.
        String ammoId = TaczCompat.ammoId(weapon.gunId());
        if (ammoId.isBlank() || magazineSize <= 0) return;
        ResourceLocation ammo = ResourceLocation.tryParse(ammoId);
        if (ammo == null) return;
        for (int i = 0; i < weapon.magazines(); i++) {
            ItemStack stack = TaczCompat.createStack(ammo, magazineSize);
            if (!stack.isEmpty()) extras.add(stack);
        }
    }

    /** Собирает фиксированный предмет по registry-id; TACZ-id тоже поддерживается. */
    private static ItemStack resolveFixed(KitFixedItem item) {
        ResourceLocation id = ResourceLocation.tryParse(item.itemId());
        if (id == null) return ItemStack.EMPTY;
        ItemStack tacz = TaczCompat.createStack(id, item.count());
        if (!tacz.isEmpty()) return tacz;
        var vanilla = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        return vanilla == null ? ItemStack.EMPTY : new ItemStack(vanilla, item.count());
    }

    /** Надевает броню в её слот. true — предмет пристроен и в инвентарь не идёт. */
    private static boolean equipAsArmor(ServerPlayer player, ItemStack stack) {
        EquipmentSlot slot = player.getEquipmentSlotForItem(stack);
        if (slot == null || !slot.isArmor()) return false;
        if (!player.getItemBySlot(slot).isEmpty()) return false;
        player.setItemSlot(slot, stack);
        return true;
    }

    /** Раскладывает предметы по свободным незаблокированным слотам. Возвращает число непоместившихся. */
    private static int distribute(Inventory inventory, Set<Integer> locked, List<ItemStack> stacks) {
        int dropped = 0;
        for (ItemStack stack : stacks) {
            boolean placed = false;
            for (int slot = 0; slot < inventory.items.size(); slot++) {
                if (locked.contains(slot)) continue;
                if (!inventory.getItem(slot).isEmpty()) continue;
                inventory.setItem(slot, stack);
                placed = true;
                break;
            }
            if (!placed) dropped++;
        }
        return dropped;
    }

    /**
     * Чистит инвентарь, сохраняя предметы из пула {@code deathKeep}: полная очистка стёрла бы
     * их и обнулила подсистему сохранения предметов при смерти.
     */
    private static void clearInventoryKeepingDeathPool(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) continue;
            if (isDeathKeepItem(stack)) continue;
            inventory.setItem(slot, ItemStack.EMPTY);
        }
    }

    /** Входит ли предмет в пул {@code deathKeep} (id или тег с префиксом '#'). */
    private static boolean isDeathKeepItem(ItemStack stack) {
        if (!Config.isDeathKeepEnabled()) return false;
        ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) return false;
        for (String entry : Config.getDeathKeepItems()) {
            if (entry == null || entry.isBlank()) continue;
            if (entry.startsWith("#")) {
                ResourceLocation tag = ResourceLocation.tryParse(entry.substring(1));
                if (tag != null && stack.is(net.minecraft.tags.ItemTags.create(tag))) return true;
            } else if (entry.equalsIgnoreCase(id.toString())) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- хук респавна

    /**
     * Автовыдача на любом респавне, включая спавн на рации. Вызывается ПОСЛЕ
     * {@code RadioSpawnManager.onRespawn}, чтобы кит не выдавался до телепорта.
     * Арестанту кит выдаётся: иначе освободившийся выходит из камеры голым.
     */
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            issue(player, Reason.RESPAWN);
        }
    }
}
```

- [ ] **Step 3: Проверить и при необходимости добавить недостающие API**

Метод `BrigService.isJailed(ServerPlayer)` и геттеры `Config.isDeathKeepEnabled()` / `Config.getDeathKeepItems()` должны существовать.

Run: `grep -n "isJailed" src/main/java/ru/liko/pjmbasemod/common/faction/BrigService.java; grep -n "DeathKeep" src/main/java/ru/liko/pjmbasemod/Config.java`

Если метода `isJailed` нет — добавить в `BrigService` тонкую обёртку над существующей проверкой активного приговора (по образцу того, как `GarageManager.garageAccessDenied` уже спрашивает у `BrigService`). Если геттеров `deathKeep` нет под этими именами — использовать фактические имена из `Config`.

- [ ] **Step 4: Подключить хук респавна**

В `PjmServerEvents` найти метод, где уже вызывается `RadioSpawnManager.onRespawn`, и добавить последней строкой:

```java
        ru.liko.pjmbasemod.common.kit.KitManager.onRespawn(event);
```

Порядок важен: кит выдаётся после телепорта на точку возрождения.

- [ ] **Step 5: Добавить ключи локализации отказов**

Во все пять языковых файлов (значения ниже — для `ru_ru`, остальные перевести):

```json
  "gui.pjmbasemod.kit.denied.generic": "§cСнаряжение сейчас недоступно.",
  "gui.pjmbasemod.kit.denied.no_tacz": "§cСистема снаряжения требует установленного TACZ.",
  "gui.pjmbasemod.kit.denied.no_faction": "§cСначала выбери фракцию.",
  "gui.pjmbasemod.kit.denied.not_in_base": "§cПереодеться можно только в зоне своей базы.",
  "gui.pjmbasemod.kit.equipped": "Снаряжение выдано",
```

- [ ] **Step 6: Собрать**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Коммит**

```bash
git add -A
git commit -m "feat(kit): выдача кита и автовыдача на респавне

KitManager.issue — единственная точка выдачи. Инвентарь чистится с сохранением
пула deathKeep, броня надевается в свои слоты, заблокированные слоты
пропускаются, патроны выводятся из данных ствола. Гейты меню: фракция, зона
своей базы, не на гауптвахте, TACZ установлен. BaseZoneManager.isInsideOwnZone
вынесен в публичный API."
```

---

### Task 7: Сеть, клиентское зеркало и бинд

Четыре пакета игрока (админские — в задаче 10), маршрутизация через прокси, клиентский стейт и клавиша.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitSnapshot.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/RequestKitPacket.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/OpenKitPacket.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/KitApplyPacket.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/KitSyncPacket.java`
- Create: `src/client/java/ru/liko/pjmbasemod/client/kit/ClientKitState.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java` (`VERSION` → 72, регистрация)
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/ClientPacketProxy.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/input/ModKeyBindings.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/event/ClientEvents.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/kit/KitManager.java` (построение снапшота, обработка применения)

**Interfaces:**
- Consumes: `KitManager`, `KitRegistry`, `Loadout`, `KitDefinition` (задачи 2–6).
- Produces:
  - `record KitSnapshot(String roleId, Loadout current, List<WeaponView> primary, List<WeaponView> sidearm, boolean canEdit)`
  - `record KitSnapshot.WeaponView(String id, String gunId, String displayName, int magazines, boolean locked, String lockReason, Map<String, List<AttachmentView>> attachments)`
  - `record KitSnapshot.AttachmentView(String id, String displayName, boolean locked, String lockReason)`
  - `static void KitSnapshot.write(RegistryFriendlyByteBuf, KitSnapshot)` / `static KitSnapshot read(RegistryFriendlyByteBuf)`
  - `KitManager.buildSnapshot(ServerPlayer)` → `KitSnapshot`
  - `KitManager.handleOpenRequest(ServerPlayer)`, `KitManager.handleApply(ServerPlayer, Loadout)`
  - `ClientKitState.snapshot()`, `.draft()`, `.setDraft(Loadout)`, `.update(KitSnapshot)`, `.reset()`

- [ ] **Step 1: Создать `KitSnapshot` с кодеком**

`lockReason` едет строкой-ключом локализации, а не `Component`: клиент сам переведёт, а строку проще писать в буфер.

```java
package ru.liko.pjmbasemod.common.kit;

import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Снимок кита текущей роли игрока для экрана.
 *
 * <p>Едет только то, что знает сервер: доступность, причина блокировки, сохранённый выбор.
 * Имя ствола, иконку и статы клиент берёт у TACZ по {@code gunId} — в пакете их нет.</p>
 */
public record KitSnapshot(String roleId, Loadout current,
                          List<WeaponView> primary, List<WeaponView> sidearm,
                          boolean canEdit) {

    /** {@code lockReason} — ключ локализации либо пустая строка. */
    public record WeaponView(String id, String gunId, String displayName, int magazines,
                             boolean locked, String lockReason,
                             Map<String, List<AttachmentView>> attachments) {}

    public record AttachmentView(String id, String displayName, boolean locked, String lockReason) {}

    public static KitSnapshot empty() {
        return new KitSnapshot("", Loadout.empty(), List.of(), List.of(), false);
    }

    public List<WeaponView> pool(String slot) {
        return "sidearm".equalsIgnoreCase(slot) ? sidearm : primary;
    }

    public static void write(RegistryFriendlyByteBuf buf, KitSnapshot snapshot) {
        buf.writeUtf(snapshot.roleId, 64);
        writeLoadout(buf, snapshot.current);
        writePool(buf, snapshot.primary);
        writePool(buf, snapshot.sidearm);
        buf.writeBoolean(snapshot.canEdit);
    }

    public static KitSnapshot read(RegistryFriendlyByteBuf buf) {
        String roleId = buf.readUtf(64);
        Loadout current = readLoadout(buf);
        List<WeaponView> primary = readPool(buf);
        List<WeaponView> sidearm = readPool(buf);
        boolean canEdit = buf.readBoolean();
        return new KitSnapshot(roleId, current, primary, sidearm, canEdit);
    }

    public static void writeLoadout(RegistryFriendlyByteBuf buf, Loadout loadout) {
        buf.writeUtf(loadout.primaryId(), 64);
        buf.writeUtf(loadout.sidearmId(), 64);
        writeStringMap(buf, loadout.primaryAttachments());
        writeStringMap(buf, loadout.sidearmAttachments());
    }

    public static Loadout readLoadout(RegistryFriendlyByteBuf buf) {
        String primaryId = buf.readUtf(64);
        String sidearmId = buf.readUtf(64);
        Map<String, String> primaryAttachments = readStringMap(buf);
        Map<String, String> sidearmAttachments = readStringMap(buf);
        return new Loadout(primaryId, sidearmId, primaryAttachments, sidearmAttachments);
    }

    private static void writeStringMap(RegistryFriendlyByteBuf buf, Map<String, String> map) {
        buf.writeVarInt(map.size());
        map.forEach((key, value) -> {
            buf.writeUtf(key, 32);
            buf.writeUtf(value, 128);
        });
    }

    private static Map<String, String> readStringMap(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > 32) throw new IllegalArgumentException("Некорректный размер карты обвесов: " + size);
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < size; i++) {
            map.put(buf.readUtf(32), buf.readUtf(128));
        }
        return map;
    }

    private static void writePool(RegistryFriendlyByteBuf buf, List<WeaponView> pool) {
        buf.writeVarInt(pool.size());
        for (WeaponView view : pool) {
            buf.writeUtf(view.id(), 64);
            buf.writeUtf(view.gunId(), 128);
            buf.writeUtf(view.displayName(), 128);
            buf.writeVarInt(view.magazines());
            buf.writeBoolean(view.locked());
            buf.writeUtf(view.lockReason(), 128);
            buf.writeVarInt(view.attachments().size());
            view.attachments().forEach((slot, list) -> {
                buf.writeUtf(slot, 32);
                buf.writeVarInt(list.size());
                for (AttachmentView attachment : list) {
                    buf.writeUtf(attachment.id(), 128);
                    buf.writeUtf(attachment.displayName(), 128);
                    buf.writeBoolean(attachment.locked());
                    buf.writeUtf(attachment.lockReason(), 128);
                }
            });
        }
    }

    private static List<WeaponView> readPool(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > 128) throw new IllegalArgumentException("Некорректный размер пула: " + count);
        List<WeaponView> pool = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = buf.readUtf(64);
            String gunId = buf.readUtf(128);
            String displayName = buf.readUtf(128);
            int magazines = buf.readVarInt();
            boolean locked = buf.readBoolean();
            String lockReason = buf.readUtf(128);
            int slotCount = buf.readVarInt();
            if (slotCount < 0 || slotCount > 16) throw new IllegalArgumentException("Слотов обвесов: " + slotCount);
            Map<String, List<AttachmentView>> attachments = new LinkedHashMap<>();
            for (int s = 0; s < slotCount; s++) {
                String slot = buf.readUtf(32);
                int attachmentCount = buf.readVarInt();
                if (attachmentCount < 0 || attachmentCount > 128) {
                    throw new IllegalArgumentException("Обвесов в слоте: " + attachmentCount);
                }
                List<AttachmentView> list = new ArrayList<>(attachmentCount);
                for (int a = 0; a < attachmentCount; a++) {
                    list.add(new AttachmentView(buf.readUtf(128), buf.readUtf(128),
                            buf.readBoolean(), buf.readUtf(128)));
                }
                attachments.put(slot, list);
            }
            pool.add(new WeaponView(id, gunId, displayName, magazines, locked, lockReason, attachments));
        }
        return pool;
    }
}
```

- [ ] **Step 2: Создать четыре пакета**

`RequestKitPacket.java` — по образцу `RequestModerationPacket` (пакет без полей):

```java
package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: игрок нажал бинд снаряжения. Сервер сам решает, открывать ли экран. */
public record RequestKitPacket() implements CustomPacketPayload {

    public static final RequestKitPacket INSTANCE = new RequestKitPacket();

    public static final Type<RequestKitPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "request_kit"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RequestKitPacket> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
```

`OpenKitPacket.java`:

```java
package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.kit.KitSnapshot;

/** S→C: открыть экран снаряжения с этим снимком. */
public record OpenKitPacket(KitSnapshot snapshot) implements CustomPacketPayload {

    public static final Type<OpenKitPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "open_kit"));

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenKitPacket> STREAM_CODEC =
            StreamCodec.of((buf, packet) -> KitSnapshot.write(buf, packet.snapshot),
                           buf -> new OpenKitPacket(KitSnapshot.read(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
```

`KitSyncPacket.java` — идентичен `OpenKitPacket`, но с id `kit_sync` и типом `KitSyncPacket`; обновляет уже открытый экран.

`KitApplyPacket.java`:

```java
package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.kit.KitSnapshot;
import ru.liko.pjmbasemod.common.kit.Loadout;

/**
 * C→S: применить лоадаут. Едет целиком, а не по клику на слот — сервер всё равно
 * ревалидирует его полностью, промежуточные состояния ему не нужны.
 */
public record KitApplyPacket(Loadout loadout) implements CustomPacketPayload {

    public static final Type<KitApplyPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "kit_apply"));

    public static final StreamCodec<RegistryFriendlyByteBuf, KitApplyPacket> STREAM_CODEC =
            StreamCodec.of((buf, packet) -> KitSnapshot.writeLoadout(buf, packet.loadout),
                           buf -> new KitApplyPacket(KitSnapshot.readLoadout(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
```

- [ ] **Step 3: Дописать в `KitManager` построение снапшота и обработчики**

```java
    // ---------------------------------------------------------------- снапшот и обработчики

    /** Снимок кита текущей роли игрока: блокировки посчитаны сервером. */
    public static KitSnapshot buildSnapshot(ServerPlayer player) {
        CombatRole role = RoleService.currentRole(player);
        if (role == null) return KitSnapshot.empty();
        KitDefinition kit = KitRegistry.get().kit(role);
        KitAccess access = accessFor(player);
        return new KitSnapshot(role.id(), currentLoadout(player),
                buildPool(kit.primary(), access),
                buildPool(kit.sidearm(), access),
                KitPermissions.can(player, KitPermissions.ADMIN));
    }

    private static List<KitSnapshot.WeaponView> buildPool(List<KitWeapon> pool, KitAccess access) {
        List<KitSnapshot.WeaponView> views = new ArrayList<>();
        for (KitWeapon weapon : pool) {
            boolean rank = access.rankOk(weapon.minRank());
            boolean team = access.teamOk(weapon);
            String reason = rank ? (team ? "" : "gui.pjmbasemod.kit.lock.team") : "gui.pjmbasemod.kit.lock.rank";
            Map<String, List<KitSnapshot.AttachmentView>> attachments = new LinkedHashMap<>();
            weapon.attachments().forEach((slot, list) -> {
                List<KitSnapshot.AttachmentView> views2 = new ArrayList<>();
                for (KitAttachment attachment : list) {
                    boolean ok = access.rankOk(attachment.minRank());
                    views2.add(new KitSnapshot.AttachmentView(attachment.id(), attachment.displayName(),
                            !ok, ok ? "" : "gui.pjmbasemod.kit.lock.rank"));
                }
                attachments.put(slot, views2);
            });
            views.add(new KitSnapshot.WeaponView(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.magazines(), !(rank && team), reason, attachments));
        }
        return views;
    }

    /** Обработчик {@code RequestKitPacket}: гейты и открытие экрана. */
    public static void handleOpenRequest(ServerPlayer player) {
        Component denial = menuDenialReason(player);
        if (denial != null) {
            player.displayClientMessage(denial, true);
            return;
        }
        PjmNetworking.sendToPlayer(player, new OpenKitPacket(buildSnapshot(player)));
    }

    /** Обработчик {@code KitApplyPacket}: ревалидация, сохранение, выдача, ответ снапшотом. */
    public static void handleApply(ServerPlayer player, Loadout requested) {
        if (menuDenialReason(player) != null) return;
        CombatRole role = RoleService.currentRole(player);
        if (role == null) return;

        KitDefinition kit = KitRegistry.get().kit(role);
        Loadout valid = LoadoutValidator.validate(kit, requested, accessFor(player));

        KitRegistry.get().loadouts().put(player.getUUID(), player.getGameProfile().getName(), role.id(), valid);
        KitRegistry.get().loadouts().saveIfDirty();

        issue(player, Reason.MENU);
        PjmNetworking.sendToPlayer(player, new KitSyncPacket(buildSnapshot(player)));
    }
```

Добавить в `KitManager` импорты: `java.util.LinkedHashMap`, `ru.liko.pjmbasemod.common.network.PjmNetworking`, `ru.liko.pjmbasemod.common.network.packet.OpenKitPacket`, `ru.liko.pjmbasemod.common.network.packet.KitSyncPacket`.

- [ ] **Step 4: Зарегистрировать пакеты и поднять версию**

В `PjmNetworking` заменить блок версии:

```java
    // 72 — система китов (RequestKit/OpenKit/KitApply/KitSync/KitAdmin*).
    // 71 — вырезаны склад и обучение.
    public static final String VERSION = "72";
```

Добавить в C→S раздел:

```java
        r.playToServer(RequestKitPacket.TYPE, RequestKitPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.kit.KitManager.handleOpenRequest((ServerPlayer) ctx.player())));
        r.playToServer(KitApplyPacket.TYPE,   KitApplyPacket.STREAM_CODEC,   (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.kit.KitManager.handleApply((ServerPlayer) ctx.player(), p.loadout())));
```

Добавить в S→C раздел:

```java
        r.playToClient(OpenKitPacket.TYPE, OpenKitPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.openKit(p)));
        r.playToClient(KitSyncPacket.TYPE, KitSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.kitSync(p)));
```

Поправить счётчик в логе: было 78, стало 82.

- [ ] **Step 5: Добавить методы в `ClientPacketProxy`**

```java
    /** Открыть экран снаряжения с присланным снимком. */
    default void openKit(ru.liko.pjmbasemod.common.network.packet.OpenKitPacket payload) {}

    /** Обновить уже открытый экран снаряжения. */
    default void kitSync(ru.liko.pjmbasemod.common.network.packet.KitSyncPacket payload) {}
```

- [ ] **Step 6: Создать `ClientKitState`**

```java
package ru.liko.pjmbasemod.client.kit;

import ru.liko.pjmbasemod.common.kit.KitSnapshot;
import ru.liko.pjmbasemod.common.kit.Loadout;

/**
 * Клиентское зеркало снимка кита плюс черновик выбора игрока.
 *
 * <p>Черновик правится локально по кликам и уходит на сервер одним пакетом по
 * «Экипировать» — сервер всё равно ревалидирует его целиком.</p>
 */
public final class ClientKitState {

    private static volatile KitSnapshot snapshot = KitSnapshot.empty();
    private static volatile Loadout draft = Loadout.empty();

    private ClientKitState() {}

    public static KitSnapshot snapshot() { return snapshot; }

    public static Loadout draft() { return draft; }

    public static void setDraft(Loadout loadout) {
        draft = loadout == null ? Loadout.empty() : loadout;
    }

    /** Принять снимок с сервера: черновик сбрасывается на сохранённый выбор. */
    public static void update(KitSnapshot incoming) {
        snapshot = incoming == null ? KitSnapshot.empty() : incoming;
        draft = snapshot.current();
    }

    public static void reset() {
        snapshot = KitSnapshot.empty();
        draft = Loadout.empty();
    }
}
```

- [ ] **Step 7: Реализовать методы прокси на клиенте**

В `ClientPacketHandlersImpl`:

```java
    @Override
    public void openKit(ru.liko.pjmbasemod.common.network.packet.OpenKitPacket payload) {
        ru.liko.pjmbasemod.client.kit.ClientKitState.update(payload.snapshot());
        Minecraft.getInstance().setScreen(new ru.liko.pjmbasemod.client.gui.screen.KitScreen());
    }

    @Override
    public void kitSync(ru.liko.pjmbasemod.common.network.packet.KitSyncPacket payload) {
        ru.liko.pjmbasemod.client.kit.ClientKitState.update(payload.snapshot());
    }
```

`KitScreen` появится в задаче 9 — до неё этот код не скомпилируется, поэтому на этом шаге временно поставить заглушку: вместо `setScreen` написать `// экран появится в задаче 9`. Заглушку снять в задаче 9.

- [ ] **Step 8: Добавить бинд**

В `ModKeyBindings`:

```java
    public static final KeyMapping OPEN_KIT = new KeyMapping(
            "key.pjmbasemod.kit", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY);
```

и в `onRegister`:

```java
        event.register(OPEN_KIT);
```

- [ ] **Step 9: Обработать бинд и сброс стейта в `ClientEvents`**

В блок обработки биндов (рядом с `OPEN_WORLD_MAP`):

```java
        while (ModKeyBindings.OPEN_KIT.consumeClick()) {
            // Экран открывает сервер после проверки зоны базы — клиент только просит.
            PjmNetworking.sendToServer(ru.liko.pjmbasemod.common.network.packet.RequestKitPacket.INSTANCE);
        }
```

В метод сброса клиентских состояний при выходе из мира:

```java
        ru.liko.pjmbasemod.client.kit.ClientKitState.reset();
```

- [ ] **Step 10: Ключи локализации блокировок и бинда**

Во все пять языков:

```json
  "key.pjmbasemod.kit": "Снаряжение",
  "gui.pjmbasemod.kit.lock.rank": "Требуется звание: %s",
  "gui.pjmbasemod.kit.lock.team": "Недоступно вашей фракции",
```

- [ ] **Step 11: Собрать**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 12: Коммит**

```bash
git add -A
git commit -m "feat(kit): сеть, клиентское зеркало и бинд снаряжения

Четыре пакета игрока, VERSION 71 -> 72. Снапшот несёт только серверное знание
(доступность и причина блокировки); имя, иконку и статы клиент берёт у TACZ по
gunId. Лоадаут уходит одним пакетом на «Экипировать». Бинд K только просит
сервер — экран открывает сервер после проверки зоны базы."
```

---

### Task 8: Вынести рендер сущности в общий хелпер

`GarageScreen` умеет рисовать сущность в GUI: кеш, масштаб по хитбоксу, скиссор, обработка отсутствующего рендера. Кукле игрока нужно ровно это. Выносим без изменения поведения.

**Files:**
- Create: `src/client/java/ru/liko/pjmbasemod/client/gui/EntityPreview.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/GarageScreen.java` (удалить приватные методы, звать хелпер)

**Interfaces:**
- Consumes: ничего.
- Produces: `EntityPreview` с
  - `static void render(GuiGraphics g, Font font, Entity entity, int x1, int y1, int x2, int y2, float partialTick, float spinDegrees)`
  - `static Entity byType(String entityTypeId, CompoundTag nbt, String cacheKey)` — кешированное создание, `null` при неудаче

- [ ] **Step 1: Создать `EntityPreview` переносом кода**

Скопировать тела `previewEntityFor` и `renderPreviewEntity` из `GarageScreen` в новый класс, заменив обращения к полям `cachedPreviewKey`/`cachedPreviewEntity` на статические поля хелпера, а `font` — на параметр. Ключевое отличие от оригинала: угол поворота приходит параметром (`spinDegrees`), чтобы кукла могла стоять неподвижно, а техника — вращаться.

```java
package ru.liko.pjmbasemod.client.gui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import ru.liko.pjmbasemod.Pjmbasemod;

import javax.annotation.Nullable;

/**
 * Рендер сущности внутри GUI: масштаб по хитбоксу, скиссор, кеш созданной сущности и
 * защита от падений чужих рендеров. Вынесено из {@code GarageScreen}, чтобы тем же кодом
 * рисовать куклу игрока в экране снаряжения.
 */
public final class EntityPreview {

    private static String cachedKey;
    private static Entity cachedEntity;

    private EntityPreview() {}

    /**
     * Кешированное создание сущности по registry-id и NBT. {@code null} — тип неизвестен либо
     * конструктор чужого мода упал вне мира (тогда превью просто нет).
     */
    @Nullable
    public static Entity byType(String entityTypeId, CompoundTag nbt, String cacheKey) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        if (cacheKey.equals(cachedKey)) return cachedEntity;

        cachedKey = cacheKey;
        cachedEntity = null;

        ResourceLocation typeId = ResourceLocation.tryParse(entityTypeId);
        if (typeId == null) return null;
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(typeId).orElse(null);
        if (type == null) return null;

        Entity entity;
        try {
            entity = type.create(minecraft.level);
        } catch (Throwable t) {
            Pjmbasemod.LOGGER.debug("Не удалось создать превью {}: {}", typeId, t.toString());
            return null;
        }
        if (entity == null) return null;

        try {
            if (nbt != null && !nbt.isEmpty()) {
                CompoundTag tag = nbt.copy();
                tag.remove("UUID");
                entity.load(tag);
            }
            entity.moveTo(0.0D, 0.0D, 0.0D, 35.0F, 0.0F);
        } catch (Throwable t) {
            Pjmbasemod.LOGGER.debug("Не удалось подготовить превью {}: {}", typeId, t.toString());
        }
        cachedEntity = entity;
        return entity;
    }

    /**
     * Рисует сущность, вписывая её в прямоугольник.
     *
     * @param spinDegrees поворот вокруг оси Y; 0 — неподвижно (кукла), иначе крутится (техника)
     */
    public static void render(GuiGraphics graphics, Font font, Entity entity,
                              int x1, int y1, int x2, int y2, float partialTick, float spinDegrees) {
        Minecraft minecraft = Minecraft.getInstance();
        EntityRenderDispatcher dispatcher = minecraft.getEntityRenderDispatcher();
        if (dispatcher.getRenderer(entity) == null) {
            graphics.drawCenteredString(font, "Нет рендера", (x1 + x2) / 2, (y1 + y2) / 2, 0xFFAAAAAA);
            return;
        }

        AABB box = entity.getBoundingBox();
        float entityWidth = (float) Math.max(box.getXsize(), box.getZsize());
        float entityHeight = Math.max(entity.getBbHeight(), (float) box.getYsize());
        float maxSize = Math.max(0.35F, Math.max(entityWidth, entityHeight));

        float targetPixels = Math.min(x2 - x1, y2 - y1) * 0.38F;
        float scale = Mth.clamp(targetPixels / maxSize, 3.0F, 16.0F);

        float centerX = (x1 + x2) / 2.0F;
        float centerY = (y1 + y2) / 2.0F;

        graphics.enableScissor(x1, y1, x2, y2);
        PoseStack pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(centerX, centerY, 90.0F);
            pose.scale(scale, scale, -scale);
            pose.mulPose(Axis.ZP.rotationDegrees(180.0F));
            pose.mulPose(Axis.XP.rotationDegrees(-25.0F));
            pose.mulPose(Axis.YP.rotationDegrees(spinDegrees));
            dispatcher.setRenderShadow(false);
            dispatcher.render(entity, 0.0D, 0.0D, 0.0D, 0.0F, partialTick,
                    pose, graphics.bufferSource(), 15728880);
            graphics.flush();
        } catch (Throwable t) {
            Pjmbasemod.LOGGER.debug("Ошибка рендера превью: {}", t.toString());
        } finally {
            dispatcher.setRenderShadow(true);
            pose.popPose();
            graphics.disableScissor();
        }
    }
}
```

**Важно:** тело `render` должно повторить оригинал из `GarageScreen` построчно, включая порядок трансформаций, `setRenderShadow`, `flush()` и `finally`. Сверься с оригиналом (строки ~974–1010 до правки) и перенеси всё, что там есть, а не по памяти.

- [ ] **Step 2: Переключить `GarageScreen` на хелпер**

Удалить из `GarageScreen` приватные методы `previewEntityFor` и `renderPreviewEntity` и поля `cachedPreviewKey`/`cachedPreviewEntity`. В `drawSidebarPreview` заменить вызовы:

```java
        Entity entity = EntityPreview.byType(target.entityType(), target.entityNbt(), target.key());
        if (entity == null) {
            graphics.drawCenteredString(font, "Нет превью", x + w / 2, y + h / 2, 0xFFAAAAAA);
            return;
        }

        float spin = (Util.getMillis() % 10000L) / 10000.0F * 360.0F;
        EntityPreview.render(graphics, font, entity, x + 4, y + 18, x + w - 4, y + h - 4, partialTick, spin);
```

Добавить импорт `ru.liko.pjmbasemod.client.gui.EntityPreview`; убрать ставшие лишними импорты (`EntityRenderDispatcher`, `Axis`, `AABB`, `Mth`, `BuiltInRegistries`, `EntityType`), если они больше нигде в файле не используются.

- [ ] **Step 3: Собрать**

Run: `./gradlew compileClientJava`
Expected: BUILD SUCCESSFUL, предупреждений о неиспользуемых импортах нет.

- [ ] **Step 4: Коммит**

```bash
git add -A
git commit -m "refactor(gui): вынести рендер сущности из GarageScreen в EntityPreview

Кеш, масштаб по хитбоксу, скиссор и защита от падений чужих рендеров нужны и
кукле игрока в экране снаряжения. Угол поворота стал параметром: техника
крутится, кукла будет стоять. Поведение гаража не меняется."
```

---

### Task 9: Экран снаряжения игрока

Battlefield-подобный экран: рельс слотов слева, кукла/предмет по центру, карточка статов и обвесов справа, выпадающие списки поверх центра.

**Files:**
- Create: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/KitScreen.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java` (снять заглушку из задачи 7)

**Interfaces:**
- Consumes: `ClientKitState`, `KitSnapshot`, `Loadout` (задача 7); `EntityPreview` (задача 8); `TaczCompat` (задача 1); `PjmBaseScreen`, `PjmGuiUtils`, `PjmUiSounds`.
- Produces: `class KitScreen extends PjmBaseScreen` с публичным конструктором без аргументов.

**Раскладка (виртуальные пиксели, панель 560×320):**

| Зона | Координаты от `guiLeft()`/`guiTop()` |
|---|---|
| Хедер | `y = 0..34`, акцент-линия внизу рисует `drawScreenPanel` |
| Рельс слотов | `x = 0..128`, `y = 34..286`; карточка высотой 52, отступ 6 |
| Центр | `x = 128..378`, `y = 34..286` |
| Правая карточка | `x = 378..560`, `y = 34..286` |
| Футер | `y = 286..320`; кнопки шириной 96, высотой 20, справа налево |

- [ ] **Step 1: Создать каркас экрана**

```java
package ru.liko.pjmbasemod.client.gui.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.client.gui.EntityPreview;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.client.kit.ClientKitState;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.kit.KitSnapshot;
import ru.liko.pjmbasemod.common.kit.Loadout;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KitApplyPacket;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Экран настройки снаряжения роли. Слева рельс слотов, по центру кукла игрока —
 * она подменяется на выбранный предмет, пока открыт список, справа статы и обвесы.
 *
 * <p>Экран открывает сервер ({@code OpenKitPacket}) после проверки зоны базы; клиент
 * сам его не показывает, чтобы игрок не выбирал снаряжение там, где переодеться нельзя.</p>
 */
public final class KitScreen extends PjmBaseScreen {

    private static final int GUI_WIDTH = 560;
    private static final int GUI_HEIGHT = 320;
    private static final int HEADER_H = 34;
    private static final int FOOTER_H = 34;
    private static final int RAIL_W = 128;
    private static final int RIGHT_W = 182;
    private static final int SLOT_CARD_H = 52;
    private static final int DROPDOWN_ROW_H = 18;
    private static final int DROPDOWN_MAX_ROWS = 7;

    /** Слоты кита в порядке отображения. */
    private static final String[] SLOTS = { "primary", "sidearm" };

    /** Какой слот выбран в рельсе. */
    private int activeSlot;
    /** Открыт ли список выбора оружия для активного слота. */
    private boolean weaponListOpen;
    /** Открытый список обвесов: имя слота TACZ либо null. */
    @Nullable private String attachmentListSlot;
    /** Прокрутка открытого списка. */
    private int listScroll;
    /** Индекс строки под курсором в открытом списке; -1 — курсор вне списка. */
    private int hoveredRow = -1;

    /** Прогресс кроссфейда кукла↔предмет: 0 — кукла, 1 — предмет. */
    private float itemFade;
    private float panelFade;

    public KitScreen() {
        super(Component.translatable("gui.pjmbasemod.kit.title"), GUI_WIDTH, GUI_HEIGHT);
    }

    private KitSnapshot snapshot() {
        return ClientKitState.snapshot();
    }

    private Loadout draft() {
        return ClientKitState.draft();
    }

    private String activeSlotName() {
        return SLOTS[Mth.clamp(activeSlot, 0, SLOTS.length - 1)];
    }

    /** Запись, выбранная в черновике для слота; null — ничего не выбрано. */
    @Nullable
    private KitSnapshot.WeaponView selected(String slot) {
        String id = draft().weaponId(slot);
        for (KitSnapshot.WeaponView view : snapshot().pool(slot)) {
            if (view.id().equals(id)) return view;
        }
        return null;
    }

    /** Виден ли сейчас предмет вместо куклы. */
    private boolean showingItem() {
        return weaponListOpen || attachmentListSlot != null;
    }
}
```

- [ ] **Step 2: Отрисовка — хедер, рельс, футер**

Добавить в класс:

```java
    @Override
    protected void renderScaled(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        panelFade = Math.min(1.0f, panelFade + partialTick * 0.12f);
        float targetFade = showingItem() ? 1.0f : 0.0f;
        itemFade = Mth.lerp(Math.min(1.0f, partialTick * 0.25f), itemFade, targetFade);

        int left = guiLeft();
        int top = guiTop();

        g.fill(0, 0, vWidth(), vHeight(), PjmGuiUtils.SCREEN_SCRIM);
        PjmGuiUtils.drawScreenPanel(g, left, top, GUI_WIDTH, GUI_HEIGHT, RAIL_W, HEADER_H);

        drawHeader(g, left, top, mouseX, mouseY);
        drawRail(g, left, top, mouseX, mouseY);
        drawCenter(g, left, top, partialTick);
        drawRightCard(g, left, top, mouseX, mouseY);
        drawFooter(g, left, top, mouseX, mouseY);

        // Списки рисуются последними — они перекрывают центр.
        if (weaponListOpen) drawWeaponList(g, left, top, mouseX, mouseY);
        if (attachmentListSlot != null) drawAttachmentList(g, left, top, mouseX, mouseY);
    }

    private void drawHeader(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        String role = Component.translatable("role.pjmbasemod." + snapshot().roleId()).getString();
        g.drawString(font, role.toUpperCase(java.util.Locale.ROOT), left + 10, top + 12,
                PjmGuiUtils.ACCENT, false);

        String title = Component.translatable("gui.pjmbasemod.kit.title").getString();
        g.drawCenteredString(font, title, left + GUI_WIDTH / 2, top + 12, PjmGuiUtils.TEXT_PRIMARY);

        // Кнопка «Редактор» появится здесь в задаче 10 — вместе с экраном, который она открывает.

        boolean closeHovered = mouseX >= left + GUI_WIDTH - 28 && mouseX <= left + GUI_WIDTH
                && mouseY >= top && mouseY <= top + HEADER_H;
        g.drawString(font, "X", left + GUI_WIDTH - 18, top + 12,
                closeHovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM, false);
    }

    private int slotCardY(int top, int index) {
        return top + HEADER_H + 8 + index * (SLOT_CARD_H + 6);
    }

    private void drawRail(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        for (int i = 0; i < SLOTS.length; i++) {
            String slot = SLOTS[i];
            int y = slotCardY(top, i);
            int x = left + 6;
            int w = RAIL_W - 12;

            boolean active = i == activeSlot;
            boolean hovered = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + SLOT_CARD_H;
            int bg = active ? PjmGuiUtils.SCREEN_SELECT
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            g.fill(x, y, x + w, y + SLOT_CARD_H, bg);
            if (active) PjmGuiUtils.drawAccentLine(g, x, y, 2);

            String label = Component.translatable("gui.pjmbasemod.kit.slot." + slot).getString();
            g.drawString(font, label.toUpperCase(java.util.Locale.ROOT), x + 40, y + 10,
                    PjmGuiUtils.TEXT_LABEL, false);

            KitSnapshot.WeaponView view = selected(slot);
            String name = view == null
                    ? Component.translatable("gui.pjmbasemod.kit.empty_slot").getString()
                    : weaponName(view);
            g.drawString(font, ellipsize(name, w - 46), x + 40, y + 26,
                    PjmGuiUtils.TEXT_PRIMARY, false);

            if (view != null) {
                ItemStack icon = stackOf(view, slot);
                if (!icon.isEmpty()) g.renderItem(icon, x + 8, y + 16);
            }
        }
    }

    private void drawFooter(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        int y = top + GUI_HEIGHT - FOOTER_H + 7;

        int applyX = left + GUI_WIDTH - 106;
        boolean canApply = selected("primary") != null || selected("sidearm") != null;
        boolean applyHovered = canApply && inRect(mouseX, mouseY, applyX, y, 96, 20);
        g.fill(applyX, y, applyX + 96, y + 20, canApply
                ? (applyHovered ? PjmGuiUtils.BTN_GREEN_HOVER : PjmGuiUtils.BTN_GREEN)
                : PjmGuiUtils.BTN_DISABLED);
        g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.equip").getString(),
                applyX + 48, y + 6, PjmGuiUtils.TEXT_PRIMARY);

        int closeX = applyX - 102;
        boolean closeHovered = inRect(mouseX, mouseY, closeX, y, 96, 20);
        g.fill(closeX, y, closeX + 96, y + 20,
                closeHovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
        g.drawCenteredString(font, Component.translatable("gui.pjmbasemod.kit.close").getString(),
                closeX + 48, y + 6, PjmGuiUtils.TEXT_DIM);
    }

    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private String ellipsize(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        String cut = font.plainSubstrByWidth(text, maxWidth - font.width("…"));
        return cut + "…";
    }
```

- [ ] **Step 3: Центр — кукла и предмет с кроссфейдом**

```java
    /** Кукла: клиентский игрок с его фракционным скином (подменяет AbstractClientPlayerMixin). */
    @Nullable
    private Entity dollEntity() {
        return Minecraft.getInstance().player;
    }

    /** Стек записи со всеми выбранными обвесами — то, что игрок увидит в руках. */
    private ItemStack stackOf(KitSnapshot.WeaponView view, String slot) {
        var level = Minecraft.getInstance().level;
        // Без мира нет доступа к реестрам — TACZ на null-lookup упадёт, поэтому выходим раньше.
        if (level == null) return ItemStack.EMPTY;
        return TaczCompat.createGun(level.registryAccess(), view.gunId(), 0, null, null,
                draft().attachments(slot), 1);
    }

    private String weaponName(KitSnapshot.WeaponView view) {
        if (!view.displayName().isBlank()) return view.displayName();
        ItemStack stack = TaczCompat.createStack(
                net.minecraft.resources.ResourceLocation.tryParse(view.gunId()), 1);
        return stack.isEmpty() ? view.gunId() : stack.getHoverName().getString();
    }

    private void drawCenter(GuiGraphics g, int left, int top, float partialTick) {
        int x1 = left + RAIL_W;
        int y1 = top + HEADER_H;
        int x2 = left + GUI_WIDTH - RIGHT_W;
        int y2 = top + GUI_HEIGHT - FOOTER_H;

        KitSnapshot.WeaponView shown = hoveredOrSelected();

        // Кукла гаснет по мере проявления предмета — оба состояния рисуются одновременно
        // только во время кроссфейда, поэтому наложение длится ~120 мс и не мешает.
        if (itemFade < 0.99f) {
            Entity doll = dollEntity();
            if (doll != null) {
                g.setColor(1f, 1f, 1f, (1f - itemFade) * panelFade);
                EntityPreview.render(g, font, doll, x1 + 20, y1 + 10, x2 - 20, y2 - 40, partialTick, 0f);
                g.setColor(1f, 1f, 1f, 1f);
            }
        }

        if (itemFade > 0.01f && shown != null) {
            ItemStack stack = stackOf(shown, activeSlotName());
            if (!stack.isEmpty()) {
                g.setColor(1f, 1f, 1f, itemFade * panelFade);
                PoseStack pose = g.pose();
                pose.pushPose();
                // Лёгкое покачивание, чтобы 3D-модель читалась объёмной, а не плоской картинкой.
                float bob = Mth.sin((Util.getMillis() % 4000L) / 4000f * (float) Math.PI * 2f) * 2f;
                pose.translate((x1 + x2) / 2f, (y1 + y2) / 2f + bob, 0f);
                pose.scale(5f, 5f, 5f);
                g.renderItem(stack, -8, -8);
                pose.popPose();
                g.setColor(1f, 1f, 1f, 1f);
            }
        }

        if (shown != null) {
            g.drawCenteredString(font, weaponName(shown), (x1 + x2) / 2, y2 - 26, PjmGuiUtils.TEXT_PRIMARY);
            String type = TaczCompat.gunTypeById(shown.gunId());
            if (!type.isBlank()) {
                g.drawCenteredString(font, type, (x1 + x2) / 2, y2 - 14, PjmGuiUtils.TEXT_MUTED);
            }
        }
    }

    /** Запись под курсором в открытом списке, иначе выбранная в слоте. */
    @Nullable
    private KitSnapshot.WeaponView hoveredOrSelected() {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(activeSlotName());
        if (weaponListOpen && hoveredRow >= 0) {
            int index = listScroll + hoveredRow;
            if (index >= 0 && index < pool.size()) return pool.get(index);
        }
        return selected(activeSlotName());
    }
```

`g.renderItem(stack, -8, -8)` под масштабом 5× даёт 80×80: у ствола TACZ выйдет его 3D-модель, у плоского предмета — спрайт, растянутый nearest-neighbour. Это и есть требование «независимо 3D или 2D» — путь один.

- [ ] **Step 4: Правая карточка — статы и обвесы**

```java
    private void drawRightCard(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        int x = left + GUI_WIDTH - RIGHT_W + 6;
        int y = top + HEADER_H + 8;
        int w = RIGHT_W - 12;

        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null) {
            g.drawString(font, Component.translatable("gui.pjmbasemod.kit.not_configured").getString(),
                    x, y, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        g.drawString(font, ellipsize(weaponName(view), w), x, y, PjmGuiUtils.ACCENT, false);
        y += 12;

        int magazineSize = TaczCompat.magazineSize(view.gunId());
        String ammo = TaczCompat.ammoId(view.gunId());
        g.drawString(font, ammo + " · " + magazineSize, x, y, PjmGuiUtils.TEXT_MUTED, false);
        y += 14;
        PjmGuiUtils.drawAccentLine(g, x, y, w);
        y += 6;

        y = drawStat(g, x, y, w, "gui.pjmbasemod.kit.stat.magazines", String.valueOf(view.magazines()));
        List<String> modes = TaczCompat.fireModes(view.gunId());
        if (!modes.isEmpty()) {
            y = drawStat(g, x, y, w, "gui.pjmbasemod.kit.stat.firemode", String.join("/", modes));
        }

        y += 6;
        g.drawString(font, Component.translatable("gui.pjmbasemod.kit.attachments").getString(),
                x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;

        for (String slot : TaczCompat.attachmentSlots(view.gunId())) {
            if (!view.attachments().containsKey(slot)) continue;
            boolean hovered = inRect(mouseX, mouseY, x, y, w, 14);
            if (hovered) g.fill(x, y, x + w, y + 14, PjmGuiUtils.SCREEN_ROW_HOVER);
            String label = Component.translatable("gui.pjmbasemod.kit.attach." + slot).getString();
            g.drawString(font, label, x + 2, y + 3, PjmGuiUtils.TEXT_DIM, false);
            String chosen = draft().attachments(activeSlotName()).get(slot);
            g.drawString(font, chosen == null ? "—" : ellipsize(shortId(chosen), w / 2),
                    x + w / 2, y + 3, PjmGuiUtils.TEXT_PRIMARY, false);
            y += 16;
        }
    }

    private int drawStat(GuiGraphics g, int x, int y, int w, String key, String value) {
        g.drawString(font, Component.translatable(key).getString(), x, y, PjmGuiUtils.TEXT_LABEL, false);
        g.drawString(font, value, x + w - font.width(value), y, PjmGuiUtils.TEXT_PRIMARY, false);
        return y + 12;
    }

    /** Короткое имя обвеса: путь без namespace — в узкой колонке полный id не влезает. */
    private static String shortId(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }
```

- [ ] **Step 5: Выпадающие списки**

```java
    private int dropdownX(int left) { return left + 6; }

    private int dropdownY(int top) { return slotCardY(top, activeSlot) + SLOT_CARD_H; }

    private int dropdownW() { return 240; }

    private void drawWeaponList(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(activeSlotName());
        int x = dropdownX(left);
        int y = dropdownY(top);
        int w = dropdownW();
        int rows = Math.min(DROPDOWN_MAX_ROWS, pool.size());
        int h = Math.max(DROPDOWN_ROW_H, rows * DROPDOWN_ROW_H);

        g.fill(x, y, x + w, y + h, PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, x, y, w, h, PjmGuiUtils.SCREEN_BORDER);

        hoveredRow = -1;
        for (int i = 0; i < rows; i++) {
            int index = listScroll + i;
            if (index >= pool.size()) break;
            KitSnapshot.WeaponView view = pool.get(index);
            int rowY = y + i * DROPDOWN_ROW_H;
            boolean hovered = inRect(mouseX, mouseY, x, rowY, w, DROPDOWN_ROW_H);
            if (hovered) hoveredRow = i;

            int bg = view.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            g.fill(x + 1, rowY + 1, x + w - 1, rowY + DROPDOWN_ROW_H - 1, bg);

            int color = view.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY;
            g.drawString(font, ellipsize(weaponName(view), w - 80), x + 6, rowY + 5, color, false);

            if (view.locked() && !view.lockReason().isBlank()) {
                String reason = Component.translatable(view.lockReason(), "").getString();
                g.drawString(font, reason, x + w - 6 - font.width(reason), rowY + 5,
                        PjmGuiUtils.TEXT_MUTED, false);
            }
        }

        if (pool.size() > rows) {
            PjmGuiUtils.drawScrollbar(g, x + w - 4, y, h, pool.size(), rows, listScroll);
        }
    }

    private void drawAttachmentList(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null || attachmentListSlot == null) return;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentListSlot);
        if (list == null) return;

        int x = left + GUI_WIDTH - RIGHT_W - 180;
        int y = top + HEADER_H + 40;
        int w = 220;
        // +1 строка на «без обвеса» — снять уже надетый прицел иначе нечем.
        int rows = Math.min(DROPDOWN_MAX_ROWS, list.size() + 1);
        int h = rows * DROPDOWN_ROW_H;

        g.fill(x, y, x + w, y + h, PjmGuiUtils.SCREEN_BG);
        PjmGuiUtils.drawBorder(g, x, y, w, h, PjmGuiUtils.SCREEN_BORDER);

        for (int i = 0; i < rows; i++) {
            int rowY = y + i * DROPDOWN_ROW_H;
            boolean hovered = inRect(mouseX, mouseY, x, rowY, w, DROPDOWN_ROW_H);
            if (i == 0) {
                g.fill(x + 1, rowY + 1, x + w - 1, rowY + DROPDOWN_ROW_H - 1,
                        hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
                g.drawString(font, Component.translatable("gui.pjmbasemod.kit.no_attachment").getString(),
                        x + 6, rowY + 5, PjmGuiUtils.TEXT_DIM, false);
                continue;
            }
            KitSnapshot.AttachmentView attachment = list.get(i - 1);
            int bg = attachment.locked() ? PjmGuiUtils.SCREEN_ROW_LOCKED
                    : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            g.fill(x + 1, rowY + 1, x + w - 1, rowY + DROPDOWN_ROW_H - 1, bg);
            int color = attachment.locked() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_PRIMARY;
            String name = attachment.displayName().isBlank()
                    ? shortId(attachment.id()) : attachment.displayName();
            g.drawString(font, ellipsize(name, w - 12), x + 6, rowY + 5, color, false);
        }
    }
```

- [ ] **Step 6: Обработка кликов и прокрутки**

```java
    @Override
    public boolean mouseClickedScaled(double mouseX, double mouseY, int button) {
        int left = guiLeft();
        int top = guiTop();

        // Список перехватывает клик первым — он нарисован поверх всего.
        if (weaponListOpen && handleWeaponListClick(left, top, mouseX, mouseY)) return true;
        if (attachmentListSlot != null && handleAttachmentListClick(left, top, mouseX, mouseY)) return true;

        // Клик мимо открытого списка просто закрывает его.
        if (weaponListOpen || attachmentListSlot != null) {
            weaponListOpen = false;
            attachmentListSlot = null;
            return true;
        }

        if (inRect(mouseX, mouseY, left + GUI_WIDTH - 28, top, 28, HEADER_H)) {
            onClose();
            return true;
        }

        // Обработка кнопки «Редактор» добавляется в задаче 10.

        for (int i = 0; i < SLOTS.length; i++) {
            if (inRect(mouseX, mouseY, left + 6, slotCardY(top, i), RAIL_W - 12, SLOT_CARD_H)) {
                PjmUiSounds.playClick();
                if (activeSlot == i) {
                    weaponListOpen = true;
                    listScroll = 0;
                } else {
                    activeSlot = i;
                }
                return true;
            }
        }

        if (handleAttachmentRowClick(left, top, mouseX, mouseY)) return true;

        int footerY = top + GUI_HEIGHT - FOOTER_H + 7;
        int applyX = left + GUI_WIDTH - 106;
        if (inRect(mouseX, mouseY, applyX, footerY, 96, 20)) {
            PjmUiSounds.playClick();
            PjmNetworking.sendToServer(new KitApplyPacket(draft()));
            onClose();
            return true;
        }
        if (inRect(mouseX, mouseY, applyX - 102, footerY, 96, 20)) {
            onClose();
            return true;
        }
        return false;
    }

    private boolean handleWeaponListClick(int left, int top, double mouseX, double mouseY) {
        List<KitSnapshot.WeaponView> pool = snapshot().pool(activeSlotName());
        int x = dropdownX(left);
        int y = dropdownY(top);
        int w = dropdownW();
        int rows = Math.min(DROPDOWN_MAX_ROWS, pool.size());
        for (int i = 0; i < rows; i++) {
            int index = listScroll + i;
            if (index >= pool.size()) break;
            if (!inRect(mouseX, mouseY, x, y + i * DROPDOWN_ROW_H, w, DROPDOWN_ROW_H)) continue;
            KitSnapshot.WeaponView view = pool.get(index);
            if (view.locked()) {
                PjmUiSounds.playDenied();
                return true;
            }
            PjmUiSounds.playClick();
            // Смена ствола сбрасывает обвесы слота: обвесы старого на новом бессмысленны.
            ClientKitState.setDraft(draft().withWeapon(activeSlotName(), view.id()));
            weaponListOpen = false;
            return true;
        }
        return false;
    }

    private boolean handleAttachmentListClick(int left, int top, double mouseX, double mouseY) {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null || attachmentListSlot == null) return false;
        List<KitSnapshot.AttachmentView> list = view.attachments().get(attachmentListSlot);
        if (list == null) return false;

        int x = left + GUI_WIDTH - RIGHT_W - 180;
        int y = top + HEADER_H + 40;
        int w = 220;
        int rows = Math.min(DROPDOWN_MAX_ROWS, list.size() + 1);
        for (int i = 0; i < rows; i++) {
            if (!inRect(mouseX, mouseY, x, y + i * DROPDOWN_ROW_H, w, DROPDOWN_ROW_H)) continue;
            if (i == 0) {
                PjmUiSounds.playClick();
                ClientKitState.setDraft(draft().withAttachment(activeSlotName(), attachmentListSlot, null));
            } else {
                KitSnapshot.AttachmentView attachment = list.get(i - 1);
                if (attachment.locked()) {
                    PjmUiSounds.playDenied();
                    return true;
                }
                PjmUiSounds.playClick();
                ClientKitState.setDraft(
                        draft().withAttachment(activeSlotName(), attachmentListSlot, attachment.id()));
            }
            attachmentListSlot = null;
            return true;
        }
        return false;
    }

    /** Клик по строке слота обвеса в правой карточке открывает его список. */
    private boolean handleAttachmentRowClick(int left, int top, double mouseX, double mouseY) {
        KitSnapshot.WeaponView view = selected(activeSlotName());
        if (view == null) return false;
        int x = left + GUI_WIDTH - RIGHT_W + 6;
        int w = RIGHT_W - 12;
        int y = top + HEADER_H + 8 + 12 + 14 + 6 + 12 + 12 + 6 + 12;
        for (String slot : TaczCompat.attachmentSlots(view.gunId())) {
            if (!view.attachments().containsKey(slot)) continue;
            if (inRect(mouseX, mouseY, x, y, w, 14)) {
                PjmUiSounds.playClick();
                attachmentListSlot = slot;
                return true;
            }
            y += 16;
        }
        return false;
    }

    @Override
    public boolean mouseScrolledScaled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (!weaponListOpen) return false;
        int size = snapshot().pool(activeSlotName()).size();
        int max = Math.max(0, size - DROPDOWN_MAX_ROWS);
        listScroll = Mth.clamp(listScroll - (int) Math.signum(deltaY), 0, max);
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
```

**Важно:** имена переопределяемых методов (`renderScaled`, `mouseClickedScaled`, `mouseScrolledScaled`) сверить с фактическими в `PjmBaseScreen` — там своя схема виртуальных координат. Если сигнатуры отличаются, привести к ним; логику не менять.

Вычисление `y` в `handleAttachmentRowClick` дублирует раскладку `drawRightCard`. Чтобы они не разъехались, вынести первую координату строки обвесов в общий метод `attachmentRowsTop(int top)` и звать его из обоих мест.

- [ ] **Step 7: Добавить звук отказа**

Проверить, есть ли `PjmUiSounds.playDenied()`.

Run: `grep -n "public static void play" src/client/java/ru/liko/pjmbasemod/client/gui/PjmUiSounds.java`

Если метода нет — добавить по образцу `playClick()`, но с приглушённой громкостью и низким питчем, например на `SoundEvents.UI_BUTTON_CLICK` с `pitch 0.5f`.

- [ ] **Step 8: Снять заглушку в `ClientPacketHandlersImpl`**

Вернуть настоящее открытие экрана:

```java
        Minecraft.getInstance().setScreen(new ru.liko.pjmbasemod.client.gui.screen.KitScreen());
```

- [ ] **Step 9: Ключи локализации экрана**

Во все пять языков (значения для `ru_ru`):

```json
  "gui.pjmbasemod.kit.title": "Снаряжение",
  "gui.pjmbasemod.kit.slot.primary": "Основное",
  "gui.pjmbasemod.kit.slot.sidearm": "Пистолет",
  "gui.pjmbasemod.kit.empty_slot": "— пусто —",
  "gui.pjmbasemod.kit.not_configured": "Класс не настроен",
  "gui.pjmbasemod.kit.attachments": "Обвесы",
  "gui.pjmbasemod.kit.no_attachment": "Без обвеса",
  "gui.pjmbasemod.kit.equip": "Экипировать",
  "gui.pjmbasemod.kit.close": "Закрыть",
  "gui.pjmbasemod.kit.editor": "Редактор",
  "gui.pjmbasemod.kit.stat.magazines": "Магазинов",
  "gui.pjmbasemod.kit.stat.firemode": "Режимы",
  "gui.pjmbasemod.kit.attach.scope": "Прицел",
  "gui.pjmbasemod.kit.attach.muzzle": "Дуло",
  "gui.pjmbasemod.kit.attach.stock": "Приклад",
  "gui.pjmbasemod.kit.attach.grip": "Рукоять",
  "gui.pjmbasemod.kit.attach.laser": "ЛЦУ",
  "gui.pjmbasemod.kit.attach.extended_mag": "Магазин",
```

- [ ] **Step 10: Собрать**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 11: Коммит**

```bash
git add -A
git commit -m "feat(kit): экран снаряжения игрока

Рельс слотов слева, кукла игрока по центру с подменой на выбранный предмет
через кроссфейд, статы и обвесы справа, выпадающие списки поверх центра.
Заблокированные строки серые с причиной и звуком отказа. Рендер предмета —
один вызов renderItem, поэтому 3D-модель и плоская иконка идут одним путём."
```

---

### Task 10: Редактор китов для администратора

Экран правки пула: выбор роли, записи оружия с захватом ствола из руки, белый список обвесов с гейтом по званию. Каждое действие сразу пишет `kits.json` — кнопки «Сохранить» нет.

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitAdminSnapshot.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/kit/KitAdminService.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/KitAdminActionPacket.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/KitAdminSyncPacket.java`
- Create: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/KitAdminScreen.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/ClientPacketProxy.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/screen/KitScreen.java` (кнопка «Редактор»)

**Interfaces:**
- Consumes: `KitRegistry`, `KitConfig`, `KitDefinition`, `KitWeapon`, `KitAttachment`, `KitPermissions` (задачи 2–5); `TaczCompat` (задача 1); `KitSnapshot` (задача 7).
- Produces:
  - `enum KitAdminActionPacket.Action { OPEN, SELECT_ROLE, ADD_WEAPON, REMOVE_WEAPON, MOVE_WEAPON, SET_FIELD, CAPTURE_FROM_HAND, TOGGLE_ATTACHMENT, SET_ATTACHMENT_RANK }`
  - `record KitAdminActionPacket(Action action, String roleId, String slot, String weaponId, String field, String value, int amount)` + фабрики `open()`, `selectRole(String)`, `addWeapon(...)`, …
  - `record KitAdminSnapshot(String roleId, List<String> roles, List<WeaponRow> primary, List<WeaponRow> sidearm, List<String> allGunIds, List<String> allRankIds, List<String> allTeamIds)`
  - `record KitAdminSnapshot.WeaponRow(String id, String gunId, String displayName, String minRank, String fireMode, int magazines, List<String> allowedTeams, Map<String, List<AttachmentRow>> attachments)`
  - `record KitAdminSnapshot.AttachmentRow(String id, boolean allowed, String minRank)`
  - `KitAdminService.handle(ServerPlayer, KitAdminActionPacket)`
  - `KitAdminService.buildSnapshot(ServerPlayer, String roleId)`

- [ ] **Step 1: Создать `KitAdminActionPacket`**

```java
package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * C→S: одно действие редактора китов. Сервер применяет его, пишет {@code kits.json}
 * и отвечает свежим снапшотом — поэтому кнопки «Сохранить» в редакторе нет.
 */
public record KitAdminActionPacket(Action action, String roleId, String slot,
                                   String weaponId, String field, String value, int amount)
        implements CustomPacketPayload {

    public enum Action {
        /** Открыть редактор. */                    OPEN,
        /** Переключить редактируемую роль. */      SELECT_ROLE,
        /** Добавить пустую запись в слот. */       ADD_WEAPON,
        /** Удалить запись. */                      REMOVE_WEAPON,
        /** Сдвинуть запись в списке на amount. */  MOVE_WEAPON,
        /** Записать поле записи. */                SET_FIELD,
        /** Взять ствол из руки в запись. */        CAPTURE_FROM_HAND,
        /** Включить/выключить обвес в белом списке. */ TOGGLE_ATTACHMENT,
        /** Звание для обвеса. */                   SET_ATTACHMENT_RANK
    }

    public static final Type<KitAdminActionPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "kit_admin_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, KitAdminActionPacket> STREAM_CODEC =
            StreamCodec.of(KitAdminActionPacket::write, KitAdminActionPacket::read);

    private static void write(RegistryFriendlyByteBuf buf, KitAdminActionPacket packet) {
        buf.writeEnum(packet.action);
        buf.writeUtf(packet.roleId, 64);
        buf.writeUtf(packet.slot, 32);
        buf.writeUtf(packet.weaponId, 64);
        buf.writeUtf(packet.field, 64);
        buf.writeUtf(packet.value, 256);
        buf.writeVarInt(packet.amount);
    }

    private static KitAdminActionPacket read(RegistryFriendlyByteBuf buf) {
        return new KitAdminActionPacket(buf.readEnum(Action.class), buf.readUtf(64), buf.readUtf(32),
                buf.readUtf(64), buf.readUtf(64), buf.readUtf(256), buf.readVarInt());
    }

    public static KitAdminActionPacket open() {
        return new KitAdminActionPacket(Action.OPEN, "", "", "", "", "", 0);
    }

    public static KitAdminActionPacket selectRole(String roleId) {
        return new KitAdminActionPacket(Action.SELECT_ROLE, roleId, "", "", "", "", 0);
    }

    public static KitAdminActionPacket addWeapon(String roleId, String slot) {
        return new KitAdminActionPacket(Action.ADD_WEAPON, roleId, slot, "", "", "", 0);
    }

    public static KitAdminActionPacket removeWeapon(String roleId, String slot, String weaponId) {
        return new KitAdminActionPacket(Action.REMOVE_WEAPON, roleId, slot, weaponId, "", "", 0);
    }

    public static KitAdminActionPacket moveWeapon(String roleId, String slot, String weaponId, int delta) {
        return new KitAdminActionPacket(Action.MOVE_WEAPON, roleId, slot, weaponId, "", "", delta);
    }

    public static KitAdminActionPacket setField(String roleId, String slot, String weaponId,
                                                String field, String value) {
        return new KitAdminActionPacket(Action.SET_FIELD, roleId, slot, weaponId, field, value, 0);
    }

    public static KitAdminActionPacket captureFromHand(String roleId, String slot, String weaponId) {
        return new KitAdminActionPacket(Action.CAPTURE_FROM_HAND, roleId, slot, weaponId, "", "", 0);
    }

    public static KitAdminActionPacket toggleAttachment(String roleId, String slot, String weaponId,
                                                        String attachSlot, String attachmentId) {
        return new KitAdminActionPacket(Action.TOGGLE_ATTACHMENT, roleId, slot, weaponId,
                attachSlot, attachmentId, 0);
    }

    public static KitAdminActionPacket setAttachmentRank(String roleId, String slot, String weaponId,
                                                         String attachmentId, String rankId) {
        return new KitAdminActionPacket(Action.SET_ATTACHMENT_RANK, roleId, slot, weaponId,
                attachmentId, rankId, 0);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
```

- [ ] **Step 2: Создать `KitAdminSnapshot` с кодеком**

```java
package ru.liko.pjmbasemod.common.kit;

import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Снимок состояния редактора китов: редактируемая роль, её записи и справочники
 * (все стволы ганпака, все звания, все фракции) для выпадашек.
 */
public record KitAdminSnapshot(String roleId, List<String> roles,
                               List<WeaponRow> primary, List<WeaponRow> sidearm,
                               List<String> allGunIds, List<String> allRankIds,
                               List<String> allTeamIds) {

    /** {@code attachments} — слот TACZ → список кандидатов; выбранные помечены {@code allowed}. */
    public record WeaponRow(String id, String gunId, String displayName, String minRank,
                            String fireMode, int magazines, List<String> allowedTeams,
                            Map<String, List<AttachmentRow>> attachments) {}

    public record AttachmentRow(String id, boolean allowed, String minRank) {}

    public static KitAdminSnapshot empty() {
        return new KitAdminSnapshot("", List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    public static void write(RegistryFriendlyByteBuf buf, KitAdminSnapshot snapshot) {
        buf.writeUtf(snapshot.roleId, 64);
        writeStrings(buf, snapshot.roles);
        writeRows(buf, snapshot.primary);
        writeRows(buf, snapshot.sidearm);
        writeStrings(buf, snapshot.allGunIds);
        writeStrings(buf, snapshot.allRankIds);
        writeStrings(buf, snapshot.allTeamIds);
    }

    public static KitAdminSnapshot read(RegistryFriendlyByteBuf buf) {
        return new KitAdminSnapshot(buf.readUtf(64), readStrings(buf), readRows(buf), readRows(buf),
                readStrings(buf), readStrings(buf), readStrings(buf));
    }

    private static void writeStrings(RegistryFriendlyByteBuf buf, List<String> values) {
        buf.writeVarInt(values.size());
        for (String value : values) buf.writeUtf(value, 128);
    }

    private static List<String> readStrings(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > 4096) throw new IllegalArgumentException("Список редактора: " + size);
        List<String> values = new ArrayList<>(size);
        for (int i = 0; i < size; i++) values.add(buf.readUtf(128));
        return values;
    }

    private static void writeRows(RegistryFriendlyByteBuf buf, List<WeaponRow> rows) {
        buf.writeVarInt(rows.size());
        for (WeaponRow row : rows) {
            buf.writeUtf(row.id(), 64);
            buf.writeUtf(row.gunId(), 128);
            buf.writeUtf(row.displayName(), 128);
            buf.writeUtf(row.minRank(), 64);
            buf.writeUtf(row.fireMode(), 32);
            buf.writeVarInt(row.magazines());
            writeStrings(buf, row.allowedTeams());
            buf.writeVarInt(row.attachments().size());
            row.attachments().forEach((slot, list) -> {
                buf.writeUtf(slot, 32);
                buf.writeVarInt(list.size());
                for (AttachmentRow attachment : list) {
                    buf.writeUtf(attachment.id(), 128);
                    buf.writeBoolean(attachment.allowed());
                    buf.writeUtf(attachment.minRank(), 64);
                }
            });
        }
    }

    private static List<WeaponRow> readRows(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > 256) throw new IllegalArgumentException("Записей редактора: " + count);
        List<WeaponRow> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = buf.readUtf(64);
            String gunId = buf.readUtf(128);
            String displayName = buf.readUtf(128);
            String minRank = buf.readUtf(64);
            String fireMode = buf.readUtf(32);
            int magazines = buf.readVarInt();
            List<String> teams = readStrings(buf);
            int slots = buf.readVarInt();
            if (slots < 0 || slots > 16) throw new IllegalArgumentException("Слотов обвесов: " + slots);
            Map<String, List<AttachmentRow>> attachments = new LinkedHashMap<>();
            for (int s = 0; s < slots; s++) {
                String slot = buf.readUtf(32);
                int size = buf.readVarInt();
                if (size < 0 || size > 512) throw new IllegalArgumentException("Кандидатов: " + size);
                List<AttachmentRow> list = new ArrayList<>(size);
                for (int a = 0; a < size; a++) {
                    list.add(new AttachmentRow(buf.readUtf(128), buf.readBoolean(), buf.readUtf(64)));
                }
                attachments.put(slot, list);
            }
            rows.add(new WeaponRow(id, gunId, displayName, minRank, fireMode, magazines, teams, attachments));
        }
        return rows;
    }
}
```

`KitAdminSyncPacket` — по образцу `OpenKitPacket`, но с `KitAdminSnapshot` и id `kit_admin_sync`.

- [ ] **Step 3: Создать `KitAdminService`**

```java
package ru.liko.pjmbasemod.common.kit;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KitAdminActionPacket;
import ru.liko.pjmbasemod.common.network.packet.KitAdminSyncPacket;
import ru.liko.pjmbasemod.common.rank.RankDefinition;
import ru.liko.pjmbasemod.common.rank.RankRegistry;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Применение действий редактора китов. Каждое действие правит {@link KitConfig},
 * немедленно пишет файл и отвечает свежим снапшотом.
 */
public final class KitAdminService {

    private KitAdminService() {}

    public static void handle(ServerPlayer player, KitAdminActionPacket packet) {
        if (player == null || packet == null) return;
        if (!KitPermissions.can(player, KitPermissions.ADMIN)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.kit.denied.generic"), true);
            return;
        }

        String roleId = packet.roleId().isBlank() ? CombatRole.DEFAULT.id() : packet.roleId();
        if (packet.action() != KitAdminActionPacket.Action.OPEN
                && packet.action() != KitAdminActionPacket.Action.SELECT_ROLE) {
            apply(player, packet, roleId);
        }
        PjmNetworking.sendToPlayer(player, new KitAdminSyncPacket(buildSnapshot(player, roleId)));
    }

    private static void apply(ServerPlayer player, KitAdminActionPacket packet, String roleId) {
        KitConfig config = KitRegistry.get().config();
        Map<String, KitDefinition> kits = new LinkedHashMap<>(config.kits());
        KitDefinition kit = kits.getOrDefault(roleId, KitDefinition.empty(roleId));

        List<KitWeapon> pool = new ArrayList<>(kit.pool(packet.slot()));
        int index = indexOf(pool, packet.weaponId());

        switch (packet.action()) {
            case ADD_WEAPON -> pool.add(new KitWeapon(nextFreeId(pool), "tacz:ak47", "", "", "",
                    2, List.of(), Map.of()));
            case REMOVE_WEAPON -> {
                if (index >= 0) pool.remove(index);
            }
            case MOVE_WEAPON -> {
                int target = index + packet.amount();
                if (index >= 0 && target >= 0 && target < pool.size()) {
                    pool.add(target, pool.remove(index));
                }
            }
            case SET_FIELD -> {
                if (index >= 0) pool.set(index, withField(pool.get(index), packet.field(), packet.value()));
            }
            case CAPTURE_FROM_HAND -> {
                if (index >= 0) {
                    KitWeapon captured = captureFromHand(player, pool.get(index));
                    if (captured == null) {
                        player.displayClientMessage(
                                Component.translatable("gui.pjmbasemod.kit.admin.no_gun_in_hand"), true);
                        return;
                    }
                    pool.set(index, captured);
                }
            }
            case TOGGLE_ATTACHMENT -> {
                if (index >= 0) pool.set(index, toggleAttachment(pool.get(index), packet.field(), packet.value()));
            }
            case SET_ATTACHMENT_RANK -> {
                if (index >= 0) pool.set(index, setAttachmentRank(pool.get(index), packet.field(), packet.value()));
            }
            default -> { return; }
        }

        boolean sidearm = "sidearm".equalsIgnoreCase(packet.slot());
        kits.put(roleId, new KitDefinition(roleId,
                sidearm ? kit.primary() : pool,
                sidearm ? pool : kit.sidearm(),
                kit.fixed()));
        KitRegistry.get().applyAndSave(new KitConfig(config.schemaVersion(), kits));
    }

    private static int indexOf(List<KitWeapon> pool, String weaponId) {
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i).id().equals(weaponId.toLowerCase(Locale.ROOT))) return i;
        }
        return -1;
    }

    /** Свободный id вида {@code weapon1}: редактор не заставляет придумывать id вручную. */
    private static String nextFreeId(List<KitWeapon> pool) {
        for (int i = 1; i < 1000; i++) {
            String candidate = "weapon" + i;
            if (indexOf(pool, candidate) < 0) return candidate;
        }
        return "weapon";
    }

    private static KitWeapon withField(KitWeapon weapon, String field, String value) {
        return switch (field) {
            case "id" -> new KitWeapon(value, weapon.gunId(), weapon.displayName(), weapon.minRank(),
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), weapon.attachments());
            case "gunId" -> new KitWeapon(weapon.id(), value, weapon.displayName(), weapon.minRank(),
                    // Ствол сменился — прежний белый список обвесов к нему не относится.
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), Map.of());
            case "displayName" -> new KitWeapon(weapon.id(), weapon.gunId(), value, weapon.minRank(),
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), weapon.attachments());
            case "minRank" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), value,
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), weapon.attachments());
            case "fireMode" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), value, weapon.magazines(), weapon.allowedTeams(), weapon.attachments());
            case "magazines" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), parseInt(value), weapon.allowedTeams(),
                    weapon.attachments());
            case "teams" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), weapon.magazines(), toggleTeam(weapon, value),
                    weapon.attachments());
            default -> weapon;
        };
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static List<String> toggleTeam(KitWeapon weapon, String teamId) {
        List<String> teams = new ArrayList<>(weapon.allowedTeams());
        String key = teamId.toLowerCase(Locale.ROOT);
        if (!teams.remove(key)) teams.add(key);
        return teams;
    }

    /** Забирает ствол из руки со всеми надетыми обвесами. {@code null} — в руке не ствол. */
    private static KitWeapon captureFromHand(ServerPlayer player, KitWeapon weapon) {
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        TaczCompat.CapturedGun captured = TaczCompat.captureGun(held);
        if (captured == null) return null;

        Map<String, List<KitAttachment>> attachments = new LinkedHashMap<>();
        captured.attachments().forEach((slot, attachmentId) ->
                attachments.put(slot, List.of(new KitAttachment(attachmentId, "", ""))));

        return new KitWeapon(weapon.id(), captured.gunId(), weapon.displayName(), weapon.minRank(),
                captured.fireMode() == null ? "" : captured.fireMode(),
                weapon.magazines(), weapon.allowedTeams(), attachments);
    }

    private static KitWeapon toggleAttachment(KitWeapon weapon, String attachSlot, String attachmentId) {
        Map<String, List<KitAttachment>> slots = new LinkedHashMap<>(weapon.attachments());
        List<KitAttachment> list = new ArrayList<>(slots.getOrDefault(attachSlot, List.of()));
        boolean removed = list.removeIf(a -> a.id().equalsIgnoreCase(attachmentId));
        if (!removed) list.add(new KitAttachment(attachmentId, "", ""));
        if (list.isEmpty()) slots.remove(attachSlot); else slots.put(attachSlot, list);
        return new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), weapon.minRank(),
                weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), slots);
    }

    private static KitWeapon setAttachmentRank(KitWeapon weapon, String attachmentId, String rankId) {
        Map<String, List<KitAttachment>> slots = new LinkedHashMap<>();
        weapon.attachments().forEach((slot, list) -> {
            List<KitAttachment> updated = new ArrayList<>();
            for (KitAttachment attachment : list) {
                updated.add(attachment.id().equalsIgnoreCase(attachmentId)
                        ? new KitAttachment(attachment.id(), attachment.displayName(), rankId)
                        : attachment);
            }
            slots.put(slot, updated);
        });
        return new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), weapon.minRank(),
                weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), slots);
    }

    /** Снимок редактора: записи роли плюс справочники для выпадашек. */
    public static KitAdminSnapshot buildSnapshot(ServerPlayer player, String roleId) {
        KitDefinition kit = KitRegistry.get().kit(roleId);

        List<String> roles = new ArrayList<>();
        for (CombatRole role : CombatRole.values()) roles.add(role.id());

        List<String> ranks = new ArrayList<>();
        for (RankDefinition rank : RankRegistry.get().config().ranks()) ranks.add(rank.id());

        List<String> teams = new ArrayList<>();
        for (Config.ConfiguredTeam team : Teams.all()) teams.add(team.id());

        return new KitAdminSnapshot(roleId, roles,
                rows(kit.primary()), rows(kit.sidearm()),
                TaczCompat.allGunIds(), ranks, teams);
    }

    private static List<KitAdminSnapshot.WeaponRow> rows(List<KitWeapon> pool) {
        List<KitAdminSnapshot.WeaponRow> rows = new ArrayList<>();
        for (KitWeapon weapon : pool) {
            Map<String, List<KitAdminSnapshot.AttachmentRow>> attachments = new LinkedHashMap<>();
            // Кандидаты берутся у TACZ: админ отмечает галочками, а не вбивает id руками.
            for (String slot : TaczCompat.attachmentSlots(weapon.gunId())) {
                List<KitAdminSnapshot.AttachmentRow> candidates = new ArrayList<>();
                for (String attachmentId : TaczCompat.allAttachmentIds()) {
                    if (!TaczCompat.attachmentFits(weapon.gunId(), attachmentId)) continue;
                    KitAttachment allowed = weapon.attachment(slot, attachmentId);
                    candidates.add(new KitAdminSnapshot.AttachmentRow(attachmentId,
                            allowed != null, allowed == null ? "" : allowed.minRank()));
                }
                if (!candidates.isEmpty()) attachments.put(slot, candidates);
            }
            rows.add(new KitAdminSnapshot.WeaponRow(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), weapon.magazines(),
                    weapon.allowedTeams(), attachments));
        }
        return rows;
    }
}
```

**Замечание по производительности:** `rows` для каждого ствола перебирает все обвесы ганпака. Это ~сотни проверок на открытие редактора — терпимо, потому что `AllowAttachmentTagMatcher` кеширует результат внутри себя. Если ганпак окажется огромным и открытие начнёт лагать — кешировать `attachmentSlots`+кандидатов в `KitRegistry` на время сессии.

- [ ] **Step 4: Зарегистрировать админ-пакеты**

В `PjmNetworking`, C→S:

```java
        r.playToServer(KitAdminActionPacket.TYPE, KitAdminActionPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.kit.KitAdminService.handle((ServerPlayer) ctx.player(), p)));
```

S→C:

```java
        r.playToClient(KitAdminSyncPacket.TYPE, KitAdminSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.kitAdminSync(p)));
```

Счётчик в логе: 82 → 84.

В `ClientPacketProxy`:

```java
    /** Состояние редактора китов: открыть экран либо обновить уже открытый. */
    default void kitAdminSync(ru.liko.pjmbasemod.common.network.packet.KitAdminSyncPacket payload) {}
```

В `ClientPacketHandlersImpl`:

```java
    @Override
    public void kitAdminSync(ru.liko.pjmbasemod.common.network.packet.KitAdminSyncPacket payload) {
        ru.liko.pjmbasemod.client.gui.screen.KitAdminScreen.openOrUpdate(payload.snapshot());
    }
```

- [ ] **Step 5: Создать `KitAdminScreen`**

Экран строится по тому же скелету, что `KitScreen`: `PjmBaseScreen`, панель 560×320, `drawScreenPanel` с сайдбаром 128 и хедером 34. Требования к содержимому:

- **Сайдбар** — 6 ролей списком; клик шлёт `selectRole`.
- **Центр, верх** — переключатель «Основное / Пистолет» двумя кнопками; ниже список записей выбранного слота: id, `gunId`, кнопки `↑`, `↓`, `✕`. Внизу кнопка «Добавить» → `addWeapon`.
- **Центр, низ (карточка выбранной записи)** — строки полей. Каждое поле редактируется без ручного ввода там, где есть справочник:
  - `id`, `displayName` — `EditBox` (vanilla), по потере фокуса шлёт `setField`;
  - `gunId` — выпадашка из `snapshot.allGunIds()` с текстовым фильтром;
  - `minRank` — выпадашка из `snapshot.allRankIds()` плюс строка «без ограничения»;
  - `fireMode` — выпадашка из `TaczCompat.fireModes(gunId)`;
  - `magazines` — две кнопки `−`/`+`, шлют `setField("magazines", ...)`;
  - `allowedTeams` — чекбоксы по `snapshot.allTeamIds()`, каждый шлёт `setField("teams", teamId)`;
  - кнопка **«Из руки»** → `captureFromHand`.
- **Правая колонка** — обвесы выбранной записи: по слоту заголовок, под ним кандидаты из `snapshot`, у каждого чекбокс `allowed` (→ `toggleAttachment`) и выпадашка звания (→ `setAttachmentRank`).
- **Статический вход:** `public static void openOrUpdate(KitAdminSnapshot snapshot)` — если текущий экран уже `KitAdminScreen`, обновляет его поле снапшота; иначе создаёт и ставит новый.

```java
    private static KitAdminSnapshot state = KitAdminSnapshot.empty();

    /** Экран не открыт — открыть; открыт — обновить данными. Кнопки «Сохранить» нет. */
    public static void openOrUpdate(KitAdminSnapshot snapshot) {
        state = snapshot == null ? KitAdminSnapshot.empty() : snapshot;
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.screen instanceof KitAdminScreen)) {
            minecraft.setScreen(new KitAdminScreen());
        }
    }
```

- [ ] **Step 6: Вернуть кнопку «Редактор» в `KitScreen`**

В `drawHeader` на место комментария-заглушки:

```java
        if (snapshot().canEdit()) {
            String edit = Component.translatable("gui.pjmbasemod.kit.editor").getString();
            int x = left + GUI_WIDTH - 30 - font.width(edit);
            boolean hovered = inRect(mouseX, mouseY, x, top + 8, font.width(edit), 14);
            g.drawString(font, edit, x, top + 12,
                    hovered ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM, false);
        }
```

В `mouseClickedScaled` на место второго комментария-заглушки:

```java
        if (snapshot().canEdit()) {
            String edit = Component.translatable("gui.pjmbasemod.kit.editor").getString();
            int x = left + GUI_WIDTH - 30 - font.width(edit);
            if (inRect(mouseX, mouseY, x, top + 8, font.width(edit), 14)) {
                PjmUiSounds.playClick();
                PjmNetworking.sendToServer(
                        ru.liko.pjmbasemod.common.network.packet.KitAdminActionPacket.open());
                return true;
            }
        }
```

- [ ] **Step 7: Ключи локализации редактора**

Во все пять языков:

```json
  "gui.pjmbasemod.kit.admin.title": "Редактор снаряжения",
  "gui.pjmbasemod.kit.admin.add": "Добавить",
  "gui.pjmbasemod.kit.admin.from_hand": "Из руки",
  "gui.pjmbasemod.kit.admin.no_gun_in_hand": "§cВозьми ствол TACZ в основную руку.",
  "gui.pjmbasemod.kit.admin.no_rank_limit": "без ограничения",
  "gui.pjmbasemod.kit.admin.field.id": "Идентификатор",
  "gui.pjmbasemod.kit.admin.field.gun": "Ствол",
  "gui.pjmbasemod.kit.admin.field.name": "Название",
  "gui.pjmbasemod.kit.admin.field.rank": "Звание",
  "gui.pjmbasemod.kit.admin.field.firemode": "Режим огня",
  "gui.pjmbasemod.kit.admin.field.magazines": "Магазинов",
  "gui.pjmbasemod.kit.admin.field.teams": "Фракции",
```

- [ ] **Step 8: Собрать**

Run: `./gradlew compileJava compileClientJava test`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 9: Коммит**

```bash
git add -A
git commit -m "feat(kit): игровой редактор китов

Правка пула по ролям и слотам: добавление, удаление, порядок, поля записи,
захват ствола из руки со всеми обвесами. Кандидаты в белый список обвесов
берутся у TACZ по совместимости — админ отмечает галочками. Каждое действие
сразу пишет kits.json и отвечает свежим снапшотом."
```

---

### Task 11: Команды, документация и финальная проверка

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java`
- Modify: `CLAUDE.md`
- Create: `docs/KITS.md`
- Modify: 5 языковых файлов (ключи команд)

**Interfaces:**
- Consumes: всё из задач 1–10.
- Produces: команда `/pjm kit edit|reload|give <игрок>`.

- [ ] **Step 1: Добавить дерево команд**

В `PjmCommands.register` рядом с `.then(garageCommand())`:

```java
                .then(kitCommand())
```

И сам метод:

```java
    /** Команды системы снаряжения. Всё дерево — только для OP 2 (редактор и отладочная выдача). */
    private static LiteralArgumentBuilder<CommandSourceStack> kitCommand() {
        return Commands.literal("kit")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("edit")
                        .executes(ctx -> {
                            ServerPlayer player = requirePlayer(ctx.getSource());
                            if (player == null) return 0;
                            ru.liko.pjmbasemod.common.kit.KitAdminService.handle(player,
                                    ru.liko.pjmbasemod.common.network.packet.KitAdminActionPacket.open());
                            return 1;
                        }))
                .then(Commands.literal("reload")
                        .executes(ctx -> {
                            int count = ru.liko.pjmbasemod.common.kit.KitRegistry.get().reload();
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "Киты перезагружены: настроенных классов " + count), true);
                            return count;
                        }))
                .then(Commands.literal("give")
                        .then(Commands.argument("target", EntityArgument.player())
                                .executes(ctx -> {
                                    ServerPlayer target = EntityArgument.getPlayer(ctx, "target");
                                    ru.liko.pjmbasemod.common.kit.KitManager.issue(target,
                                            ru.liko.pjmbasemod.common.kit.KitManager.Reason.MENU);
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "Снаряжение выдано игроку " + target.getName().getString()), true);
                                    return 1;
                                })));
    }
```

- [ ] **Step 2: Написать `docs/KITS.md`**

Документ должен покрывать: что такое кит и как он связан с ролью; где открывается меню и почему только в зоне базы; что происходит на респавне; формат `kits.json` с примером; формат `loadouts.json`; правила ревалидации; какие данные берутся у TACZ, а какие задаются админом; описание редактора по вкладкам; команды; конфиг-секции, которых у китов нет (экономики нет); стыки с `deathKeep`, `InventoryLimitService`, `WeaponLimitService`, `AttachmentLockService`, гауптвахтой. Опирайся на спеку `docs/superpowers/specs/2026-08-03-kit-loadout-design.md` — она уже содержит все эти сведения.

- [ ] **Step 3: Обновить `CLAUDE.md`**

Добавить секцию подсистемы после `### inventory`:

```markdown
### kit
`KitRegistry`, `KitConfig`, `KitDefinition`, `KitWeapon`, `KitAttachment`, `KitFixedItem` — киты ролей
из `config/pjmbasemod/kits/kits.json`. Кит = снаряжение `CombatRole`, отдельной системы классов нет.
Слоты v1: основное оружие + пистолет (выбираются игроком), остальное — фиксированный список роли.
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
```

Обновить строку `VERSION` на 72, список секций `Config.java` не трогать (у китов нет секции конфига),
добавить строку в таблицу документации:

```markdown
| [`docs/KITS.md`](./docs/KITS.md) | Система китов: кит как снаряжение роли, `kits.json` и `loadouts.json`, выдача и ревалидация, экран игрока и редактор, интеграция с TACZ. |
```

- [ ] **Step 4: Ключи локализации команд**

Убедиться, что все добавленные за задачи 6–10 ключи есть во всех пяти файлах.

Run:
```bash
python3 -c "
import json
ref=None
for l in ['ru_ru','en_us','uk_ua','de_de','zh_cn']:
    d=json.load(open(f'src/client/resources/assets/pjmbasemod/lang/{l}.json',encoding='utf-8'))
    if ref is None: ref=set(d)
    print(l, len(d), 'расхождение:', sorted(ref^set(d)))
"
```
Expected: одинаковое число ключей, расхождение пустое.

- [ ] **Step 5: Полная проверка**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL.

Run: `grep -rn "TaczWarehouse" --include="*.java" src/`
Expected: пусто.

- [ ] **Step 6: Переиндексировать код в Qdrant**

Run: `/home/liko/Разработка/Qdrant/qdrant.sh index pjm-basemod`
Expected: `готово → proj-pjm-basemod`.

- [ ] **Step 7: Коммит**

```bash
git add -A
git commit -m "feat(kit): команды, документация и финальная проверка

/pjm kit edit|reload|give. docs/KITS.md с полным описанием подсистемы,
секция kit в CLAUDE.md, ключи локализации сверены по пяти языкам."
```

---

## Проверка плана по спеке

Каждое требование спеки закрыто задачей:

| Требование спеки | Задача |
|---|---|
| Кит = снаряжение `CombatRole` | 2 (`KitDefinition` по `roleId`), 6 (`RoleService.currentRole`) |
| Слоты: основное + пистолет, остальное фиксировано | 2 (`primary`/`sidearm`/`fixed`), 6 (раскладка) |
| Меню биндом только в зоне своей базы | 6 (`isInsideOwnZone`, `menuDenialReason`), 7 (бинд, `handleOpenRequest`) |
| Выбор в меню = переодевание на месте | 7 (`handleApply` → `issue(MENU)`) |
| Автовыдача на любом респавне | 6 (`onRespawn`) |
| Полная замена инвентаря, кроме `deathKeep` | 6 (`clearInventoryKeepingDeathPool`) |
| Броня в слоты брони | 6 (`equipAsArmor`) |
| Пропуск заблокированных слотов | 6 (`distribute` + `InventoryLimitRegistry`) |
| Патроны выводятся из `GunData`, не из конфига | 1 (`magazineSize`/`ammoId`), 6 (`placeWeapon`) |
| Белый список обвесов + звание на обвес | 2 (`KitWeapon.attachments`), 3 (валидация), 10 (редактор) |
| `allowedTeams` у записи оружия | 2, 3, 6 |
| Всё состояние в JSON, никаких `.dat` | 2 (`KitConfig`), 4 (`KitLoadoutStore`), 5 (`KitRegistry`) |
| Ревалидация с падением на первую доступную | 3 (`LoadoutValidator`) |
| Сервер считает `locked` и причину | 7 (`buildPool`) |
| Клиент берёт имя/иконку/статы у TACZ по `gunId` | 9 (`weaponName`, `stackOf`, правая карточка) |
| Кукла по центру, подмена на предмет | 8 (`EntityPreview`), 9 (`drawCenter`, кроссфейд) |
| 3D-модель и 2D-иконка одним путём | 9 (`renderItem` под `PoseStack`) |
| Полноценный игровой редактор | 10 |
| Кандидаты обвесов от TACZ | 1 (`attachmentFits`), 10 (`rows`) |
| Гейт по гауптвахте | 6 (`menuDenialReason`) |
| Смена роли кит не перевыдаёт | 6 (выдача только по `RESPAWN`/`MENU`) |
| Предупреждение о несовпадении типа ствола и слота | 5 (`warnOnSlotTypeMismatch`) |
| Деградация без TACZ и на битых файлах | 1 (`isLoaded`-гейты), 4, 5 |
| `VERSION` → 72 | 7 |
| Тесты `KitConfigTest`, `KitLoadoutStoreTest`, `LoadoutValidationTest` | 2, 4, 3 |
| Локализация на 5 языков | 6, 7, 9, 10, 11 |
| Команды `/pjm kit` | 11 |
| Вне объёма: гаджеты, гранаты, холодное, ствол в руках куклы | не планируются |

**Отклонение от спеки, требующее внимания при реализации:** спека предлагала для куклы клиентский `RemotePlayer` с профилем игрока. План использует `Minecraft.getInstance().player` напрямую (задача 9, `dollEntity`) — это тот же самый `AbstractClientPlayer`, фракционный скин через миксин работает так же, а конструктор `RemotePlayer` проверять не нужно. Обратная сторона: кукла держит то, что реально в руках у игрока, а не превью-ствол. Спека этого и не требовала (там подмена, а не «ствол в руках»), но если позже захочется вариант «кукла держит выбранное», понадобится отдельная сущность-болванка.
