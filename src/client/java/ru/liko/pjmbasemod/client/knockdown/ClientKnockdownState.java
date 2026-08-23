package ru.liko.pjmbasemod.client.knockdown;

import ru.liko.pjmbasemod.common.network.packet.KnockdownMarkerPacket;
import ru.liko.pjmbasemod.common.network.packet.KnockdownReviverPacket;
import ru.liko.pjmbasemod.common.network.packet.KnockdownSelfPacket;

import java.util.List;

/** Полностью заменяемые server snapshots нокдауна. */
public final class ClientKnockdownState {
    private static KnockdownSelfPacket self = KnockdownSelfPacket.empty();
    private static KnockdownReviverPacket reviver = KnockdownReviverPacket.empty();
    private static List<KnockdownMarkerPacket.Marker> markers = List.of();

    private ClientKnockdownState() {}

    public static void replaceSelf(KnockdownSelfPacket packet) {
        self = packet == null ? KnockdownSelfPacket.empty() : packet;
    }

    public static void replaceReviver(KnockdownReviverPacket packet) {
        reviver = packet == null ? KnockdownReviverPacket.empty() : packet;
    }

    public static void replaceMarkers(KnockdownMarkerPacket packet) {
        markers = packet == null ? List.of() : List.copyOf(packet.markers());
    }

    public static void reset() {
        self = KnockdownSelfPacket.empty();
        reviver = KnockdownReviverPacket.empty();
        markers = List.of();
    }

    public static KnockdownSelfPacket self() { return self; }
    public static KnockdownReviverPacket reviver() { return reviver; }
    public static List<KnockdownMarkerPacket.Marker> markers() { return markers; }
    public static boolean downed() { return self.active(); }
}
