package ru.liko.pjmbasemod.client.visual;

import ru.liko.pjmbasemod.common.network.packet.WarVisualSyncPacket;

/** Последний авторитетный серверный флаг военной цветокоррекции. */
public final class ClientWarVisualState {

    private static volatile boolean enabled;

    private ClientWarVisualState() {}

    public static boolean enabled() {
        return enabled;
    }

    public static void update(WarVisualSyncPacket packet) {
        enabled = packet.enabled();
    }

    /** Между серверами эффект выключен до нового авторитетного снимка. */
    public static void reset() {
        enabled = false;
    }
}
