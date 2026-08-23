package ru.liko.pjmbasemod.common.allowlist;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerAllowlistRejectionTest {

    @Test
    void rejectionExplainsSessionServerInRussianAndNamesTelegramChannel() {
        String lowerCaseMessage = PlayerAllowlistRejection.RUSSIAN_MESSAGE.toLowerCase(Locale.ROOT);
        assertTrue(PlayerAllowlistRejection.RUSSIAN_MESSAGE.contains("Это сессионный сервер"));
        assertTrue(lowerCaseMessage.contains("анонсы игр"));
        assertTrue(PlayerAllowlistRejection.RUSSIAN_MESSAGE.contains("Project Minecraft"));
        assertTrue(PlayerAllowlistRejection.TELEGRAM_URL.startsWith("https://t.me/"));
    }

    @Test
    void connectionScreenRecognizesOnlyCustomRejectionKey() {
        assertTrue(PlayerAllowlistRejection.isRejectionKey(PlayerAllowlistRejection.TRANSLATION_KEY));
        assertFalse(PlayerAllowlistRejection.isRejectionKey("multiplayer.disconnect.not_whitelisted"));
        assertFalse(PlayerAllowlistRejection.isRejectionKey(null));
    }
}
