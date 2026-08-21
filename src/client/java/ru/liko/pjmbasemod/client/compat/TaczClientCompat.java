package ru.liko.pjmbasemod.client.compat;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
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
import org.joml.Matrix4fStack;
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
     * Высота Bedrock-модели в юнитах — общая для всех стволов: у винтовки её набирают прицел
     * и магазин, у пистолета — рукоять, и разница между ними невелика. Ограничивает масштаб
     * только у коротких стволов, где ширина рамки перестаёт быть узким местом.
     */
    private static final float PREVIEW_MODEL_HEIGHT = 1.4f;

    /**
     * Поле вокруг модели. Габариты выше — приближение, и без запаса пистолет упирался бы
     * в верхнюю и нижнюю кромки рамки, а винтовка — в боковые.
     */
    private static final float PREVIEW_MARGIN = 0.92f;

    /**
     * Длина модели в юнитах по типу ствола из индекса ганпака — делитель масштаба.
     * Прежняя «доля меньшей стороны рамки» размера модели не знала вовсе: винтовка выходила
     * примерно на 550 px при центральной области в 434 и торчала на карточки брони слева и на
     * список обвесов справа, а после перехода на фиксированные 4.5 юнита пистолет получал
     * масштаб винтовки и выглядел крошечным.
     *
     * <p>ponytail: приближение по типу, а не по реальному габариту — TACZ рисует стволы своим
     * {@code IGunItemRenderer}, у baked-модели квадов нет и померить её нечем. Сторонний
     * ганпак со своим типом получит значение винтовки. Если понадобится точность — считать
     * габарит по геометрии Bedrock-модели ганпака и кешировать по {@code gunId}.</p>
     */
    private static float previewModelLength(ItemStack stack) {
        String type = TaczCompat.gunType(stack);
        if (type == null) return 4.5f;
        return switch (type) {
            case "pistol" -> 1.9f;
            case "smg" -> 3.0f;
            case "sniper", "rpg" -> 5.2f;
            default -> 4.5f;
        };
    }

    /**
     * Базовая глубина предпросмотра. Между панелями экрана ({@code z = 0}) и выпадающими
     * окнами ({@code KitScreen.OVERLAY_RENDER_Z = 400}) — модель целиком лежит в своём слое:
     * поверх раскладки, но под окном, из которого её и выбирают.
     */
    private static final float PREVIEW_Z = 250f;

    /**
     * Эффективный множитель глубины в пикселях на юнит модели. {@code 250 ± 60·габарит}
     * держит даже самую длинную модель внутри коридора 0…400 между панелями экрана и
     * выпадающими окнами. Применяется в экранных координатах, поэтому на видимый размер
     * и форму не влияет — только на порядок по глубине.
     */
    private static final float PREVIEW_DEPTH_SPAN = 60f;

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

        // TaCZ's renderer emits a few independent render passes (gun body, magazine and
        // attachments).  GuiGraphics owns a GUI batch, while those passes are consumed by
        // Minecraft's item buffer. Rendering through graphics.pose()/bufferSource mixed the
        // two coordinate systems: only the last attachment pass was visible in the kit menu.
        // Mirror TaCZ's own GunsmithTableScreen viewport instead.
        graphics.flush();
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            // Скиссор ставит вызывающий: здесь мы не знаем раскладки экрана, а при повороте
            // ствол всё равно может выйти за рамку.
            float scale = previewScale(stack, width, height);
            modelView.translate(centerX, centerY, PREVIEW_Z);

            // Сжатие глубины стоит ЗДЕСЬ, до поворотов, и потому применяется к вершине ПОСЛЕ
            // них: PoseStack копит матрицу слева направо (M = T·D·R·S), а к вершине она
            // применяется справа налево. То есть модель сначала масштабируется равномерно,
            // затем поворачивается, и только потом её глубина ужимается — уже в экранной
            // системе координат. Проекция GUI ортогональная, поэтому такое сжатие по Z
            // невидимо: X и Y на экране не меняются вовсе, меняется только порядок по глубине.
            //
            // Зачем: без него общий множитель растягивал глубину так же, как размер на экране.
            // Ствол длиной 2-3 юнита при scale ≈ 136 получал глубину ±200…±400 вокруг базовой,
            // дальняя половина уходила в отрицательный z — ПОД панели экрана (они на z = 0), —
            // а ближняя пробивала z = 400, глубину выпадающих окон. При повороте ствол из-за
            // этого наполовину тонул под меню и наполовину всплывал над ним.
            //
            // Тот же множитель в scale() ниже сплющивал бы модель в её собственных координатах,
            // и поворот выносил бы это сжатие на экран — модель выглядела бы приплюснутой.
            modelView.scale(1f, 1f, Math.min(1f, PREVIEW_DEPTH_SPAN / scale));

            modelView.mul(Axis.XP.rotationDegrees(pitch).get(new org.joml.Matrix4f()));
            modelView.mul(Axis.YP.rotationDegrees(yaw).get(new org.joml.Matrix4f()));
            // В GUI Y растёт вниз, а в item-renderer вверх — отсюда минус. Множитель
            // равномерный: форму модели искажать нельзя, глубину уже ужало D выше.
            modelView.scale(scale, -scale, scale);
            RenderSystem.applyModelViewMatrix();
            // Контекст FIXED нужен для настоящей 3D-модели, но TACZ считает любой не-GUI
            // контекст мировым и выбирает LOD по сдвигу матрицы. Штатная GUI-отметка
            // принудительно оставляет полную модель ствола и обвесов в предпросмотре.
            PoseStack itemPose = new PoseStack();
            Lighting.setupForFlatItems();
            Holder.markHighDetailGuiRender();
            minecraft.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED,
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                    itemPose, minecraft.renderBuffers().bufferSource(), minecraft.level, 0);
            minecraft.renderBuffers().bufferSource().endBatch();
        } finally {
            Lighting.setupFor3DItems();
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
        return true;
    }

    /**
     * Масштаб модели: она должна влезть в рамку целиком — по длине в ширину, по высоте
     * в высоту. У длинных стволов узкое место ширина, у пистолета — высота, поэтому
     * берётся меньший из двух.
     */
    private static float previewScale(ItemStack stack, float width, float height) {
        return Math.max(8f, PREVIEW_MARGIN * Math.min(width / previewModelLength(stack),
                height / PREVIEW_MODEL_HEIGHT));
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
