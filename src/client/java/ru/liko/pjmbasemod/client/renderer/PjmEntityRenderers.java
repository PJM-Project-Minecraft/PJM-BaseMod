package ru.liko.pjmbasemod.client.renderer;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.renderer.entity.NotebookRenderer;
import ru.liko.pjmbasemod.client.renderer.entity.AmmoBagRenderer;
import ru.liko.pjmbasemod.client.renderer.block.RemkaBlockRenderer;
import ru.liko.pjmbasemod.client.renderer.entity.RallyRenderer;
import ru.liko.pjmbasemod.client.renderer.entity.StrategicMissileRenderer;
import ru.liko.pjmbasemod.common.init.PjmBlockEntities;
import ru.liko.pjmbasemod.common.init.PjmEntities;

@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class PjmEntityRenderers {

    private PjmEntityRenderers() {}

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(PjmEntities.NOTEBOOK.get(), NotebookRenderer::new);
        event.registerEntityRenderer(PjmEntities.STRATEGIC_MISSILE.get(), StrategicMissileRenderer::new);
        event.registerEntityRenderer(PjmEntities.RALLY.get(), RallyRenderer::new);
        event.registerEntityRenderer(PjmEntities.AMMO_BAG.get(), AmmoBagRenderer::new);
        event.registerBlockEntityRenderer(PjmBlockEntities.REMKA.get(), context -> new RemkaBlockRenderer());
    }
}
