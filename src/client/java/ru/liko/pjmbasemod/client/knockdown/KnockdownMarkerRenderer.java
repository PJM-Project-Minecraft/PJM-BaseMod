package ru.liko.pjmbasemod.client.knockdown;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.network.packet.KnockdownMarkerPacket;

/** Through-wall billboard, привязанный к tracked Ragdoll с fallback на server position. */
@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT)
public final class KnockdownMarkerRenderer {
    private KnockdownMarkerRenderer() {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.options.hideGui) return;
        String dimension = minecraft.level.dimension().location().toString();
        Camera camera = event.getCamera();
        for (KnockdownMarkerPacket.Marker marker : ClientKnockdownState.markers()) {
            if (!dimension.equals(marker.dimension())) continue;
            Vec3 position = position(minecraft, marker);
            renderMarker(event.getPoseStack(), camera, position, marker, minecraft);
        }
        minecraft.renderBuffers().bufferSource().endBatch();
    }

    private static Vec3 position(Minecraft minecraft, KnockdownMarkerPacket.Marker marker) {
        Entity tracked = minecraft.level.getEntity(marker.entityId());
        return tracked != null && tracked.getUUID().equals(marker.bodyId())
                ? tracked.position().add(0.0D, tracked.getBbHeight() + 0.45D, 0.0D)
                : new Vec3(marker.x(), marker.y() + 0.45D, marker.z());
    }

    private static void renderMarker(PoseStack pose, Camera camera, Vec3 position,
                                     KnockdownMarkerPacket.Marker marker, Minecraft minecraft) {
        Vec3 cameraPos = camera.getPosition();
        double distance = minecraft.player.position().distanceTo(position);
        int seconds = Math.max(0, (marker.remainingTicks() + 19) / 20);
        String icon = marker.phase() == KnockdownMarkerPacket.Phase.REVIVING ? "◆ +" : "◇ +";
        String line = Component.translatable("marker.pjmbasemod.knockdown",
                marker.patientName(), Math.round(distance), seconds).getString();
        Font font = minecraft.font;
        pose.pushPose();
        pose.translate(position.x - cameraPos.x, position.y - cameraPos.y, position.z - cameraPos.z);
        pose.mulPose(minecraft.getEntityRenderDispatcher().cameraOrientation());
        pose.scale(-0.025F, -0.025F, 0.025F);
        var buffers = minecraft.renderBuffers().bufferSource();
        font.drawInBatch(icon, -font.width(icon) / 2.0F, -10.0F, 0xFF67E58B, false,
                pose.last().pose(), buffers, Font.DisplayMode.SEE_THROUGH, 0x66000000,
                LightTexture.FULL_BRIGHT);
        font.drawInBatch(line, -font.width(line) / 2.0F, 1.0F, 0xFFFFFFFF, false,
                pose.last().pose(), buffers, Font.DisplayMode.SEE_THROUGH, 0x88000000,
                LightTexture.FULL_BRIGHT);
        pose.popPose();
    }
}
