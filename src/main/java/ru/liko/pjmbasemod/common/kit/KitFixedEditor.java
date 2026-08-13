package ru.liko.pjmbasemod.common.kit;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Чистая логика редактора обязательных предметов класса. Каждая запись имеет
 * постоянный id: перестановка не меняет цель быстрого следующего запроса, а устаревший id
 * удалённой записи не попадёт в её соседа.
 */
final class KitFixedEditor {
    enum Operation { ADD, REMOVE, MOVE, SET_FIELD, CAPTURE }

    record Result(List<KitFixedItem> items, String selectedId, boolean changed) {
        Result {
            items = List.copyOf(items);
            selectedId = selectedId == null ? "" : selectedId;
        }
    }

    private KitFixedEditor() {
    }

    static Result apply(List<KitFixedItem> source, Operation operation, String targetId,
                        String field, String value, int amount, String selectedId,
                        @Nullable KitFixedItem heldItem) {
        List<KitFixedItem> items = new ArrayList<>(source == null ? List.of() : source);
        int target = index(items, targetId);
        int selected = index(items, selectedId);
        boolean changed = false;

        switch (operation) {
            case ADD -> {
                if (heldItem != null && heldItem.isValid()) {
                    KitFixedItem added = new KitFixedItem("entry-" + UUID.randomUUID(),
                            heldItem.itemId(), heldItem.count(), heldItem.nbt());
                    items.add(added);
                    selected = items.size() - 1;
                    changed = true;
                }
            }
            case REMOVE -> {
                if (target >= 0) {
                    items.remove(target);
                    if (items.isEmpty()) selected = -1;
                    else if (selected == target) selected = Math.min(target, items.size() - 1);
                    else if (selected > target) selected--;
                    changed = true;
                }
            }
            case MOVE -> {
                int destination = target + amount;
                if (target >= 0 && destination >= 0 && destination < items.size()) {
                    items.add(destination, items.remove(target));
                    if (selected == target) selected = destination;
                    else if (target < selected && selected <= destination) selected--;
                    else if (destination <= selected && selected < target) selected++;
                    changed = true;
                }
            }
            case SET_FIELD -> {
                if (target >= 0) {
                    KitFixedItem current = items.get(target);
                    KitFixedItem updated = switch (field == null ? "" : field) {
                        // Предмет сменился — прежнее NBT относилось к другому предмету.
                        case "itemId" -> new KitFixedItem(current.id(), value, current.count(), "");
                        case "count" -> new KitFixedItem(current.id(), current.itemId(),
                                parseInt(value), current.nbt());
                        case "nbt" -> new KitFixedItem(current.id(), current.itemId(),
                                current.count(), value == null ? "" : value);
                        default -> current;
                    };
                    if (updated.isValid() && !updated.equals(current)) {
                        items.set(target, updated);
                        changed = true;
                    }
                }
            }
            case CAPTURE -> {
                if (target >= 0 && heldItem != null && heldItem.isValid()) {
                    KitFixedItem current = items.get(target);
                    KitFixedItem captured = new KitFixedItem(current.id(), heldItem.itemId(),
                            heldItem.count(), heldItem.nbt());
                    if (!captured.equals(current)) {
                        items.set(target, captured);
                        changed = true;
                    }
                }
            }
        }

        return new Result(items, selected < 0 ? "" : items.get(selected).id(), changed);
    }

    private static int index(List<KitFixedItem> items, String id) {
        if (id == null || id.isBlank()) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id().equalsIgnoreCase(id)) return i;
        }
        return -1;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }
}
