package ru.liko.pjmbasemod.client.construction;

import com.github.mcmodderanchor.simplebedrockmodel.v1.client.renderer.BedrockModelRenderTypes;
import com.github.mcmodderanchor.simplebedrockmodel.v1.common.model.BedrockModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.rally.ClientRallyMenuState;
import ru.liko.pjmbasemod.client.renderer.BedrockModelCache;
import ru.liko.pjmbasemod.client.renderer.entity.RallyRenderer;
import ru.liko.pjmbasemod.client.squad.ClientSquadState;
import ru.liko.pjmbasemod.common.construction.PlacementFailure;
import ru.liko.pjmbasemod.common.construction.PlacementKind;
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;
import ru.liko.pjmbasemod.common.network.packet.ConstructionZoneSyncPacket;

/** Двухпроходный призрак модели и контур активной строительной зоны. */
@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT)
public final class ConstructionPreviewRenderer {

    private static final int ZONE_SEGMENTS = 96;
    /**
     * Непрозрачная белая текстура не вырезает из голограммы грани,
     * которые в обычной текстуре модели оставлены прозрачными.
     */
    private static final ResourceLocation HOLOGRAM_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    private ConstructionPreviewRenderer() {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        PlacementController.Preview preview = PlacementController.preview();
        Minecraft minecraft = Minecraft.getInstance();
        if (preview == null || minecraft.level == null) return;

        Vec3 camera = event.getCamera().getPosition();
        renderGhost(minecraft, event.getPoseStack(), camera, preview);
        renderZone(minecraft, event.getPoseStack(), camera, preview);
    }

    private static void renderGhost(Minecraft minecraft, PoseStack poseStack, Vec3 camera,
                                    PlacementController.Preview preview) {
        ResourceLocation modelLocation = preview.kind() == PlacementKind.RALLY
                ? RallyRenderer.MODEL : RallyRenderer.PALLET_MODEL;
        BedrockModel model = BedrockModelCache.get(modelLocation);
        if (model == null) return;

        boolean valid = preview.failure() == PlacementFailure.NONE;
        float red = valid ? 0.02F : 1.0F;
        float green = valid ? 1.0F : 0.03F;
        float blue = valid ? 0.08F : 0.03F;
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        poseStack.pushPose();
        Vec3 origin = preview.origin();
        poseStack.translate(origin.x - camera.x, origin.y - camera.y, origin.z - camera.z);
        if (preview.kind() == PlacementKind.RALLY) {
            poseStack.translate(0.0D, RallyHitboxes.RALLY_RENDER_OFFSET_Y, 0.0D);
        }
        poseStack.mulPose(Axis.YP.rotationDegrees(-preview.yaw()));
        model.applyPose(model.getBindPose());

        float alpha = preview.pending() ? 0.34F : 0.58F;
        RenderType translucent = RenderType.entityTranslucent(HOLOGRAM_TEXTURE, false);
        RenderType translucentMesh = BedrockModelRenderTypes.polyMeshCutout(HOLOGRAM_TEXTURE);
        model.renderToBuffer(poseStack, buffers, translucent, translucentMesh,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                red, green, blue, alpha, true);
        buffers.endBatch(translucent);
        buffers.endBatch(translucentMesh);

        // Пишем силуэт в outline-target. LevelRenderer сбросит буфер
        // после block entities и применит штатный экранный outline post-process.
        OutlineBufferSource outlines = minecraft.renderBuffers().outlineBufferSource();
        outlines.setColor(Math.round(red * 255.0F), Math.round(green * 255.0F),
                Math.round(blue * 255.0F), 255);
        RenderType outline = RenderType.outline(HOLOGRAM_TEXTURE);
        model.renderToBuffer(poseStack, outlines, outline,
                BedrockModelRenderTypes.polyMeshCutout(HOLOGRAM_TEXTURE),
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, true);
        minecraft.levelRenderer.requestOutlineEffect();
        poseStack.popPose();
    }

    private static void renderZone(Minecraft minecraft, PoseStack poseStack, Vec3 camera,
                                   PlacementController.Preview preview) {
        double centerX;
        double centerY;
        double centerZ;
        double radius;
        if (preview.kind() == PlacementKind.RALLY) {
            centerX = preview.surfaceCenter().x;
            centerY = preview.surfaceCenter().y + 0.06D;
            centerZ = preview.surfaceCenter().z;
            radius = ClientRallyMenuState.buildZoneRadius();
        } else {
            String dimension = minecraft.level.dimension().location().toString();
            ConstructionZoneSyncPacket.Entry zone = ClientConstructionZoneState.forSquad(
                    ClientSquadState.mySquadId(), dimension);
            if (zone == null) return;
            centerX = zone.x();
            centerY = zone.y() + 0.06D;
            centerZ = zone.z();
            radius = zone.radius();
        }

        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        float red = preview.failure() == PlacementFailure.NONE ? 0.20F : 1.0F;
        float green = preview.failure() == PlacementFailure.NONE ? 1.0F : 0.20F;
        float blue = 0.18F;
        for (int index = 0; index < ZONE_SEGMENTS; index++) {
            double a0 = Math.PI * 2.0D * index / ZONE_SEGMENTS;
            double a1 = Math.PI * 2.0D * (index + 1) / ZONE_SEGMENTS;
            double fromX = centerX + Math.cos(a0) * radius;
            double fromZ = centerZ + Math.sin(a0) * radius;
            double toX = centerX + Math.cos(a1) * radius;
            double toZ = centerZ + Math.sin(a1) * radius;
            Vector3f from = new Vector3f((float) fromX,
                    (float) terrainY(minecraft, fromX, fromZ, centerY), (float) fromZ);
            Vector3f to = new Vector3f((float) toX,
                    (float) terrainY(minecraft, toX, toZ, centerY), (float) toZ);
            line(poseStack, lines, from, to, red, green, blue);
        }
        poseStack.popPose();
        buffers.endBatch(RenderType.lines());
    }

    private static double terrainY(Minecraft minecraft, double x, double z, double fallback) {
        BlockPos pos = BlockPos.containing(x, fallback, z);
        if (!minecraft.level.hasChunkAt(pos)) return fallback;
        return minecraft.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                pos.getX(), pos.getZ()) + 0.08D;
    }

    private static void line(PoseStack poseStack, VertexConsumer lines, Vector3f from, Vector3f to,
                             float red, float green, float blue) {
        Vector3f normal = new Vector3f(to).sub(from).normalize();
        lines.addVertex(poseStack.last(), from.x, from.y, from.z).setColor(red, green, blue, 1.0F)
                .setNormal(poseStack.last(), normal.x, normal.y, normal.z);
        lines.addVertex(poseStack.last(), to.x, to.y, to.z).setColor(red, green, blue, 1.0F)
                .setNormal(poseStack.last(), normal.x, normal.y, normal.z);
    }
}
