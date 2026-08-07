package ru.liko.pjmbasemod.common.menu;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Арифметика слайд-шоу и ротации подсказок — чистая, без Minecraft на classpath. */
class MenuTimingTest {

    @Test
    void indexWalksTheCycleAndWraps() {
        assertEquals(0, MenuTiming.indexAt(0L, 10_000L, 7));
        assertEquals(0, MenuTiming.indexAt(9_999L, 10_000L, 7));
        assertEquals(1, MenuTiming.indexAt(10_000L, 10_000L, 7));
        assertEquals(6, MenuTiming.indexAt(69_000L, 10_000L, 7));
        assertEquals(0, MenuTiming.indexAt(70_000L, 10_000L, 7), "после последнего кадра цикл замыкается");
    }

    @Test
    void indexSurvivesDegenerateInput() {
        assertEquals(0, MenuTiming.indexAt(12_345L, 10_000L, 0), "пустой список не должен делить на ноль");
        assertEquals(0, MenuTiming.indexAt(12_345L, 10_000L, 1));
        assertEquals(0, MenuTiming.indexAt(12_345L, 0L, 7), "нулевой период не должен делить на ноль");
        assertEquals(0, MenuTiming.indexAt(-5L, 10_000L, 7));
    }

    @Test
    void fadeIsZeroUntilTheTailOfThePeriod() {
        assertEquals(0f, MenuTiming.fadeAt(0L, 10_000L, 2_000L));
        assertEquals(0f, MenuTiming.fadeAt(7_999L, 10_000L, 2_000L));
        assertEquals(0f, MenuTiming.fadeAt(8_000L, 10_000L, 2_000L), "фейд начинается ровно с нуля");
    }

    @Test
    void fadeRisesToOneAtTheEndOfThePeriod() {
        assertEquals(0.5f, MenuTiming.fadeAt(9_000L, 10_000L, 2_000L), 0.001f);
        assertEquals(1f, MenuTiming.fadeAt(19_999L, 10_000L, 2_000L), 0.001f);
        assertEquals(0.5f, MenuTiming.fadeAt(19_000L, 10_000L, 2_000L), 0.001f, "фейд повторяется каждый период");
    }

    @Test
    void fadeSurvivesDegenerateInput() {
        assertEquals(0f, MenuTiming.fadeAt(5_000L, 10_000L, 0L), "нулевой фейд — мгновенная смена");
        assertEquals(0f, MenuTiming.fadeAt(5_000L, 0L, 2_000L));
        assertEquals(0f, MenuTiming.fadeAt(-5L, 10_000L, 2_000L));
        assertEquals(1f, MenuTiming.fadeAt(9_999L, 10_000L, 50_000L), 0.001f, "фейд длиннее периода обрезается");
    }

    @Test
    void smoothKeepsEndsAndSoftensTheMiddle() {
        assertEquals(0f, MenuTiming.smooth(0f), 0.0001f, "начало перехода не смещается");
        assertEquals(1f, MenuTiming.smooth(1f), 0.0001f, "конец перехода не смещается");
        assertEquals(0.5f, MenuTiming.smooth(0.5f), 0.0001f, "середина остаётся серединой");
        assertEquals(0.104f, MenuTiming.smooth(0.2f), 0.001f, "у начала кривая идёт положе прямой");
        assertEquals(0.896f, MenuTiming.smooth(0.8f), 0.001f, "у конца — тоже");
    }

    @Test
    void smoothClampsOutsideRange() {
        assertEquals(0f, MenuTiming.smooth(-1f));
        assertEquals(1f, MenuTiming.smooth(2f));
    }
}
