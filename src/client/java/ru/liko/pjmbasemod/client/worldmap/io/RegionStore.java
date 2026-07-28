package ru.liko.pjmbasemod.client.worldmap.io;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import ru.liko.pjmbasemod.client.worldmap.data.Region;
import ru.liko.pjmbasemod.client.worldmap.data.RegionKey;

/**
 * Диск-хранилище регионов. Кодирование — на главном потоке (консистентный снимок массивов),
 * запись — асинхронно в один демон-поток, атомарно (.tmp → ATOMIC_MOVE). Чтение — тоже
 * асинхронно, отдельным потоком (иначе распаковка региона тормозит рендер карты при открытии),
 * результат забирается главным потоком через {@link #pollLoaded()}. Пустой регион удаляет свой файл.
 */
public final class RegionStore {

    private static final Logger LOG = LogUtils.getLogger();

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pjm-worldmap-io");
        t.setDaemon(true);
        return t;
    });

    /** Отдельный поток чтения: заявки не должны стоять в очереди за автосейвом. */
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pjm-worldmap-load");
        t.setDaemon(true);
        return t;
    });

    /** Результат фоновой загрузки; {@code region == null} — файла нет либо он несовместим. */
    public record LoadResult(RegionKey key, Region region) {}

    private final ConcurrentLinkedQueue<LoadResult> loaded = new ConcurrentLinkedQueue<>();

    private Path baseDir;

    public void setBaseDir(Path dir) {
        this.baseDir = dir;
    }

    /** Заявка на фоновое чтение. Путь резолвится здесь (главный поток) — воркер не трогает baseDir. */
    public void requestLoad(RegionKey key) {
        if (baseDir == null) return;
        Path f = fileFor(key);
        LOADER.submit(() -> loaded.add(new LoadResult(key, read(key, f))));
    }

    /** @return следующий готовый результат либо null. Вызывать с главного потока. */
    public LoadResult pollLoaded() {
        return loaded.poll();
    }

    private static Region read(RegionKey key, Path f) {
        if (!Files.exists(f)) return null;
        try {
            return RegionCodec.decode(key, Files.readAllBytes(f));
        } catch (Exception e) {
            LOG.warn("[pjm worldmap] не читается регион {}: {}", f, e.toString());
            return null;
        }
    }

    /** Кодирует регион здесь (главный поток), пишет асинхронно. Пустой → удаляет файл. */
    public void saveAsync(Region region) {
        if (baseDir == null) return;
        Path f = fileFor(region.key);
        if (!region.hasAnyScanned()) {
            WRITER.submit(() -> deleteQuietly(f));
            return;
        }
        byte[] data;
        try {
            data = RegionCodec.encode(region);
        } catch (IOException e) {
            LOG.warn("[pjm worldmap] не кодируется регион {}: {}", region.key, e.toString());
            return;
        }
        WRITER.submit(() -> writeAtomic(f, data));
    }

    /** Синхронно дождаться слива очереди записи (логаут/смена измерения). */
    public void flush() {
        try {
            WRITER.submit(() -> {}).get(5, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // таймаут/прерывание — не блокируем выход
        }
    }

    private Path fileFor(RegionKey key) {
        return baseDir.resolve("r." + key.rx() + "." + key.rz() + ".pjmmap");
    }

    private static void writeAtomic(Path f, byte[] data) {
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName().toString() + ".tmp");
            Files.write(tmp, data);
            try {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOG.warn("[pjm worldmap] не пишется регион {}: {}", f, e.toString());
        }
    }

    private static void deleteQuietly(Path f) {
        try {
            Files.deleteIfExists(f);
        } catch (IOException ignored) {
            // не критично
        }
    }
}
