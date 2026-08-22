package ru.liko.pjmbasemod.client.worldmap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;
import ru.liko.pjmbasemod.client.worldmap.color.ColorPipeline;
import ru.liko.pjmbasemod.client.worldmap.data.MapConstants;
import ru.liko.pjmbasemod.client.worldmap.data.Region;
import ru.liko.pjmbasemod.client.worldmap.data.RegionKey;
import ru.liko.pjmbasemod.client.worldmap.gpu.RegionTexture;
import ru.liko.pjmbasemod.client.worldmap.io.RegionStore;
import ru.liko.pjmbasemod.client.worldmap.io.WorldId;

/**
 * Фасад мировой карты (клиентский синглтон). Держит LRU-кэш регионов, сканирует загруженные
 * чанки вокруг игрока (главный поток — доступ к ClientLevel), пересобирает GPU-текстуры,
 * пишет/читает регионы с диска (исследованное переживает разгрузку/релог).
 *
 * <p>Инвариант потоков: всё на клиентском/рендер-потоке (тик и рендер идут последовательно в
 * одном потоке); кодирование региона — тоже здесь (консистентный снимок), запись — асинхронно
 * в {@link RegionStore}. Фоновый воркер цвета не нужен: сам Xaero считает цвет на рендер-потоке
 * с кэшем по BlockState.
 *
 * <p>Инвариант LinkedHashMap(accessOrder): {@code get()} переупорядочивает и потому НЕ вызывается
 * во время итерации {@code regions.values()}. Все итерации {@code values()} — read-only без get().
 */
public final class WorldMapEngine {

    private static final WorldMapEngine INSTANCE = new WorldMapEngine();

    public static WorldMapEngine get() {
        return INSTANCE;
    }

    private final RegionStore store = new RegionStore();

    /**
     * `regionsInView` runs every frame; creating a record key for each visible region produced
     * tens of megabytes of short-lived garbage. A primitive coordinate key keeps the canonical
     * record while avoiding both record and boxed-Long allocations on the render path.
     */
    private final Long2ObjectOpenHashMap<RegionKey> regionKeys = new Long2ObjectOpenHashMap<>();
    private static final int REGION_KEY_CACHE_CAP = 8_192;

    /** LRU: eldest выселяется (с сохранением на диск и освобождением текстуры) при переполнении. */
    private final Map<RegionKey, Region> regions =
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<RegionKey, Region> eldest) {
                    if (size() > MapConstants.REGION_CACHE_CAP) {
                        Region r = eldest.getValue();
                        if (r.diskDirty) save(r); // не потерять исследованное
                        if (r.gpu != null) r.gpu.free();
                        return true;
                    }
                    return false;
                }
            };

    private final BlockPos.MutableBlockPos scanPos = new BlockPos.MutableBlockPos();
    /** Регионы, которых нет на диске — чтобы не заявлять их чтение каждый кадр. */
    private final java.util.Set<RegionKey> missingOnDisk = new java.util.HashSet<>();
    /** Регионы, чтение которых уже заявлено в {@link RegionStore} и ещё не вернулось. */
    private final java.util.Set<RegionKey> pendingLoad = new java.util.HashSet<>();
    private String dimKey;
    private long tickCounter;
    /** Chunks with a real client-side block update, deduplicated in arrival order. */
    private final java.util.Set<Long> dirtyChunks = new java.util.HashSet<>();
    private final java.util.ArrayDeque<Long> dirtyChunkQueue = new java.util.ArrayDeque<>();

    /** Потолок незакрытых заявок на чтение: на минимальном зуме в кадр попадают сотни регионов. */
    private static final int MAX_PENDING_LOADS = 32;

    private WorldMapEngine() {}

    /** Вызывается каждый клиентский тик (рендер-поток). */
    public void onClientTick(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        String dk = mc.level.dimension().location().toString();
        if (!dk.equals(dimKey)) {
            reset();                                       // сохраняет старые регионы (текущий baseDir)
            dimKey = dk;
            store.setBaseDir(WorldId.resolveDir(mc, dk));  // папка нового измерения
        }
        drainLoaded();
        scanAround(mc);
        rescanDirtyChunks(mc);
        refreshDirty();
        if (++tickCounter % MapConstants.AUTOSAVE_INTERVAL_TICKS == 0) {
            autosave();
        }
    }

    /**
     * Регионы, попадающие в видимую область (с отсечением). {@code get()} по каждому ключу
     * «прогревает» LRU, чтобы видимые регионы не выселялись. Возвращает свежий список — итерировать
     * его в рендере безопасно.
     *
     * <p>Вызывается каждый кадр, поэтому диск здесь не трогается: недостающие регионы лишь
     * заявляются на фоновое чтение ({@link #requestLoad}) и всплывают через тик.
     */
    public List<Region> regionsInView(double camX, double camZ, double scale, int width, int height) {
        List<Region> out = new ArrayList<>();
        if (dimKey == null) return out;
        double halfW = width / 2.0;
        double halfH = height / 2.0;
        int rMinX = Mth.floor(camX - halfW / scale) >> MapConstants.REGION_SHIFT;
        int rMaxX = Mth.floor(camX + halfW / scale) >> MapConstants.REGION_SHIFT;
        int rMinZ = Mth.floor(camZ - halfH / scale) >> MapConstants.REGION_SHIFT;
        int rMaxZ = Mth.floor(camZ + halfH / scale) >> MapConstants.REGION_SHIFT;
        if (missingOnDisk.size() > 8192) missingOnDisk.clear(); // страховка от бесконечного роста
        for (int rz = rMinZ; rz <= rMaxZ; rz++) {
            for (int rx = rMinX; rx <= rMaxX; rx++) {
                RegionKey key = regionKey(rx, rz);
                Region r = regions.get(key); // прогрев LRU
                // Исследованное в прошлых сессиях лениво поднимается с диска: после релога
                // в памяти пусто, а скан прогревает только регионы вокруг игрока.
                if (r == null) {
                    requestLoad(key, false);
                } else if (r.gpu != null) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    /** Высота поверхности в мировых координатах, или HEIGHT_UNSET. Для затенения на кромках регионов. */
    public int heightAt(int worldX, int worldZ) {
        Region r = regions.get(regionKey(worldX >> MapConstants.REGION_SHIFT,
                worldZ >> MapConstants.REGION_SHIFT));
        if (r == null) return MapConstants.HEIGHT_UNSET;
        int lx = worldX - r.worldMinX();
        int lz = worldZ - r.worldMinZ();
        return r.height[lz * MapConstants.REGION_BLOCKS + lx];
    }

    /** Логаут/смена измерения: сохранить всё на диск, освободить текстуры, очистить. */
    public void reset() {
        persistAll();
        for (Region region : regions.values()) {
            if (region.gpu != null) region.gpu.free();
        }
        regions.clear();
        regionKeys.clear();
        missingOnDisk.clear();
        pendingLoad.clear(); // результаты уже заявленных чтений отсеются по dimKey
        dirtyChunks.clear();
        dirtyChunkQueue.clear();
        dimKey = null;
    }

    // --- Персистентность ---

    private void autosave() {
        for (Region region : regions.values()) {
            if (region.diskDirty) save(region);
        }
    }

    private void persistAll() {
        boolean any = false;
        for (Region region : regions.values()) {
            if (region.diskDirty) {
                save(region);
                any = true;
            }
        }
        if (any) store.flush();
    }

    /** Единая точка записи: файл региона теперь существует, «нет на диске» больше не действует. */
    private void save(Region region) {
        if (pendingLoad.contains(region.key)) return; // чтение ещё в пути — иначе затрём исследованное
        store.saveAsync(region);
        region.diskDirty = false;
        missingOnDisk.remove(region.key);
    }

    // --- Фоновая загрузка ---

    /** @param force заявка от скана (регион уже в кэше и будет писаться) — потолок не действует. */
    private void requestLoad(RegionKey key, boolean force) {
        if (missingOnDisk.contains(key)) return;
        if (!force && pendingLoad.size() >= MAX_PENDING_LOADS) return;
        if (pendingLoad.add(key)) store.requestLoad(key);
    }

    /** Забирает готовые чтения (главный поток) и вливает их в кэш. */
    private void drainLoaded() {
        RegionStore.LoadResult res;
        while ((res = store.pollLoaded()) != null) {
            pendingLoad.remove(res.key());
            if (!res.key().dimKey().equals(dimKey)) continue; // результат из прошлого измерения
            if (res.region() == null) {
                missingOnDisk.add(res.key());
                continue;
            }
            Region live = regions.get(res.key());
            if (live == null) {
                res.region().gpuDirty = true; // построить текстуру из загруженных данных
                regions.put(res.key(), res.region());
            } else {
                mergeFromDisk(live, res.region());
            }
        }
    }

    /**
     * Пока чтение шло в фоне, скан мог создать регион и записать в него свежие чанки. Вливаем
     * с диска только те чанки, которых в памяти ещё нет — свежий скан приоритетнее.
     */
    private static void mergeFromDisk(Region live, Region disk) {
        boolean changed = false;
        for (int cz = 0; cz < MapConstants.CHUNKS_PER_REGION; cz++) {
            for (int cx = 0; cx < MapConstants.CHUNKS_PER_REGION; cx++) {
                if (!disk.isChunkScanned(cx, cz) || live.isChunkScanned(cx, cz)) continue;
                for (int z = 0; z < 16; z++) {
                    int idx = (cz * 16 + z) * MapConstants.REGION_BLOCKS + cx * 16;
                    System.arraycopy(disk.baseColor, idx, live.baseColor, idx, 16);
                    System.arraycopy(disk.height, idx, live.height, idx, 16);
                }
                live.markChunkScanned(cx, cz);
                changed = true;
            }
        }
        if (changed) live.gpuDirty = true;
    }

    // --- Скан ---

    private void scanAround(Minecraft mc) {
        Level level = mc.level;
        BlockPos pp = mc.player.blockPosition();
        int pcx = pp.getX() >> 4;
        int pcz = pp.getZ() >> 4;
        int r = Math.min(MapConstants.SCAN_RADIUS_CHUNKS, mc.options.getEffectiveRenderDistance());
        int scanned = 0;
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                int cx = pcx + dx;
                int cz = pcz + dz;
                Region region = regionForChunk(cx, cz);
                int lcx = cx - (region.key.rx() << MapConstants.CHUNKS_PER_REGION_SHIFT);
                int lcz = cz - (region.key.rz() << MapConstants.CHUNKS_PER_REGION_SHIFT);
                if (region.isChunkScanned(lcx, lcz)) continue;
                LevelChunk chunk = level.getChunk(cx, cz);
                if (chunk instanceof EmptyLevelChunk) continue;
                scanChunk(level, region, chunk, cx, cz);
                region.markChunkScanned(lcx, lcz);
                region.gpuDirty = true;
                region.diskDirty = true;
                markAdjacentDirty(region.key, lcx, lcz); // залечивание швов между регионами
                if (++scanned >= MapConstants.SCAN_PER_TICK) return;
            }
        }
    }

    /** Called after ClientLevel accepts a block update. */
    public void markChunkDirty(Level level, BlockPos pos) {
        if (dimKey == null || !level.dimension().location().toString().equals(dimKey)) return;
        long packedChunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        if (dirtyChunks.add(packedChunk)) dirtyChunkQueue.addLast(packedChunk);
    }

    /**
     * Rescans only chunks changed by the server or player. Every changed chunk still
     * uses the same full scan, including biome tint; unchanged chunks are not scanned.
     */
    private void rescanDirtyChunks(Minecraft mc) {
        Level level = mc.level;
        for (int i = 0; i < MapConstants.DIRTY_RESCAN_PER_TICK && !dirtyChunkQueue.isEmpty(); i++) {
            long packedChunk = dirtyChunkQueue.removeFirst();
            dirtyChunks.remove(packedChunk);
            int cx = ChunkPos.getX(packedChunk);
            int cz = ChunkPos.getZ(packedChunk);
            Region region = regions.get(regionKey(cx >> MapConstants.CHUNKS_PER_REGION_SHIFT,
                    cz >> MapConstants.CHUNKS_PER_REGION_SHIFT));
            if (region == null) continue; // первичный скан ещё не добрался
            int lcx = cx - (region.key.rx() << MapConstants.CHUNKS_PER_REGION_SHIFT);
            int lcz = cz - (region.key.rz() << MapConstants.CHUNKS_PER_REGION_SHIFT);
            if (!region.isChunkScanned(lcx, lcz)) continue;
            LevelChunk chunk = level.getChunk(cx, cz);
            if (chunk instanceof EmptyLevelChunk) continue;
            if (scanChunk(level, region, chunk, cx, cz)) {
                region.gpuDirty = true;
                region.diskDirty = true;
                markAdjacentDirty(region.key, lcx, lcz);
            }
        }
    }

    private Region regionForChunk(int chunkX, int chunkZ) {
        RegionKey key = regionKey(chunkX >> MapConstants.CHUNKS_PER_REGION_SHIFT,
                chunkZ >> MapConstants.CHUNKS_PER_REGION_SHIFT);
        Region r = regions.get(key);
        if (r == null) {
            r = new Region(key);
            regions.put(key, r);          // может выселить eldest (с сохранением)
            requestLoad(key, true);       // исследованное с диска подмешается в drainLoaded
        }
        return r;
    }

    /** Если отсканирован пограничный чанк — сосед-регион должен переотрисовать свою кромку. */
    private void markAdjacentDirty(RegionKey key, int localChunkX, int localChunkZ) {
        if (localChunkX == 0) markRegionDirty(key.rx() - 1, key.rz());
        if (localChunkX == MapConstants.CHUNKS_PER_REGION - 1) markRegionDirty(key.rx() + 1, key.rz());
        if (localChunkZ == 0) markRegionDirty(key.rx(), key.rz() - 1);
        if (localChunkZ == MapConstants.CHUNKS_PER_REGION - 1) markRegionDirty(key.rx(), key.rz() + 1);
    }

    private void markRegionDirty(int rx, int rz) {
        Region r = regions.get(regionKey(rx, rz));
        if (r != null) r.gpuDirty = true;
    }

    private RegionKey regionKey(int rx, int rz) {
        long packed = ((long) rx << 32) | (rz & 0xFFFFFFFFL);
        RegionKey key = regionKeys.get(packed);
        if (key != null) return key;

        key = new RegionKey(dimKey, rx, rz);
        if (regionKeys.size() >= REGION_KEY_CACHE_CAP) {
            regionKeys.clear();
        }
        regionKeys.put(packed, key);
        return key;
    }

    /** Сканирует чанк в регион. Возвращает {@code true}, если данные реально изменились. */
    private boolean scanChunk(Level level, Region region, LevelChunk chunk, int chunkX, int chunkZ) {
        boolean changed = false;
        int baseWX = chunkX << 4;
        int baseWZ = chunkZ << 4;
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        int regMinX = region.worldMinX();
        int regMinZ = region.worldMinZ();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int wx = baseWX + x;
                int wz = baseWZ + z;
                int start = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                if (start >= maxY) start = maxY - 1;

                int base = 0;
                int surfY = MapConstants.HEIGHT_UNSET;
                for (int h = start; h >= minY; h--) {
                    scanPos.set(wx, h, wz);
                    BlockState s = chunk.getBlockState(scanPos);
                    if (s.isAir()) continue;
                    BlockState eff = s;
                    FluidState f = s.getFluidState();
                    if (!f.isEmpty()) {
                        eff = f.createLegacyBlock();
                    } else if (s.getBlock() instanceof BushBlock || s.getRenderShape() == RenderShape.INVISIBLE) {
                        continue; // трава/цветы/невидимые — не поверхность
                    }
                    MapColor mc0;
                    try {
                        mc0 = eff.getMapColor(level, scanPos);
                    } catch (Throwable t) {
                        continue;
                    }
                    if (mc0 == null || mc0.col == 0) continue; // невидимые/бесцветные (стекло, воздух-подобные) — не поверхность
                    base = ColorPipeline.compute(eff, level, scanPos); // текстурный цвет + биом-тинт + glow
                    surfY = h;
                    break;
                }

                int lx = wx - regMinX;
                int lz = wz - regMinZ;
                int idx = lz * MapConstants.REGION_BLOCKS + lx;
                if (region.baseColor[idx] != base || region.height[idx] != (short) surfY) {
                    region.baseColor[idx] = base;
                    region.height[idx] = (short) surfY;
                    changed = true;
                }
            }
        }
        return changed;
    }

    private void refreshDirty() {
        // Сначала собираем dirty-регионы БЕЗ get() (иначе CME при access-order итерации),
        // затем reshade (который дёргает heightAt→get()) уже по отдельному списку.
        List<Region> dirty = null;
        for (Region region : regions.values()) {
            if (region.gpuDirty) {
                if (dirty == null) dirty = new ArrayList<>();
                dirty.add(region);
            }
        }
        if (dirty == null) return;
        // values() у access-order LRU идёт от самых старых; видимые регионы прогреты get()-ом
        // в regionsInView и лежат в конце — разворачиваем, иначе открытая карта достраивается
        // последней и «доезжает» рывками.
        java.util.Collections.reverse(dirty);
        int uploads = 0;
        for (Region region : dirty) {
            if (region.gpu == null) region.gpu = new RegionTexture(region.key);
            region.gpu.reshade(region, this);
            region.gpu.upload();
            region.gpuDirty = false;
            if (++uploads >= MapConstants.UPLOADS_PER_TICK) break;
        }
    }
}
