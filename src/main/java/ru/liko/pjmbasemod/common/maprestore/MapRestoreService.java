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
import ru.liko.pjmbasemod.common.match.MatchManager;

import java.util.Map;

/**
 * Записывает исходное состояние блоков на первом изменении в бою и возвращает его между раундами.
 * Источник вызова {@link #recordBeforeSet(ServerLevel, BlockPos, BlockState)} — mixin на
 * {@code Level.setBlock}, поэтому сюда попадают и изменения от модов, не только игроки.
 */
public final class MapRestoreService {

    private static boolean restoring;

    private MapRestoreService() {}

    /** Вызывается mixin-ом до изменения блока. */
    public static void recordBeforeSet(ServerLevel level, BlockPos pos, BlockState previous) {
        if (level == null || pos == null || previous == null || restoring || !Config.isMapRestoreEnabled()) return;
        MinecraftServer server = level.getServer();
        if (server == null || !MatchManager.isBattle(server) || !isConfiguredDimension(level)) return;
        MapRestoreSavedData.get(server).recordOriginal(level.dimension().location().toString(), pos, previous);
    }

    /** В бою карта намеренно не ограничивается whitelist-антигрифом. */
    public static boolean allowsPlayerBlockChanges(ServerPlayer player) {
        return player != null && player.getServer() != null && Config.isMapRestoreEnabled()
                && MatchManager.isBattle(player.getServer()) && isConfiguredDimension(player.serverLevel());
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

    public static int pendingCount(MinecraftServer server) {
        return server == null ? 0 : MapRestoreSavedData.get(server).size();
    }

    public static String pendingDimension(MinecraftServer server) {
        return server == null ? "" : MapRestoreSavedData.get(server).dimension();
    }

    private static boolean isConfiguredDimension(ServerLevel level) {
        ResourceLocation configured = ResourceLocation.tryParse(Config.getMapRestoreDimension());
        return configured != null && configured.equals(level.dimension().location());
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
