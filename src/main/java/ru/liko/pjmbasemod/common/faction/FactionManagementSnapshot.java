package ru.liko.pjmbasemod.common.faction;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record FactionManagementSnapshot(
        String teamId,
        String teamName,
        int teamColor,
        boolean canManage,
        List<MemberEntry> members,
        List<FactionSelectionSnapshot.RoleEntry> roles,
        boolean viewerCanAssignRoles,
        boolean viewerCanManageDeputies,
        boolean viewerCanSetOrder,
        int maxDeputies,
        int deputyCount,
        String orderText,
        String orderAuthor,
        int orderSecondsRemaining,
        boolean inviteOnly,
        boolean viewerCanInvite,
        List<InviteEntry> invites,
        boolean viewerCanKick,
        List<RequestEntry> requests,
        boolean viewerCanApprove,
        List<BrigEntry> jailed,
        boolean viewerCanBrig,
        int brigMaxMinutes
) {

    public record MemberEntry(UUID playerId, String name, String roleId, boolean commander,
                              boolean deputy, int deputyPerms, boolean online) {
    }

    /** Активное приглашение: ник и остаток срока в минутах ({@code -1} — бессрочно). */
    public record InviteEntry(String name, int minutesRemaining) {
    }

    /** Заявка на снабжение: что просят, почём и сколько ещё ждёт решения. */
    public record RequestEntry(UUID id, String playerName, String displayName, int cost,
                               int secondsRemaining) {}

    /** Сидящий на гауптвахте: остаток срока и причина. */
    public record BrigEntry(UUID playerId, String name, int secondsRemaining, String reason) {}

    public static void write(FriendlyByteBuf buf, FactionManagementSnapshot snapshot) {
        buf.writeUtf(snapshot.teamId());
        buf.writeUtf(snapshot.teamName());
        buf.writeVarInt(snapshot.teamColor());
        buf.writeBoolean(snapshot.canManage());

        buf.writeVarInt(snapshot.members().size());
        for (MemberEntry member : snapshot.members()) {
            buf.writeUUID(member.playerId());
            buf.writeUtf(member.name());
            buf.writeUtf(member.roleId());
            buf.writeBoolean(member.commander());
            buf.writeBoolean(member.deputy());
            buf.writeVarInt(member.deputyPerms());
            buf.writeBoolean(member.online());
        }

        buf.writeVarInt(snapshot.roles().size());
        for (FactionSelectionSnapshot.RoleEntry role : snapshot.roles()) {
            buf.writeUtf(role.id());
            buf.writeUtf(role.displayName());
            buf.writeVarInt(role.color());
            buf.writeInt(role.limit());
            buf.writeVarInt(role.current());
        }

        buf.writeBoolean(snapshot.viewerCanAssignRoles());
        buf.writeBoolean(snapshot.viewerCanManageDeputies());
        buf.writeBoolean(snapshot.viewerCanSetOrder());
        buf.writeVarInt(snapshot.maxDeputies());
        buf.writeVarInt(snapshot.deputyCount());
        buf.writeUtf(snapshot.orderText());
        buf.writeUtf(snapshot.orderAuthor());
        buf.writeInt(snapshot.orderSecondsRemaining());

        buf.writeBoolean(snapshot.inviteOnly());
        buf.writeBoolean(snapshot.viewerCanInvite());
        buf.writeVarInt(snapshot.invites().size());
        for (InviteEntry invite : snapshot.invites()) {
            buf.writeUtf(invite.name());
            buf.writeInt(invite.minutesRemaining());
        }
        buf.writeBoolean(snapshot.viewerCanKick());

        buf.writeVarInt(snapshot.requests().size());
        for (RequestEntry request : snapshot.requests()) {
            buf.writeUUID(request.id());
            buf.writeUtf(request.playerName());
            buf.writeUtf(request.displayName());
            buf.writeVarInt(request.cost());
            buf.writeVarInt(request.secondsRemaining());
        }
        buf.writeBoolean(snapshot.viewerCanApprove());

        buf.writeVarInt(snapshot.jailed().size());
        for (BrigEntry entry : snapshot.jailed()) {
            buf.writeUUID(entry.playerId());
            buf.writeUtf(entry.name());
            buf.writeVarInt(entry.secondsRemaining());
            buf.writeUtf(entry.reason());
        }
        buf.writeBoolean(snapshot.viewerCanBrig());
        buf.writeVarInt(snapshot.brigMaxMinutes());
    }

    public static FactionManagementSnapshot read(FriendlyByteBuf buf) {
        String teamId = buf.readUtf();
        String teamName = buf.readUtf();
        int teamColor = buf.readVarInt();
        boolean canManage = buf.readBoolean();

        int memberCount = buf.readVarInt();
        List<MemberEntry> members = new ArrayList<>(memberCount);
        for (int i = 0; i < memberCount; i++) {
            members.add(new MemberEntry(buf.readUUID(), buf.readUtf(), buf.readUtf(),
                    buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), buf.readBoolean()));
        }

        int roleCount = buf.readVarInt();
        List<FactionSelectionSnapshot.RoleEntry> roles = new ArrayList<>(roleCount);
        for (int i = 0; i < roleCount; i++) {
            roles.add(new FactionSelectionSnapshot.RoleEntry(
                    buf.readUtf(), buf.readUtf(), buf.readVarInt(), buf.readInt(), buf.readVarInt(), false));
        }

        boolean viewerCanAssignRoles = buf.readBoolean();
        boolean viewerCanManageDeputies = buf.readBoolean();
        boolean viewerCanSetOrder = buf.readBoolean();
        int maxDeputies = buf.readVarInt();
        int deputyCount = buf.readVarInt();
        String orderText = buf.readUtf();
        String orderAuthor = buf.readUtf();
        int orderSecondsRemaining = buf.readInt();

        boolean inviteOnly = buf.readBoolean();
        boolean viewerCanInvite = buf.readBoolean();
        int inviteCount = buf.readVarInt();
        List<InviteEntry> invites = new ArrayList<>(inviteCount);
        for (int i = 0; i < inviteCount; i++) {
            invites.add(new InviteEntry(buf.readUtf(), buf.readInt()));
        }
        boolean viewerCanKick = buf.readBoolean();

        int requestCount = buf.readVarInt();
        List<RequestEntry> requests = new ArrayList<>(requestCount);
        for (int i = 0; i < requestCount; i++) {
            requests.add(new RequestEntry(buf.readUUID(), buf.readUtf(), buf.readUtf(),
                    buf.readVarInt(), buf.readVarInt()));
        }
        boolean viewerCanApprove = buf.readBoolean();

        int jailedCount = buf.readVarInt();
        List<BrigEntry> jailed = new ArrayList<>(jailedCount);
        for (int i = 0; i < jailedCount; i++) {
            jailed.add(new BrigEntry(buf.readUUID(), buf.readUtf(), buf.readVarInt(), buf.readUtf()));
        }
        boolean viewerCanBrig = buf.readBoolean();
        int brigMaxMinutes = buf.readVarInt();

        return new FactionManagementSnapshot(teamId, teamName, teamColor, canManage,
                List.copyOf(members), List.copyOf(roles),
                viewerCanAssignRoles, viewerCanManageDeputies, viewerCanSetOrder,
                maxDeputies, deputyCount, orderText, orderAuthor, orderSecondsRemaining,
                inviteOnly, viewerCanInvite, List.copyOf(invites), viewerCanKick,
                List.copyOf(requests), viewerCanApprove,
                List.copyOf(jailed), viewerCanBrig, brigMaxMinutes);
    }
}
