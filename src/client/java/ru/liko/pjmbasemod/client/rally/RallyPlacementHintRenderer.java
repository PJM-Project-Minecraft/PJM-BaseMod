package ru.liko.pjmbasemod.client.rally;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.network.packet.RallyPlacementHintPacket;

/** Клиентская светящаяся отметка подходящего места для точки сбора. */
@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT)
public final class RallyPlacementHintRenderer {

    private static final int SEGMENTS = 64;
    /** Полупрозрачные POSITION_COLOR-квады дают настоящий градиент альфы внутри полосы. */
    private static final RenderType GLOW_RING = RenderType.create("pjmbasemod_rally_hint_glow",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 256, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false));
    private static Hint activeHint;

    private RallyPlacementHintRenderer() {}

    public static void show(RallyPlacementHintPacket packet) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        activeHint = new Hint(new Vec3(packet.x(), packet.y(), packet.z()), packet.radius(),
                minecraft.level.getGameTime() + Math.max(1, packet.durationTicks()));
    }

    public static void reset() {
        activeHint = null;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || activeHint == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.level.getGameTime() >= activeHint.expiresAtTick()) {
            activeHint = null;
            return;
        }

        Vec3 camera = event.getCamera().getPosition();
        Vec3 position = activeHint.position();
        double centerX = position.x;
        double centerY = position.y + 0.035D;
        double centerZ = position.z;
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(centerX - camera.x, centerY - camera.y, centerZ - camera.z);

        VertexConsumer vertices = minecraft.renderBuffers().bufferSource().getBuffer(GLOW_RING);
        Matrix4f matrix = poseStack.last().pose();
        drawGlow(vertices, matrix, activeHint.radius());
        minecraft.renderBuffers().bufferSource().endBatch(GLOW_RING);
        poseStack.popPose();
    }

    /** Одна полоса из полупрозрачных квадов: от яркого внешнего края к прозрачному внутреннему. */
    private static void drawGlow(VertexConsumer vertices, Matrix4f matrix, float outerRadius) {
        float innerRadius = Math.max(0.04F, outerRadius * 0.52F);
        for (int index = 0; index < SEGMENTS; index++) {
            double start = Math.PI * 2.0D * index / SEGMENTS;
            double end = Math.PI * 2.0D * (index + 1) / SEGMENTS;
            float outerX1 = (float) (Math.cos(start) * outerRadius);
            float outerZ1 = (float) (Math.sin(start) * outerRadius);
            float outerX2 = (float) (Math.cos(end) * outerRadius);
            float outerZ2 = (float) (Math.sin(end) * outerRadius);
            float innerX1 = (float) (Math.cos(start) * innerRadius);
            float innerZ1 = (float) (Math.sin(start) * innerRadius);
            float innerX2 = (float) (Math.cos(end) * innerRadius);
            float innerZ2 = (float) (Math.sin(end) * innerRadius);
            vertices.addVertex(matrix, outerX1, 0.0F, outerZ1).setColor(0.00F, 0.92F, 1.00F, 0.96F);
            vertices.addVertex(matrix, innerX1, 0.0F, innerZ1).setColor(0.10F, 0.98F, 1.00F, 0.00F);
            vertices.addVertex(matrix, innerX2, 0.0F, innerZ2).setColor(0.10F, 0.98F, 1.00F, 0.00F);
            vertices.addVertex(matrix, outerX2, 0.0F, outerZ2).setColor(0.00F, 0.92F, 1.00F, 0.96F);
        }
    }

    private record Hint(Vec3 position, float radius, long expiresAtTick) {}
}
