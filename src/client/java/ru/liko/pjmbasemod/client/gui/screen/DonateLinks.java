package ru.liko.pjmbasemod.client.gui.screen;

import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;

/** Единая ссылка магазина для всех донат-заглушек интерфейса. */
public final class DonateLinks {

    public static final String SHOP_URL = "https://shop.likonchik.xyz";

    private DonateLinks() {}

    public static void open(Screen parent) {
        ConfirmLinkScreen.confirmLinkNow(parent, SHOP_URL);
    }

    public static boolean isDonateReason(String translationKey) {
        return "gui.pjmbasemod.donate.required".equals(translationKey);
    }
}
