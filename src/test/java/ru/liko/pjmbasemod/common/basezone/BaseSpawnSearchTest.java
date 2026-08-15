package ru.liko.pjmbasemod.common.basezone;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BaseSpawnSearchTest {

    @Test
    void ищетОтЦентраКБезопаснойКолоннеВнутриБазы() {
        List<BaseSpawnSearch.Column> columns = BaseSpawnSearch.columns(10, 14, 20, 24);

        assertEquals(new BaseSpawnSearch.Column(12, 22), columns.getFirst());
        assertEquals(25, columns.size());
        assertEquals(25, columns.stream().distinct().count());
    }

    @Test
    void корректноРаботаетСЗонойИзОдногоБлока() {
        assertEquals(List.of(new BaseSpawnSearch.Column(-3, 7)),
                BaseSpawnSearch.columns(-3, -3, 7, 7));
    }

    @Test
    void пропускаетОпасныйЦентрИВыбираетБлижайшуюБезопаснуюКолонну() {
        List<BaseSpawnSearch.Column> columns = BaseSpawnSearch.columns(10, 14, 20, 24);

        assertEquals(new BaseSpawnSearch.Column(11, 21),
                BaseSpawnSearch.firstSafe(columns,
                        column -> !column.equals(new BaseSpawnSearch.Column(12, 22))).orElseThrow());
    }
}
