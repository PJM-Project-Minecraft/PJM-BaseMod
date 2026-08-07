package ru.liko.pjmbasemod.common.garage;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Поиск и фильтр по категории в экране гаража. */
class GarageFilterTest {

    @Test
    void emptyQueryAndCategoryPassEverything() {
        assertTrue(GarageFilter.matches("Т-72Б3", "tank", "", GarageFilter.ALL));
        assertTrue(GarageFilter.matches("Т-72Б3", "", "   ", GarageFilter.ALL));
        assertTrue(GarageFilter.matches("Т-72Б3", "tank", null, null));
    }

    @Test
    void queryIsCaseInsensitiveSubstring() {
        assertTrue(GarageFilter.matches("Ми-8 АМТШ", "heli", "ми-8", GarageFilter.ALL));
        assertTrue(GarageFilter.matches("Ми-8 АМТШ", "heli", "АМТШ", GarageFilter.ALL));
        assertTrue(GarageFilter.matches("BTR-82A", "apc", "btr", GarageFilter.ALL));
        assertFalse(GarageFilter.matches("Ми-8 АМТШ", "heli", "т-72", GarageFilter.ALL));
    }

    @Test
    void categoryFilterIgnoresCaseAndPadding() {
        assertTrue(GarageFilter.matches("Т-72Б3", "Tank", "", "  tank "));
        assertFalse(GarageFilter.matches("Т-72Б3", "tank", "", "heli"));
    }

    @Test
    void categoryAndQueryBothApply() {
        assertTrue(GarageFilter.matches("Т-72Б3", "tank", "72", "tank"));
        assertFalse(GarageFilter.matches("Т-72Б3", "tank", "72", "heli"));
        assertFalse(GarageFilter.matches("Т-72Б3", "tank", "ми", "tank"));
    }

    @Test
    void positionWithoutCategoryHidesUnderAnyChip() {
        assertTrue(GarageFilter.matches("Прицеп", "", "", GarageFilter.ALL));
        assertFalse(GarageFilter.matches("Прицеп", "", "", "tank"));
    }

    @Test
    void categoriesKeepFirstSpellingAndOrder() {
        List<String> chips = GarageFilter.categories(
                Arrays.asList("Tank", "heli", "tank", "", null, " TANK ", "apc"));
        assertEquals(List.of("Tank", "heli", "apc"), chips);
    }
}
