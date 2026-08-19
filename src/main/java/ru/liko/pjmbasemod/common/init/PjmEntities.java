package ru.liko.pjmbasemod.common.init;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.entity.NotebookEntity;
import ru.liko.pjmbasemod.common.entity.AmmoBagEntity;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.entity.StrategicMissileEntity;

public final class PjmEntities {

    private static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, Pjmbasemod.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<NotebookEntity>> NOTEBOOK =
            ENTITIES.register("notebook", () -> EntityType.Builder.<NotebookEntity>of(NotebookEntity::new, MobCategory.MISC)
                    .sized(1.0F, 1.5F) // Ширина 1 блок, высота 1.5
                    .clientTrackingRange(8)
                    .updateInterval(20)
                    .build("notebook"));

    public static final DeferredHolder<EntityType<?>, EntityType<StrategicMissileEntity>> STRATEGIC_MISSILE =
            ENTITIES.register("strategic_missile", () -> EntityType.Builder
                    .<StrategicMissileEntity>of(StrategicMissileEntity::new, MobCategory.MISC)
                    .sized(2.5F, 0.8F)
                    .clientTrackingRange(32)
                    .updateInterval(1)
                    .build("strategic_missile"));

    public static final DeferredHolder<EntityType<?>, EntityType<RallyEntity>> RALLY =
            ENTITIES.register("rally", () -> EntityType.Builder.<RallyEntity>of(RallyEntity::new, MobCategory.MISC)
                    // Под габариты geo-модели (≈1.1 × 2.2 блока в плане, 2.1 в высоту):
                    // прежние 0.8 × 1.2 сидели внутри модели, из-за чего курсор ловил
                    // точку только по центру, а сама она отсекалась фрустумом с краёв.
                    // Квадрат в плане — модель крутится по yaw, стороны меняются местами.
                    .sized(1.6F, 1.8F)
                    .clientTrackingRange(16)
                    .updateInterval(20)
                    .build("rally"));

    public static final DeferredHolder<EntityType<?>, EntityType<AmmoBagEntity>> AMMO_BAG =
            ENTITIES.register("ammo_bag", () -> EntityType.Builder.<AmmoBagEntity>of(AmmoBagEntity::new, MobCategory.MISC)
                    .sized(0.7F, 0.4F)
                    .clientTrackingRange(12)
                    .updateInterval(10)
                    .build("ammo_bag"));

    private PjmEntities() {}

    public static void register(IEventBus modBus) {
        ENTITIES.register(modBus);
    }
}
