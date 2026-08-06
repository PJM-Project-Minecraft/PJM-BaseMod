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
 * <p>Сама отрисовка сущности повторяет ванильный {@code InventoryScreen.renderEntityInInventory}
 * один в один; поверх добавлены только сохранение GL-state, scissor и ориентации камеры
 * диспетчера, чтобы сторонний слой (TACZ, GeckoLib-броня Curios) не утёк состоянием в
 * остальной GUI.</p>
 *
 * <p><b>Depth здесь не чистится — ни до сущности, ни после.</b> Раньше чистился, и это
 * ломало кукле взаимное перекрытие: снаряжение Curios рисовалось поверх тела, из-за чего
 * рюкзаки и листва гилли-костюма «просвечивали сквозь персонажа». Обе очистки к тому же
 * не нужны: глубину мира под куклой затирает полноэкранный скрим экрана (тип {@code gui}
 * пишет depth), а выпадающие окна поверх куклы поднимаются на {@code KitScreen.OVERLAY_RENDER_Z}
 * и выигрывают по глубине без всякой очистки.</p>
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
        // Цвет шейдера GUI (GuiGraphics.setColor) в GlStateBackup не входит, а на куклу он
        // действует избирательно — см. forceOpaque().
        float[] previousColor = RenderSystem.getShaderColor().clone();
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
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            forceOpaque();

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
                RenderSystem.setShaderColor(previousColor[0], previousColor[1],
                        previousColor[2], previousColor[3]);

                // Чужой layer мог изменить scissor/depthMask — возвращаем GUI-область и GL-state
                // как было. Depth при этом НЕ чистим (см. заголовок класса).
                RenderSystem.restoreGlState(state);
                scissor.restore();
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

    /**
     * Рисует куклу непрозрачной, игнорируя альфу {@code GuiGraphics.setColor}.
     *
     * <p>Иначе кукла распадается на два несогласованных слоя. Тело игрока идёт типом
     * {@code entity_translucent}: он смешивается по альфе и в шейдере отбрасывает фрагменты
     * с {@code a < 0.1}. Curios от WarBorn рисует GeckoLib типом {@code armor_cutout_no_cull}
     * с {@code NO_TRANSPARENCY} — блендинга нет, альфа на него не действует вовсе. Любое
     * затухание экрана (интро 150 мс, кроссфейд кукла↔предмет 120 мс, закрытие 180 мс) гасит
     * тело и оставляет снаряжение сплошным: рюкзаки, разгрузки и листва гилли-костюма
     * «просвечивают сквозь персонажа», потому что персонажа под ними уже почти нет, а если
     * альфа упала ниже 0.1 — тело исчезло целиком вместе со своей глубиной, и наружу вылезает
     * ещё и изнанка снаряжения.</p>
     *
     * <p>Затухание куклы поэтому отменено: она либо рисуется целиком, либо не рисуется вовсе
     * (за прозрачность отвечает вызывающий — см. {@code KitScreen.drawCenter}).</p>
     */
    private static void forceOpaque() {
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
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
