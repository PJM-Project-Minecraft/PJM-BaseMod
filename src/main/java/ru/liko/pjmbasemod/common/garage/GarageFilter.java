package ru.liko.pjmbasemod.common.garage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Отбор позиций гаража по строке поиска и категории.
 *
 * <p>Класс намеренно без импортов Minecraft — как {@code common/match/MatchRules}: чистая
 * логика, покрытая юнит-тестами, а экран лишь скармливает ей имя и категорию каждой строки.</p>
 */
public final class GarageFilter {

    /** Значение фильтра категории, означающее «показывать все». */
    public static final String ALL = "";

    private GarageFilter() {}

    /**
     * Проходит ли позиция фильтр.
     *
     * @param displayName имя позиции, как оно показано игроку
     * @param category    категория позиции из конфига техники (может быть пустой)
     * @param query          строка поиска; пустая — не фильтрует
     * @param categoryFilter выбранная категория или {@link #ALL}
     */
    public static boolean matches(String displayName, String category, String query, String categoryFilter) {
        if (categoryFilter != null && !categoryFilter.isBlank()
                && !normalize(category).equals(normalize(categoryFilter))) {
            return false;
        }
        if (query == null || query.isBlank()) return true;
        return normalize(displayName).contains(normalize(query));
    }

    /**
     * Уникальные непустые категории в порядке первого появления — из них экран рисует чипы.
     * Регистр берётся у первого вхождения, дубли по регистру схлопываются.
     */
    public static List<String> categories(List<String> raw) {
        List<String> result = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (String category : raw) {
            if (category == null || category.isBlank()) continue;
            String key = normalize(category);
            if (seen.contains(key)) continue;
            seen.add(key);
            result.add(category.trim());
        }
        return List.copyOf(result);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
