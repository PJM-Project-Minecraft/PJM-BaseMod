package ru.liko.pjmbasemod.client.gui.screen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitRoleSelectorLayoutTest {

    @Test
    void eightRolesStayInOneRowWithoutDownscalingNativeIcons() {
        KitScreen.RoleGridLayout layout = KitScreen.calculateRoleGridLayout(235, 8);

        assertEquals(8, layout.columns());
        assertEquals(1, layout.rows());
        assertEquals(25, layout.tileWidth());
        assertEquals(44, layout.tileHeight());
        assertEquals(16, layout.iconSize());
        assertTrue(layout.gridWidth() <= 235);
    }
}
