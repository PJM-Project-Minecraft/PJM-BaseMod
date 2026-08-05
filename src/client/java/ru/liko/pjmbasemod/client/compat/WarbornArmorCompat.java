package ru.liko.pjmbasemod.client.compat;

import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Необязательная клиентская интеграция с характеристиками брони WarBorn Renewed.
 * PJM не зависит от WarBorn на этапе загрузки: его публичный API вызывается через reflection.
 */
public final class WarbornArmorCompat {
    private static final String MOD_NAMESPACE = "warbornrenewed";
    private static final String STATS_METHOD = "getArmorStats";
    private static final Map<Class<?>, Optional<Method>> METHODS = new ConcurrentHashMap<>();

    private WarbornArmorCompat() {
    }

    /**
     * Возвращает характеристики в порядке, заданном предметом WarBorn.
     * При старой/отсутствующей версии мода или несовместимом ответе возвращает пустую карту.
     */
    public static Map<String, Double> armorStats(ItemStack stack) {
        if (stack.isEmpty() || !MOD_NAMESPACE.equals(stack.getItemHolder().unwrapKey()
                .map(key -> key.location().getNamespace()).orElse(""))) {
            return Map.of();
        }

        Optional<Method> method = METHODS.computeIfAbsent(stack.getItem().getClass(), WarbornArmorCompat::findMethod);
        if (method.isEmpty()) {
            return Map.of();
        }

        try {
            Object raw = method.get().invoke(stack.getItem(), stack);
            if (!(raw instanceof Map<?, ?> source)) {
                return Map.of();
            }
            Map<String, Double> result = new LinkedHashMap<>();
            source.forEach((key, value) -> {
                if (key instanceof String id && value instanceof Number number) {
                    double numericValue = number.doubleValue();
                    if (Double.isFinite(numericValue)) {
                        result.put(id, numericValue);
                    }
                }
            });
            return Collections.unmodifiableMap(result);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return Map.of();
        }
    }

    private static Optional<Method> findMethod(Class<?> itemClass) {
        try {
            return Optional.of(itemClass.getMethod(STATS_METHOD, ItemStack.class));
        } catch (NoSuchMethodException ignored) {
            return Optional.empty();
        }
    }
}
