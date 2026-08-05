package ru.liko.pjmbasemod.common.kit;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Чистая логика редактора обязательных предметов класса. Индекс строки является только
 * UI-идентификатором: при перестановке и удалении выбор пересчитывается так, чтобы оставаться
 * на том же предмете, а не перескакивать на соседа.
 */
final class KitFixedEditor {
    static final String ID_PREFIX = "fixed:";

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
        int target = index(targetId, items.size());
        int selected = index(selectedId, items.size());
        boolean changed = false;

        switch (operation) {
            case ADD -> {
                if (heldItem != null && heldItem.isValid()) {
                    items.add(heldItem);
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
                        case "itemId" -> new KitFixedItem(value, current.count());
                        case "count" -> new KitFixedItem(current.itemId(), parseInt(value));
                        default -> current;
                    };
                    if (updated.isValid() && !updated.equals(current)) {
                        items.set(target, updated);
                        changed = true;
                    }
                }
            }
            case CAPTURE -> {
                if (target >= 0 && heldItem != null && heldItem.isValid()
                        && !heldItem.equals(items.get(target))) {
                    items.set(target, heldItem);
                    changed = true;
                }
            }
        }

        return new Result(items, id(selected), changed);
    }

    static String id(int index) {
        return index < 0 ? "" : ID_PREFIX + index;
    }

    private static int index(String id, int size) {
        if (id == null || !id.startsWith(ID_PREFIX)) return -1;
        try {
            int parsed = Integer.parseInt(id.substring(ID_PREFIX.length()));
            return parsed >= 0 && parsed < size ? parsed : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }
}
