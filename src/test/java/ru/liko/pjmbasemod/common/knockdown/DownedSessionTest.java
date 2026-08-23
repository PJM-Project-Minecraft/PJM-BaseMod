package ru.liko.pjmbasemod.common.knockdown;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DownedSessionTest {

    private static final UUID PATIENT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID BODY = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID ALLY = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000004");

    @Test
    void вызовМедикаСоблюдаетCooldownИНЕПродлеваетBleedout() {
        DownedSession session = DownedSession.start(PATIENT, BODY, 100L, 1900L);

        assertTrue(session.callMedic(100L, 200L));
        assertFalse(session.callMedic(299L, 200L));
        assertTrue(session.callMedic(300L, 200L));
        assertEquals(1900L, session.endTick());
        assertTrue(session.medicCalled());
    }

    @Test
    void surrenderДоступенПослеПаузыИТребуетНепрерывноеУдержание() {
        DownedSession session = DownedSession.start(PATIENT, BODY, 100L, 1900L);

        assertFalse(session.beginSurrender(399L, 400L));
        assertTrue(session.beginSurrender(400L, 400L));
        assertFalse(session.surrenderComplete(459L, 60L));
        assertTrue(session.surrenderComplete(460L, 60L));
        session.cancelSurrender();
        assertFalse(session.surrenderComplete(1000L, 60L));
    }

    @Test
    void одновременноРаботаетТолькоОдинРеанимирующий() {
        DownedSession session = DownedSession.start(PATIENT, BODY, 100L, 1900L);

        assertTrue(session.beginRevive(ALLY, 200L, 200L));
        assertTrue(session.beginRevive(ALLY, 210L, 200L));
        assertFalse(session.beginRevive(OTHER, 210L, 120L));
        assertEquals(DownedSession.Phase.REVIVING, session.phase());
        assertEquals(0.5F, session.reviveProgress(300L));
    }

    @Test
    void отменаПолностьюСбрасываетПрогрессИБлокировкаSurrenderСнимается() {
        DownedSession session = DownedSession.start(PATIENT, BODY, 100L, 1900L);
        session.beginRevive(ALLY, 200L, 200L);

        assertFalse(session.beginSurrender(400L, 400L));
        assertTrue(session.cancelRevive(ALLY));
        assertEquals(DownedSession.Phase.DOWNED, session.phase());
        assertEquals(0.0F, session.reviveProgress(1000L));
        assertTrue(session.beginSurrender(400L, 400L));
    }

    @Test
    void штрафУронаНикогдаНеПереноситТаймерДоТекущегоТика() {
        DownedSession session = DownedSession.start(PATIENT, BODY, 100L, 500L);

        session.shortenBleedOut(250L, 400L);

        assertEquals(250L, session.endTick());
    }
}
