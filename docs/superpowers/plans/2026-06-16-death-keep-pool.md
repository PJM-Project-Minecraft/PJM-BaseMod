# Death-Keep пул предметов — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Добавить в конфиг мода список («пул») предметов, которые при смерти игрока не выпадают на землю, а остаются в инвентаре после респавна.

**Architecture:** Чисто серверная подсистема. Новая секция `deathKeep` в Gson-конфиге (`Config.java`) + новый сервис `common/death/DeathKeepService` с `@EventBusSubscriber`. На `LivingDeathEvent` совпавшие предметы изымаются из инвентаря в стэш до ванильного дропа; на `PlayerEvent.Clone` (wasDeath) — возвращаются новому игроку. `PlayerEvent.PlayerLoggedInEvent` — страховка для зависших записей. Матчинг по registry-id предмета и по тегам (`#`).

**Tech Stack:** Java 21, Minecraft 1.21.1, NeoForge 21.1.172, Gson (конфиг). Тест-фреймворка в репозитории нет — верификация через `./gradlew compileJava` + код-ревью + внутриигровая проверка пользователем (CLAUDE.md: `runClient` не работает из текущего пути).

---

## Замечание по верификации (важно)

В этом репозитории **нет `src/test`** и `runClient`/`runServer` не запускаются из каталога с `!` в пути. Поэтому классический TDD с авто-тестами неприменим. Верификация каждой задачи:

1. `./gradlew compileJava` — основная проверка (вся логика в `src/main`).
2. Визуальная проверка кода против плана.
3. Внутриигровую проверку (предмет из пула не выпал и остался после респавна; предмет вне пула выпал) выполняет пользователь из пути без `!`.

`./gradlew compileClientJava` гоняем один раз в конце (клиент не затрагивается, но проверяем отсутствие косвенных поломок).

---

## File Structure

- **Modify** `src/main/java/ru/liko/pjmbasemod/Config.java` — новая секция `deathKeep` (вложенный класс `DeathKeep`), поле в `ConfigData`, ветка в `normalize()`, два публичных геттера.
- **Create** `src/main/java/ru/liko/pjmbasemod/common/death/DeathKeepService.java` — вся логика подсистемы (резолв пула, матчинг, три обработчика событий, стэш).

Регистрация обработчиков — через `@EventBusSubscriber(modid = Pjmbasemod.MODID)` на самом классе сервиса (как у `PjmServerEvents`), отдельная точка входа не нужна.

---

## Task 1: Секция `deathKeep` в конфиге

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/Config.java`

- [ ] **Step 1: Добавить поле секции в `ConfigData`**

Найди класс `ConfigData` (около строки 245). После строки `Commands commands = new Commands();` добавь поле:

```java
        Commands commands = new Commands();
        DeathKeep deathKeep = new DeathKeep();
```

- [ ] **Step 2: Добавить нормализацию секции**

В методе `ConfigData.normalize()`, рядом с другими null-проверками секций (после `if (commands == null) commands = new Commands();`), добавь:

```java
            if (commands == null) commands = new Commands();
            if (deathKeep == null) deathKeep = new DeathKeep();

            if (deathKeep.items == null) deathKeep.items = new ArrayList<>();
```

(Строку `if (commands == null) ...` не дублируй — она уже есть; показано для контекста места вставки. Добавляются только строки про `deathKeep`.)

- [ ] **Step 3: Добавить вложенный класс `DeathKeep`**

Рядом с другими секционными классами (например, сразу после класса `static final class Commands { ... }` около строки 369) добавь:

```java
    static final class DeathKeep {
        /** Общий выключатель подсистемы. */
        boolean enabled = true;
        /**
         * Записи пула: registry-id предмета (namespace:path) — точное совпадение,
         * либо тег предметов с префиксом '#' (#namespace:path) — совпадение по тегу.
         */
        List<String> items = new ArrayList<>();
    }
```

- [ ] **Step 4: Добавить публичные геттеры**

В блоке геттеров (после `public static boolean isGarageEnabled() { return data().garage.enabled; }`, около строки 120) добавь:

```java
    public static boolean isGarageEnabled() { return data().garage.enabled; }
    public static boolean isDeathKeepEnabled() { return data().deathKeep.enabled; }
    public static List<? extends String> getDeathKeepItems() { return data().deathKeep.items; }
```

(Строка `isGarageEnabled` уже есть — показана для контекста. Добавляются только две строки про deathKeep.)

- [ ] **Step 5: Скомпилировать**

Run: `./gradlew compileJava`
Expected: `BUILD SUCCESSFUL`. Класс `DeathKeep`, поле `deathKeep`, геттеры `isDeathKeepEnabled`/`getDeathKeepItems` компилируются. `List`/`ArrayList` уже импортированы в `Config.java`.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/ru/liko/pjmbasemod/Config.java
git commit -m "Config: секция deathKeep (пул предметов keep-on-death)"
```

---

## Task 2: Сервис `DeathKeepService`

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/death/DeathKeepService.java`

- [ ] **Step 1: Создать класс сервиса целиком**

Создай файл `src/main/java/ru/liko/pjmbasemod/common/death/DeathKeepService.java` со следующим содержимым:

```java
package ru.liko.pjmbasemod.common.death;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * Локальный «keepInventory» только для предметов из пула {@code deathKeep} в конфиге.
 * При смерти совпавшие предметы изымаются из инвентаря (до ванильного дропа) и
 * возвращаются игроку на респавне.
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class DeathKeepService {

    private DeathKeepService() {}

    /** Предметы, изъятые при смерти, ожидающие возврата на респавне. Ключ — UUID игрока. */
    private static final Map<UUID, List<ItemStack>> STASH = new HashMap<>();

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!Config.isDeathKeepEnabled()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        Set<ResourceLocation> ids = new HashSet<>();
        List<TagKey<Item>> tags = new ArrayList<>();
        resolvePool(ids, tags);
        if (ids.isEmpty() && tags.isEmpty()) return;

        Inventory inv = player.getInventory();
        List<ItemStack> kept = new ArrayList<>();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack.isEmpty() || !matches(stack, ids, tags)) continue;
            kept.add(stack.copy());
            inv.setItem(slot, ItemStack.EMPTY);
        }
        if (!kept.isEmpty()) {
            STASH.put(player.getUUID(), kept);
            if (Config.isDebug()) {
                Pjmbasemod.LOGGER.info("DeathKeep: сохранено {} стек(ов) для {}", kept.size(), player.getGameProfile().getName());
            }
        }
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        restore(player);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        // Страховка: если игрок вышел между смертью и респавном — вернём при входе.
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        restore(player);
    }

    private static void restore(ServerPlayer player) {
        List<ItemStack> kept = STASH.remove(player.getUUID());
        if (kept == null || kept.isEmpty()) return;
        Inventory inv = player.getInventory();
        for (ItemStack stack : kept) {
            if (stack.isEmpty()) continue;
            // Инвентарь на респавне пуст, поэтому add почти всегда вмещает всё;
            // остаток (теоретический) роняем рядом как страховку.
            if (!inv.add(stack) && !stack.isEmpty()) {
                player.drop(stack, false);
            }
        }
    }

    private static void resolvePool(Set<ResourceLocation> ids, List<TagKey<Item>> tags) {
        for (String raw : Config.getDeathKeepItems()) {
            if (raw == null) continue;
            String entry = raw.trim();
            if (entry.isEmpty()) continue;
            if (entry.startsWith("#")) {
                ResourceLocation tagId = ResourceLocation.tryParse(entry.substring(1));
                if (tagId != null) tags.add(TagKey.create(Registries.ITEM, tagId));
            } else {
                ResourceLocation id = ResourceLocation.tryParse(entry);
                if (id != null) ids.add(id);
            }
        }
    }

    private static boolean matches(ItemStack stack, Set<ResourceLocation> ids, List<TagKey<Item>> tags) {
        if (stack.isEmpty()) return false;
        if (!ids.isEmpty()) {
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (ids.contains(key)) return true;
        }
        for (TagKey<Item> tag : tags) {
            if (stack.is(tag)) return true;
        }
        return false;
    }
}
```

- [ ] **Step 2: Скомпилировать**

Run: `./gradlew compileJava`
Expected: `BUILD SUCCESSFUL`. Все импорты резолвятся, `@EventBusSubscriber` регистрирует три обработчика автоматически.

- [ ] **Step 3: Проверить регистрацию событий по логам сборки**

Убедись, что нет предупреждений компилятора о неиспользуемых/неверных сигнатурах `@SubscribeEvent`. Сигнатуры: один параметр-событие, `public static void`, класс с `@EventBusSubscriber`.

- [ ] **Step 4: Commit**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/death/DeathKeepService.java
git commit -m "Death: keep-on-death пул — изъятие при смерти и возврат на респавне"
```

---

## Task 3: Итоговая верификация и дефолтный конфиг

**Files:**
- (без правок кода — проверка)

- [ ] **Step 1: Полная компиляция common + client**

Run: `./gradlew compileJava compileClientJava`
Expected: `BUILD SUCCESSFUL`. Клиент не затрагивается, но проверяем отсутствие косвенных поломок.

- [ ] **Step 2: Проверить, что секция попадёт в дефолтный конфиг**

Открой `Config.java`, удостоверься: `ConfigData` содержит поле `deathKeep`, оно сериализуется Gson'ом (поля package-private — Gson их видит). При первом запуске на чистом мире в `config/pjmbasemod/config.json` появится:

```json
"deathKeep": {
  "enabled": true,
  "items": []
}
```

- [ ] **Step 3: Передать пользователю чек-лист внутриигровой проверки**

Сообщи пользователю (запуск из пути без `!`):
1. Прописать в `config/pjmbasemod/config.json` → `deathKeep.items`, например `["superbwarfare:ak_47", "#minecraft:swords"]`, выполнить `/pjm ... reload` (или перезайти).
2. Взять предмет из пула + посторонний предмет, умереть.
3. Ожидание: предмет из пула НЕ выпал на землю и присутствует в инвентаре после респавна; посторонний предмет выпал как обычно.
4. Проверить кейс с включённым геймрулом `keepInventory` — поведение корректно (всё сохраняется).

---

## Self-Review

**Spec coverage:**
- Конфиг `deathKeep` (enabled + items, id + теги `#`) → Task 1. ✓
- Изъятие на `LivingDeathEvent`, возврат на `PlayerEvent.Clone`, страховка на login → Task 2. ✓
- Матчинг по registry-id и тегам, игнор NBT → `matches()` в Task 2. ✓
- Взаимодействие с `keepInventory` (корректно в обоих случаях) → покрыто логикой изъятия до дропа; проверка — Task 3 step 3.4. ✓
- Граничные случаи (выход между смертью/респавном, полный инвентарь) → `onLogin` + `inv.add`/`drop` в Task 2. ✓
- YAGNI: без рандома, без JSON-реестра, без сети, без локализации → соблюдено. ✓

**Placeholder scan:** плейсхолдеров нет — весь код приведён целиком.

**Type consistency:** `Config.isDeathKeepEnabled()`/`getDeathKeepItems()` (Task 1) совпадают с вызовами в `DeathKeepService` (Task 2). `getDeathKeepItems()` возвращает `List<? extends String>`, итерируется как `for (String raw : ...)` — корректно (элементы — `String`). Методы `Inventory`: `getContainerSize`/`getItem`/`setItem`/`add` — совпадают с паттернами `InventoryLimitService`/`WarehouseManager`. `Config.isDebug()` и `Pjmbasemod.LOGGER` существуют.
