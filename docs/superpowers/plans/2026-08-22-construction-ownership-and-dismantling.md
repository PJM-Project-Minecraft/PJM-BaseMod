# Construction Ownership and Dismantling Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Привязать поддоны БК к конкретному ралли, каскадно удалять их вместе с родителем, добавить авторитетный демонтаж через Shift + Interaction и усилить неоновый preview.

**Architecture:** `ConstructionOwnershipRules` содержит чистые правила прав и миграционного выбора родителя. `RallyEntity` хранит синхронизированный и NBT-персистентный `anchorRallyId`, а `RallyManager.removeRally(...)` остаётся единственным seam каскада; выгруженные дочерние сущности самоуничтожаются при загрузке. `BaseModInteractionProvider` лишь отображает действие, серверная проверка остаётся в `RallyManager`.

**Tech Stack:** Java 21, Minecraft 1.21.1, NeoForge 21.1.172, PJM-API Interaction Manager, JUnit 5, SBM v1 renderer.

**Spec:** `docs/superpowers/specs/2026-08-22-construction-ownership-and-dismantling-design.md`

## Global Constraints

- Common не импортирует `net.minecraft.client` или `ru.liko.pjmbasemod.client`.
- Клиентское действие не является источником прав; сервер повторно проверяет Shift, автора, отряд и роль.
- Обычное взаимодействие с поддоном продолжает пополнять БК.
- Враги не получают демонтаж; саботаж ралли остаётся без изменения.
- Каскад действует при любом вызове `removeRally(...)`.
- Отдельный `SavedData` построек и новый сетевой пакет не добавляются.
- Новый ключ локализации добавляется в `ru_ru`, `en_us`, `uk_ua`, `de_de`, `zh_cn`.

---

### Task 1: Чистые правила владения

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/construction/ConstructionOwnershipRules.java`
- Create: `src/test/java/ru/liko/pjmbasemod/common/construction/ConstructionOwnershipRulesTest.java`

**Interfaces:**
- Produces: `canDismantle(UUID playerId, boolean squadLeader, String playerTeam, int playerSquadId, UUID ownerId, String constructionTeam, int constructionSquadId)`.
- Produces: `findLegacyAnchor(Collection<Rally> rallies, UUID ownerId, String dimension, Vec3 position, double radius)` returning the unique matching `Rally` or `null`.

- [ ] **Step 1: Write failing permission tests**

```java
assertTrue(canDismantle(owner, false, "team2", 7, owner, "team2", 7));
assertTrue(canDismantle(leader, true, "team2", 7, owner, "team2", 7));
assertFalse(canDismantle(ally, false, "team2", 7, owner, "team2", 7));
assertFalse(canDismantle(leader, true, "team2", 8, owner, "team2", 7));
assertFalse(canDismantle(enemy, true, "team1", 7, owner, "team2", 7));
```

- [ ] **Step 2: Write failing legacy-anchor tests**

```java
assertSame(anchor, findLegacyAnchor(List.of(anchor), owner, "minecraft:overworld", palletPos, 50));
assertNull(findLegacyAnchor(List.of(anchor), otherOwner, "minecraft:overworld", palletPos, 50));
assertNull(findLegacyAnchor(List.of(anchor), owner, "minecraft:the_nether", palletPos, 50));
assertNull(findLegacyAnchor(List.of(anchor), owner, "minecraft:overworld", farPos, 50));
```

- [ ] **Step 3: Run the focused test and verify RED**

Run: `./gradlew test --tests 'ru.liko.pjmbasemod.common.construction.ConstructionOwnershipRulesTest' --console=plain --max-workers=1`

Expected: compilation fails because `ConstructionOwnershipRules` does not exist.

- [ ] **Step 4: Implement the minimal pure rules**

Normalize team ids with `Teams.normalize`, compare the owner first, and allow the leader branch only when normalized team and squad both match. Legacy matching requires owner, exact dimension and planar squared distance `<= radius * radius`; return `null` unless exactly one rally matches.

- [ ] **Step 5: Run the focused test and verify GREEN**

Run the Step 3 command. Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/construction/ConstructionOwnershipRules.java src/test/java/ru/liko/pjmbasemod/common/construction/ConstructionOwnershipRulesTest.java
git commit -m "feat: добавить правила владения постройками"
```

### Task 2: Parent UUID, миграция и каскад

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/entity/RallyEntity.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/rally/RallyManager.java`

**Interfaces:**
- Consumes: `ConstructionOwnershipRules.findLegacyAnchor(...)`.
- Produces: `RallyEntity.attachToRally(Rally rally, UUID ownerId)`, `anchorRallyId()`, `belongsTo(UUID rallyId)`.
- Produces: `RallyManager.maintainStandaloneConstruction(RallyEntity entity)` and private `removeOwnedConstructions(MinecraftServer server, UUID rallyId)`.

- [ ] **Step 1: Add parent entity data and NBT persistence**

Define an `OPTIONAL_UUID` accessor. `attachToRally` sets standalone mode, parent UUID, team, squad and author. Save/load `AnchorRallyId`, `ConstructionTeam` and `ConstructionSquad`.

- [ ] **Step 2: Attach new pallets to the authoritative anchor**

Replace `setOwnerId(...); markStandaloneAmmoPallet()` in `handleConstructionPlace` with `attachToRally(anchor, player.getUUID())`.

- [ ] **Step 3: Implement loaded and unloaded orphan cleanup**

Every second, standalone entities call `maintainStandaloneConstruction`. A missing parent triggers unique legacy adoption; if adoption fails or the stored parent no longer exists, call `discard()`.

- [ ] **Step 4: Add cascade to the single removal seam**

Before deleting the parent record, scan `server.getAllLevels()` and each level's loaded entities; discard standalone `RallyEntity` values where `belongsTo(rally.id())` is true. Leave unloaded chunks untouched so their tick guard removes them on next load.

- [ ] **Step 5: Run regression tests and compilation**

Run: `./gradlew test --tests 'ru.liko.pjmbasemod.common.construction.*' compileJava --console=plain --max-workers=1`

Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/entity/RallyEntity.java src/main/java/ru/liko/pjmbasemod/common/rally/RallyManager.java
git commit -m "feat: каскадно удалять постройки ралли"
```

### Task 3: Shift + Interaction демонтаж

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/interaction/BaseModInteractionProvider.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/rally/RallyManager.java`
- Modify: `src/client/resources/assets/pjmbasemod/lang/ru_ru.json`
- Modify: `src/client/resources/assets/pjmbasemod/lang/en_us.json`
- Modify: `src/client/resources/assets/pjmbasemod/lang/uk_ua.json`
- Modify: `src/client/resources/assets/pjmbasemod/lang/de_de.json`
- Modify: `src/client/resources/assets/pjmbasemod/lang/zh_cn.json`

**Interfaces:**
- Consumes: `ConstructionOwnershipRules.canDismantle(...)`.
- Produces: action id `pjmbasemod:construction/dismantle` and `RallyManager.handleDismantle(ServerPlayer, RallyEntity)`.

- [ ] **Step 1: Add server-authoritative dismantle handler**

Reject unless `player.isShiftKeyDown()`, exact target is still present and `canDismantle` passes against the live parent/rally. Standalone target is discarded directly; rally target goes through `removeRally(...)`.

- [ ] **Step 2: Route the contextual action**

For authorized allied targets with Shift held, return only «Демонтировать». Without Shift, keep refill/stabilize behavior. Resolve enemy sabotage before dismantle so enemies never see the new action.

- [ ] **Step 3: Add all five translations**

Use `interaction.pjmbasemod.construction.dismantle`: `Демонтировать`, `Dismantle`, `Демонтувати`, `Demontieren`, `拆除`.

- [ ] **Step 4: Validate localization JSON and compile both sides**

Run a JSON parser over all five files, then `./gradlew compileJava compileClientJava --console=plain --max-workers=1`.

Expected: all JSON files parse and both compilers pass.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/interaction/BaseModInteractionProvider.java src/main/java/ru/liko/pjmbasemod/common/rally/RallyManager.java src/client/resources/assets/pjmbasemod/lang
git commit -m "feat: добавить демонтаж построек через Interaction Manager"
```

### Task 4: Плотный неоновый preview

**Files:**
- Modify: `src/client/java/ru/liko/pjmbasemod/client/construction/ConstructionPreviewRenderer.java`

**Interfaces:**
- Consumes: существующий `PlacementController.Preview` и настоящие SBM-модели.
- Produces: насыщенное полнояркое зелёное/красное тело и emissive-край с сохранённым depth test.

- [ ] **Step 1: Change only preview presentation constants**

Use valid RGBA body `(0.02, 1.0, 0.08, 0.62)`, invalid `(1.0, 0.03, 0.03, 0.62)`, pending alpha `0.38`, and outline alpha `0.92` with scale `1.010`. Keep `LightTexture.FULL_BRIGHT`, model geometry, texture detail and zone renderer unchanged.

- [ ] **Step 2: Compile client source set**

Run: `./gradlew compileClientJava --console=plain --max-workers=1`

Expected: PASS.

- [ ] **Step 3: Commit**

```bash
git add src/client/java/ru/liko/pjmbasemod/client/construction/ConstructionPreviewRenderer.java
git commit -m "style: усилить неоновый preview строительства"
```

### Task 5: Полная проверка и Prism

**Files:**
- Verify: all changed files
- Install: `/home/liko/.local/share/PrismLauncher/instances/1.21.1/minecraft/mods/pjmbasemod-0.2.0-client.jar`

**Interfaces:**
- Consumes: completed Tasks 1-4.
- Produces: verified client JAR installed into the named Prism instance.

- [ ] **Step 1: Run project verification**

Run: `./dev-check`

Run: `./gradlew test verifySourceSetBoundaries verifyServerJarContents build --max-workers=1 --console=plain`

Run: `git diff --check`

Expected: every command exits 0.

- [ ] **Step 2: Verify the game is stopped**

Run: `pgrep -af '[n]et.minecraft.client.main.Main'`

Expected: no output. If Minecraft is running, do not overwrite the JAR.

- [ ] **Step 3: Back up and install the JAR**

Copy the currently installed JAR to `.codex-backups/pjmbasemod-0.2.0-client-before-construction-ownership.jar`, copy the new `build/libs/pjmbasemod-0.2.0-client.jar` into `mods`, then compare SHA-256 hashes and run `unzip -t`.

- [ ] **Step 4: Report the remaining live checks**

Ask the user to restart Prism and verify cascade removal, Shift + Interaction permissions, refill without Shift, and green/red preview against the supplied scene reference.
