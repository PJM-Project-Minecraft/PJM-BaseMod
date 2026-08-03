# Полноэкранный экран снаряжения и самовыбор роли — план

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Переделать экран снаряжения в полноэкранный по образцу Battlefield 1, починить отрисовку куклы игрока, добавить анимацию и дать игроку самому выбирать боевую роль с учётом занятости.

**Architecture:** Серверная часть добавляет самовыбор роли (лимит занятости и кулдаун уже реализованы в `RoleService`, не хватает только пути без проверки прав) и везёт занятость ролей в снапшоте. Клиентская часть — переписывание `KitScreen` с центрированной панели `PjmBaseScreen` на полноэкранный `Screen`, как это уже сделано в `DeploymentMapScreen`.

**Tech Stack:** Java 21, Minecraft 1.21.1, NeoForge 21.1.172.

**Предыстория:** система китов реализована в ветке `feat/kit-loadout` (23 коммита). Экран работает, но заказчик посмотрел его в игре и попросил: полноэкранную вёрстку 1:1 с присланным референсом BF1, анимацию, починку куклы и самовыбор роли.

## Global Constraints

- Комментарии и javadoc — **на русском**. Имена классов, методов, полей — английские.
- `src/main` (common) **никогда** не импортирует `src/client`. Развязка через `PjmNetworking.CLIENT` → `ClientPacketProxy`.
- Весь TACZ — только через `TaczCompat`, который гейтит `isLoaded()`. Мод обязан грузиться без TACZ.
- Чистая часть подсистемы остаётся свободной от импортов Minecraft: `KitConfig`, `KitDefinition`, `KitWeapon`, `KitAttachment`, `KitFixedItem`, `Loadout`, `KitAccess`, `LoadoutValidator`, `KitLoadoutStore`. MC-зависимыми могут быть `KitManager`, `KitRegistry`, `KitPermissions`, `KitSnapshot`, `KitAdminSnapshot`, `KitAdminService`.
- `PjmNetworking.VERSION` поднять с `"72"` до `"73"` ровно один раз (задача 1) — состав пакетов меняется.
- Новые строки — ключами во **все пять** языковых файлов `src/client/resources/assets/pjmbasemod/lang/{ru_ru,en_us,uk_ua,de_de,zh_cn}.json`, одинаковым набором.
- **Симметрия кодеков.** `KitSnapshot.write`/`read` обязаны читать поля ровно в том порядке и того же типа, в каком пишут. Лимиты размеров берутся записью и чтением из одной именованной константы, и запись клампит. Асимметрия не ловится ни компилятором, ни сборкой.
- **Единый источник координат.** Для каждой интерактивной зоны экрана — один метод, возвращающий её геометрию, вызываемый и отрисовкой, и хит-тестом. Разъезд здесь не поймать: `runClient`/`runServer` из этого каталога не работают (путь ломает dev-лаунчер), **визуальная проверка невозможна**.
- Проверка: `./gradlew build` плюс валидность пяти языковых JSON.

## File Structure

**Изменяются:**

| Файл | Что |
|---|---|
| `common/role/RoleService.java` | метод `selfAssign` |
| `common/kit/KitSnapshot.java` | `RoleView` + список ролей в снапшоте и кодеке |
| `common/kit/KitManager.java` | заполнение ролей в снапшоте, обработчик выбора роли |
| `common/network/packet/KitSelectRolePacket.java` | **создаётся** — C→S выбор роли |
| `common/network/PjmNetworking.java` | регистрация пакета, `VERSION` → 73 |
| `client/gui/screen/KitScreen.java` | полное переписывание вёрстки |
| 5 языковых файлов | новые ключи |
| `docs/KITS.md`, `docs/GUI_SCREENS.md` | описание нового поведения |

---

### Task 1: Самовыбор роли и занятость в снапшоте

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/role/RoleService.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/kit/KitSnapshot.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/kit/KitManager.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/KitSelectRolePacket.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java`
- Modify: 5 языковых файлов

**Interfaces:**
- Consumes: `RoleService.assignRoleTo`, `validateRoleCap`, `validateChangeCooldown`, `roleCount`, `RoleLimitRegistry.limitFor`, `KitManager.menuDenialReason`, `KitManager.buildSnapshot`.
- Produces:
  - `RoleService.selfAssign(ServerPlayer, CombatRole)` → `AssignmentResult`
  - `record KitSnapshot.RoleView(String roleId, int taken, int limit, boolean locked, String lockReason)`
  - `KitSnapshot` получает компонент `List<RoleView> roles` (после `roleId`, перед `current`)
  - `KitManager.handleSelectRole(ServerPlayer, String roleId)`
  - `record KitSelectRolePacket(String roleId)` с `TYPE`/`STREAM_CODEC`

- [ ] **Step 1: `RoleService.selfAssign`**

Ключевое наблюдение: `assignRoleTo` пропускает блок проверки прав, когда `actor == null` (`if (actor != null && ...)`), и при этом `adminBypass` тоже вычисляется как `false`, поэтому кулдаун и лимит **проверяются**. То есть семантика самовыбора уже достижима — не хватает именованного входа, чтобы намерение было явным, а не выводилось из `null`.

Добавить в `RoleService` рядом с `assignRole`:

```java
    /**
     * Самовыбор роли игроком. Прав не требует — в отличие от {@link #assignRole}, где роль
     * выдаёт командир, зам или админ. Но лимит занятости роли в команде и кулдаун смены
     * обязательны: иначе игрок брал бы любую роль в обход настроек фракции.
     *
     * <p>Реализовано через {@link #assignRoleTo} с {@code actor == null}: этот путь пропускает
     * проверку прав и при этом не даёт админского обхода лимитов.</p>
     *
     * <p>Гейт «только в зоне своей базы» здесь НЕ проверяется — он живёт в
     * {@code KitManager.menuDenialReason}, потому что относится к экрану, а не к роли.</p>
     */
    public static AssignmentResult selfAssign(ServerPlayer player, @Nullable CombatRole role) {
        if (player == null || player.getServer() == null) {
            return AssignmentResult.failure(Component.translatable("gui.pjmbasemod.role.target_missing"));
        }
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) {
            return AssignmentResult.failure(Component.translatable("gui.pjmbasemod.role.target_no_team"));
        }
        return assignRoleTo(null, player.getServer(), player.getUUID(),
                player.getGameProfile().getName(), team, role);
    }
```

Устаревший комментарий внутри `assignRoleTo` («Само-выдача роли игроком удалена вместе с донат-ролями») теперь врёт — поправь его на актуальный: путь через `assignRoleTo` с `actor == null` и есть самовыбор, а блок ниже проверяет права только у выдачи роли другому игроку.

- [ ] **Step 2: `RoleView` в снапшоте**

В `KitSnapshot` добавить вложенный record и компонент. Порядок компонентов важен — следующие задачи конструируют позиционно:

```java
public record KitSnapshot(String roleId, List<RoleView> roles, Loadout current,
                          List<WeaponView> primary, List<WeaponView> sidearm,
                          boolean canEdit) {

    /**
     * Роль в списке выбора. {@code limit} = -1 — без ограничения; {@code taken} — сколько
     * игроков команды уже держат роль (по сохранённым записям, включая оффлайн).
     * {@code lockReason} — ключ локализации либо пустая строка.
     */
    public record RoleView(String roleId, int taken, int limit, boolean locked, String lockReason) {}
```

Обновить `empty()`. В кодеке добавить пару `writeRoles`/`readRoles` **сразу после `roleId`**, до `writeLoadout`:

```java
    /** Ролей в списке — их фиксированные шесть, но лимит держим общим для записи и чтения. */
    private static final int MAX_ROLES = 32;

    private static void writeRoles(RegistryFriendlyByteBuf buf, List<RoleView> roles) {
        int count = clamp(roles.size(), MAX_ROLES, "roles");
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            RoleView role = roles.get(i);
            buf.writeUtf(role.roleId(), 64);
            buf.writeVarInt(Math.max(0, role.taken()));
            buf.writeVarInt(Math.max(-1, role.limit()) + 1);   // -1 (безлимит) едет как 0
            buf.writeBoolean(role.locked());
            buf.writeUtf(role.lockReason(), 128);
        }
    }

    private static List<RoleView> readRoles(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_ROLES) throw new IllegalArgumentException("Ролей: " + count);
        List<RoleView> roles = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            roles.add(new RoleView(buf.readUtf(64), buf.readVarInt(), buf.readVarInt() - 1,
                    buf.readBoolean(), buf.readUtf(128)));
        }
        return roles;
    }
```

`writeVarInt` не принимает отрицательные значения эффективно, поэтому `limit` едет со сдвигом на единицу — при чтении сдвиг снимается. Это единственное место, где значение преобразуется; не забудь сдвиг в обе стороны.

Используй существующий хелпер `clamp` из этого же файла (он уже введён для остальных лимитов) — если его имя другое, возьми фактическое.

- [ ] **Step 3: заполнение ролей в `KitManager.buildSnapshot`**

```java
    /** Список ролей с занятостью для экрана: что занято, что закрыто кулдауном. */
    private static List<KitSnapshot.RoleView> buildRoles(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        String team = Teams.resolvePlayerTeamId(player);
        CombatRole currentRole = RoleService.currentRole(player);
        List<KitSnapshot.RoleView> views = new ArrayList<>();
        for (CombatRole role : CombatRole.values()) {
            int limit = RoleLimitRegistry.get().limitFor(team, role);
            // Себя из счётчика не исключаем: игрок видит реальную занятость команды,
            // а не «сколько будет, если я уйду».
            int taken = RoleService.roleCount(server, team, role);

            boolean locked = false;
            String reason = "";
            if (role != currentRole) {
                AssignmentResult cap = RoleService.validateRoleCap(server, player.getUUID(), team, role);
                if (!cap.success()) {
                    locked = true;
                    reason = "gui.pjmbasemod.kit.role.full";
                } else {
                    AssignmentResult cooldown =
                            RoleService.validateChangeCooldown(server, player.getUUID(), team, role);
                    if (!cooldown.success()) {
                        locked = true;
                        reason = "gui.pjmbasemod.kit.role.cooldown";
                    }
                }
            }
            views.add(new KitSnapshot.RoleView(role.id(), taken, limit, locked, reason));
        }
        return views;
    }
```

Подставить `buildRoles(player)` вторым аргументом в конструктор `KitSnapshot` внутри `buildSnapshot`.

- [ ] **Step 4: обработчик выбора роли**

```java
    /**
     * Обработчик {@code KitSelectRolePacket}: гейты экрана, затем самовыбор роли.
     * Ответ снапшотом уходит в любом случае — при отказе клиент обязан увидеть,
     * что состояние не изменилось, а не остаться с оптимистично перерисованным списком.
     */
    public static void handleSelectRole(ServerPlayer player, String roleId) {
        Component denial = menuDenialReason(player);
        if (denial != null) {
            player.displayClientMessage(denial, true);
            return;
        }
        CombatRole role = CombatRole.byIdOrAlias(roleId);
        if (role == null) return;

        RoleService.AssignmentResult result = RoleService.selfAssign(player, role);
        if (!result.success()) {
            player.displayClientMessage(result.message(), true);
        }
        PjmNetworking.sendToPlayer(player, new KitSyncPacket(buildSnapshot(player)));
    }
```

- [ ] **Step 5: пакет `KitSelectRolePacket`**

По образцу соседних пакетов в `common/network/packet/`. Одно строковое поле `roleId`, лимит 64.

- [ ] **Step 6: регистрация и версия**

В `PjmNetworking`: поднять `VERSION` с `"72"` на `"73"` с комментарием о причине; зарегистрировать `playToServer` для `KitSelectRolePacket` → `KitManager.handleSelectRole`; обновить счётчик пакетов в логе на +1.

- [ ] **Step 7: ключи локализации**

Во все пять файлов (значения для `ru_ru`, остальные перевести):

```json
  "gui.pjmbasemod.kit.slot.role": "Класс",
  "gui.pjmbasemod.kit.role.full": "Все места заняты",
  "gui.pjmbasemod.kit.role.cooldown": "Смена на кулдауне",
  "gui.pjmbasemod.kit.role.unlimited": "без лимита",
  "gui.pjmbasemod.kit.loadout_header": "Экипировка",
```

- [ ] **Step 8: сборка и коммит**

Run: `./gradlew build` — ожидается BUILD SUCCESSFUL. Проверить пять JSON на валидность и одинаковый набор ключей.

```bash
git add <перечисли свои файлы явно>
git commit -m "feat(kit): самовыбор роли с учётом занятости

Игрок выбирает боевую роль сам; права не нужны, но лимит занятости роли
в команде и кулдаун смены обязательны — оба уже были в RoleService, не
хватало именованного входа. Снапшот кита везёт список ролей с занятостью
и причиной блокировки, чтобы экран рисовал «Снайпер 2/2» серым."
```

---

### Task 2: Полноэкранный экран снаряжения

**Files:**
- Modify (переписывание): `src/client/java/ru/liko/pjmbasemod/client/gui/screen/KitScreen.java`
- Modify: 5 языковых файлов (если понадобятся новые ключи сверх задачи 1)
- Modify: `docs/KITS.md`, `docs/GUI_SCREENS.md`

**Interfaces:**
- Consumes: `KitSnapshot` (включая новый `RoleView` из задачи 1), `ClientKitState`, `TaczCompat`, `PjmGuiUtils`, `PjmUiSounds`, `KitApplyPacket`, `KitSelectRolePacket`, `KitAdminActionPacket.open()`.
- Produces: `KitScreen extends Screen` (больше **не** `PjmBaseScreen`).

**Референс:** `docs/superpowers/specs/2026-08-03-kit-loadout-design.md` описывает старую вёрстку — она устарела. Ориентир — присланный заказчиком скриншот Battlefield 1 «CUSTOMIZE SUPPORT», описанный ниже поэлементно.

- [ ] **Step 1: Перевести экран на полноэкранный `Screen`**

`PjmBaseScreen` центрирует панель фиксированного размера и масштабирует её — это противоположность полноэкранной вёрстке. Наследуйся напрямую от `net.minecraft.client.gui.screens.Screen`, как уже сделано в `client/gui/screen/DeploymentMapScreen.java` — прочитай его, чтобы взять принятый в моде способ работы с `width`/`height` и обработкой ввода без виртуальных координат.

Следствия: методы `renderScaled`/`mouseClickedScaled`/`mouseScrolledScaled` заменяются на обычные `render`/`mouseClicked`/`mouseScrolled`; координаты теперь экранные, пересчёт не нужен.

Фон: затемнение поверх игры (`PjmGuiUtils.SCREEN_SCRIM`) на весь экран, без рамки панели — в референсе интерфейс идёт от края до края поверх размытой игры.

- [ ] **Step 2: Раскладка — пропорции с референса**

Все зоны считаются от `width`/`height` и выражаются методами, которые зовут и отрисовка, и хит-тест. Ни одного литерала координат в двух местах.

```
TOP_BAR_H   = 44
BOTTOM_BAR_H= 44
PAD         = 24
railW       = Mth.clamp((int)(width * 0.18f), 150, 230)
rightW      = Mth.clamp((int)(width * 0.22f), 190, 300)
railX       = PAD
centerX1    = railX + railW + PAD
centerX2    = width - PAD - rightW - PAD
contentY1   = TOP_BAR_H
contentY2   = height - BOTTOM_BAR_H
```

**Верхняя полоса** (по референсу: слева класс и ранг, по центру крупный заголовок, справа служебное):
- слева: цветная плашка роли (`CombatRole.color()` через `role.pjmbasemod.<id>`) заглавными, рядом текущее звание игрока из `ClientRankState`
- по центру: `gui.pjmbasemod.kit.title` — крупно, с увеличением через `PoseStack.scale(1.5f)`, как заголовок в референсе
- справа: «Редактор» (если `snapshot().canEdit()`) и «✕»
- под полосой — акцентная линия во всю ширину (`PjmGuiUtils.drawAccentLine`)

**Левый рельс** (референс: заголовок «LOADOUT», под ним карточки слотов):
- заголовок секции `gui.pjmbasemod.kit.loadout_header` мелким `TEXT_LABEL`
- три карточки высотой 52 с зазором 6: **КЛАСС**, **ОСНОВНОЕ**, **ПИСТОЛЕТ**
- карточка: слева иконка 32×32 (для оружия — стек ствола; для класса — предмет-символ роли либо цветной квадрат `CombatRole.color()`), сверху мелкий лейбл слота, снизу текущее значение
- активная карточка — заливка `SCREEN_SELECT` и акцентная полоса слева

**Центр:** кукла игрока во весь рост (шаг 3), под ней имя и тип выбранного ствола.

**Правая колонка** — две карточки, как в референсе:
- верхняя: имя ствола акцентом, под ним патрон и ёмкость магазина
- нижняя: статы (магазинов, режимы огня) и секция обвесов — строка на слот из `TaczCompat.attachmentSlots`, значение или «—»

**Нижняя полоса:** слева «Закрыть» (в референсе BACK внизу слева), справа акцентная «Экипировать».

- [ ] **Step 3: Починка куклы — ванильный хелпер вместо `EntityPreview`**

Текущая отрисовка сломана тремя способами: масштаб зажат потолком `16` в `EntityPreview` (он подбирался под технику в гараже, для игрока ростом 1.8 блока даёт фигурку ~29 px), ступни привязаны к центру прямоугольника (кукла висит в верхней половине), и наклон `-25°` даёт вид сверху.

Не чини `EntityPreview` — он корректен для техники и используется гаражом. Для куклы возьми ванильный хелпер, который делает ровно то, что нужно:

```java
net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventoryFollowsMouse(
        graphics, x1, y1, x2, y2, scale, 0.0f, mouseX, mouseY, minecraft.player);
```

Он привязывает **середину роста** сущности к центру прямоугольника, поворачивает корпус и голову вслед за курсором (это и есть требуемая «живость»), сам ставит и снимает скиссор, настраивает освещение для гуманоида и — важно — **сохраняет и восстанавливает** `yBodyRot`, `yRot`, `xRot`, `yHeadRot`, `yHeadRotO`. Последнее закрывает риск, который финальное ревью прошлой ветки отметило отдельно: сейчас мод крутит живого `Minecraft.getInstance().player` и не возвращает ему углы.

Масштаб: параметр задаёт пиксели на блок, и ваниль рисует игрока при `scale = 30` в коробке высотой 70 px, то есть 54 px — 77% заполнения. Отсюда:

```java
// Рост игрока 1.8 блока; целимся в 80% высоты области.
int scale = Math.max(1, (int) ((y2 - y1) * 0.8f / 1.8f));
```

Кроссфейд «кукла ↔ предмет» сохраняется: пока открыт список выбора или наведена строка, центр показывает предмет, иначе куклу.

- [ ] **Step 4: Анимация**

Сдержанно, без карусели:
- **Появление экрана:** затемнение и содержимое проявляются по альфе за ~150 мс.
- **Въезд карточек рельса:** каждая карточка выезжает слева со смещением, задержка по индексу ~40 мс — в сумме ~200 мс.
- **Правые карточки** выезжают справа с той же длительностью.
- **Выпадашка** раскрывается по высоте за ~120 мс, а не появляется мгновенно.
- **Наведение** — плавный `PjmGuiUtils.lerpColor` в `SCREEN_ROW_HOVER`, без скачка.
- **Смена выбора** — кроссфейд центра ~120 мс (уже есть).

Прогресс анимаций считай от `Util.getMillis()` и момента открытия экрана, а не накоплением в `render` — иначе при просадке кадров длительность поедет.

- [ ] **Step 5: Карточка класса и её выпадашка**

Клик по карточке «КЛАСС» открывает список ролей из `snapshot().roles()`. Строка: имя роли (`role.pjmbasemod.<id>`), справа занятость `taken/limit` либо `taken` и ключ `gui.pjmbasemod.kit.role.unlimited` при `limit < 0`. Заблокированная строка — `SCREEN_ROW_LOCKED`, серый текст, справа причина из `lockReason`; клик по ней ничего не выбирает и играет `PjmUiSounds.playDenied()`.

Выбор доступной роли шлёт `KitSelectRolePacket`. Экран **не** перерисовывает состав оптимистично: сервер ответит `KitSyncPacket` с новой ролью и новыми пулами оружия, и `ClientKitState.update` обновит всё разом. Так исключён рассинхрон, когда роль не сменилась по кулдауну, а список оружия уже подменился.

- [ ] **Step 6: Сборка**

Run: `./gradlew build` — ожидается BUILD SUCCESSFUL. Проверить пять JSON.

- [ ] **Step 7: Документация**

- `docs/KITS.md`: описать выбор роли прямо в экране (только в зоне базы, лимит занятости, кулдаун) и то, что экран полноэкранный.
- `docs/GUI_SCREENS.md`: добавить, что `KitScreen`, как и `DeploymentMapScreen`, намеренно не наследует `PjmBaseScreen` — полноэкранная вёрстка не нуждается в масштабировании фиксированной панели.

- [ ] **Step 8: Коммит**

```bash
git add <перечисли свои файлы явно>
git commit -m "feat(kit): полноэкранный экран снаряжения, выбор класса, починка куклы

Вёрстка по образцу Battlefield: верхняя полоса с классом и заголовком,
рельс слотов слева (класс, основное, пистолет), кукла во весь рост по
центру, карточки статов и обвесов справа. Кукла переведена на ванильный
renderEntityInInventoryFollowsMouse: прежний EntityPreview зажимал масштаб
потолком под технику гаража и давал фигурку в 29 пикселей, привязывал
ступни к центру и наклонял камеру сверху. Ванильный хелпер вдобавок
сохраняет и восстанавливает углы живого игрока."
```

---

## Проверка плана по требованиям заказчика

| Требование | Задача |
|---|---|
| «кукла игрока криво отображается» | 2, шаг 3 |
| «игрок сам сможет выбирать роль в зависимости от занятости роли» | 1 целиком, 2 шаг 5 |
| «переделать экран полноэкранный, копируй с референса 1:1» | 2, шаги 1-2 |
| «сделать его с анимацией» | 2, шаг 4 |
| «поравнять менюшку» | 2, шаг 2 (единый источник координат для всех зон) |
