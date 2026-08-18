package ru.liko.pjmbasemod.common.backend;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.rank.RankRegistry;
import ru.liko.pjmbasemod.common.rank.RankSavedData;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.kit.KitManager;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Мост к бэкенду инфраструктуры (Launcher): выгружает XP/ранг игроков и забирает
 * правки, сделанные из дашборда или Telegram-бота.
 *
 * <p>Весь HTTP идёт на своём планировщике: игровой тик сеть не ждёт никогда.
 * Применение правок возвращается на серверный тред через {@code server.execute}.
 * Сбой связи не мешает игре — выгрузка копится в {@link SyncQueue} и уходит следующей
 * попыткой; правки бэкенд повторит сам, пока не получит подтверждение.</p>
 */
public final class BackendClient {

    private BackendClient() {}

    private static final SyncQueue QUEUE = new SyncQueue();
    private static final DeliveryQueue DELIVERY_QUEUE = new DeliveryQueue();
    private static final AtomicBoolean KIT_DIRTY = new AtomicBoolean(true);
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private static volatile ScheduledExecutorService scheduler;
    /**
     * Состояние связи, трёхзначное: {@code null} — ещё не пробовали в этой сессии,
     * {@code true}/{@code false} — итог последней попытки. Логируем только смену, а не
     * каждую попытку — но переход из {@code null} тоже смена: первый сбой при изначально
     * неверном секрете/адресе обязан попасть в лог, иначе вся сессия проходит в тишине.
     */
    private static volatile Boolean linkOk = null;

    /** Игрок изменился — выгрузить при ближайшем флаше. */
    public static void markDirty(UUID playerId) {
        if (!Config.isBackendEnabled()) return;
        QUEUE.markDirty(playerId);
    }

    /** Каталог китов изменился — при активном backend выгрузить полный публичный снимок. */
    public static void markKitDirty() {
        KIT_DIRTY.set(true);
    }

    public static void onServerStarted(MinecraftServer server) {
        if (!active() || scheduler != null) return;
        linkOk = null; // новая сессия — прежнее состояние связи не при делах, снова «неизвестно»
        ScheduledExecutorService exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "pjm-backend-sync");
            t.setDaemon(true);
            return t;
        });
        scheduler = exec;

        long push = Config.getBackendPushSeconds();
        long poll = Config.getBackendPollSeconds();
        exec.scheduleWithFixedDelay(() -> safely(() -> pushOnce(server)), push, push, TimeUnit.SECONDS);
        exec.scheduleWithFixedDelay(() -> safely(() -> pushKitsOnce(server)), push, push, TimeUnit.SECONDS);
        exec.scheduleWithFixedDelay(() -> safely(() -> pollOnce(server)), poll, poll, TimeUnit.SECONDS);
        exec.scheduleWithFixedDelay(() -> safely(() -> deliveryPollOnce(server)), poll, poll, TimeUnit.SECONDS);
        Pjmbasemod.LOGGER.info("Backend sync: включён ({}, push {}с, poll {}с)",
                Config.getBackendUrl(), push, poll);
        exec.execute(() -> safely(() -> pushKitsOnce(server)));
    }

    /**
     * Игрок вошёл — помечаем грязным. Это и есть механизм восстановления после рестарта:
     * dirty-набор живёт в памяти, при остановке сервера накопленное за последние
     * {@code pushSeconds} теряется (а {@code flushNow} на логауте бесполезен — при
     * остановке {@code ServerStoppingEvent} приходит раньше, чем игроков разлогинивают,
     * и планировщик уже снят). Перевыгружаем лениво, в следующей сессии игрока.
     */
    public static void onPlayerLogin(UUID playerId) {
        markDirty(playerId);
    }

    public static void onServerStopping() {
        ScheduledExecutorService exec = scheduler;
        scheduler = null;
        if (exec != null) exec.shutdownNow();
        // Отданные на применение правки уже не выполнятся: задачи серверного треда
        // с остановкой сервера пропадают. Пометки «в полёте» не должны пережить сессию —
        // без ACK бэкенд пришлёт эти правки заново, и применить их будет нужно.
        QUEUE.clearInFlight();
        DELIVERY_QUEUE.clear();
        KIT_DIRTY.set(true);
    }

    /** Немедленная выгрузка (логаут игрока) — не ждём следующего тика планировщика. */
    public static void flushNow(MinecraftServer server) {
        ScheduledExecutorService exec = scheduler;
        if (exec == null || !active()) return;
        exec.execute(() -> safely(() -> pushOnce(server)));
    }

    private static boolean active() {
        return Config.isBackendEnabled()
                && !Config.getBackendUrl().isBlank()
                && !Config.getBackendSecret().isBlank();
    }

    private static void safely(Runnable task) {
        try {
            task.run();
        } catch (Exception e) {
            // Сетевые сбои гасятся внутри pushOnce/pollOnce и наружу не летят —
            // сюда долетает только программная ошибка (баг). Планировщик отменяет
            // задачу, выбросившую исключение, поэтому ловим и логируем безусловно:
            // это не состояние связи (linkOk тут вообще ни при чём) — редкое и всегда
            // достойное лога событие, гейтить его по чему-либо нельзя.
            Pjmbasemod.LOGGER.error("Backend sync: непредвиденная ошибка в задаче планировщика", e);
        }
    }

    // ---------------------------------------------------------------- выгрузка

    private static void pushOnce(MinecraftServer server) {
        Set<UUID> ids = QUEUE.drainDirty();
        if (ids.isEmpty()) return;

        // Чтение SavedData — на серверном треде; собираем тело там же и отдаём сюда.
        String body;
        try {
            body = server.submit(() -> buildSyncBody(server, ids)).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            // Единственный сигнал о залипшем серверном треде — том самом состоянии, которое
            // задерживает и применение правок. Молча ретраить вечно нельзя, диагностировать
            // было бы нечем. Не гейтим по linkOk: это не состояние связи, а другая ось.
            Pjmbasemod.LOGGER.warn("Backend sync: серверный тред не отдал снимок за 5с ({}), "
                    + "выгрузка {} игроков отложена", e.toString(), ids.size());
            QUEUE.restoreDirty(ids);
            return;
        }

        if (!post("/api/game/players/sync", body)) {
            QUEUE.restoreDirty(ids);
        }
    }

    private static String buildSyncBody(MinecraftServer server, Set<UUID> ids) {
        RankSavedData data = RankSavedData.get(server);
        JsonArray players = new JsonArray();
        for (UUID id : ids) {
            int xp = data.xp(id);
            JsonObject entry = new JsonObject();
            entry.addProperty("uuid", id.toString());
            entry.addProperty("name", displayName(server, id));
            entry.addProperty("xp", xp);
            entry.addProperty("rankId", RankRegistry.get().rankForXp(xp).id());
            players.add(entry);
        }
        JsonObject root = new JsonObject();
        root.add("players", players);
        return root.toString();
    }

    private static void pushKitsOnce(MinecraftServer server) {
        if (!KIT_DIRTY.compareAndSet(true, false)) return;
        String body;
        try {
            body = server.submit(() -> ru.liko.pjmbasemod.common.kit.PublicKitCatalog
                    .from(ru.liko.pjmbasemod.common.kit.KitRegistry.get().config()).toJson())
                    .get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            KIT_DIRTY.set(true);
            Pjmbasemod.LOGGER.warn("Backend kits: серверный тред не отдал снимок за 5с ({})", e.toString());
            return;
        }
        if (!post("/api/game/kits/sync", body)) KIT_DIRTY.set(true);
    }

    /** Ник для отображения в панели. Офлайн-игрока в кеше профилей может не быть — тогда пусто. */
    private static String displayName(MinecraftServer server, UUID id) {
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getGameProfile().getName();
        return server.getProfileCache() == null ? ""
                : server.getProfileCache().get(id).map(p -> p.getName()).orElse("");
    }

    // ---------------------------------------------------------------- опрос правок

    private static void pollOnce(MinecraftServer server) {
        List<Long> acks = QUEUE.drainAcks();
        JsonArray ackArray = new JsonArray();
        for (Long id : acks) ackArray.add(id);
        JsonObject request = new JsonObject();
        request.add("ack", ackArray);

        String response = postForBody("/api/game/adjustments/poll", request.toString());
        if (response == null) {
            // Подтверждения не доехали — вернём их в очередь, иначе правка прилетит повторно.
            for (Long id : acks) QUEUE.markApplied(id);
            return;
        }

        // Ниже — 2xx уже получен: backend читает "ack" из ТЕЛА ЗАПРОСА до того, как
        // строит ответ, так что наши ack'и приняты независимо от того, что (и разбирается
        // ли) в теле ответа. Поэтому обе ветки — «нет поля adjustments» и «тело не
        // распарсилось» — симметрично НЕ возвращают ack'и в очередь: терять их тут нечего,
        // а повторный уход того же ack набора в следующем poll был бы просто лишним запросом.
        JsonArray list;
        try {
            JsonObject root = JsonParser.parseString(response).getAsJsonObject();
            if (!root.has("adjustments") || !root.get("adjustments").isJsonArray()) return;
            list = root.getAsJsonArray("adjustments");
        } catch (Exception e) {
            Pjmbasemod.LOGGER.warn("Backend sync: не удалось разобрать ответ поллинга: {}", e.toString());
            return;
        }
        if (list.isEmpty()) return;

        // Отсеиваем то, что уже отдано на применение прошлым опросом и ещё не отработало:
        // ACK ставится в очередь только на серверном треде, и если он не разгрёб задачи за
        // pollSeconds, бэкенд без ACK пришлёт те же строки снова — применились бы обе копии.
        List<JsonObject> batch = new ArrayList<>(list.size());
        List<Long> claimed = new ArrayList<>(list.size());
        for (JsonElement element : list) {
            JsonObject adjustment = element.getAsJsonObject();
            Long id = adjustmentId(adjustment);
            // Запись без пригодного id не «в полёте» никогда: опознать её повтор нечем,
            // applyAdjustment такую просто отбросит с предупреждением, XP не тронув.
            if (id != null) {
                if (!QUEUE.claim(id)) continue;
                claimed.add(id);
            }
            batch.add(adjustment);
        }
        if (batch.isEmpty()) return;

        server.execute(() -> {
            try {
                for (JsonObject adjustment : batch) {
                    try {
                        applyAdjustment(server, adjustment);
                    } catch (Exception e) {
                        // Одна битая запись не должна останавливать применение остальных
                        // в пачке — просто пропускаем, backend пришлёт её снова.
                        Pjmbasemod.LOGGER.warn("Backend sync: пропущена битая правка: {}", e.toString());
                    }
                }
            } finally {
                // Подтверждённые сняты в markApplied; здесь снимаем всё, что до ACK не
                // дошло (исключение внутри), — иначе id залип бы «в полёте» навсегда
                // и правка не применилась бы уже никогда.
                QUEUE.release(claimed);
            }
        });
    }

    /** Числовой {@code id} правки либо {@code null}, если поля нет или оно не число. */
    private static Long adjustmentId(JsonObject adjustment) {
        try {
            return adjustment.has("id") ? adjustment.get("id").getAsLong() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Применение одной правки. Строго на серверном треде (вызывается из {@code server.execute}). */
    private static void applyAdjustment(MinecraftServer server, JsonObject adjustment) {
        // Порядок принципиален: сначала id, и только потом начисление. Без валидного id
        // подтвердить правку нечем — backend пришлёт её снова на следующем poll, и если
        // мы уже применили XP, применим ещё раз, и так до бесконечности. Поэтому не смогли
        // разобрать id — вообще не трогаем XP игрока, просто выходим. Не «упрощай» обратно
        // на порядок «применили → потом пытаемся подтвердить».
        Long parsed = adjustmentId(adjustment);
        if (parsed == null) {
            // Без id нечем и подтвердить, и опознать повтор — backend будет присылать этот
            // же битый объект на каждом poll до конца сессии либо пока сам не почини́т данные,
            // и warn будет повторяться вместе с ним. Осознанно не заводим дедуп-множество ради
            // этого редкого краевого случая: шумный, но диагностируемый лог лучше несуществующего.
            Pjmbasemod.LOGGER.warn("Backend sync: правка без пригодного id проигнорирована: {}", adjustment);
            return;
        }
        long id = parsed;

        UUID playerId;
        try {
            playerId = UUID.fromString(adjustment.get("uuid").getAsString());
        } catch (Exception e) {
            // uuid битый, но id есть и распознан — подтверждаем: применить всё равно
            // некому, а без ack backend будет слать эту нерабочую запись вечно.
            QUEUE.markApplied(id);
            return;
        }

        long delta = adjustment.has("delta") ? adjustment.get("delta").getAsLong() : 0L;
        Long setValue = adjustment.has("setValue") && !adjustment.get("setValue").isJsonNull()
                ? adjustment.get("setValue").getAsLong() : null;

        int currentXp = RankSavedData.get(server).xp(playerId);
        int effective = SyncQueue.resolveDelta(currentXp, delta, setValue);

        if (effective != 0) {
            ServerPlayer online = server.getPlayerList().getPlayer(playerId);
            if (online != null) {
                RankService.addXpDirect(online, effective, "admin");
            } else {
                RankService.addXpOffline(server, playerId, effective, "admin");
            }
            QUEUE.markDirty(playerId);
            Pjmbasemod.LOGGER.info("Backend sync: правка XP {} на {} ({})", playerId, effective,
                    adjustment.has("reason") ? adjustment.get("reason").getAsString() : "");
        }
        QUEUE.markApplied(id);
    }

    // ---------------------------------------------------------------- игровые выдачи

    private static void deliveryPollOnce(MinecraftServer server) {
        sendDeliveryAcks();

        JsonArray players;
        try {
            players = server.submit(() -> {
                JsonArray names = new JsonArray();
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    names.add(player.getGameProfile().getName());
                }
                return names;
            }).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            Pjmbasemod.LOGGER.warn("Backend deliveries: серверный тред не отдал список игроков за 5с ({})",
                    e.toString());
            return;
        }
        if (players.isEmpty()) return;

        JsonObject request = new JsonObject();
        request.add("players", players);
        String response = postForBody("/api/game/deliveries/poll", request.toString());
        if (response == null) return;

        JsonArray rows;
        try {
            JsonObject root = JsonParser.parseString(response).getAsJsonObject();
            if (!root.has("deliveries") || !root.get("deliveries").isJsonArray()) return;
            rows = root.getAsJsonArray("deliveries");
        } catch (Exception e) {
            Pjmbasemod.LOGGER.warn("Backend deliveries: не удалось разобрать poll: {}", e.toString());
            return;
        }

        List<DeliveryInstruction> batch = new ArrayList<>(rows.size());
        for (JsonElement row : rows) {
            try {
                DeliveryInstruction instruction = DeliveryInstruction.parse(row.getAsJsonObject());
                if (DELIVERY_QUEUE.claim(instruction.id())) batch.add(instruction);
            } catch (Exception e) {
                // Битая настройка остаётся pending и видна администратору; подтверждать её нельзя.
                Pjmbasemod.LOGGER.warn("Backend deliveries: пропущена битая выдача: {}", e.toString());
            }
        }
        if (batch.isEmpty()) return;

        server.execute(() -> {
            for (DeliveryInstruction instruction : batch) {
                try {
                    if (applyDelivery(server, instruction)) {
                        DELIVERY_QUEUE.markApplied(instruction.id());
                    } else {
                        DELIVERY_QUEUE.release(instruction.id());
                    }
                } catch (Exception e) {
                    DELIVERY_QUEUE.release(instruction.id());
                    Pjmbasemod.LOGGER.warn("Backend deliveries: выдача {} не применена: {}",
                            instruction.id(), e.toString());
                }
            }
        });
    }

    private static void sendDeliveryAcks() {
        List<Long> ids = DELIVERY_QUEUE.pendingAcks();
        if (ids.isEmpty()) return;
        JsonArray values = new JsonArray();
        for (Long id : ids) values.add(id);
        JsonObject request = new JsonObject();
        request.add("ids", values);
        if (post("/api/game/deliveries/ack", request.toString())) {
            DELIVERY_QUEUE.confirmAcks(ids);
        }
    }

    /** Строго серверный тред. true означает, что действие можно ACK-нуть. */
    private static boolean applyDelivery(MinecraftServer server, DeliveryInstruction instruction) {
        ServerPlayer player = server.getPlayerList().getPlayerByName(instruction.nick());
        if (player == null) return false;

        if (instruction.type() == DeliveryInstruction.Type.ROLE) {
            int result;
            try {
                result = server.getCommands().getDispatcher().execute(
                        instruction.luckPermsCommand(),
                        server.createCommandSourceStack().withPermission(4).withSuppressedOutput());
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                Pjmbasemod.LOGGER.warn("Backend deliveries: команда LuckPerms недоступна: {}", e.getMessage());
                return false;
            }
            if (result <= 0) {
                Pjmbasemod.LOGGER.warn("Backend deliveries: LuckPerms не выдал {} игроку {}",
                        instruction.permissionNode(), instruction.nick());
                return false;
            }
            Pjmbasemod.LOGGER.info("Backend deliveries: игроку {} открыт доступ к роли {} (delivery {})",
                    instruction.nick(), instruction.roleId(), instruction.id());
            return true;
        }

        ItemStack template = KitManager.resolveItem(instruction.itemId(), 1);
        if (template.isEmpty()) {
            Pjmbasemod.LOGGER.warn("Backend deliveries: предмет {} не найден (delivery {})",
                    instruction.itemId(), instruction.id());
            return false;
        }
        int remaining = instruction.count();
        int stackSize = Math.max(1, template.getMaxStackSize());
        while (remaining > 0) {
            ItemStack stack = template.copy();
            int portion = Math.min(remaining, stackSize);
            stack.setCount(portion);
            player.getInventory().add(stack);
            if (!stack.isEmpty()) player.drop(stack, false);
            remaining -= portion;
        }
        player.containerMenu.broadcastChanges();
        Pjmbasemod.LOGGER.info("Backend deliveries: игроку {} выдан {} x{} (delivery {})",
                instruction.nick(), instruction.itemId(), instruction.count(), instruction.id());
        return true;
    }

    // ---------------------------------------------------------------- транспорт

    private static boolean post(String path, String body) {
        return postForBody(path, body) != null;
    }

    /** {@code null} — запрос не удался (сеть, не-2xx). Тело ответа — при успехе. */
    private static String postForBody(String path, String body) {
        if (!active()) return null;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(Config.getBackendUrl() + path))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("X-Game-Secret", Config.getBackendSecret())
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                // 401 — самая частая тихая поломка: секрет мода не совпал с GAME_API_SECRET.
                reportFailure("Backend sync: {} ответил {} — проверь backend.secret в конфиге",
                        path, response.statusCode());
                return null;
            }
            reportSuccess();
            return response.body();
        } catch (Exception e) {
            reportFailure("Backend sync: запрос {} не удался: {}", path, e.toString());
            return null;
        }
    }

    /**
     * Лог неудачи запроса — только на переход из «ок» ИЛИ «ещё не пробовали» ({@code null})
     * в «не ок». {@code null} — тоже переход: если первая же попытка в сессии проваливается
     * (например, секрет неверен с самого старта), это обязано попасть в лог, иначе состояние
     * «не ок» никогда не отличалось бы от «ещё не пробовали» и лог молчал бы всю сессию.
     */
    private static void reportFailure(String message, Object... args) {
        if (linkOk == null || linkOk) {
            Pjmbasemod.LOGGER.warn(message, args);
            linkOk = false;
        }
    }

    /** Лог успеха — на переход из «не ок» или «ещё не пробовали» в «ок». */
    private static void reportSuccess() {
        if (linkOk == null || !linkOk) {
            Pjmbasemod.LOGGER.info("Backend sync: связь с бэкендом установлена");
            linkOk = true;
        }
    }
}
