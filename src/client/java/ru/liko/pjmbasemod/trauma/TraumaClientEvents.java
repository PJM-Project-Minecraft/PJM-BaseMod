package ru.liko.pjmbasemod.trauma;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import ru.liko.pjmbasemod.trauma.bloodybits.client.render.BloodSprayRenderer;
import ru.liko.pjmbasemod.trauma.bloodybits.registry.ModEntityTypes;
import ru.liko.pjmbasemod.trauma.client.overlay.ImmersiveHealthOverlay;
import ru.liko.pjmbasemod.trauma.client.overlay.TraumaHealthHud;

/** Client registrations for the Trauma subsystem embedded in PJM-BaseMod. */
@EventBusSubscriber(modid = Trauma.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class TraumaClientEvents {
    private TraumaClientEvents() {
    }

    @SubscribeEvent
    public static void registerGuiLayers(RegisterGuiLayersEvent event) {
        TraumaHealthHud.register(event);
        ImmersiveHealthOverlay.register(event);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntityTypes.BLOOD_SPRAY.get(), BloodSprayRenderer::new);
    }
}
