package ru.liko.pjmbasemod.client.compat;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.input.InteractKey;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;

/** Клиентский мост к отдельной клавише взаимодействия TaCZ. Загружается только при наличии мода. */
public final class TaczInteractionClientCompat {

    private TaczInteractionClientCompat() {}

    public static boolean holdsGun(LocalPlayer player) {
        return player != null && IGun.mainHandHoldGun(player);
    }

    public static KeyMapping interactKey() {
        return InteractKey.INTERACT_KEY;
    }
}
