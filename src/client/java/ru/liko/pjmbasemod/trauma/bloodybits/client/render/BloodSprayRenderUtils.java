package ru.liko.pjmbasemod.trauma.bloodybits.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

final class BloodSprayRenderUtils {
    private BloodSprayRenderUtils() {
    }

    static void vertex(Matrix4f matrix, Matrix3f normal, VertexConsumer consumer, float x, float y, float z,
                       float u, float v, int normalX, int normalZ, int normalY, int packedLight,
                       int red, int green, int blue, int alpha) {
        consumer.addVertex(matrix, x, y, z)
                .setColor(red, green, blue, alpha)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(packedLight)
                .setNormal(normalX, normalY, normalZ);
    }
}
