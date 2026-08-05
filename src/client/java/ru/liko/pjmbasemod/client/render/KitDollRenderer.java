package ru.liko.pjmbasemod.client.render;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.client.GlStateBackup;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;

/**
 * Собственный render-pass куклы экрана снаряжения.
 *
 * <p>В отличие от общего inventory-хелпера этот проход сохраняет весь GL-state, очищает
 * depth только внутри активного scissor до и после сущности и восстанавливает ориентацию
 * камеры диспетчера. Поэтому сторонний слой рук/TACZ не может оставить глубину, из-за которой
 * следующие GUI-панели оказываются перед одной частью оружия и позади другой.</p>
 */
public final class KitDollRenderer {
    private static final float GUI_DEPTH = 50f;
    private static final int FULL_BRIGHT = 0xF000F0;

    private KitDollRenderer() {
    }

    public static void render(GuiGraphics graphics, LivingEntity entity,
                              float centerX, float centerY, float scale, float focusY) {
        Minecraft minecraft = Minecraft.getInstance();
        EntityRenderDispatcher dispatcher = minecraft.getEntityRenderDispatcher();
        if (dispatcher.getRenderer(entity) == null) return;

        GlStateBackup state = new GlStateBackup();
        ScissorState scissor = ScissorState.capture();
        Quaternionf previousCamera = new Quaternionf(dispatcher.cameraOrientation());
        PoseStack pose = graphics.pose();
        Throwable renderFailure = null;

        RenderSystem.backupGlState(state);
        // Сначала отправляем фон/рельс, чтобы их вершины не попали в entity-pass чужого мода.
        // backup делаем до flush: сам GUI RenderType временно меняет depth state.
        try {
            graphics.flush();
        } catch (RuntimeException | LinkageError e) {
            RenderSystem.restoreGlState(state);
            scissor.restore();
            throw e;
        }
        pose.pushPose();
        try {
            clearDepth();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);

            pose.translate(centerX, centerY, GUI_DEPTH);
            pose.scale(scale, scale, -scale);
            pose.translate(0f, focusY, 0f);
            pose.mulPose(new Quaternionf().rotateZ((float) Math.PI));

            Lighting.setupForEntityInInventory();
            dispatcher.overrideCameraOrientation(new Quaternionf().rotateY((float) Math.PI));
            dispatcher.setRenderShadow(false);
            RenderSystem.runAsFancy(() -> dispatcher.render(entity,
                    0d, 0d, 0d, 0f, 1f, pose, graphics.bufferSource(), FULL_BRIGHT));
            graphics.flush();
        } catch (RuntimeException | LinkageError e) {
            renderFailure = e;
            throw e;
        } finally {
            Throwable flushFailure = flushAfterFailure(graphics, renderFailure);
            try {
                dispatcher.setRenderShadow(true);
                dispatcher.overrideCameraOrientation(previousCamera);
                pose.popPose();
                Lighting.setupFor3DItems();

                // Чужой layer мог изменить scissor/depthMask. Сначала возвращаем
                // исходную GUI-область, затем чистим depth в ней и ещё раз возвращаем
                // depthMask в прежнее значение. Цвет куклы при этом остаётся.
                RenderSystem.restoreGlState(state);
                scissor.restore();
                try {
                    RenderSystem.depthMask(true);
                    clearDepth();
                } finally {
                    RenderSystem.restoreGlState(state);
                    scissor.restore();
                }
            } finally {
                rethrow(flushFailure);
            }
        }
    }

    /** Сбрасывает даже частично собранный batch, если чужой renderer упал. */
    private static Throwable flushAfterFailure(GuiGraphics graphics, Throwable renderFailure) {
        try {
            graphics.flush();
            return null;
        } catch (RuntimeException | LinkageError flushFailure) {
            if (renderFailure != null) {
                renderFailure.addSuppressed(flushFailure);
                return null;
            }
            return flushFailure;
        }
    }

    private static void rethrow(Throwable failure) {
        if (failure instanceof RuntimeException runtimeException) throw runtimeException;
        if (failure instanceof Error error) throw error;
    }

    private static void clearDepth() {
        RenderSystem.clearDepth(1d);
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /**
     * {@link GlStateBackup} помнит только включён ли scissor test, но не его прямоугольник.
     * Координаты сохраняем напрямую, иначе сторонний layer может сузить область финальной
     * очистки depth и снова оставить часть оружия за GUI.
     */
    private record ScissorState(boolean enabled, int x, int y, int width, int height) {
        private static ScissorState capture() {
            int[] bounds = new int[4];
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, bounds);
            return new ScissorState(GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),
                    bounds[0], bounds[1], bounds[2], bounds[3]);
        }

        private void restore() {
            if (enabled) {
                RenderSystem.enableScissor(x, y, width, height);
            } else {
                RenderSystem.disableScissor();
            }
        }
    }
}
