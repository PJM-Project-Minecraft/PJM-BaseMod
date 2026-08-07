package ru.liko.pjmbasemod.client.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Необязательная клиентская интеграция с метательной взрывчаткой WarBorn Explosives.
 * Мода нет на classpath, поэтому его геттеры вызываются рефлексией — ровно как у брони
 * ({@link WarbornArmorCompat}), и отсутствие мода просто даёт пустую карту.
 *
 * <p>Значения берутся у самого предмета, а не переписываются сюда таблицей: гранаты в
 * WarBorn Explosives регулярно перебалансируются, и второй список чисел разъехался бы с
 * игрой молча — карточка в меню показывала бы не тот радиус, который взорвётся.</p>
 */
public final class WarbornExplosivesCompat {

    private static final String MOD_NAMESPACE = "warbornexplosives";

    /** Ключ характеристики → геттер предмета. Порядок = порядок строк в карточке. */
    private static final Map<String, String> GETTERS = new LinkedHashMap<>();

    static {
        GETTERS.put("grenade_type", "getGrenadeType");        // только у дымовых
        GETTERS.put("fuse_type", "isImpact");
        GETTERS.put("fuse", "getFuseTime");
        GETTERS.put("blast_lethal", "getBlastLethalRadius");
        GETTERS.put("blast_max", "getBlastMaxRadius");
        GETTERS.put("shrapnel_count", "getShrapnelCount");
        GETTERS.put("shrapnel_damage", "getShrapnelDamage");
        GETTERS.put("shrapnel_range", "getShrapnelRange");
    }

    /** Разобранные геттеры класса предмета: рефлексия не должна идти каждый кадр. */
    private static final Map<Class<?>, Map<String, Method>> METHODS = new ConcurrentHashMap<>();

    /** Максимумы по всей взрывчатке мода — знаменатели шкал; считаются один раз. */
    private static Map<String, Double> maxima;

    private WarbornExplosivesCompat() {}

    /**
     * Высота модели гранаты в блоках — делитель масштаба предпросмотра.
     *
     * <p>ponytail: приближение по самой высокой гранате арсенала (около 9 юнитов Bedrock),
     * а не реальный габарит: модель рисует GeckoLib своим рендерером, квадов у baked-модели
     * нет и померить её нечем. Если понадобится точность — считать по геометрии
     * {@code geo/*.geo.json} и кешировать по предмету.</p>
     */
    private static final float MODEL_HEIGHT_BLOCKS = 0.62f;

    /** Поле вокруг модели: без запаса граната упирается в кромки рамки на поворотах. */
    private static final float PREVIEW_MARGIN = 0.8f;

    /** Те же слои глубины, что у предпросмотра ствола ({@code TaczClientCompat}). */
    private static final float PREVIEW_Z = 250f;
    private static final float PREVIEW_DEPTH_SPAN = 60f;

    /**
     * Рисует настоящую GeckoLib-модель вместо плоской GUI-иконки.
     *
     * <p>Иконка вместо модели — не баг рендера, а решение самого WarBorn Explosives: его
     * модели собраны загрузчиком {@code neoforge:separate_transforms}, где перспективы
     * {@code gui} и {@code fixed} подменены спрайтом {@code item/generated}, а объёмная
     * {@code builtin/entity} остаётся во всех остальных. {@link GuiGraphics#renderItem}
     * жёстко берёт {@link ItemDisplayContext#GUI} и потому всегда даёт спрайт — поэтому
     * здесь ItemRenderer зовётся напрямую с {@link ItemDisplayContext#GROUND}: контекст без
     * ручных смещений, которому достаётся базовая объёмная модель.</p>
     *
     * @return {@code true}, если предмет опознан как взрывчатка WarBorn и отрисован
     */
    public static boolean renderModel(GuiGraphics graphics, ItemStack stack,
                                      float centerX, float centerY, float width, float height,
                                      float yaw, float pitch) {
        if (stack.isEmpty() || !MOD_NAMESPACE.equals(stack.getItemHolder().unwrapKey()
                .map(key -> key.location().getNamespace()).orElse(""))) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return false;

        PoseStack pose = graphics.pose();
        pose.pushPose();
        try {
            float scale = Math.max(8f,
                    PREVIEW_MARGIN * Math.min(width, height) / MODEL_HEIGHT_BLOCKS);
            pose.translate(centerX, centerY, PREVIEW_Z);
            // Сжатие глубины до поворотов — как у ствола: модель не должна на повороте
            // наполовину тонуть под панелями экрана и наполовину всплывать над окнами.
            pose.scale(1f, 1f, Math.min(1f, PREVIEW_DEPTH_SPAN / scale));
            pose.mulPose(Axis.XP.rotationDegrees(pitch));
            pose.mulPose(Axis.YP.rotationDegrees(yaw));
            // В GUI Y растёт вниз, в item-renderer вверх — отсюда минус.
            pose.scale(scale, -scale, scale);
            // Начало координат модели — её низ, поэтому без этого сдвига граната висела бы
            // над центром рамки и крутилась бы вокруг собственной подошвы, а не середины.
            pose.translate(0f, -MODEL_HEIGHT_BLOCKS / 2f, 0f);
            minecraft.getItemRenderer().renderStatic(stack, ItemDisplayContext.GROUND,
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                    pose, graphics.bufferSource(), minecraft.level, 0);
            graphics.flush();
        } finally {
            pose.popPose();
        }
        return true;
    }

    /**
     * Характеристики гранаты в порядке {@link #GETTERS}; пустая карта — не граната WarBorn
     * Explosives либо мод не установлен. Булев {@code isImpact} едет как 1/0, строковый тип
     * дымовой шашки — как признак наличия (1.0): числа в карте хватает обоим.
     */
    public static Map<String, Double> grenadeStats(ItemStack stack) {
        if (stack.isEmpty() || !MOD_NAMESPACE.equals(stack.getItemHolder().unwrapKey()
                .map(key -> key.location().getNamespace()).orElse(""))) {
            return Map.of();
        }
        return read(stack.getItem());
    }

    private static Map<String, Double> read(Item item) {
        Map<String, Method> methods = METHODS.computeIfAbsent(item.getClass(), WarbornExplosivesCompat::findMethods);
        if (methods.isEmpty()) return Map.of();
        Map<String, Double> result = new LinkedHashMap<>();
        methods.forEach((key, method) -> {
            try {
                Object raw = method.invoke(item);
                if (raw instanceof Number number && Double.isFinite(number.doubleValue())) {
                    result.put(key, number.doubleValue());
                } else if (raw instanceof Boolean flag) {
                    result.put(key, flag ? 1d : 0d);
                } else if (raw instanceof String text && !text.isBlank()) {
                    result.put(key, 1d);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Чужой мод сменил сигнатуру — строка просто не показывается.
            }
        });
        return result;
    }

    private static Map<String, Method> findMethods(Class<?> itemClass) {
        Map<String, Method> found = new LinkedHashMap<>();
        GETTERS.forEach((key, name) -> {
            try {
                found.put(key, itemClass.getMethod(name));
            } catch (NoSuchMethodException ignored) {
                // У дымовой шашки нет осколков, у осколочной — типа дыма: это норма.
            }
        });
        return found;
    }

    /**
     * Максимум каждой характеристики по всем предметам мода. Считается по реестру, а не
     * задаётся константами: шкала «6 м из 10» обязана оставаться правдой после любой
     * перебалансировки взрывчатки.
     */
    public static double maximum(String key) {
        if (maxima == null) {
            Map<String, Double> collected = new LinkedHashMap<>();
            BuiltInRegistries.ITEM.entrySet().forEach(entry -> {
                if (!MOD_NAMESPACE.equals(entry.getKey().location().getNamespace())) return;
                read(entry.getValue()).forEach((stat, value) -> collected.merge(stat, value, Math::max));
            });
            maxima = collected;
        }
        return maxima.getOrDefault(key, 0d);
    }
}
