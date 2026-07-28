package ru.liko.pjmbasemod.client.stamina;

import net.minecraft.client.Minecraft;
import ru.liko.pjmbasemod.common.network.packet.StaminaSyncPacket;

/** Клиентское зеркало выносливости: HUD-полоса + гейт бега/прыжка при истощении. */
public final class ClientStaminaState {

    private static volatile int percent = 100;
    private static volatile boolean exhausted;
    private static volatile boolean blockJump;

    private ClientStaminaState() {}

    public static void update(StaminaSyncPacket packet) {
        percent = packet.percent();
        exhausted = packet.exhausted();
        blockJump = packet.blockJump();
    }

    public static void reset() {
        percent = 100;
        exhausted = false;
        blockJump = false;
    }

    public static int percent() { return percent; }

    public static boolean exhausted() { return exhausted; }

    /**
     * Движение игрока авторитетно у клиента — сервер спринт не остановит, поэтому истощённому
     * гасим сами клавиши бега и (по конфигу) прыжка. Зовётся каждый клиентский тик.
     */
    public static void enforce(Minecraft mc) {
        if (!exhausted || mc.player == null) return;
        mc.player.setSprinting(false);
        mc.options.keySprint.setDown(false);
        if (blockJump) mc.options.keyJump.setDown(false);
    }
}
