package ru.liko.pjmbasemod.client.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.compat.TaczCompat;

/**
 * Клиентская часть интеграции TACZ: локализованные имена и объёмный
 * предпросмотр ствола. Класс живёт только в client source set, потому что
 * Клиентский индекс ганпака не должен попадать в dedicated-server JAR;
 * сами типы TACZ дополнительно изолированы в {@link Holder}, чтобы класс было
 * безопасно загрузить и без опционального мода.
 */
public final class TaczClientCompat {

    /**
     * Доля меньшей стороны рамки, которую занимает модель. Поднята с 0.30: со сплющенной
     * глубиной ствол перестал пробивать слои, и его можно рисовать заметно крупнее.
     */
    private static final float PREVIEW_FILL = 0.42f;

    /**
     * Базовая глубина предпросмотра. Между панелями экрана ({@code z = 0}) и выпадающими
     * окнами ({@code KitScreen.OVERLAY_RENDER_Z = 400}) — модель целиком лежит в своём слое:
     * поверх раскладки, но под окном, из которого её и выбирают.
     */
    private static final float PREVIEW_Z = 250f;

    /**
     * Потолок множителя глубины. {@code 250 ± 60·габарит} держит даже самую длинную модель
     * внутри коридора 0…400, поэтому ни одна её часть не может уйти под панель или всплыть
     * над окном. Проекция GUI ортогональная — на видимый размер это не влияет вовсе.
     */
    private static final float PREVIEW_DEPTH_SCALE = 60f;

    private TaczClientCompat() {}

    /**
     * Имя обвеса из клиентского индекса TACZ. {@code getName()} возвращает ключ
     * локализации ганпака (например {@code tacz.attachment.scope_acog_ta31.name}),
     * а не готовую строку.
     */
    public static String attachmentName(String id) {
        String fallback = readableId(id);
        if (!TaczCompat.isLoaded()) return fallback;
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) return fallback;
        try {
            return Holder.attachmentName(location, fallback);
        } catch (RuntimeException | LinkageError e) {
            Pjmbasemod.LOGGER.debug("Киты: TACZ не смог получить имя обвеса {}", id, e);
            return fallback;
        }
    }

    private static String translate(String key, String fallback) {
        if (key == null || key.isBlank()) return fallback;
        String translated = Component.translatable(key).getString();
        return translated.equals(key) ? fallback : translated;
    }

    /**
     * Рисует настоящую Bedrock-модель TACZ вместо GUI-иконки.
     *
     * <p>{@link GuiGraphics#renderItem(ItemStack, int, int)} жёстко выбирает
     * {@link ItemDisplayContext#GUI}. Здесь мы вызываем ItemRenderer напрямую с
     * {@link ItemDisplayContext#FIXED}: TACZ применяет свою 3D-трансформацию
     * стенда, а внешний yaw/pitch вращает саму геометрию.</p>
     *
     * @return {@code true}, если стек опознан как TACZ-ствол и отрисован
     */
    public static boolean renderGun(GuiGraphics graphics, ItemStack stack,
                                    float centerX, float centerY, float width, float height,
                                    float yaw, float pitch) {
        if (stack == null || stack.isEmpty() || !TaczCompat.isGun(stack)) return false;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return false;

        PoseStack pose = graphics.pose();
        pose.pushPose();
        try {
            // У длинных TACZ-моделей габарит Bedrock-геометрии заметно больше item-куба.
            // Скиссор не ставим: при вращении ствол может естественно пересечь условную
            // область предпросмотра, а GUI-панели рисуются в своих слоях глубины (см. ниже).
            float referenceSize = Math.min(width, Math.max(height, width * 0.65f));
            float scale = Math.max(8f, referenceSize * PREVIEW_FILL);
            pose.translate(centerX, centerY, PREVIEW_Z);
            pose.mulPose(Axis.XP.rotationDegrees(pitch));
            pose.mulPose(Axis.YP.rotationDegrees(yaw));
            // В GUI Y растёт вниз, а в item-renderer вверх — отсюда минус.
            //
            // Z масштабируется ОТДЕЛЬНО и намеренно слабее XY. Общий множитель растягивал
            // глубину модели ровно так же, как её размер на экране: ствол длиной 2-3 юнита
            // при scale ≈ 97 получал глубину ±150…±290 вокруг базовых 150, то есть дальняя
            // половина уходила в отрицательный z — ПОД панели экрана (они на z = 0), —
            // а ближняя пробивала z = 400, глубину выпадающих окон. При повороте ствол
            // из-за этого наполовину тонул под меню и наполовину всплывал над ним.
            // Собственный порядок частей модели знаковый множитель сохраняет, поэтому
            // сплющенная глубина видна только как отсутствие этого артефакта.
            pose.scale(scale, -scale, Math.min(scale, PREVIEW_DEPTH_SCALE));
            // Контекст FIXED нужен для настоящей 3D-модели, но TACZ считает любой не-GUI
            // контекст мировым и выбирает LOD по сдвигу матрицы. Штатная GUI-отметка
            // принудительно оставляет полную модель ствола и обвесов в предпросмотре.
            Holder.markHighDetailGuiRender();
            minecraft.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED,
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                    pose, graphics.bufferSource(), minecraft.level, 0);
            graphics.flush();
        } finally {
            pose.popPose();
        }
        return true;
    }

    /** Даже битый ганпак без lang-ключа не возвращает игроку сырой {@code namespace:id}. */
    private static String readableId(String id) {
        if (id == null) return "";
        int colon = id.indexOf(':');
        String path = colon < 0 ? id : id.substring(colon + 1);
        StringBuilder result = new StringBuilder(path.length());
        boolean upper = true;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '_' || c == '/') {
                if (!result.isEmpty() && result.charAt(result.length() - 1) != ' ') result.append(' ');
                upper = true;
            } else {
                result.append(upper ? Character.toUpperCase(c) : c);
                upper = false;
            }
        }
        return result.toString();
    }

    /** Отдельный class-файл: JVM не резолвит TimelessAPI, пока {@link TaczCompat#isLoaded()} не пропустит вызов сюда. */
    private static final class Holder {
        static void markHighDetailGuiRender() {
            com.tacz.guns.util.RenderDistance.markGuiRenderTimestamp();
        }

        static String attachmentName(ResourceLocation location, String fallback) {
            return com.tacz.guns.api.TimelessAPI.getClientAttachmentIndex(location)
                    .map(index -> translate(index.getName(), fallback))
                    .orElse(fallback);
        }
    }
}
