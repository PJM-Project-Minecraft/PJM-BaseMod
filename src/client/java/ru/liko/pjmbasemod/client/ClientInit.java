package ru.liko.pjmbasemod.client;

import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.network.ClientPacketHandlersImpl;
import ru.liko.pjmbasemod.common.network.PjmNetworking;

@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ClientInit {

    private ClientInit() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        PjmNetworking.setClientProxy(new ClientPacketHandlersImpl());
        event.enqueueWork(() -> Pjmbasemod.LOGGER.info("PJM-BaseMod client setup complete."));
    }

    @SubscribeEvent
    public static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resourceManager ->
                ru.liko.pjmbasemod.trauma.client.overlay.ImmersiveHealthOverlay.onResourceReload());
    }

}
