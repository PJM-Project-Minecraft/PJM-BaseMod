package ru.liko.pjmbasemod.client.squad;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import ru.liko.pjmbasemod.common.network.packet.SquadSyncPacket;

import javax.annotation.Nullable;
import java.util.List;

/** Клиентское зеркало состояния сквадов фракции. */
@OnlyIn(Dist.CLIENT)
public final class ClientSquadState {

    private static SquadSyncPacket state = SquadSyncPacket.disabled();

    private ClientSquadState() {}

    public static void update(SquadSyncPacket packet) {
        state = packet == null ? SquadSyncPacket.disabled() : packet;
    }

    public static void reset() {
        state = SquadSyncPacket.disabled();
    }

    public static boolean enabled() { return state.enabled(); }
    public static List<SquadSyncPacket.Entry> squads() { return state.squads(); }
    public static int mySquadId() { return state.mySquadId(); }
    public static boolean inSquad() { return state.mySquadId() >= 0; }
    public static boolean amLeader() { return state.amLeader(); }
    public static List<String> members() { return state.members(); }

    @Nullable
    public static SquadSyncPacket.Entry mySquad() {
        for (SquadSyncPacket.Entry entry : state.squads()) {
            if (entry.id() == state.mySquadId()) return entry;
        }
        return null;
    }
}
