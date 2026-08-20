package ru.liko.pjmbasemod.common.entity;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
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

    private static final String GENERATED_RESOURCE = "/assets/pjmbasemod/hitboxes/rally_obbs.json";
    private static final EnumSet<HitboxRole> PHYSICAL = EnumSet.of(
            HitboxRole.DAMAGE, HitboxRole.SOLID, HitboxRole.OCCLUSION);
    private static final EnumSet<HitboxRole> PALLET_PHYSICAL = EnumSet.of(
            HitboxRole.DAMAGE, HitboxRole.SOLID, HitboxRole.OCCLUSION);
    private static final ModelCube[] RALLY_CUBES = load("rally");
    private static final ModelCube[] PALLET_CUBES = load("pallet");

    public static ModelCube[] rallyCubes() { return RALLY_CUBES; }
    public static ModelCube[] palletCubes() { return PALLET_CUBES; }

    private RallyHitboxes() {
    }

    /** One authoritative model-cube frame for bullets, movement and F3+B. */
    public static HitboxFrame frame(RallyEntity rally) {
        List<HitboxPart> parts = new ArrayList<>(RALLY_CUBES.length + PALLET_CUBES.length);
        append(parts, "rally/", RALLY_CUBES, rally.position(), rally.getYRot());
        if (rally.hasAmmoPallet()) {
            append(parts, "ammo_pallet/", PALLET_CUBES, rally.position().add(rally.ammoPalletOffset()), rally.getYRot());
        }
        return new HitboxFrame(parts);
    }

    /** Conservative envelope is used only as a broad phase around the exact cubes. */
    public static AABB modelBounds(Vec3 origin, float yaw) {
        return bounds(RALLY_CUBES, origin, yaw);
    }

    public static AABB ammoPalletBounds(Vec3 origin, float yaw) {
        return bounds(PALLET_CUBES, origin, yaw);
    }

    /** Exact SAT test against every generated rally cube. */
    public static boolean intersectsModel(AABB bounds, Vec3 origin, float yaw) {
        return intersects(RALLY_CUBES, Obb.fromAabb(bounds), origin, yaw);
    }

    /** Exact SAT test against every generated pallet cube. */
    public static boolean intersectsAmmoPallet(AABB bounds, Vec3 origin, float yaw) {
        return intersects(PALLET_CUBES, Obb.fromAabb(bounds), origin, yaw);
    }

    /** Exact cube-to-cube SAT test, used when placing the pallet beside the rally. */
    public static boolean rallyIntersectsAmmoPallet(Vec3 rallyOrigin, Vec3 palletOrigin, float yaw) {
        for (ModelCube rallyCube : RALLY_CUBES) {
            Obb rallyBox = rallyCube.obb(rallyOrigin, yaw);
            for (ModelCube palletCube : PALLET_CUBES) {
                if (rallyBox.intersects(palletCube.obb(palletOrigin, yaw))) return true;
            }
        }
        return false;
    }

    /** Tests the world against every model cube instead of one oversized pallet AABB. */
    public static boolean ammoPalletFits(Level level, Vec3 origin, float yaw) {
        for (ModelCube cube : PALLET_CUBES) {
            if (!level.noCollision(cube.obb(origin, yaw).bounds())) return false;
        }
        return true;
    }

    @Nullable
    public static Vec3 raycast(RallyEntity rally, Vec3 from, Vec3 to) {
        return frame(rally).raycast(from, to, HitboxRole.DAMAGE).map(hit -> hit.hit().point()).orElse(null);
    }

    private static boolean intersects(ModelCube[] cubes, Obb tested, Vec3 origin, float yaw) {
        for (ModelCube cube : cubes) if (cube.obb(origin, yaw).intersects(tested)) return true;
        return false;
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
                Vec3 center = vec(cube.getAsJsonArray("center"));
                Vector3d half = vector(cube.getAsJsonArray("half"));
                JsonArray rotation = cube.getAsJsonArray("rotation");
                Quaterniond localRotation = new Quaterniond()
                        .rotateY(Math.toRadians(rotation.get(1).getAsDouble()))
                        .rotateX(Math.toRadians(rotation.get(0).getAsDouble()))
                        .rotateZ(Math.toRadians(rotation.get(2).getAsDouble()));
                result.add(new ModelCube(cube.get("id").getAsString(), center, half, localRotation));
            }
            return result.toArray(ModelCube[]::new);
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot load generated rally OBBs", exception);
        }
    }

    private static Vec3 vec(JsonArray values) {
        return new Vec3(values.get(0).getAsDouble(), values.get(1).getAsDouble(), values.get(2).getAsDouble());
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
