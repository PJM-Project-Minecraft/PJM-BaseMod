package ru.liko.pjmbasemod.common.entity;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import ru.liko.pjmapi.api.hitbox.HitboxFrame;
import ru.liko.pjmapi.api.hitbox.HitboxPart;
import ru.liko.pjmapi.api.hitbox.HitboxRole;
import ru.liko.pjmapi.api.hitbox.Obb;
import ru.liko.pjmbasemod.Pjmbasemod;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Точные OBB, сгенерированные {@code sbw/scripts/generate_vehicle_obbs.py}.
 * В ресурс попадает каждый неплоский cube из GeoJSON уже с учётом pivot,
 * родительских костей и CustomRotate. Ручных приближённых коробок здесь нет.
 */
public final class RallyHitboxes {

    /**
     * Смещение Geo-модели относительно entity-origin. Это единственный источник
     * правды для рендера, OBB, попаданий и коллизии ралли.
     */
    public static final double RALLY_RENDER_OFFSET_Y = -0.097949D;

    private static final String GENERATED_RESOURCE = "/data/pjmbasemod/hitboxes/rally_obbs.json";
    private static final EnumSet<HitboxRole> PHYSICAL = EnumSet.of(
            HitboxRole.DAMAGE, HitboxRole.SOLID, HitboxRole.INTERACTION, HitboxRole.OCCLUSION);
    private static final EnumSet<HitboxRole> PALLET_PHYSICAL = EnumSet.of(
            HitboxRole.DAMAGE, HitboxRole.SOLID, HitboxRole.INTERACTION, HitboxRole.OCCLUSION);
    private static final ModelCube[] RALLY_CUBES = load("rally");
    private static final ModelCube[] PALLET_CUBES = load("pallet");

    public static ModelCube[] rallyCubes() { return RALLY_CUBES; }
    public static ModelCube[] palletCubes() { return PALLET_CUBES; }

    private RallyHitboxes() {
    }

    /** One authoritative model-cube frame for bullets, movement and F3+B. */
    public static HitboxFrame frame(RallyEntity rally) {
        List<HitboxPart> parts = new ArrayList<>(RALLY_CUBES.length + PALLET_CUBES.length);
        if (rally.isStandaloneAmmoPallet()) {
            append(parts, "ammo_pallet/", PALLET_CUBES, rally.position(), rally.getYRot());
            return new HitboxFrame(parts);
        }
        append(parts, "rally/", RALLY_CUBES, rallyModelOrigin(rally.position()), rally.getYRot());
        if (rally.hasAmmoPallet()) {
            append(parts, "ammo_pallet/", PALLET_CUBES, rally.position().add(rally.ammoPalletOffset()), rally.getYRot());
        }
        return new HitboxFrame(parts);
    }

    /** Conservative envelope is used only as a broad phase around the exact cubes. */
    public static AABB modelBounds(Vec3 origin, float yaw) {
        return bounds(RALLY_CUBES, rallyModelOrigin(origin), yaw);
    }

    public static AABB ammoPalletBounds(Vec3 origin, float yaw) {
        return bounds(PALLET_CUBES, origin, yaw);
    }

    /** Exact SAT test against every generated rally cube. */
    public static boolean intersectsModel(AABB bounds, Vec3 origin, float yaw) {
        return intersects(RALLY_CUBES, Obb.fromAabb(bounds), rallyModelOrigin(origin), yaw);
    }

    /** Exact SAT test against every generated pallet cube. */
    public static boolean intersectsAmmoPallet(AABB bounds, Vec3 origin, float yaw) {
        return intersects(PALLET_CUBES, Obb.fromAabb(bounds), origin, yaw);
    }

    /** Exact cube-to-cube SAT test, used when placing the pallet beside the rally. */
    public static boolean rallyIntersectsAmmoPallet(Vec3 rallyOrigin, Vec3 palletOrigin, float yaw) {
        // Почти все кандидаты поддона находятся далеко от ралли. Не запускаем 28×139
        // SAT-проверок, если их envelope уже не пересекаются.
        if (!modelBounds(rallyOrigin, yaw).intersects(ammoPalletBounds(palletOrigin, yaw))) return false;
        for (ModelCube rallyCube : RALLY_CUBES) {
            Obb rallyBox = rallyCube.obb(rallyModelOrigin(rallyOrigin), yaw);
            for (ModelCube palletCube : PALLET_CUBES) {
                if (rallyBox.intersects(palletCube.obb(palletOrigin, yaw))) return true;
            }
        }
        return false;
    }

    /** Tests the world against every model cube instead of one oversized pallet AABB. */
    public static boolean ammoPalletFits(Level level, Vec3 origin, float yaw) {
        return fitsWorld(level, PALLET_CUBES, origin, yaw);
    }

    /** Точная проверка мира для ралли: OBB сравниваются с реальными shape блоков. */
    public static boolean rallyFits(Level level, Vec3 origin, float yaw) {
        Vec3 modelOrigin = rallyModelOrigin(origin);
        // Нижняя грань основного ящика — игровая опора. Декоративная наклонная
        // лямка ниже неё не должна поднимать всю модель.
        return fitsWorld(level, RALLY_CUBES, modelOrigin, yaw, modelOrigin.y);
    }

    @Nullable
    public static Vec3 raycast(RallyEntity rally, Vec3 from, Vec3 to) {
        // Трасса пули математически нулевая, а кубы Geo-модели разделены тонкими
        // декоративными зазорами. Четверть пикселя делает попадание стабильным,
        // не превращая все OBB в один большой AABB.
        Vec3 hit = frame(rally).raycast(from, to, HitboxRole.DAMAGE, 0.03125D)
                .map(result -> result.hit().point())
                .orElse(null);
        if (hit != null) return hit;

        // Последняя защита для визуально сплошного корпуса: если экспорт модели
        // оставил щель между соседними кубами, пуля всё равно не пролетает через
        // видимый объект. Обычные попадания по-прежнему используют OBB выше.
        AABB bounds = rally.isStandaloneAmmoPallet()
                ? ammoPalletBounds(rally.position(), rally.getYRot())
                : modelBounds(rally.position(), rally.getYRot());
        return bounds.inflate(0.015625D)
                .clip(from, to).orElse(null);
    }

    private static boolean intersects(ModelCube[] cubes, Obb tested, Vec3 origin, float yaw) {
        for (ModelCube cube : cubes) if (cube.obb(origin, yaw).intersects(tested)) return true;
        return false;
    }

    /** Origin кубов ралли после того же вертикального сдвига, что и в Geo-рендере. */
    private static Vec3 rallyModelOrigin(Vec3 entityOrigin) {
        return entityOrigin.add(0.0D, RALLY_RENDER_OFFSET_Y, 0.0D);
    }

    /**
     * {@link Level#noCollision(AABB)} работает с envelope повёрнутого куба и поэтому
     * отклоняет свободные позиции около пола или угла блока. Здесь каждый OBB сравнивается
     * только с настоящими AABB из collision shape; касание поверхности не считается клиппингом.
     */
    private static boolean fitsWorld(Level level, ModelCube[] cubes, Vec3 origin, float yaw) {
        return fitsWorld(level, cubes, origin, yaw, bounds(cubes, origin, yaw).minY);
    }

    private static boolean fitsWorld(Level level, ModelCube[] cubes, Vec3 origin, float yaw,
                                     double supportFloor) {
        // Нижняя точка рассчитывается той же OBB-геометрией, что и сами кубы. Без
        // отдельного допуска округление после поворота могло превратить касание
        // плоского пола в пересечение и запретить установку на свободной площадке.
        for (ModelCube cube : cubes) {
            Obb modelBox = cube.obb(origin, yaw);
            AABB bounds = modelBox.bounds();
            BlockPos min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
            BlockPos max = BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ);
            for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
                BlockState state = level.getBlockState(pos);
                if (state.isAir()) continue;
                VoxelShape shape = state.getCollisionShape(level, pos);
                if (shape.isEmpty()) continue;
                for (AABB shapeBox : shape.toAabbs()) {
                    AABB worldShapeBox = shapeBox.move(pos);
                    // Блок, заканчивающийся на нижней грани модели, — это опора, а
                    // не препятствие. Допуск 2 мм покрывает только арифметическую
                    // погрешность; блок, в который модель реально входит, не пройдёт.
                    if (worldShapeBox.maxY <= supportFloor + 2.0E-3D) continue;
                    // Точечное касание пола или соседней модели разрешено, реальное
                    // проникновение от 0.1 мм и больше — нет.
                    if (modelBox.contact(Obb.fromAabb(worldShapeBox)).map(Obb.Contact::depth)
                            .orElse(0.0D) > 1.0E-4D) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static void append(List<HitboxPart> parts, String path, ModelCube[] cubes, Vec3 origin, float yaw) {
        EnumSet<HitboxRole> roles = path.startsWith("ammo_pallet") ? PALLET_PHYSICAL : PHYSICAL;
        for (ModelCube cube : cubes) {
            parts.add(new HitboxPart(ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, path + cube.id),
                    cube.obb(origin, yaw), roles));
        }
    }

    private static AABB bounds(ModelCube[] cubes, Vec3 origin, float yaw) {
        AABB result = null;
        for (ModelCube cube : cubes) {
            AABB box = cube.obb(origin, yaw).bounds();
            result = result == null ? box : new AABB(
                    Math.min(result.minX, box.minX), Math.min(result.minY, box.minY), Math.min(result.minZ, box.minZ),
                    Math.max(result.maxX, box.maxX), Math.max(result.maxY, box.maxY), Math.max(result.maxZ, box.maxZ));
        }
        return result == null ? new AABB(origin, origin) : result;
    }

    private static ModelCube[] load(String modelKey) {
        try (InputStream stream = RallyHitboxes.class.getResourceAsStream(GENERATED_RESOURCE)) {
            if (stream == null) throw new IllegalStateException("Missing generated OBB resource: " + GENERATED_RESOURCE);
            JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray cubes = root.getAsJsonArray(modelKey);
            if (cubes == null || cubes.isEmpty()) throw new IllegalStateException("No generated OBBs for " + modelKey);
            List<ModelCube> result = new ArrayList<>(cubes.size());
            for (JsonElement element : cubes) {
                JsonObject cube = element.getAsJsonObject();
                Vector3d half = vector(cube.getAsJsonArray("half"));
                JsonArray generatedCenter = cube.getAsJsonArray("center");
                JsonArray rotation = cube.getAsJsonArray("rotation");
                GeneratedObbTransform transform = GeneratedObbTransform.fromSbw(
                        generatedCenter.get(0).getAsDouble(), generatedCenter.get(1).getAsDouble(),
                        generatedCenter.get(2).getAsDouble(), rotation.get(0).getAsDouble(),
                        rotation.get(1).getAsDouble(), rotation.get(2).getAsDouble());
                Vec3 center = new Vec3(transform.centerX(), transform.centerY(), transform.centerZ());
                Quaterniond localRotation = new Quaterniond()
                        .rotateY(Math.toRadians(transform.rotationY()))
                        .rotateX(Math.toRadians(transform.rotationX()))
                        .rotateZ(Math.toRadians(transform.rotationZ()));
                result.add(new ModelCube(cube.get("id").getAsString(), center, half, localRotation));
            }
            return result.toArray(ModelCube[]::new);
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot load generated rally OBBs", exception);
        }
    }

    private static Vector3d vector(JsonArray values) {
        return new Vector3d(values.get(0).getAsDouble(), values.get(1).getAsDouble(), values.get(2).getAsDouble());
    }

    public record ModelCube(String id, Vec3 center, Vector3d half, Quaterniond localRotation) {
        public Obb obb(Vec3 origin, float yaw) {
            Quaterniond orientation = new Quaterniond().rotateY(Math.toRadians(-yaw)).mul(localRotation);
            Vector3d offset = new Quaterniond().rotateY(Math.toRadians(-yaw))
                    .transform(new Vector3d(center.x, center.y, center.z));
            return Obb.of(origin.add(offset.x, offset.y, offset.z), half, orientation);
        }
    }
}
