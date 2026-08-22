# Squad-style Knockdown Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Реализовать server-authoritative Squad-style нокдаун с физическим PJM-Ragdoll, вызовом медика, удерживаемой реанимацией, surrender, защищёнными маркерами и корректной окончательной смертью.

**Architecture:** BaseMod владеет чистыми правилами, runtime-сессиями, матчевым lifecycle, сетью и HUD. PJM-Ragdoll получает только узкий метод поиска физического тела игрока. Сервер принимает только intents и сам рассчитывает время, прогресс, получателей и координаты.

**Tech Stack:** Java 21, Minecraft 1.21.1, NeoForge 21.1.172, JUnit 5, CustomPacketPayload/StreamCodec, PJM-API contextual interactions, PJM-Ragdoll gameplay API.

**Spec:** `docs/superpowers/specs/2026-08-22-squad-knockdown-design.md`

## Global Constraints

- BaseMod common не импортирует `net.minecraft.client`, Blaze3D, LWJGL или `ru.liko.pjmbasemod.client`.
- Ragdoll знает только о физическом теле; команды, фракции, роли, маркеры и HUD остаются в BaseMod.
- Стандартные значения: bleed-out 90 с, call cooldown 10 с, surrender 15+3 с, revive 10/6 с, здоровье 20%, marker range 120 блоков, interaction range 2,5 блока.
- Клиент не передаёт координаты, роль, команду, фазу, оставшееся время или процент прогресса.
- Новые строки добавляются в `ru_ru`, `en_us`, `uk_ua`, `de_de`, `zh_cn`.
- Сетевой состав требует bump `PjmNetworking.VERSION`.
- Изменения выполняются TDD: каждый production-unit начинается с наблюдаемого RED-теста.
- Пользовательские незакоммиченные изменения Trauma/HUD в основном checkout не изменяются и не коммитятся.

---

## Карта файлов

### PJM-Ragdoll

- `src/main/java/ru/liko/pjmragdoll/api/PjmRagdollApi.java` — публичный `bodyOf(ServerPlayer)`.
- `src/main/java/ru/liko/pjmragdoll/server/PlayerRagdolls.java` — единственное знание о связи passenger/body.
- BaseMod compile-contract test Task 2 фиксирует наличие `bodyOf`; Ragdoll runtime lookup проверяется сборкой и Prism-сценой, потому что проект не содержит test harness для создания `ServerPlayer`/entity.

### BaseMod common/server gameplay

- `src/main/java/ru/liko/pjmbasemod/common/knockdown/KnockdownRules.java` — чистые решения damage, penalty, marker policy, surrender и revive.
- `src/main/java/ru/liko/pjmbasemod/common/knockdown/DownedSession.java` — один runtime aggregate раненого.
- `src/main/java/ru/liko/pjmbasemod/common/knockdown/DownedAttribution.java` — исходный/финальный ответственный игрок и source snapshot.
- `src/main/java/ru/liko/pjmbasemod/common/knockdown/FinalDeathContext.java` — краткоживущий override для существующего death lifecycle.
- `src/main/java/ru/liko/pjmbasemod/common/knockdown/KnockdownRecovery.java` — persisted player tag `pjmbasemod:knockdown_recovery`.
- `src/main/java/ru/liko/pjmbasemod/common/knockdown/KnockdownManager.java` — state machine, damage events, tick, call/revive/surrender/lifecycle.
- `src/main/java/ru/liko/pjmbasemod/common/knockdown/KnockdownInteraction.java` — contextual `F` action над физическим телом.
- `src/main/java/ru/liko/pjmbasemod/common/interaction/BaseModInteractionProvider.java` — объявление и маршрутизация action `pjmbasemod:revive`.
- `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java` — tick, final-death override и results cleanup.
- `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java` — закрытие сессий перед results stabilization.
- `src/main/java/ru/liko/pjmbasemod/common/medkit/MedkitManager.java` — аптечка не начинает лечение downed-цели.
- `src/main/java/ru/liko/pjmbasemod/trauma/common/event/AllyHealingEventHandler.java` — удалить мгновенный revive бинтом.
- `src/main/java/ru/liko/pjmbasemod/trauma/common/command/TraumaCommands.java` — `/trauma giveup` только permission level 2 diagnostic.
- `src/main/java/ru/liko/pjmbasemod/trauma/Config.java` — полный серверный блок Knockdown.
- `src/main/java/ru/liko/pjmbasemod/trauma/common/knockdown/KnockdownManager.java` — удалить старый прототип после переноса callers.

### Сеть

- `src/main/java/ru/liko/pjmbasemod/common/network/packet/KnockdownCallPacket.java` — пустой C→S intent вызова.
- `src/main/java/ru/liko/pjmbasemod/common/network/packet/KnockdownRevivePacket.java` — C→S `{bodyEntityId, active}` keepalive/cancel.
- `src/main/java/ru/liko/pjmbasemod/common/network/packet/KnockdownSurrenderPacket.java` — C→S `{active}`.
- `src/main/java/ru/liko/pjmbasemod/common/network/packet/KnockdownSelfPacket.java` — S→C состояние раненого.
- `src/main/java/ru/liko/pjmbasemod/common/network/packet/KnockdownMarkerPacket.java` — S→C полная замена списка разрешённых marker records.
- `src/main/java/ru/liko/pjmbasemod/common/network/packet/KnockdownReviverPacket.java` — S→C подтверждённая цель и progress реанимирующего.
- `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java` — VERSION, регистрация и handlers.
- `src/main/java/ru/liko/pjmbasemod/common/network/ClientPacketProxy.java` — три S→C callback.
- `src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java` — запись packet snapshots в client state.

### Клиент

- `src/client/java/ru/liko/pjmbasemod/client/knockdown/ClientKnockdownState.java` — immutable self/marker/reviver state и stale cleanup.
- `src/client/java/ru/liko/pjmbasemod/client/knockdown/KnockdownInputController.java` — V-call, X start/cancel, revive keepalive.
- `src/client/java/ru/liko/pjmbasemod/client/knockdown/KnockdownHudOverlay.java` — downed HUD и server-recognized progress.
- `src/client/java/ru/liko/pjmbasemod/client/knockdown/KnockdownMarkerRenderer.java` — through-wall billboard над телом/последней серверной позицией.
- `src/client/java/ru/liko/pjmbasemod/client/input/ModKeyBindings.java` — `CALL_MEDIC` на V и `SURRENDER` на X.
- `src/client/java/ru/liko/pjmbasemod/client/gui/overlay/ClientOverlays.java` — регистрация HUD.
- `src/client/resources/assets/pjmbasemod/lang/{ru_ru,en_us,uk_ua,de_de,zh_cn}.json` — keybind/HUD/marker тексты.

### Тесты

- `src/test/java/ru/liko/pjmbasemod/common/knockdown/KnockdownRulesTest.java` — damage и damage penalty.
- `src/test/java/ru/liko/pjmbasemod/common/knockdown/KnockdownActionRulesTest.java` — surrender/revive/call.
- `src/test/java/ru/liko/pjmbasemod/common/knockdown/KnockdownMarkerPolicyTest.java` — recipient filtering.
- `src/test/java/ru/liko/pjmbasemod/common/knockdown/DownedSessionTest.java` — state transitions и один reviver.
- `src/test/java/ru/liko/pjmbasemod/common/network/KnockdownPacketCodecTest.java` — round-trip snapshots и bounds.

---

### Task 1: Чистые правила и state aggregate

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/knockdown/KnockdownRules.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/knockdown/DownedSession.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/knockdown/KnockdownRulesTest.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/knockdown/KnockdownActionRulesTest.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/knockdown/KnockdownMarkerPolicyTest.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/knockdown/DownedSessionTest.java`

**Interfaces:**
- Produces: `DamageDecision decideDamage(DamageContext context)`, `long damagePenaltyTicks(float damage, float secondsPerPoint, int maxSeconds)`, `boolean canSeeMarker(MarkerContext context)`, `long reviveDurationTicks(boolean medic, int allySeconds, int medicSeconds)`.
- Produces: `DownedSession.start(UUID playerId, UUID bodyId, long nowTick, long endTick, DownedAttribution attribution)` and mutation methods `callMedic`, `beginRevive`, `cancelRevive`, `shortenBleedOut`, `beginSurrender`, `cancelSurrender`.

- [ ] **Step 1: Написать RED-тесты damage decision**

```java
@Test void обычныйЛетальныйУронДаётНокдаун() {
    assertEquals(KNOCKDOWN, decideDamage(lethalContext(20f, 20f)));
}
@Test void voidИOverkillОбходятНокдаун() {
    assertEquals(INSTANT_DEATH, decideDamage(lethalContext(20f, 20f).withVoid(true)));
    assertEquals(INSTANT_DEATH, decideDamage(lethalContext(20f, 32f).withOverkillMargin(12f)));
}
@Test void повторныйУронПропорционаленИОграничен() {
    assertEquals(100L, damagePenaltyTicks(5f, 1f, 20));
    assertEquals(400L, damagePenaltyTicks(100f, 1f, 20));
}
```

- [ ] **Step 2: Запустить `./gradlew test --tests '*KnockdownRulesTest' --console=plain` и подтвердить FAIL из-за отсутствующих типов.**
- [ ] **Step 3: Реализовать immutable `DamageContext`, `MarkerContext`, enum `DamageDecision` и чистые функции без Minecraft imports.**
- [ ] **Step 4: Повторить тест; ожидается PASS.**
- [ ] **Step 5: Написать RED-тесты marker policy: same squad видит, medic той же команды видит, enemy/dimension/out-of-range не видит.**
- [ ] **Step 6: Реализовать `canSeeMarker` как один policy predicate и получить PASS.**
- [ ] **Step 7: Написать RED-тесты state aggregate: call cooldown, surrender 15+3, revive 10/6, один reviver, cancel сбрасывает progress.**
- [ ] **Step 8: Реализовать `DownedSession` с фазами `DOWNED`/`REVIVING`; все переходы возвращают boolean/result и не зависят от Minecraft.**
- [ ] **Step 9: Запустить `./gradlew test --tests '*knockdown*' --console=plain`; ожидается PASS.**
- [ ] **Step 10: Commit BaseMod: `git commit -m "feat: добавить правила и состояния нокдауна"`.**

### Task 2: Узкий body lookup в PJM-Ragdoll

**Files:**
- Modify: `PJM-Ragdooll/src/main/java/ru/liko/pjmragdoll/api/PjmRagdollApi.java`
- Modify: `PJM-Ragdooll/src/main/java/ru/liko/pjmragdoll/server/PlayerRagdolls.java`

**Interfaces:**
- Produces: `@Nullable public static RagdollEntity bodyOf(ServerPlayer player)`.
- Consumes later: BaseMod проверяет UUID, dimension, position, mount и LOS только через возвращённую entity.

- [ ] **Step 1: Добавить compile-contract вызов `PjmRagdollApi.bodyOf(player)` в временный RED adapter test BaseMod и подтвердить compile FAIL.**
- [ ] **Step 2: Реализовать `PlayerRagdolls.bodyOf`: вернуть vehicle только если это `RagdollEntity`, иначе null; прокинуть через API.**
- [ ] **Step 3: Запустить в Ragdoll `./gradlew compileJava build --console=plain`; ожидается PASS.**
- [ ] **Step 4: Commit Ragdoll: `git commit -m "feat: открыть поиск физического тела игрока"`.**

### Task 3: Server state machine, recovery и окончательная смерть

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/knockdown/DownedAttribution.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/knockdown/FinalDeathContext.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/knockdown/KnockdownRecovery.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/knockdown/KnockdownManager.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/trauma/Config.java`
- Delete after caller migration: `src/main/java/ru/liko/pjmbasemod/trauma/common/knockdown/KnockdownManager.java`

**Interfaces:**
- Produces: `isDowned(Player)`, `onServerTick(MinecraftServer)`, `closeForResults(MinecraftServer)`, `forceDeath(ServerPlayer, EndReason)`, `finalDeath(UUID)`.
- `FinalDeathContext.resolveKiller/resolveSourceSnapshot` is consumed by `PjmServerEvents.onLivingDeath` and removed in `finally`.

- [ ] **Step 1: Написать RED-тест state coordinator на atomic start failure: recovery marker и partial session должны быть очищены, damage остаётся летальным.**
- [ ] **Step 2: Реализовать start sequence: marker → `knockDown` → validate body/mount → session → cancel damage; при исключении/невалидном body вызвать `standUp`, clear marker, не отменять damage.**
- [ ] **Step 3: Написать RED-тесты attribution: первоначальный attacker сохраняется для bleed-out, finisher заменяет его, environmental hit не заменяет.**
- [ ] **Step 4: Реализовать `DownedAttribution` и bounded `FinalDeathContext`; death-event читает override killer/source metadata ровно один раз.**
- [ ] **Step 5: Добавить damage hooks: downed-player damage не снимает HP, `RagdollDamageEvent` уменьшает timer пропорционально; void, `/kill`, close explosion, vehicle destruction и overkill возвращают instant death.**
- [ ] **Step 6: Добавить persisted recovery tag под `ServerPlayer.PERSISTED_NBT_TAG`; login только ставит pending, следующий player tick вызывает final death.**
- [ ] **Step 7: Добавить Config entries из spec с bounds: секунды `1..600`, проценты `0.05..1.0`, range `1..512`, damage coefficients `0..100`. Старый `damagePenaltySeconds` больше не читается runtime.**
- [ ] **Step 8: Запустить `./gradlew test --tests '*knockdown*' compileJava --console=plain`; ожидается PASS.**
- [ ] **Step 9: Commit BaseMod: `git commit -m "feat: реализовать серверный lifecycle нокдауна"`.**

### Task 4: Revive, вызов медика и surrender intents

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/knockdown/KnockdownInteraction.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/knockdown/KnockdownManager.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/interaction/BaseModInteractionProvider.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/medkit/MedkitManager.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/trauma/common/event/AllyHealingEventHandler.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/trauma/common/command/TraumaCommands.java`

**Interfaces:**
- Produces: `handleMedicCall(ServerPlayer)`, `handleRevive(ServerPlayer, int bodyEntityId, boolean active)`, `handleSurrender(ServerPlayer, boolean active)`.
- `KnockdownInteraction.actionFor(viewer, body)` возвращает action только для живого союзника с бинтом; execute запускает revive, keepalive продолжает сетевой intent.

- [ ] **Step 1: Написать RED-тест validation matrix revive: same faction, alive, not downed, bandage main hand, <=2.5, LOS, body UUID/mount совпадают.**
- [ ] **Step 2: Реализовать validator и один active reviver; medic определяется `RoleService.currentRole(player) == CombatRole.MEDIC`.**
- [ ] **Step 3: Реализовать успешный revive: consume one bandage only at completion, `standUp`, 20% max HP, trauma не очищать, sprint lock, `RankService.handleRevive` с pair cooldown 300 с.**
- [ ] **Step 4: Удалить мгновенный revive из `AllyHealingEventHandler`; downed target блокирует обычное medical apply. `MedkitManager` продолжает отклонять downed target.**
- [ ] **Step 5: Добавить contextual action `pjmbasemod:revive` над Ragdoll в `BaseModInteractionProvider`; label показывает 10 или 6 секунд.**
- [ ] **Step 6: Реализовать call cooldown 10 с без продления bleed-out и surrender start/cancel с unlock 15 с, hold 3 с, блокировкой в `REVIVING`.**
- [ ] **Step 7: Ограничить `/trauma giveup` permission level 2 и направить его в diagnostic `forceDeath`, обычный gameplay использует X.**
- [ ] **Step 8: Запустить `./gradlew test --tests '*knockdown*' compileJava --console=plain`; ожидается PASS.**
- [ ] **Step 9: Commit BaseMod: `git commit -m "feat: добавить вызов медика и удерживаемую реанимацию"`.**

### Task 5: Защищённый сетевой протокол и snapshots

**Files:**
- Create six packet files listed in the file map.
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/ClientPacketProxy.java`
- Test: `src/test/java/ru/liko/pjmbasemod/common/network/KnockdownPacketCodecTest.java`

**Interfaces:**
- C→S handlers call only the three manager intent methods.
- S→C proxy callbacks: `knockdownSelf(KnockdownSelfPacket)`, `knockdownMarkers(KnockdownMarkerPacket)`, `knockdownReviver(KnockdownReviverPacket)`.

- [ ] **Step 1: Написать RED codec round-trip tests для self, marker list и reviver snapshots, включая empty marker replacement.**
- [ ] **Step 2: Реализовать payload records и bounded codecs: имена <=64, marker list <=128, dimension как `ResourceLocation`, UUID/position/progress/ticks server-owned.**
- [ ] **Step 3: Зарегистрировать C→S и S→C handlers, увеличить `VERSION` на один и добавить protocol comment.**
- [ ] **Step 4: В manager раз в 20 ticks строить полный marker list отдельно для каждого viewer через `KnockdownRules.canSeeMarker`; немедленно пересылать после call/revive/death.**
- [ ] **Step 5: Проверить, что enemy, другая dimension и distance >120 никогда не попадают в сериализуемый список.**
- [ ] **Step 6: Запустить packet tests, `compileJava` и `verifySourceSetBoundaries`; ожидается PASS.**
- [ ] **Step 7: Commit BaseMod: `git commit -m "feat: синхронизировать нокдаун и маркеры"`.**

### Task 6: Client input, HUD и world marker

**Files:**
- Create four client files listed in the file map.
- Modify: `src/client/java/ru/liko/pjmbasemod/client/input/ModKeyBindings.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/gui/overlay/ClientOverlays.java`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java`
- Modify five language JSON files.

**Interfaces:**
- `ClientKnockdownState.replaceSelf`, `replaceMarkers`, `replaceReviver`, `reset` вызываются только client proxy.
- Input controller отправляет call один раз на click, surrender start/cancel по edge, revive keepalive максимум раз в 5 ticks при удержании contextual F над признанным body.

- [ ] **Step 1: Добавить key mappings V/X и input controller; сервер остаётся единственным источником cooldown/progress.**
- [ ] **Step 2: Реализовать client state как полную замену snapshots; disconnect/world unload очищают self, markers и reviver.**
- [ ] **Step 3: Реализовать downed HUD: «Тяжело ранен», bleed-out, V cooldown, X unlock/hold, reviver name/progress. Не читать server manager напрямую.**
- [ ] **Step 4: Реализовать billboard marker AFTER_ENTITIES с отключённым depth-test, ромбом/крестом, именем, distance, bleed-out; position берётся из tracked body, fallback — snapshot.**
- [ ] **Step 5: При marker phase `REVIVING` заменить call icon progress ring/bar; empty list немедленно убирает все markers.**
- [ ] **Step 6: Добавить все ключи во все пять языков и проверить JSON через `jq empty` для каждого файла.**
- [ ] **Step 7: Запустить `./gradlew compileClientJava verifySourceSetBoundaries verifyServerJarContents --console=plain`; ожидается PASS.**
- [ ] **Step 8: Commit BaseMod: `git commit -m "feat: отрисовать HUD и маркеры раненых"`.**

### Task 7: Match/logout/recovery cleanup и regression pass

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/knockdown/KnockdownManager.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/match/MatchManager.java`
- Modify lifecycle tests from Tasks 1–5.

**Interfaces:**
- `closeForResults` удаляет bodies/sessions/tags без kill rewards.
- `closeEliminatedTeam(MinecraftServer, String teamId)` выполняет final death перед spectator.
- logout downed вызывает final death; logout reviver отменяет progress; respawn очищает stale state.

- [ ] **Step 1: Написать RED lifecycle tests на logout, dismount/body missing, results cleanup, eliminated faction и recovery next-tick.**
- [ ] **Step 2: Вызвать `closeForResults` перед `stabilizeResultsPlayers`; не создавать kill/rank/deployment events в RESULTS.**
- [ ] **Step 3: На server stop удалить runtime bodies/sessions, оставить recovery tags; на normal next login завершить смерть на player tick.**
- [ ] **Step 4: На respawn/death очистить session, marker recipients, revive owner, final context и recovery tag идемпотентно.**
- [ ] **Step 5: Удалить старые actionbar bleed-out сообщения и все imports/callers старого trauma knockdown manager.**
- [ ] **Step 6: Запустить `./dev-check` и `./gradlew test verifySourceSetBoundaries verifyServerJarContents --console=plain`; ожидается PASS.**
- [ ] **Step 7: Commit BaseMod: `git commit -m "fix: закрыть lifecycle нокдауна на границах матча"`.**

### Task 8: Финальная сборка, артефакты и Prism acceptance

**Files:**
- Build outputs only; исходники не менять без нового RED reproduction.

**Interfaces:**
- Produces BaseMod client/server JAR и Ragdoll JAR, совместимые по новому `bodyOf` API.

- [ ] **Step 1: BaseMod `./dev-check`; сохранить exit code 0.**
- [ ] **Step 2: BaseMod `./gradlew clean test build verifySourceSetBoundaries verifyServerJarContents --console=plain`; сохранить exit code 0 и пути JAR.**
- [ ] **Step 3: Ragdoll `./gradlew clean build --console=plain`; сохранить exit code 0 и путь JAR.**
- [ ] **Step 4: Проверить `jar tf` обоих JAR: BaseMod server JAR без client/assets, Ragdoll JAR содержит `PjmRagdollApi.class`.**
- [ ] **Step 5: Сделать recoverable backup текущих JAR Prism instance `1.21.1`, затем атомарно заменить BaseMod/Ragdoll артефакты.**
- [ ] **Step 6: Запустить/перезапустить Prism instance, проверить `latest.log` на загрузку обоих modid и отсутствие linkage/network errors.**
- [ ] **Step 7: В реальном multiplayer пройти десять runtime-сценариев из design spec; визуальные marker/camera/drag/progress требуют пользовательской проверки, если второй клиент недоступен агенту.**
- [ ] **Step 8: Перед итогом применить `superpowers:verification-before-completion`, затем `superpowers:finishing-a-development-branch`.**
