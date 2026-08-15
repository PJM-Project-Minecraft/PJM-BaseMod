package ru.liko.pjmbasemod.common.basezone;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/** Чистый порядок обхода колонок базы: от центра наружу, без повторов. */
public final class BaseSpawnSearch {

    /** Защита от зависания на случай ошибочно размеченной базы размером в полкарты. */
    private static final int MAX_COLUMNS = 4096;

    private BaseSpawnSearch() {}

    public record Column(int x, int z) {}

    public static List<Column> columns(int minX, int maxX, int minZ, int maxZ) {
        int lowX = Math.min(minX, maxX);
        int highX = Math.max(minX, maxX);
        int lowZ = Math.min(minZ, maxZ);
        int highZ = Math.max(minZ, maxZ);
        int centerX = lowX + (highX - lowX) / 2;
        int centerZ = lowZ + (highZ - lowZ) / 2;
        int maxRadius = Math.max(Math.max(centerX - lowX, highX - centerX),
                Math.max(centerZ - lowZ, highZ - centerZ));

        long area = (long) (highX - lowX + 1) * (highZ - lowZ + 1);
        List<Column> result = new ArrayList<>((int) Math.min(area, MAX_COLUMNS));
        for (int radius = 0; radius <= maxRadius && result.size() < MAX_COLUMNS; radius++) {
            for (int dz = -radius; dz <= radius && result.size() < MAX_COLUMNS; dz++) {
                for (int dx = -radius; dx <= radius && result.size() < MAX_COLUMNS; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int x = centerX + dx;
                    int z = centerZ + dz;
                    if (x < lowX || x > highX || z < lowZ || z > highZ) continue;
                    result.add(new Column(x, z));
                }
            }
        }
        return List.copyOf(result);
    }

    public static Optional<Column> firstSafe(List<Column> columns, Predicate<Column> safe) {
        if (columns == null || safe == null) return Optional.empty();
        for (Column column : columns) {
            if (safe.test(column)) return Optional.of(column);
        }
        return Optional.empty();
    }
}
