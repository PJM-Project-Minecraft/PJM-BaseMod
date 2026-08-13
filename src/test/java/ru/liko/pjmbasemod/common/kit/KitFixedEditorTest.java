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
        assertEquals("pjmbasemod:drone", result.items().getFirst().itemId());
        assertEquals(3, result.items().getFirst().count());
        assertFalse(result.items().getFirst().id().isBlank());
        assertEquals(result.items().getFirst().id(), result.selectedId());
    }

    /** Ровно тот баг, из-за которого рация выдавалась пустой заготовкой: NBT терялось. */
    @Test
    void captureKeepsNbtOfHeldItem() {
        List<KitFixedItem> items = List.of(new KitFixedItem("radio", "warbornrenewed:radio", 1));

        KitFixedEditor.Result result = KitFixedEditor.apply(items,
                KitFixedEditor.Operation.CAPTURE, "radio", "", "", 0, "radio",
                new KitFixedItem("", "warbornrenewed:radio", 1, "{\"minecraft:custom_data\":{ch:5}}"));

        assertTrue(result.changed());
        assertEquals("{\"minecraft:custom_data\":{ch:5}}", result.items().getFirst().nbt());
    }

    /** Смена предмета обнуляет NBT: оно описывало прежний предмет. */
    @Test
    void changingItemIdDropsNbtButCountKeepsIt() {
        List<KitFixedItem> items = List.of(
                new KitFixedItem("radio", "warbornrenewed:radio", 1, "{ch:5}"));

        assertEquals("", KitFixedEditor.apply(items, KitFixedEditor.Operation.SET_FIELD, "radio",
                "itemId", "minecraft:bread", 0, "radio", null).items().getFirst().nbt());
        assertEquals("{ch:5}", KitFixedEditor.apply(items, KitFixedEditor.Operation.SET_FIELD, "radio",
                "count", "4", 0, "radio", null).items().getFirst().nbt());
    }

    @Test
    void movingSelectedRowKeepsSameItemSelected() {
        List<KitFixedItem> items = List.of(
                new KitFixedItem("bread", "minecraft:bread", 2),
                new KitFixedItem("jammer", "pjmbasemod:jammer", 1),
                new KitFixedItem("compass", "minecraft:compass", 1));

        KitFixedEditor.Result result = KitFixedEditor.apply(items,
                KitFixedEditor.Operation.MOVE, "jammer", "", "", 1,
                "jammer", null);

        assertEquals("pjmbasemod:jammer", result.items().get(2).itemId());
        assertEquals("jammer", result.selectedId());
    }

    @Test
    void removingEarlierRowShiftsSelectionWithItsItem() {
        List<KitFixedItem> items = List.of(
                new KitFixedItem("bread", "minecraft:bread", 2),
                new KitFixedItem("jammer", "pjmbasemod:jammer", 1),
                new KitFixedItem("compass", "minecraft:compass", 1));

        KitFixedEditor.Result result = KitFixedEditor.apply(items,
                KitFixedEditor.Operation.REMOVE, "bread", "", "", 0,
                "compass", null);

        assertEquals(2, result.items().size());
        assertEquals("minecraft:compass", result.items().get(1).itemId());
        assertEquals("compass", result.selectedId());
    }

    @Test
    void staleStableIdCannotDeleteNewNeighbour() {
        List<KitFixedItem> items = List.of(
                new KitFixedItem("bread", "minecraft:bread", 2),
                new KitFixedItem("jammer", "pjmbasemod:jammer", 1));
        KitFixedEditor.Result first = KitFixedEditor.apply(items,
                KitFixedEditor.Operation.REMOVE, "bread", "", "", 0, "jammer", null);

        KitFixedEditor.Result stale = KitFixedEditor.apply(first.items(),
                KitFixedEditor.Operation.REMOVE, "bread", "", "", 0, first.selectedId(), null);

        assertFalse(stale.changed());
        assertEquals(1, stale.items().size());
        assertEquals("jammer", stale.items().getFirst().id());
    }

    @Test
    void editsItemAndClampsCountThroughFixedItemRules() {
        List<KitFixedItem> items = List.of(new KitFixedItem("bread", "minecraft:bread", 2));

        KitFixedEditor.Result renamed = KitFixedEditor.apply(items,
                KitFixedEditor.Operation.SET_FIELD, "bread", "itemId", " PJMBASEMOD:UAV ",
                0, "bread", null);
        KitFixedEditor.Result counted = KitFixedEditor.apply(renamed.items(),
                KitFixedEditor.Operation.SET_FIELD, "bread", "count", "99", 0,
                renamed.selectedId(), null);

        assertEquals("pjmbasemod:uav", counted.items().getFirst().itemId());
        assertEquals(64, counted.items().getFirst().count());
    }

    @Test
    void capturingSameItemKeepsStableRowUnchanged() {
        List<KitFixedItem> items = List.of(new KitFixedItem("drone", "pjmbasemod:uav", 2));

        KitFixedEditor.Result result = KitFixedEditor.apply(items,
                KitFixedEditor.Operation.CAPTURE, "drone", "", "", 0, "drone",
                new KitFixedItem("pjmbasemod:uav", 2));

        assertFalse(result.changed());
        assertEquals(items, result.items());
        assertEquals("drone", result.selectedId());
    }

    @Test
    void addWithoutHeldItemDoesNotMutateList() {
        KitFixedEditor.Result result = KitFixedEditor.apply(
                List.of(new KitFixedItem("minecraft:bread", 1)),
                KitFixedEditor.Operation.ADD, "", "", "", 0, "", null);

        assertFalse(result.changed());
        assertEquals("", result.selectedId());
    }
}
