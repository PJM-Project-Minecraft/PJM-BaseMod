package ru.liko.pjmbasemod.common.kit;

import java.util.Locale;

/** Общие правила слотов снаряжения, одинаковые для сервера и GUI. */
public final class KitGearRules {

    /** Curios-слот повязки Warborn Renewed. */
    public static final String ARMBAND_SLOT = "curio:arms";

    private KitGearRules() {}

    /**
     * Обязательный слот нельзя оставить пустым: сервер выберет первую
     * доступную запись пула, даже если старый лоадаут пуст или подменён клиентом.
     */
    public static boolean requiresSelection(String slotId) {
        return slotId != null && ARMBAND_SLOT.equals(slotId.trim().toLowerCase(Locale.ROOT));
    }
}
