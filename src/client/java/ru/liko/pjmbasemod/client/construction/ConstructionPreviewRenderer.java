package ru.liko.pjmbasemod.client.construction;

import com.github.mcmodderanchor.simplebedrockmodel.v1.common.model.BedrockModel;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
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

/** Полупрозрачный призрак модели и контур активной строительной зоны. */
@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT)
public final class ConstructionPreviewRenderer {

    private static final int ZONE_SEGMENTS = 96;
    private static final int VALID_RED = 5;
    private static final int VALID_GREEN = 255;
    private static final int VALID_BLUE = 20;
    private static final int INVALID_RED = 255;
    private static final int INVALID_GREEN = 8;
    private static final int INVALID_BLUE = 8;
    private static final int BODY_ALPHA = 112;
    private static final int PENDING_ALPHA = 72;
    private static ResourceLocation validTexture;
    private static ResourceLocation invalidTexture;
    private static ResourceLocation validPendingTexture;
    private static ResourceLocation invalidPendingTexture;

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
        ResourceLocation hologramTexture = hologramTexture(minecraft, valid, preview.pending());
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        poseStack.pushPose();
        Vec3 origin = preview.origin();
        poseStack.translate(origin.x - camera.x, origin.y - camera.y, origin.z - camera.z);
        if (preview.kind() == PlacementKind.RALLY) {
            poseStack.translate(0.0D, RallyHitboxes.RALLY_RENDER_OFFSET_Y, 0.0D);
        }
        poseStack.mulPose(Axis.YP.rotationDegrees(-preview.yaw()));
        model.applyPose(model.getBindPose());

        RenderType translucent = RenderType.entityTranslucent(hologramTexture, false);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        try {
            // Цвет запечён в 1x1-текстуре, а не только в vertex color:
            // Sodium/Iris batching может перепаковать вершины, но не изменит цвет текселя.
            // Один translucent-проход для кубов и poly-mesh: alpha не теряется
            // в cutout-проходе SBM и применяется ко всей модели.
            model.renderToBuffer(poseStack, buffers, translucent, translucent,
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, false);
            buffers.endBatch(translucent);
        } finally {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }

        poseStack.popPose();
    }

    private static ResourceLocation hologramTexture(Minecraft minecraft, boolean valid, boolean pending) {
        if (valid) {
            if (pending) {
                if (validPendingTexture == null) {
                    validPendingTexture = registerSolidTexture(minecraft, "construction_preview_valid_pending",
                            VALID_RED, VALID_GREEN, VALID_BLUE, PENDING_ALPHA);
                }
                return validPendingTexture;
            }
            if (validTexture == null) {
                validTexture = registerSolidTexture(minecraft, "construction_preview_valid",
                        VALID_RED, VALID_GREEN, VALID_BLUE, BODY_ALPHA);
            }
            return validTexture;
        }
        if (pending) {
            if (invalidPendingTexture == null) {
                invalidPendingTexture = registerSolidTexture(minecraft, "construction_preview_invalid_pending",
                        INVALID_RED, INVALID_GREEN, INVALID_BLUE, PENDING_ALPHA);
            }
            return invalidPendingTexture;
        }
        if (invalidTexture == null) {
            invalidTexture = registerSolidTexture(minecraft, "construction_preview_invalid",
                    INVALID_RED, INVALID_GREEN, INVALID_BLUE, BODY_ALPHA);
        }
        return invalidTexture;
    }

    private static ResourceLocation registerSolidTexture(Minecraft minecraft, String name,
                                                          int red, int green, int blue, int alpha) {
        NativeImage image = new NativeImage(1, 1, false);
        image.setPixelRGBA(0, 0, alpha << 24 | blue << 16 | green << 8 | red);
        return minecraft.getTextureManager().register(name, new DynamicTexture(image));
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
