package ru.liko.pjmbasemod.common.knockdown;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.DamageDecision.APPLY_DAMAGE;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.DamageDecision.IGNORE;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.DamageDecision.INSTANT_DEATH;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.DamageDecision.KNOCKDOWN;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.LethalCause.COMMAND_KILL;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.LethalCause.EXPLOSION;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.LethalCause.ORDINARY;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.LethalCause.VEHICLE_DESTRUCTION;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.LethalCause.VOID;

class KnockdownRulesTest {

    @Test
    void обычныйЛетальныйУронПереводитИгрокаВНокдаун() {
        assertEquals(KNOCKDOWN, KnockdownRules.decideDamage(context(20.0F, 20.0F, ORDINARY)));
    }

    @Test
    void нелетальныйУронОстаётсяОбычнымУроном() {
        assertEquals(APPLY_DAMAGE, KnockdownRules.decideDamage(context(20.0F, 19.99F, ORDINARY)));
    }

    @Test
    void неподдерживаемыйРежимИНедоступныйИгрокИгнорируются() {
        var disabled = new KnockdownRules.DamageContext(false, true, false, false,
                20.0F, 20.0F, ORDINARY, Double.POSITIVE_INFINITY, 3.0D, 12.0F);
        var creative = new KnockdownRules.DamageContext(true, true, true, false,
                20.0F, 20.0F, ORDINARY, Double.POSITIVE_INFINITY, 3.0D, 12.0F);
        var wrongPhase = new KnockdownRules.DamageContext(true, false, false, false,
                20.0F, 20.0F, ORDINARY, Double.POSITIVE_INFINITY, 3.0D, 12.0F);

        assertEquals(IGNORE, KnockdownRules.decideDamage(disabled));
        assertEquals(IGNORE, KnockdownRules.decideDamage(creative));
        assertEquals(IGNORE, KnockdownRules.decideDamage(wrongPhase));
    }

    @Test
    void абсолютныеПричиныВсегдаДаютОкончательнуюСмерть() {
        assertEquals(INSTANT_DEATH, KnockdownRules.decideDamage(context(20.0F, 20.0F, VOID)));
        assertEquals(INSTANT_DEATH, KnockdownRules.decideDamage(context(20.0F, 20.0F, COMMAND_KILL)));
        assertEquals(INSTANT_DEATH,
                KnockdownRules.decideDamage(context(20.0F, 20.0F, VEHICLE_DESTRUCTION)));
    }

    @Test
    void взрывСмертеленТолькоВнутриТочногоРадиуса() {
        var close = new KnockdownRules.DamageContext(true, true, false, false,
                20.0F, 20.0F, EXPLOSION, 3.0D, 3.0D, 12.0F);
        var far = new KnockdownRules.DamageContext(true, true, false, false,
                20.0F, 20.0F, EXPLOSION, 3.01D, 3.0D, 12.0F);

        assertEquals(INSTANT_DEATH, KnockdownRules.decideDamage(close));
        assertEquals(KNOCKDOWN, KnockdownRules.decideDamage(far));
    }

    @Test
    void overkillИспользуетВключительнуюГраницу() {
        assertEquals(INSTANT_DEATH, KnockdownRules.decideDamage(context(20.0F, 32.0F, ORDINARY)));
        assertEquals(KNOCKDOWN, KnockdownRules.decideDamage(context(20.0F, 31.99F, ORDINARY)));
    }

    @Test
    void штрафПовторногоУронаПропорционаленИОграничен() {
        assertEquals(100L, KnockdownRules.damagePenaltyTicks(5.0F, 1.0D, 20));
        assertEquals(400L, KnockdownRules.damagePenaltyTicks(100.0F, 1.0D, 20));
        assertEquals(0L, KnockdownRules.damagePenaltyTicks(-1.0F, 1.0D, 20));
    }

    @Test
    void первыйEnvironmentalУронРазрешёнАПовторныйОграниченНаСекунду() {
        assertEquals(true, KnockdownRules.acceptRateLimitedEvent(100L, null, 20L));
        assertEquals(false, KnockdownRules.acceptRateLimitedEvent(119L, 100L, 20L));
        assertEquals(true, KnockdownRules.acceptRateLimitedEvent(120L, 100L, 20L));
    }

    @Test
    void debugНокдаунРаботаетВCreativeНоНеДляМёртвогоSpectatorИУжеРаненого() {
        assertEquals(true, KnockdownRules.canStartDebugKnockdown(true, false, false));
        assertEquals(false, KnockdownRules.canStartDebugKnockdown(false, false, false));
        assertEquals(false, KnockdownRules.canStartDebugKnockdown(true, true, false));
        assertEquals(false, KnockdownRules.canStartDebugKnockdown(true, false, true));
    }

    @Test
    void действиеПоднятияИсчезаетКогдаРегдоллСтановитсяОбычнымТрупом() {
        assertTrue(KnockdownRules.shouldOfferReviveAction(true));
        assertFalse(KnockdownRules.shouldOfferReviveAction(false));
    }

    private static KnockdownRules.DamageContext context(float health, float damage,
                                                          KnockdownRules.LethalCause cause) {
        return new KnockdownRules.DamageContext(true, true, false, false,
                health, damage, cause, Double.POSITIVE_INFINITY, 3.0D, 12.0F);
    }
}
