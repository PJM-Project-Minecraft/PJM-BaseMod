package ru.liko.pjmbasemod.common.allowlist;

/** Общий контракт серверной причины отказа и клиентской кнопки Telegram. */
public final class PlayerAllowlistRejection {

    public static final String TRANSLATION_KEY = "disconnect.pjmbasemod.allowlist.required";
    public static final String TELEGRAM_BUTTON_KEY = "gui.pjmbasemod.allowlist.telegram";
    public static final String TELEGRAM_URL = "https://t.me/project_minecraft";
    public static final String RUSSIAN_MESSAGE =
            "Это сессионный сервер. Анонсы игр публикуются в Telegram-канале Project Minecraft:";

    private PlayerAllowlistRejection() {
    }

    public static boolean isRejectionKey(String translationKey) {
        return TRANSLATION_KEY.equals(translationKey);
    }
}
