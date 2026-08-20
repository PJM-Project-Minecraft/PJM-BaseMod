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
                    // Служебная коробка намеренно мала: реальное попадание проверяется
                    // по составным OBB кубов модели в EntityUtilRallyHitboxMixin.
                    .sized(0.25F, 0.25F)
                    // Раллийный радиошум слышен дальше обычной служебной сущности.
                    .clientTrackingRange(56)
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
