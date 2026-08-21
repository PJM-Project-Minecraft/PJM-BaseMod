package ru.liko.pjmbasemod;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConfigSquadCohesionTest {

    @Test
    void сплочённостьОтрядаПоУмолчаниюДаётПолуторныйБонусВРадиусеШестнадцатиБлоков() {
        Config.SquadCfg squad = new Config.SquadCfg();

        assertEquals(16.0, squad.cohesionRadius);
        assertEquals(1.5, squad.cohesionRewardMultiplier);
    }

    @Test
    void параметрыСплочённостиЗажимаютсяВДопустимыйДиапазон() {
        Config.SquadCfg squad = new Config.SquadCfg();
        squad.cohesionRadius = -10.0;
        squad.cohesionRewardMultiplier = 0.5;

        squad.normalizeCohesion();

        assertEquals(0.0, squad.cohesionRadius);
        assertEquals(1.0, squad.cohesionRewardMultiplier);
    }
}
