package ru.liko.pjmbasemod.trauma.client.overlay;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import ru.liko.pjmbasemod.common.hud.ImmersiveHealthEffectMath;
import ru.liko.pjmbasemod.trauma.Trauma;
import ru.liko.pjmbasemod.trauma.common.sound.ModSounds;

@EventBusSubscriber(modid = Trauma.MODID, value = Dist.CLIENT)
public class ModOverlays {

    public static long lastHeartbeatTime = 0;
    public static int heartbeatDelay = 40;
    public static boolean heartbeatPhase = false;
    private static int nextHeartbeatTick = -1;
    private static int trackedPlayerId = Integer.MIN_VALUE;

    @SubscribeEvent
    public static void onClientPlayerTick(PlayerTickEvent.Post event) {
        if (!event.getEntity().level().isClientSide()) {
            return;
        }
        Player player = event.getEntity();
        if (player != Minecraft.getInstance().player) {
            return;
        }

        float hp = player.getHealth();
        float maxHp = player.getMaxHealth();
        float healthRatio = maxHp > 0f ? hp / maxHp : 1f;

        if (player.getId() != trackedPlayerId) {
            trackedPlayerId = player.getId();
            nextHeartbeatTick = -1;
            lastHeartbeatTime = 0L;
        }

        if (healthRatio <= 0.30f && hp > 0f) {
            heartbeatDelay = ImmersiveHealthEffectMath.heartbeatDelayTicks(healthRatio);
            if (nextHeartbeatTick <= player.tickCount) {
                lastHeartbeatTime = System.currentTimeMillis();
                heartbeatPhase = !heartbeatPhase;
                net.minecraft.sounds.SoundEvent sound = heartbeatPhase ? ModSounds.HEARTBEAT_IN.get()
                        : ModSounds.HEARTBEAT_OUT.get();
                player.level().playLocalSound(player.getX(), player.getY(), player.getZ(),
                        sound, net.minecraft.sounds.SoundSource.PLAYERS,
                        0.78F, 0.96F, false);
                nextHeartbeatTick = player.tickCount + heartbeatDelay;
            }
        } else {
            nextHeartbeatTick = -1;
            lastHeartbeatTime = 0L;
        }
    }
}
