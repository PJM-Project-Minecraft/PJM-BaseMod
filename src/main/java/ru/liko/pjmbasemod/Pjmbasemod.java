package ru.liko.pjmbasemod;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.liko.pjmbasemod.common.init.PjmBlockEntities;
import ru.liko.pjmbasemod.common.init.PjmBlocks;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.init.PjmItems;
import ru.liko.pjmbasemod.common.init.PjmSounds;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;
import ru.liko.pjmbasemod.common.interaction.BaseModInteractionProvider;
import ru.liko.pjmbasemod.trauma.Trauma;
import ru.liko.pjmapi.api.hitbox.Hitboxes;
import ru.liko.pjmapi.api.interaction.Interactions;
import ru.liko.pjmapi.api.animation.PlayerAnimationPoses;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

@Mod(Pjmbasemod.MODID)
public final class Pjmbasemod {

    public static final String MODID = "pjmbasemod";
    public static final Logger LOGGER = LoggerFactory.getLogger("PJM-BaseMod");

    public Pjmbasemod(IEventBus modBus, ModContainer container) {
        LOGGER.info("PJM-BaseMod loading…");

        PjmSounds.register(modBus);
        PjmBlocks.register(modBus);
        PjmBlockEntities.register(modBus);
        PjmEntities.register(modBus);
        PjmItems.register(modBus);
        Trauma.register(modBus, container);
        modBus.addListener(PjmNetworking::onRegisterPayloads);
        modBus.addListener(this::onCommonSetup);
        TaczCompat.registerTraversalFireGuard();

        // JSON-конфиг в config/pjmbasemod/config.json (см. Config). Грузим сразу при конструировании мода.
        Config.reload();

    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        // Одна физическая рамка обслуживает выстрелы, движение игроков и F3+B.
        // Запуск через common setup гарантирует, что она есть и на dedicated server.
        event.enqueueWork(() -> {
            PlayerAnimationPoses.register(ResourceLocation.fromNamespaceAndPath(MODID, "traversal"), 100,
                    ru.liko.pjmbasemod.common.parkour.PlayerAnimationHitboxes::pose);
            Hitboxes.registerEntity(RallyEntity.class, 3.0D,
                    (rally, sample) -> RallyHitboxes.frame(rally));
            Interactions.register(BaseModInteractionProvider.PROVIDER_ID, Entity.class, 100,
                    new BaseModInteractionProvider());
        });
        LOGGER.info("PJM-BaseMod common setup complete.");
    }
}
