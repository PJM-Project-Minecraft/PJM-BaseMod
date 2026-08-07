package ru.liko.pjmbasemod.client.gui;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import ru.liko.pjmbasemod.Pjmbasemod;

import javax.annotation.Nullable;

/**
 * Рендер сущности внутри GUI: масштаб по хитбоксу, скиссор, кеш созданной сущности и
 * защита от падений чужих рендеров. Вынесено из {@code GarageScreen}, чтобы тем же кодом
 * рисовать куклу игрока в экране снаряжения.
 */
public final class EntityPreview {

    @Nullable
    private static String cachedKey;
    @Nullable
    private static Entity cachedEntity;
    /** Мир, для которого построена {@code cachedEntity} — при реконнекте меняется, кеш протухает. */
    @Nullable
    private static Level cachedLevel;

    private EntityPreview() {}

    /**
     * Кешированное создание сущности по registry-id и NBT. {@code null} — тип неизвестен либо
     * конструктор чужого мода упал вне мира (тогда превью просто нет).
     */
    @Nullable
    public static Entity byType(String entityTypeId, @Nullable CompoundTag nbt, String cacheKey) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return null;
        }
        if (cacheKey.equals(cachedKey) && minecraft.level == cachedLevel) {
            // null здесь = превью уже не удалось построить, не пробуем каждый кадр заново.
            return cachedEntity;
        }

        cachedKey = cacheKey;
        cachedEntity = null;
        cachedLevel = minecraft.level;

        ResourceLocation typeId = ResourceLocation.tryParse(entityTypeId);
        if (typeId == null) {
            return null;
        }
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(typeId).orElse(null);
        if (type == null) {
            return null;
        }

        Entity entity;
        try {
            entity = type.create(minecraft.level);
        } catch (Throwable t) {
            // Чужие сущности (напр. SBW VehicleEntity) могут падать в конструкторе вне мира — превью просто нет.
            Pjmbasemod.LOGGER.debug("Не удалось создать превью {}: {}", typeId, t.toString());
            return null;
        }
        if (entity == null) {
            return null;
        }

        try {
            if (nbt != null && !nbt.isEmpty()) {
                CompoundTag tag = nbt.copy();
                tag.remove("UUID");
                entity.load(tag);
            }
            entity.moveTo(0.0D, 0.0D, 0.0D, 35.0F, 0.0F);
        } catch (Throwable t) {
            // Если чужая техника не смогла прочитать NBT на клиенте, показываем дефолтную модель.
            Pjmbasemod.LOGGER.debug("Не удалось подготовить превью {}: {}", typeId, t.toString());
        }
        cachedEntity = entity;
        return entity;
    }

    /**
     * Рисует сущность, вписывая её в прямоугольник.
     *
     * @param spinDegrees поворот вокруг оси Y; 0 — неподвижно (кукла), иначе крутится (техника)
     */
    public static void render(GuiGraphics graphics, Font font, Entity entity,
                              int x1, int y1, int x2, int y2, float partialTick, float spinDegrees) {
        render(graphics, font, entity, x1, y1, x2, y2, partialTick, spinDegrees, 1.0F);
    }

    /**
     * Вариант для экранов, рисующих внутри масштабированного {@code PoseStack}
     * ({@code PjmBaseScreen}).
     *
     * <p>{@code GuiGraphics.enableScissor} в NeoForge 21.1 берёт координаты как есть и не
     * применяет к ним {@code pose()}, поэтому при масштабе меньше единицы область отсечения
     * оказывается больше нарисованной рамки — и модель вылезает за её край. Здесь тот же
     * масштаб применяется к прямоугольнику вручную.</p>
     *
     * @param guiScale масштаб панели, в которой рисуется превью
     */
    public static void render(GuiGraphics graphics, Font font, Entity entity,
                              int x1, int y1, int x2, int y2, float partialTick, float spinDegrees,
                              float guiScale) {
        Minecraft minecraft = Minecraft.getInstance();
        EntityRenderDispatcher dispatcher = minecraft.getEntityRenderDispatcher();
        if (dispatcher.getRenderer(entity) == null) {
            graphics.drawCenteredString(font, "Нет рендера", (x1 + x2) / 2, (y1 + y2) / 2, 0xFFAAAAAA);
            return;
        }

        AABB box = entity.getBoundingBox();
        float entityWidth = (float) Math.max(box.getXsize(), box.getZsize());
        float entityHeight = Math.max(entity.getBbHeight(), (float) box.getYsize());
        float maxSize = Math.max(0.35F, Math.max(entityWidth, entityHeight));

        // Отдаляем модель
        float targetPixels = Math.min(x2 - x1, y2 - y1) * 0.38F;
        float scale = Mth.clamp(targetPixels / maxSize, 3.0F, 16.0F);

        float centerX = (x1 + x2) / 2.0F;
        // Фиксированный центр по вертикали — не зависит от размера хитбокса
        float centerY = (y1 + y2) / 2.0F;

        graphics.enableScissor(Math.round(x1 * guiScale), Math.round(y1 * guiScale),
                Math.round(x2 * guiScale), Math.round(y2 * guiScale));
        graphics.pose().pushPose();
        boolean rendered = false;
        try {
            graphics.pose().translate(centerX, centerY, 90.0F);
            graphics.pose().scale(scale, scale, -scale);

            // Переворачиваем модель (стандартный флип для GUI-рендера)
            graphics.pose().mulPose(Axis.ZP.rotationDegrees(180.0F));

            // Вид сверху: после ZP-флипа ось Y инвертирована, поэтому отрицательный угол = вид сверху
            graphics.pose().mulPose(Axis.XP.rotationDegrees(-25.0F));

            // Вращение модели вокруг оси Y
            graphics.pose().mulPose(Axis.YP.rotationDegrees(spinDegrees));

            Lighting.setupForEntityInInventory();
            dispatcher.setRenderShadow(false);
            RenderSystem.runAsFancy(() -> dispatcher.render(entity, 0.0D, 0.0D, 0.0D,
                    0.0F, partialTick, graphics.pose(), graphics.bufferSource(), 15728880));
            graphics.flush();
            rendered = true;
        } catch (RuntimeException ignored) {
            // Не даём проблемному рендеру техники уронить весь экран гаража.
        } finally {
            dispatcher.setRenderShadow(true);
            graphics.pose().popPose();
            graphics.disableScissor();
            Lighting.setupFor3DItems();
        }

        if (!rendered) {
            graphics.drawCenteredString(font, "Нет превью", (x1 + x2) / 2, (y1 + y2) / 2, 0xFFAAAAAA);
        }
    }
}
