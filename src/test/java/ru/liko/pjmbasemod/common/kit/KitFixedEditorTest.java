package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitFixedEditorTest {

    @Test
    void addUsesHeldItemAndSelectsNewRow() {
        KitFixedEditor.Result result = KitFixedEditor.apply(List.of(),
                KitFixedEditor.Operation.ADD, "", "", "", 0, "",
                new KitFixedItem("pjmbasemod:drone", 3));

        assertTrue(result.changed());
        assertEquals(List.of(new KitFixedItem("pjmbasemod:drone", 3)), result.items());
        assertEquals("fixed:0", result.selectedId());
    }

    @Test
    void movingSelectedRowKeepsSameItemSelected() {
        List<KitFixedItem> items = List.of(
                new KitFixedItem("minecraft:bread", 2),
                new KitFixedItem("pjmbasemod:jammer", 1),
                new KitFixedItem("minecraft:compass", 1));

        KitFixedEditor.Result result = KitFixedEditor.apply(items,
                KitFixedEditor.Operation.MOVE, "fixed:1", "", "", 1,
                "fixed:1", null);

        assertEquals("pjmbasemod:jammer", result.items().get(2).itemId());
        assertEquals("fixed:2", result.selectedId());
    }

    @Test
    void removingEarlierRowShiftsSelectionWithItsItem() {
        List<KitFixedItem> items = List.of(
                new KitFixedItem("minecraft:bread", 2),
                new KitFixedItem("pjmbasemod:jammer", 1),
                new KitFixedItem("minecraft:compass", 1));

        KitFixedEditor.Result result = KitFixedEditor.apply(items,
                KitFixedEditor.Operation.REMOVE, "fixed:0", "", "", 0,
                "fixed:2", null);

        assertEquals(2, result.items().size());
        assertEquals("minecraft:compass", result.items().get(1).itemId());
        assertEquals("fixed:1", result.selectedId());
    }

    @Test
    void editsItemAndClampsCountThroughFixedItemRules() {
        List<KitFixedItem> items = List.of(new KitFixedItem("minecraft:bread", 2));

        KitFixedEditor.Result renamed = KitFixedEditor.apply(items,
                KitFixedEditor.Operation.SET_FIELD, "fixed:0", "itemId", " PJMBASEMOD:UAV ",
                0, "fixed:0", null);
        KitFixedEditor.Result counted = KitFixedEditor.apply(renamed.items(),
                KitFixedEditor.Operation.SET_FIELD, "fixed:0", "count", "99", 0,
                renamed.selectedId(), null);

        assertEquals("pjmbasemod:uav", counted.items().getFirst().itemId());
        assertEquals(64, counted.items().getFirst().count());
    }

    @Test
    void addWithoutHeldItemDoesNotMutateList() {
        KitFixedEditor.Result result = KitFixedEditor.apply(
                List.of(new KitFixedItem("minecraft:bread", 1)),
                KitFixedEditor.Operation.ADD, "", "", "", 0, "fixed:0", null);

        assertFalse(result.changed());
        assertEquals("fixed:0", result.selectedId());
    }
}
