package ru.liko.pjmbasemod.common.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.neoforged.fml.ModList;

/**
 * Мягкая совместимость с PJM-Drones ({@code fpvdrone}): борта, принадлежащие игроку, — для
 * слоя карты фракции.
 *
 * <p>В отличие от {@link WrbDronesCompat}, типов мода здесь нет ни на компиляции, ни в
 * рантайме: PJM-Drones собирается отдельным репозиторием и его jar на classpath BaseMod'а не
 * лежит. Поэтому борта опознаются по id типа сущности, а владелец читается из NBT — оба
 * контракта в PJM-Drones персистентные (в них пишется сейв мира), то есть куда стабильнее,
 * чем сигнатуры его классов.</p>
 *
 * <p>ponytail: NBT читается полной сериализацией сущности раз в секунду на борт. Бортов в
 * воздухе единицы, чанк сохраняется тем же способом каждые несколько секунд — на этом
 * масштабе цена незаметна. Апгрейд, если бортов станут десятки: compileOnly-ссылка на jar
 * PJM-Drones и прямой {@code DroneEntity.getOwner()}, как сделано для WRBDrones.</p>
 */
public final class PjmDronesCompat {

    private static final String MOD_ID = "fpvdrone";

    /**
     * Типы бортов, попадающих на карту, и NBT-ключ владельца у каждого. Ключи разные:
     * {@code DroneEntity} пишет {@code OwnerUUID}, {@code LoiteringMunitionEntity} —
     * {@code Owner}. Проверяем оба, а не угадываем по типу: лишняя проверка дешевле, чем
     * молча потерянный борт после переименования на той стороне.
     */
    private static final Set<String> DRONE_TYPES = Set.of("drone", "loitering_munition");

    private static final String[] OWNER_KEYS = {"OwnerUUID", "Owner"};

    /**
     * Тип борта из NBT ({@code DroneType}) → предмет PJM-Drones, чьей иконкой борт рисуется на
     * карте. Зеркало {@code ModItems.droneItemFor} — вызвать его нельзя, типов мода тут нет.
     *
     * <p>Оба типа сущностей ({@code drone} и {@code loitering_munition}) пишут {@code DroneType}
     * одинаково, поэтому таблица одна на всех. Неизвестный тип (мод обновился, борт добавили)
     * иконки не получает и падает на общую метку дрона — молча подставлять обычный FPV значило
     * бы врать про то, что летит.</p>
     */
    private static final java.util.Map<String, String> DRONE_ITEMS = java.util.Map.of(
            "default", "drone",
            "", "drone",
            "thermal", "thermal_drone",
            "mavic", "mavic_drone",
            "fp1", "fp1_drone",
            "lancet51", "lancet51_drone",
            "orlan10", "orlan10_drone",
            "lytui_drun", "lytui_drone");

    /**
     * Борт на карте.
     *
     * @param iconItem id предмета для иконки ({@code fpvdrone:mavic_drone}) либо пусто,
     *                 если тип борта незнаком
     */
    public record DroneMark(UUID id, String name, int x, int z, UUID owner, String iconItem) {}

    private PjmDronesCompat() {}

    public static boolean isLoaded() {
        return ModList.get().isLoaded(MOD_ID);
    }

    /**
     * Живые борта измерения, у которых есть владелец. Фильтровать по фракции — дело
     * вызывающего: здесь нет ни команд, ни привязки к матчу.
     */
    public static List<DroneMark> dronesIn(ServerLevel level) {
        if (level == null || !isLoaded()) return List.of();

        List<DroneMark> out = new ArrayList<>();
        for (String path : DRONE_TYPES) {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(
                    ResourceLocation.fromNamespaceAndPath(MOD_ID, path));
            if (type == null) continue;
            // EntityType сам реализует EntityTypeTest, поэтому обход идёт по индексу типов,
            // а не перебором всех сущностей измерения.
            for (Entity entity : level.getEntities(type, Entity::isAlive)) {
                CompoundTag tag = save(entity);
                UUID owner = owner(tag);
                if (owner == null) continue;
                out.add(new DroneMark(entity.getUUID(), entity.getDisplayName().getString(),
                        entity.blockPosition().getX(), entity.blockPosition().getZ(), owner,
                        iconItem(tag)));
            }
        }
        return out;
    }

    /** NBT борта; пустой тег — чужой мод бросил на сериализации (карта не повод ронять тик). */
    private static CompoundTag save(Entity entity) {
        try {
            return entity.saveWithoutId(new CompoundTag());
        } catch (Exception e) {
            return new CompoundTag();
        }
    }

    /** Владелец борта; {@code null} — борт ничей (не привязан к пульту). */
    @Nullable
    private static UUID owner(CompoundTag tag) {
        for (String key : OWNER_KEYS) {
            if (tag.hasUUID(key)) return tag.getUUID(key);
        }
        return null;
    }

    /** Предмет для иконки борта; пусто — тип незнаком, рисуй общую метку дрона. */
    private static String iconItem(CompoundTag tag) {
        String item = DRONE_ITEMS.get(tag.getString("DroneType"));
        return item == null ? "" : MOD_ID + ":" + item;
    }
}
