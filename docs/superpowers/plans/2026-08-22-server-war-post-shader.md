# Server-Managed War Post-Shader Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Добавить включаемую OP-командой глобальную холодную военную цветокоррекцию мира с яркими тёплыми вспышками, не ломая Trauma, HUD и чужие post-chain.

**Architecture:** Сервер хранит один `SavedData`-флаг и синхронизирует его S→C-пакетом всем игрокам. Клиентский `ShaderHandler` становится единым владельцем собственных post-chain и выбирает одну из шести комбинаций war/Trauma, уступая thermal/NVG. Цветокоррекция реализуется отдельным GLSL-pass и включается в три war-chain без постоянной работы тяжёлых blur-pass'ов.

**Tech Stack:** Java 21, Minecraft 1.21.1, NeoForge 21.1.172, Brigadier, `SavedData`, custom payload networking, vanilla `PostChain`, GLSL 1.50, JUnit 5, Gson.

**Spec:** `docs/superpowers/specs/2026-08-22-server-war-post-shader-design.md`

## Global Constraints

- Общение, комментарии и проектная документация — на русском.
- `src/main` не импортирует `net.minecraft.client`, Blaze3D, LWJGL или `ru.liko.pjmbasemod.client`.
- Клиентское состояние, рендер и все `assets/**` остаются в `src/client`.
- Команда `/pjm shader on|off|status` требует OP level 2 и не имеет клиентского opt-out.
- Новый мир стартует с `enabled=true`; после logout клиентское состояние сбрасывается в `false`.
- Новый S→C-пакет требует `PjmNetworking.VERSION` `122 -> 123` и обновления счётчика payload'ов `89 -> 90`.
- Hit blur имеет приоритет над low health; при выключенном war shader поведение Trauma не меняется.
- Чужой `PostChain` никогда не закрывается и не заменяется; после его освобождения свой эффект возвращается.
- Любой новый ключ локализации добавляется в `ru_ru`, `en_us`, `uk_ua`, `de_de`, `zh_cn`.
- Не менять независящие от задачи файлы; перед заявлением о готовности выполнить `./dev-check`.

---

### Task 1: Персистентный серверный флаг

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/visual/WarVisualSavedData.java`
- Create: `src/test/java/ru/liko/pjmbasemod/common/visual/WarVisualSavedDataTest.java`

**Interfaces:**
- Produces: `WarVisualSavedData.get(MinecraftServer)`, `enabled()`, `setEnabled(boolean): boolean`, `load(CompoundTag, HolderLookup.Provider)`, `save(...)`.
- Consumes: vanilla `SavedData`; никаких сетевых или клиентских типов.

- [ ] **Step 1: Написать падающий тест дефолта, round-trip и идемпотентности**

```java
package ru.liko.pjmbasemod.common.visual;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WarVisualSavedDataTest {
    @Test
    void missingFieldDefaultsToEnabled() {
        assertTrue(WarVisualSavedData.load(new CompoundTag(), null).enabled());
    }

    @Test
    void falseSurvivesSaveAndLoad() {
        WarVisualSavedData original = new WarVisualSavedData();
        assertTrue(original.setEnabled(false));
        CompoundTag tag = original.save(new CompoundTag(), null);
        assertFalse(WarVisualSavedData.load(tag, null).enabled());
    }

    @Test
    void repeatedValueIsIdempotent() {
        WarVisualSavedData data = new WarVisualSavedData();
        assertFalse(data.setEnabled(true));
        assertTrue(data.setEnabled(false));
        assertFalse(data.setEnabled(false));
    }
}
```

- [ ] **Step 2: Запустить тест и подтвердить ожидаемое падение**

Run: `./gradlew test --tests '*WarVisualSavedDataTest' --console=plain`

Expected: `compileTestJava` FAIL — `WarVisualSavedData` не найден.

- [ ] **Step 3: Реализовать `WarVisualSavedData`**

Ключевые тела методов должны быть такими:

```java
private static final String DATA_NAME = "pjmbasemod_war_visual";
private static final SavedData.Factory<WarVisualSavedData> FACTORY =
        new SavedData.Factory<>(WarVisualSavedData::new, WarVisualSavedData::load);
private boolean enabled = true;

WarVisualSavedData() {}

public static WarVisualSavedData get(MinecraftServer server) {
    return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
}

public static WarVisualSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
    WarVisualSavedData data = new WarVisualSavedData();
    if (tag.contains("Enabled")) data.enabled = tag.getBoolean("Enabled");
    return data;
}

public boolean setEnabled(boolean enabled) {
    if (this.enabled == enabled) return false;
    this.enabled = enabled;
    setDirty();
    return true;
}

@Override
public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
    tag.putBoolean("Enabled", enabled);
    return tag;
}
```

- [ ] **Step 4: Запустить focused test**

Run: `./gradlew test --tests '*WarVisualSavedDataTest' --console=plain`

Expected: 3 tests PASS.

- [ ] **Step 5: Закоммитить**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/visual/WarVisualSavedData.java \
        src/test/java/ru/liko/pjmbasemod/common/visual/WarVisualSavedDataTest.java
git commit -m "feat: сохранить состояние военного post-шейдера"
```

---

### Task 2: Сетевой снимок и клиентское состояние

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/network/packet/WarVisualSyncPacket.java`
- Create: `src/main/java/ru/liko/pjmbasemod/common/visual/WarVisualManager.java`
- Create: `src/client/java/ru/liko/pjmbasemod/client/visual/ClientWarVisualState.java`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java:21-195`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/network/ClientPacketProxy.java:1-130`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java:1-410`
- Modify: `src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java:75-108`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/event/ClientEvents.java:95-121`

**Interfaces:**
- Consumes: `WarVisualSavedData.get(server).enabled()` from Task 1.
- Produces: `WarVisualManager.setEnabled(server, boolean): boolean`, `sync(ServerPlayer)`, `syncAll(MinecraftServer)`; `ClientWarVisualState.enabled()`, `update(packet)`, `reset()`.

- [ ] **Step 1: Создать boolean payload**

```java
public record WarVisualSyncPacket(boolean enabled) implements CustomPacketPayload {
    public static final Type<WarVisualSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "war_visual_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WarVisualSyncPacket> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.BOOL, WarVisualSyncPacket::enabled, WarVisualSyncPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
```

- [ ] **Step 2: Создать серверный фасад и клиентский state**

`WarVisualManager`:

```java
public static boolean enabled(MinecraftServer server) {
    return WarVisualSavedData.get(server).enabled();
}

public static boolean setEnabled(MinecraftServer server, boolean enabled) {
    WarVisualSavedData data = WarVisualSavedData.get(server);
    if (!data.setEnabled(enabled)) return false;
    syncAll(server);
    return true;
}

public static void sync(ServerPlayer player) {
    PjmNetworking.sendToPlayer(player, new WarVisualSyncPacket(enabled(player.getServer())));
}

public static void syncAll(MinecraftServer server) {
    PjmNetworking.sendToAll(server, new WarVisualSyncPacket(enabled(server)));
}
```

`ClientWarVisualState`:

```java
private static volatile boolean enabled;
public static boolean enabled() { return enabled; }
public static void update(WarVisualSyncPacket packet) { enabled = packet.enabled(); }
public static void reset() { enabled = false; }
```

- [ ] **Step 3: Проложить герметичный S→C seam**

- В `ClientPacketProxy` добавить `default void warVisualSync(WarVisualSyncPacket payload) {}`.
- В `ClientPacketHandlersImpl` добавить override, вызывающий `ClientWarVisualState.update(payload)`.
- В `PjmNetworking` установить `VERSION = "123"`, зарегистрировать `playToClient` и изменить логируемое число на `90`.
- В `PjmServerEvents.onLogin` после HUD config вызвать `WarVisualManager.sync(sp)`.
- В `ClientEvents.onLogout` вызвать `ClientWarVisualState.reset()`.

- [ ] **Step 4: Проверить обе стороны source set**

Run: `./gradlew compileJava compileClientJava verifySourceSetBoundaries --console=plain`

Expected: BUILD SUCCESSFUL; в `src/main` нет client imports.

- [ ] **Step 5: Проверить изменение версии и регистрацию ровно одного payload**

Run: `rg -n 'VERSION =|WarVisualSyncPacket|registered .* network payloads' src/main/java/ru/liko/pjmbasemod/common/network src/client/java/ru/liko/pjmbasemod/client/network`

Expected: версия `123`, одна S→C-регистрация, proxy + implementation, счётчик `90`.

- [ ] **Step 6: Закоммитить**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/network/packet/WarVisualSyncPacket.java \
        src/main/java/ru/liko/pjmbasemod/common/network/PjmNetworking.java \
        src/main/java/ru/liko/pjmbasemod/common/network/ClientPacketProxy.java \
        src/main/java/ru/liko/pjmbasemod/common/visual/WarVisualManager.java \
        src/main/java/ru/liko/pjmbasemod/common/event/PjmServerEvents.java \
        src/client/java/ru/liko/pjmbasemod/client/visual/ClientWarVisualState.java \
        src/client/java/ru/liko/pjmbasemod/client/network/ClientPacketHandlersImpl.java \
        src/client/java/ru/liko/pjmbasemod/client/event/ClientEvents.java
git commit -m "feat: синхронизировать военный post-шейдер игрокам"
```

---

### Task 3: OP-команда `/pjm shader`

**Files:**
- Modify: `src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java:80-107`
- Modify: `src/client/resources/assets/pjmbasemod/lang/ru_ru.json`
- Modify: `src/client/resources/assets/pjmbasemod/lang/en_us.json`
- Modify: `src/client/resources/assets/pjmbasemod/lang/uk_ua.json`
- Modify: `src/client/resources/assets/pjmbasemod/lang/de_de.json`
- Modify: `src/client/resources/assets/pjmbasemod/lang/zh_cn.json`

**Interfaces:**
- Consumes: `WarVisualManager.enabled/setEnabled` from Task 2.
- Produces: серверные команды `on`, `off`, `status`; никаких клиентских команд.

- [ ] **Step 1: Добавить ветку в корневое дерево**

В admin-секции корня добавить `.then(shaderCommand())`, затем реализовать:

```java
private static LiteralArgumentBuilder<CommandSourceStack> shaderCommand() {
    return Commands.literal("shader")
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("on").executes(ctx -> setWarShader(ctx.getSource(), true)))
            .then(Commands.literal("off").executes(ctx -> setWarShader(ctx.getSource(), false)))
            .then(Commands.literal("status").executes(ctx -> warShaderStatus(ctx.getSource())));
}

private static int setWarShader(CommandSourceStack source, boolean enabled) {
    boolean changed = WarVisualManager.setEnabled(source.getServer(), enabled);
    String stateKey = enabled
            ? "command.pjmbasemod.shader.state.enabled"
            : "command.pjmbasemod.shader.state.disabled";
    source.sendSuccess(() -> Component.translatable(
            changed ? "command.pjmbasemod.shader.changed" : "command.pjmbasemod.shader.unchanged",
            Component.translatable(stateKey)), changed);
    return 1;
}

private static int warShaderStatus(CommandSourceStack source) {
    boolean enabled = WarVisualManager.enabled(source.getServer());
    String key = enabled ? "command.pjmbasemod.shader.state.enabled"
                         : "command.pjmbasemod.shader.state.disabled";
    source.sendSuccess(() -> Component.translatable(
            "command.pjmbasemod.shader.status", Component.translatable(key)), false);
    return 1;
}
```

- [ ] **Step 2: Добавить пять одинаковых наборов ключей с естественным переводом**

Обязательные ключи:

```json
"command.pjmbasemod.shader.changed": "Военный post-шейдер теперь %s для всех игроков.",
"command.pjmbasemod.shader.unchanged": "Военный post-шейдер уже %s.",
"command.pjmbasemod.shader.status": "Военный post-шейдер: %s.",
"command.pjmbasemod.shader.state.enabled": "включён",
"command.pjmbasemod.shader.state.disabled": "выключен"
```

В остальных четырёх файлах перевести смысл, не копировать русский текст.

- [ ] **Step 3: Проверить компиляцию и JSON всех языков**

Run:

```bash
./gradlew compileJava --console=plain
jq empty src/client/resources/assets/pjmbasemod/lang/{ru_ru,en_us,uk_ua,de_de,zh_cn}.json
```

Expected: BUILD SUCCESSFUL; `jq` exits 0 for all files.

- [ ] **Step 4: Проверить, что клиентская команда не появилась**

Run: `rg -n 'literal\("shader"\)|RegisterClientCommandsEvent' src/main/java src/client/java`

Expected: `shader` встречается только в серверном `PjmCommands`; старый `TraumaClientCommands` не менялся.

- [ ] **Step 5: Закоммитить**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/command/PjmCommands.java \
        src/client/resources/assets/pjmbasemod/lang/ru_ru.json \
        src/client/resources/assets/pjmbasemod/lang/en_us.json \
        src/client/resources/assets/pjmbasemod/lang/uk_ua.json \
        src/client/resources/assets/pjmbasemod/lang/de_de.json \
        src/client/resources/assets/pjmbasemod/lang/zh_cn.json
git commit -m "feat: управлять военным шейдером командой OP"
```

---

### Task 4: Чистая политика композиции war и Trauma

**Files:**
- Create: `src/main/java/ru/liko/pjmbasemod/common/visual/WarVisualEffectRules.java`
- Create: `src/test/java/ru/liko/pjmbasemod/common/visual/WarVisualEffectRulesTest.java`

**Interfaces:**
- Produces: `WarVisualEffectRules.Mode` и `select(boolean warEnabled, boolean hitBlur, boolean lowHealth): Mode`.
- Consumes: только booleans; класс не импортирует клиентские/GL-типы.

- [ ] **Step 1: Написать падающую матричную проверку**

```java
@Test
void selectsExactlyOneChainAndKeepsBlurPriority() {
    assertEquals(NONE, select(false, false, false));
    assertEquals(HIT_BLUR, select(false, true, false));
    assertEquals(LOW_HEALTH, select(false, false, true));
    assertEquals(HIT_BLUR, select(false, true, true));
    assertEquals(WAR_GRADE, select(true, false, false));
    assertEquals(WAR_HIT_BLUR, select(true, true, false));
    assertEquals(WAR_LOW_HEALTH, select(true, false, true));
    assertEquals(WAR_HIT_BLUR, select(true, true, true));
}
```

- [ ] **Step 2: Подтвердить падение**

Run: `./gradlew test --tests '*WarVisualEffectRulesTest' --console=plain`

Expected: FAIL — класс/enum не найдены.

- [ ] **Step 3: Реализовать минимальную политику**

```java
public enum Mode { NONE, HIT_BLUR, LOW_HEALTH, WAR_GRADE, WAR_HIT_BLUR, WAR_LOW_HEALTH }

public static Mode select(boolean warEnabled, boolean hitBlur, boolean lowHealth) {
    if (hitBlur) return warEnabled ? Mode.WAR_HIT_BLUR : Mode.HIT_BLUR;
    if (lowHealth) return warEnabled ? Mode.WAR_LOW_HEALTH : Mode.LOW_HEALTH;
    return warEnabled ? Mode.WAR_GRADE : Mode.NONE;
}
```

- [ ] **Step 4: Запустить тест**

Run: `./gradlew test --tests '*WarVisualEffectRulesTest' --console=plain`

Expected: PASS.

- [ ] **Step 5: Закоммитить**

```bash
git add src/main/java/ru/liko/pjmbasemod/common/visual/WarVisualEffectRules.java \
        src/test/java/ru/liko/pjmbasemod/common/visual/WarVisualEffectRulesTest.java
git commit -m "test: зафиксировать композицию post-эффектов"
```

---

### Task 5: GLSL color-grade и три war-chain

**Files:**
- Create: `src/client/resources/assets/pjmbasemod/shaders/program/war_grade.json`
- Create: `src/client/resources/assets/pjmbasemod/shaders/program/war_grade.fsh`
- Create: `src/client/resources/assets/pjmbasemod/shaders/post/war_grade.json`
- Create: `src/client/resources/assets/pjmbasemod/shaders/post/war_hit_blur.json`
- Create: `src/client/resources/assets/pjmbasemod/shaders/post/war_low_health.json`
- Create: `src/test/java/ru/liko/pjmbasemod/common/visual/WarShaderResourcesTest.java`

**Interfaces:**
- Produces: resource locations `pjmbasemod:shaders/post/war_grade.json`, `war_hit_blur.json`, `war_low_health.json`.
- Consumes: существующие `pjmbasemod:hit_blur`, `pjmbasemod:blobs2`, `color_convolve`, `blit`, `pjmbasemod:blobs.vsh`.

- [ ] **Step 1: Написать падающий resource contract test**

Тест читает файлы через `Path.of("src/client/resources/assets/pjmbasemod/shaders")`, парсит каждый
JSON `JsonParser.parseString`, проверяет наличие `passes`, а также:

```java
assertProgramSequence("war_grade.json", "pjmbasemod:war_grade", "blit");
assertProgramSequence("war_hit_blur.json", "pjmbasemod:hit_blur", "pjmbasemod:war_grade");
assertProgramSequence("war_low_health.json", "color_convolve", "pjmbasemod:blobs2", "pjmbasemod:war_grade");

String fragment = Files.readString(PROGRAM.resolve("war_grade.fsh"));
assertTrue(fragment.contains("uniform float GradeStrength"));
assertTrue(fragment.contains("uniform float WarmStrength"));
assertTrue(fragment.contains("uniform float GlowStrength"));
assertTrue(fragment.contains("warmMask"));
```

`assertProgramSequence` извлекает `passes[*].name` и сравнивает точный список через
`assertEquals(List.of(expected), actual)`.

- [ ] **Step 2: Подтвердить падение на отсутствующих ресурсах**

Run: `./gradlew test --tests '*WarShaderResourcesTest' --console=plain`

Expected: FAIL с `NoSuchFileException` для `war_grade.json`.

- [ ] **Step 3: Создать program JSON**

`war_grade.json` повторяет sampler/`ProjMat`/`InSize` из `blobs2.json` и добавляет:

```json
{"name":"GradeStrength","type":"float","count":1,"values":[0.82]},
{"name":"WarmStrength","type":"float","count":1,"values":[1.0]},
{"name":"GlowStrength","type":"float","count":1,"values":[0.16]}
```

Vertex: `pjmbasemod:blobs`; fragment: `pjmbasemod:war_grade`; blend: replace
(`func=add`, `srcrgb=one`, `dstrgb=zero`).

- [ ] **Step 4: Реализовать `war_grade.fsh`**

Использовать GLSL 1.50 и следующий алгоритм без циклов и динамических веток:

```glsl
#version 150
uniform sampler2D DiffuseSampler;
uniform float GradeStrength;
uniform float WarmStrength;
uniform float GlowStrength;
in vec2 texCoord;
in vec2 oneTexel;
out vec4 fragColor;

float luminance(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

float warmMask(vec3 c) {
    float hi = max(c.r, max(c.g, c.b));
    float lo = min(c.r, min(c.g, c.b));
    float saturation = (hi - lo) / max(hi, 0.001);
    float redLead = smoothstep(0.015, 0.22, c.r - c.b);
    float notMagenta = 1.0 - smoothstep(0.04, 0.24, c.b - c.g);
    float visible = smoothstep(0.08, 0.55, luminance(c));
    return clamp(saturation * redLead * notMagenta * visible * 1.7, 0.0, 1.0);
}

vec3 warmEmission(vec3 c) {
    float mask = warmMask(c) * smoothstep(0.45, 0.95, luminance(c));
    return c * mask;
}

void main() {
    vec4 source = texture(DiffuseSampler, texCoord);
    float lum = luminance(source.rgb);
    vec3 gray = vec3(lum);
    vec3 desaturated = mix(gray, source.rgb, 0.36);
    float shadow = 1.0 - smoothstep(0.30, 0.82, lum);
    vec3 cold = desaturated * mix(vec3(1.0), vec3(0.88, 0.96, 1.08), 0.25 * shadow);
    cold = clamp((cold - 0.5) * 1.08 + 0.5, 0.0, 1.0);
    cold *= mix(0.84, 1.0, smoothstep(0.10, 0.72, lum));

    float warm = warmMask(source.rgb);
    vec3 warmColor = mix(gray, source.rgb, 1.22) * vec3(1.12, 1.04, 0.90);
    warmColor *= 1.0 + WarmStrength * (0.08 + 0.16 * lum);

    vec2 radius = oneTexel * 2.0;
    vec3 glow = warmEmission(texture(DiffuseSampler, texCoord + vec2(radius.x, 0.0)).rgb)
              + warmEmission(texture(DiffuseSampler, texCoord - vec2(radius.x, 0.0)).rgb)
              + warmEmission(texture(DiffuseSampler, texCoord + vec2(0.0, radius.y)).rgb)
              + warmEmission(texture(DiffuseSampler, texCoord - vec2(0.0, radius.y)).rgb);
    glow *= 0.25 * GlowStrength;

    vec3 graded = mix(cold, warmColor, warm) + glow;
    fragColor = vec4(clamp(mix(source.rgb, graded, GradeStrength), 0.0, 1.0), source.a);
}
```

- [ ] **Step 5: Создать три post-chain JSON**

- `war_grade`: target `swap`; `main -> war_grade -> swap -> blit -> main`.
- `war_hit_blur`: target `swap`; `main -> hit_blur(Radius=5) -> swap -> war_grade -> main`.
- `war_low_health`: targets `swap`, `swap2`; `main -> color_convolve(Saturation=0.3) -> swap -> blobs2(Radius=7) -> swap2 -> war_grade -> main`.

Имена входа/выхода использовать буквально `minecraft:main`, `swap`, `swap2`, чтобы Java могла
переиспользовать текущую установку uniform'ов `Radius` и `Saturation`.

- [ ] **Step 6: Запустить resource test и JSON-проверку**

Run:

```bash
./gradlew test --tests '*WarShaderResourcesTest' --console=plain
jq empty src/client/resources/assets/pjmbasemod/shaders/{post,program}/war_*.json
```

Expected: PASS; все JSON валидны.

- [ ] **Step 7: Закоммитить**

```bash
git add src/client/resources/assets/pjmbasemod/shaders/program/war_grade.json \
        src/client/resources/assets/pjmbasemod/shaders/program/war_grade.fsh \
        src/client/resources/assets/pjmbasemod/shaders/post/war_grade.json \
        src/client/resources/assets/pjmbasemod/shaders/post/war_hit_blur.json \
        src/client/resources/assets/pjmbasemod/shaders/post/war_low_health.json \
        src/test/java/ru/liko/pjmbasemod/common/visual/WarShaderResourcesTest.java
git commit -m "feat: добавить холодную цветокоррекцию войны"
```

---

### Task 6: Объединить war-grade с Trauma и завершить lifecycle

**Files:**
- Modify: `src/client/java/ru/liko/pjmbasemod/trauma/client/render/ShaderHandler.java:35-301`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/event/ClientEvents.java:95-121`
- Modify: `src/client/java/ru/liko/pjmbasemod/client/ClientInit.java:1-24`

**Interfaces:**
- Consumes: `ClientWarVisualState.enabled()` и `WarVisualEffectRules.select(...)`; три resources из Task 5.
- Produces: единый resolver собственных `PostChain`; `ShaderHandler.reset()`; `ShaderHandler.onResourceReload()`.

- [ ] **Step 1: Расширить набор собственных chain'ов**

Добавить константы:

```java
private static final ResourceLocation SHADER_WAR = shader("war_grade");
private static final ResourceLocation SHADER_WAR_BLUR = shader("war_hit_blur");
private static final ResourceLocation SHADER_WAR_LOW_HEALTH = shader("war_low_health");
private static ResourceLocation failedEffect;

private static ResourceLocation shader(String name) {
    return ResourceLocation.fromNamespaceAndPath(Trauma.MODID, "shaders/post/" + name + ".json");
}
```

`isOurEffect` должен принимать все пять реальных ресурсов (`NONE` ресурса не имеет): два старых
и три новых. Вынести mapping:

```java
private static ResourceLocation resource(WarVisualEffectRules.Mode mode) {
    return switch (mode) {
        case NONE -> null;
        case HIT_BLUR -> SHADER_BLUR;
        case LOW_HEALTH -> SHADER_LOW_HEALTH;
        case WAR_GRADE -> SHADER_WAR;
        case WAR_HIT_BLUR -> SHADER_WAR_BLUR;
        case WAR_LOW_HEALTH -> SHADER_WAR_LOW_HEALTH;
    };
}
```

- [ ] **Step 2: Заменить выбор `targetShader` единым resolver'ом**

После вычисления `needsBlurEffect`/`needsLowHealthEffect`:

```java
WarVisualEffectRules.Mode mode = WarVisualEffectRules.select(
        ClientWarVisualState.enabled(), needsBlurEffect, needsLowHealthEffect);
ResourceLocation targetShader = resource(mode);

if (targetShader == null) {
    if (shaderActive) shutdownOwnEffect(mc);
} else {
    shaderActive = tryLoadOwnEffect(mc, targetShader);
}
```

`tryLoadOwnEffect`:

- сразу возвращает `false`, если активен чужой chain;
- не повторяет загрузку, если `failedEffect.equals(targetShader)`;
- оборачивает `mc.gameRenderer.loadEffect(targetShader)` в `try/catch (RuntimeException)`;
- на ошибке пишет один `Pjmbasemod.LOGGER.error("Не удалось загрузить post-chain {}", targetShader, e)`,
  сохраняет `failedEffect`, возвращает `false`;
- после успешной загрузки очищает `failedEffect`.

- [ ] **Step 3: Обновлять Trauma-uniform'ы в обоих вариантах**

Blur uniform выставлять, если текущий chain равен `SHADER_BLUR` **или** `SHADER_WAR_BLUR`.
Low-health `Radius`/`Saturation` выставлять, если chain равен `SHADER_LOW_HEALTH` **или**
`SHADER_WAR_LOW_HEALTH`. Формулы интенсивности и сглаживания не менять.

- [ ] **Step 4: Добавить явный reset и resource-reload recovery**

```java
public static void reset() {
    Minecraft mc = Minecraft.getInstance();
    if (isOurEffect(mc.gameRenderer.currentEffect())) mc.gameRenderer.shutdownEffect();
    shaderActive = false;
    failedEffect = null;
    displayedBlurIntensity = 0f;
    targetBlurIntensity = 0f;
    displayedLowHealthIntensity = 0f;
    targetLowHealthIntensity = 0f;
    lastPlayerHealth = -1f;
}

public static void onResourceReload() {
    shaderActive = false;
    failedEffect = null;
    passesField = null;
}
```

В `ClientEvents.onLogout` после `ClientWarVisualState.reset()` вызвать `ShaderHandler.reset()`.

В `ClientInit` зарегистрировать listener:

```java
@SubscribeEvent
public static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
    event.registerReloadListener((ResourceManagerReloadListener) manager -> ShaderHandler.onResourceReload());
}
```

- [ ] **Step 5: Запустить focused tests и компиляцию клиента**

Run:

```bash
./gradlew test --tests '*WarVisual*Test' --tests '*WarShaderResourcesTest' --console=plain
./gradlew compileJava compileClientJava --console=plain
```

Expected: все тесты PASS; обе компиляции SUCCESS.

- [ ] **Step 6: Выполнить полную проектную проверку**

Run:

```bash
./dev-check
./gradlew test verifySourceSetBoundaries verifyServerJarContents --console=plain
git diff --check
```

Expected: все команды завершаются с кодом 0; server JAR не содержит `assets/**` или client classes.

- [ ] **Step 7: Закоммитить интеграцию**

```bash
git add src/client/java/ru/liko/pjmbasemod/trauma/client/render/ShaderHandler.java \
        src/client/java/ru/liko/pjmbasemod/client/event/ClientEvents.java \
        src/client/java/ru/liko/pjmbasemod/client/ClientInit.java
git commit -m "refactor: объединить военный шейдер с Trauma"
```

- [ ] **Step 8: Подготовить Prism-проверку**

Собрать client JAR, установить его в точную Prism-сборку и проверить матрицу из спецификации:
OP/non-OP, два клиента, поздний вход, рестарт, Trauma hit/low-health, thermal/NVG, HUD, TaCZ/SBW/WBE
взрывы, 1080p и фактическое разрешение пользователя. Сохранить сравнимые кадры `off/on` одной
сцены и `latest.log`. Не объявлять визуальную часть принятой до этой проверки.
