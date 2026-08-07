package ru.liko.pjmbasemod.client.deploy;

import ru.liko.pjmbasemod.common.network.packet.DeploymentMarkerSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.DeploymentOptionsPacket;

import java.util.List;

/** Клиентское зеркало точек развёртывания своей команды — для карты мира. */
public final class ClientDeploymentState {

    private static volatile List<DeploymentOptionsPacket.Entry> markers = List.of();

    private ClientDeploymentState() {}

    public static List<DeploymentOptionsPacket.Entry> markers() {
        return markers;
    }

    public static void update(DeploymentMarkerSyncPacket packet) {
        markers = List.copyOf(packet.markers());
    }

    public static void reset() {
        markers = List.of();
    }
}
