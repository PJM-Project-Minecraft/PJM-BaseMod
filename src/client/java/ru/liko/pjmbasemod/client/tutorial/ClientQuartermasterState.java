package ru.liko.pjmbasemod.client.tutorial;

import ru.liko.pjmbasemod.common.network.packet.QuartermasterSyncPacket;

import java.util.List;

/** Клиентское зеркало списка кладовщиков для слоя на карте мира. */
public final class ClientQuartermasterState {

    private static volatile List<QuartermasterSyncPacket.Entry> entries = List.of();

    private ClientQuartermasterState() {}

    public static void update(QuartermasterSyncPacket packet) {
        entries = List.copyOf(packet.entries());
    }

    public static void reset() {
        entries = List.of();
    }

    public static List<QuartermasterSyncPacket.Entry> entries() {
        return entries;
    }
}
