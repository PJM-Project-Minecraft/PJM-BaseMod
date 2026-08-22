package ru.liko.pjmbasemod.trauma;

import ru.liko.pjmbasemod.trauma.bloodybits.config.CommonConfig;
import ru.liko.pjmbasemod.trauma.bloodybits.registry.ModEntityTypes;

import ru.liko.pjmbasemod.trauma.common.item.ModItems;
import ru.liko.pjmbasemod.trauma.common.item.ModCreativeTab;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import ru.liko.pjmbasemod.Pjmbasemod;

/** Internal Trauma subsystem now owned by PJM-BaseMod. */
public final class Trauma {
    public static final String MODID = Pjmbasemod.MODID;

    private Trauma() {
    }

    public static void register(IEventBus modEventBus, ModContainer modContainer) {

        ModItems.ITEMS.register(modEventBus);
        ModCreativeTab.CREATIVE_TABS.register(modEventBus);
        ModEntityTypes.ENTITY_TYPES.register(modEventBus);
        ru.liko.pjmbasemod.trauma.common.sound.ModSounds.SOUNDS.register(modEventBus);

        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        modContainer.registerConfig(ModConfig.Type.CLIENT, Config.CLIENT_SPEC);
        modContainer.registerConfig(ModConfig.Type.COMMON, CommonConfig.SPEC, "pjmbasemod-trauma-bloodybits.toml");
    }
}
