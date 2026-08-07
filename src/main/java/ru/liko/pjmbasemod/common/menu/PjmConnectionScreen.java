package ru.liko.pjmbasemod.common.menu;

import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Метка «этот ванильный экран мы одеваем в стиль мода» плюс доступ к его приватным строкам.
 * Реализуется миксинами в {@code ConnectScreen}, {@code ReceivingLevelScreen} и
 * {@code DisconnectedScreen}; клиентский обработчик проверяет {@code instanceof} и не знает
 * ничего о полях ванильных классов.
 */
public interface PjmConnectionScreen {

    /**
     * Крупная строка статуса по центру экрана.
     *
     * @return {@code null}, если экран нужно оставить ванильным (портальный переход)
     */
    @Nullable
    Component pjm$status();

    /** Пояснение под статусом — причина отключения. По умолчанию нет. */
    @Nullable
    default Component pjm$detail() {
        return null;
    }
}
