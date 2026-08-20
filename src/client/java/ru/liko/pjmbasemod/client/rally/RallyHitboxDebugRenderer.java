package ru.liko.pjmbasemod.client.rally;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3d;
import org.joml.Vector3f;
import ru.liko.pjmapi.api.hitbox.HitboxPart;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;

/** F3+B shows the exact same model-cube OBBs used by bullets and player movement. */
@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT)
public final class RallyHitboxDebugRenderer {

    private static final int[][] EDGES = {
            {0, 1}, {2, 3}, {4, 5}, {6, 7},
            {0, 2}, {1, 3}, {4, 6}, {5, 7},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}
    };

    private RallyHitboxDebugRenderer() {
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !minecraft.getEntityRenderDispatcher().shouldRenderHitBoxes()) return;

        Vec3 camera = event.getCamera().getPosition();
        AABB visible = AABB.ofSize(camera, 192.0D, 128.0D, 192.0D);
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        for (RallyEntity rally : minecraft.level.getEntitiesOfClass(RallyEntity.class, visible)) {
            for (HitboxPart part : RallyHitboxes.frame(rally).parts()) {
                boolean pallet = part.id().getPath().startsWith("ammo_pallet/");
                draw(poseStack, lines, part, pallet ? 1.0F : 0.15F, pallet ? 0.55F : 0.9F, 0.15F);
            }
        }
        poseStack.popPose();
        buffers.endBatch(RenderType.lines());
    }

    private static void draw(PoseStack poseStack, VertexConsumer lines, HitboxPart part,
                             float red, float green, float blue) {
        Vector3d half = part.box().halfExtents();
        Vector3f[] corners = new Vector3f[8];
        for (int index = 0; index < 8; index++) {
            Vector3d point = part.box().orientation().transform(new Vector3d(
                    (index & 4) == 0 ? -half.x : half.x,
                    (index & 2) == 0 ? -half.y : half.y,
                    (index & 1) == 0 ? -half.z : half.z));
            Vec3 center = part.box().center();
            corners[index] = new Vector3f((float) (center.x + point.x),
                    (float) (center.y + point.y), (float) (center.z + point.z));
        }
        for (int[] edge : EDGES) line(poseStack, lines, corners[edge[0]], corners[edge[1]], red, green, blue);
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
