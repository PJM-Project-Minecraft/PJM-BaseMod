package ru.liko.pjmbasemod.common.kit;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Чистый план подмены ванильной брони на кукле экрана кита. */
public final class KitPreviewEquipment {

    private KitPreviewEquipment() {}

    /**
     * Строит подмену брони для куклы. При просмотре другого класса контролируются все
     * бронеслоты: отсутствующий выбор означает явное снятие старой брони. Для назначенного
     * класса трогаются только перечисленные в снимке слоты, чтобы сохранить его фиксированную
     * броню, которая в выбираемый {@code gear} не входит.
     */
    public static <T> Map<String, T> armor(boolean changingClass, List<String> allArmorSlots,
                                           Map<String, T> selected, T emptyValue) {
        Map<String, T> result = new LinkedHashMap<>();
        T empty = Objects.requireNonNull(emptyValue, "emptyValue");
        Map<String, T> chosen = selected == null ? Map.of() : selected;
        List<String> slots = changingClass
                ? (allArmorSlots == null ? List.of() : allArmorSlots)
                : List.copyOf(chosen.keySet());
        slots.forEach(slot -> result.put(slot, empty));
        chosen.forEach((slot, value) -> {
            if (slots.contains(slot) && value != null) result.put(slot, value);
        });
        return Map.copyOf(result);
    }
}
