package ru.liko.pjmbasemod.common.antigrief;

/** Чистые правила запрета ручного выбрасывания предметов. */
public final class ItemDropPolicy {

    public enum ItemKind {
        BLOCK,
        OTHER
    }

    private ItemDropPolicy() {}

    public static boolean shouldCancel(boolean survivalMode, ItemKind itemKind) {
        if (!survivalMode) return false;
        return switch (itemKind) {
            case BLOCK, OTHER -> true;
        };
    }
}
