package ru.liko.pjmbasemod.common.maprestore;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.logging.LogCategory;
import ru.liko.pjmbasemod.common.logging.PjmActionLogger;

import java.util.Map;

/**
 * Записывает исходное состояние блоков при первом изменении в любой фазе и возвращает его по команде
 * либо между раундами.
 * Источник вызова {@link #recordBeforeSet(ServerLevel, BlockPos, BlockState)} — mixin на
 * {@code Level.setBlock}, поэтому сюда попадают и изменения от модов, не только игроки.
 */
public final class MapRestoreService {

    private static boolean restoring;
    private static boolean recordingPaused;

    private MapRestoreService() {}

    /** Вызывается mixin-ом до изменения блока. */
    public static void recordBeforeSet(ServerLevel level, BlockPos pos, BlockState previous) {
        if (level == null || pos == null || previous == null) return;
        MinecraftServer server = level.getServer();
        if (server == null || !MapRestoreRules.shouldRecord(
                Config.isMapRestoreEnabled(), recordingPaused, restoring,
                Config.getMapRestoreDimension(), level.dimension().location().toString())) return;
        MapRestoreSavedData.get(server).recordOriginal(level.dimension().location().toString(), pos, previous);
    }

    /** Только состояние журнала; не является разрешением игроку менять блоки. */
    public static boolean recordsPlayerWorld(ServerPlayer player) {
        return player != null && player.getServer() != null && MapRestoreRules.shouldRecord(
                Config.isMapRestoreEnabled(), recordingPaused, restoring,
                Config.getMapRestoreDimension(), player.serverLevel().dimension().location().toString());
    }

    /** Запускает ручное восстановление. @return false, если восстанавливать нечего либо задача уже идёт. */
    public static boolean startManualRestore(MinecraftServer server) {
        if (server == null || restoring || MapRestoreSavedData.get(server).isEmpty()) return false;
        restoring = true;
        logStart(server, "вручную");
        return true;
    }

    /** true — журнал уже пуст или восстановление запущено и закончено; false — надо ждать. */
    public static boolean ensureRestoredForNextRound(MinecraftServer server) {
        if (!Config.isMapRestoreEnabled()) return true;
        MapRestoreSavedData data = MapRestoreSavedData.get(server);
        if (data.isEmpty()) return true;
        if (!restoring) {
            restoring = true;
            logStart(server, "между раундами");
        }
        return false;
    }

    /** Порционно применяется из серверного тика; работает и для ручного восстановления вне матча. */
    public static void onServerTick(MinecraftServer server) {
        if (server == null || !restoring) return;
        MapRestoreSavedData data = MapRestoreSavedData.get(server);
        if (data.isEmpty()) {
            restoring = false;
            return;
        }
        ServerLevel level = levelFor(server, data.dimension());
        if (level == null) {
            restoring = false;
            Pjmbasemod.LOGGER.error("MapRestore: измерение '{}' недоступно, журнал из {} блоков сохранён.",
                    data.dimension(), data.size());
            return;
        }

        int restored = 0;
        int budget = Config.getMapRestoreBlocksPerTick();
        while (restored < budget) {
            Map.Entry<Long, MapRestoreSavedData.BlockSnapshot> entry = data.first();
            if (entry == null) break;
            BlockPos pos = BlockPos.of(entry.getKey());
            // Загружаем только чанк с реально изменённым блоком; весь бесконечный мир не сканируется.
            level.getChunkAt(pos);
            level.setBlock(pos, entry.getValue().resolve(), Block.UPDATE_ALL);
            data.removeFirst();
            restored++;
        }
        if (!data.isEmpty()) return;

        restoring = false;
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "карта восстановлена: " + restored + " блоков в завершающей порции");
    }

    public static boolean isRestoring() {
        return restoring;
    }

    public static boolean isRecordingPaused() {
        return recordingPaused;
    }

    /** @return true, если состояние записи действительно изменилось. */
    public static boolean setRecordingPaused(boolean paused) {
        if (recordingPaused == paused) return false;
        recordingPaused = paused;
        return true;
    }

    /** Останавливает применение журнала, не удаляя оставшиеся снимки. */
    public static boolean cancelRestore() {
        if (!restoring) return false;
        restoring = false;
        return true;
    }

    /** Удаляет журнал без изменения мира. Возвращает число отброшенных снимков. */
    public static int clearJournal(MinecraftServer server) {
        if (server == null) return 0;
        MapRestoreSavedData data = MapRestoreSavedData.get(server);
        int removed = data.size();
        restoring = false;
        data.clear();
        return removed;
    }

    /** Сбрасывает только JVM-состояние между запусками integrated server. */
    public static void resetRuntimeState() {
        restoring = false;
        recordingPaused = false;
    }

    public static int pendingCount(MinecraftServer server) {
        return server == null ? 0 : MapRestoreSavedData.get(server).size();
    }

    public static String pendingDimension(MinecraftServer server) {
        return server == null ? "" : MapRestoreSavedData.get(server).dimension();
    }

    private static ServerLevel levelFor(MinecraftServer server, String dimensionId) {
        ResourceLocation id = ResourceLocation.tryParse(dimensionId);
        if (id == null) return null;
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    private static void logStart(MinecraftServer server, String reason) {
        MapRestoreSavedData data = MapRestoreSavedData.get(server);
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "карта: начато восстановление " + data.size() + " блоков (" + reason + ")");
    }
}
