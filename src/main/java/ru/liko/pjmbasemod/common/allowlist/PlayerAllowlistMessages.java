package ru.liko.pjmbasemod.common.allowlist;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.TranslatableContents;

/** Локализованные Component-ы allowlist без клиентских зависимостей. */
public final class PlayerAllowlistMessages {

    private PlayerAllowlistMessages() {
    }

    public static Component rejection() {
        return Component.translatableWithFallback(
                        PlayerAllowlistRejection.TRANSLATION_KEY,
                        PlayerAllowlistRejection.RUSSIAN_MESSAGE)
                .append("\n")
                .append(Component.literal(PlayerAllowlistRejection.TELEGRAM_URL)
                        .withStyle(style -> style
                                .withColor(ChatFormatting.AQUA)
                                .withUnderlined(true)
                                .withClickEvent(new ClickEvent(
                                        ClickEvent.Action.OPEN_URL,
                                        PlayerAllowlistRejection.TELEGRAM_URL))
                                .withHoverEvent(new HoverEvent(
                                        HoverEvent.Action.SHOW_TEXT,
                                        Component.translatableWithFallback(
                                                PlayerAllowlistRejection.TELEGRAM_BUTTON_KEY,
                                                "Открыть Telegram Project Minecraft")))));
    }

    public static boolean isRejection(Component component) {
        return component != null
                && component.getContents() instanceof TranslatableContents translatable
                && PlayerAllowlistRejection.isRejectionKey(translatable.getKey());
    }
}
