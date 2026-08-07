package ru.liko.pjmbasemod.common.menu;

/**
 * Цвета, нужные по обе стороны границы source set'ов: клиентскому GUI ({@code PjmGuiUtils})
 * и меню-хрому, который рисуется из миксинов в {@code src/main}. Единый источник — дублировать
 * константы через границу нельзя, разъедутся.
 */
public final class PjmPalette {

    /** Акцентный янтарный. */
    public static final int ACCENT = 0xFFFFB020;

    /** Стальной бело-серый — обычный текст пунктов меню. */
    public static final int TEXT_IDLE = 0xFFB8BDC4;

    private PjmPalette() {}
}
