package ru.liko.pjmbasemod.common.squad;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Сквады фракций: teamId → (squadId → {@link Squad}) плюс приглашения с TTL. */
public final class SquadSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_squads";
    private static final SavedData.Factory<SquadSavedData> FACTORY = new SavedData.Factory<>(
            SquadSavedData::new,
            SquadSavedData::load
    );

    private final Map<String, Map<Integer, Squad>> byTeam = new LinkedHashMap<>();
    /** playerId → (squadId → срок действия, epoch ms; 0 = бессрочно). */
    private final Map<UUID, Map<Integer, Long>> invites = new LinkedHashMap<>();
    private int nextId = 1;

    public static SquadSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static SquadSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        SquadSavedData data = new SquadSavedData();
        data.nextId = Math.max(1, tag.getInt("nextId"));

        ListTag squads = tag.getList("squads", Tag.TAG_COMPOUND);
        for (int i = 0; i < squads.size(); i++) {
            CompoundTag entry = squads.getCompound(i);
            String team = Teams.normalize(entry.getString("team"));
            String callsign = entry.getString("callsign");
            int id = entry.getInt("id");
            if (team.isBlank() || callsign.isBlank() || id <= 0) continue;

            Squad squad = new Squad(id, team, callsign, null, entry.getBoolean("open"));
            squad.setName(entry.getString("name"));
            ListTag members = entry.getList("members", Tag.TAG_STRING);
            for (int m = 0; m < members.size(); m++) {
                try {
                    squad.add(UUID.fromString(members.getString(m)));
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (squad.isEmpty()) continue;
            try {
                squad.setLeader(UUID.fromString(entry.getString("leader")));
            } catch (IllegalArgumentException ignored) {
            }
            data.byTeam.computeIfAbsent(team, k -> new LinkedHashMap<>()).put(id, squad);
            data.nextId = Math.max(data.nextId, id + 1);
        }

        ListTag inviteList = tag.getList("invites", Tag.TAG_COMPOUND);
        for (int i = 0; i < inviteList.size(); i++) {
            CompoundTag entry = inviteList.getCompound(i);
            try {
                UUID player = UUID.fromString(entry.getString("uuid"));
                data.invites.computeIfAbsent(player, k -> new LinkedHashMap<>())
                        .put(entry.getInt("squad"), entry.getLong("expires"));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("nextId", nextId);

        ListTag squads = new ListTag();
        for (Map<Integer, Squad> team : byTeam.values()) {
            for (Squad squad : team.values()) {
                CompoundTag entry = new CompoundTag();
                entry.putInt("id", squad.id());
                entry.putString("team", squad.teamId());
                entry.putString("callsign", squad.callsign());
                if (!squad.name().isEmpty()) entry.putString("name", squad.name());
                entry.putBoolean("open", squad.isOpen());
                if (squad.leader() != null) entry.putString("leader", squad.leader().toString());
                ListTag members = new ListTag();
                for (UUID member : squad.members()) {
                    members.add(net.minecraft.nbt.StringTag.valueOf(member.toString()));
                }
                entry.put("members", members);
                squads.add(entry);
            }
        }
        tag.put("squads", squads);

        ListTag inviteList = new ListTag();
        for (Map.Entry<UUID, Map<Integer, Long>> player : invites.entrySet()) {
            for (Map.Entry<Integer, Long> invite : player.getValue().entrySet()) {
                CompoundTag entry = new CompoundTag();
                entry.putString("uuid", player.getKey().toString());
                entry.putInt("squad", invite.getKey());
                entry.putLong("expires", invite.getValue());
                inviteList.add(entry);
            }
        }
        tag.put("invites", inviteList);
        return tag;
    }

    // ===== сквады =====

    public Collection<Squad> squadsOf(String teamId) {
        Map<Integer, Squad> team = byTeam.get(Teams.normalize(teamId));
        return team == null ? List.of() : new ArrayList<>(team.values());
    }

    @Nullable
    public Squad byId(int squadId) {
        for (Map<Integer, Squad> team : byTeam.values()) {
            Squad squad = team.get(squadId);
            if (squad != null) return squad;
        }
        return null;
    }

    @Nullable
    public Squad squadOf(UUID playerId) {
        if (playerId == null) return null;
        for (Map<Integer, Squad> team : byTeam.values()) {
            for (Squad squad : team.values()) {
                if (squad.contains(playerId)) return squad;
            }
        }
        return null;
    }

    /** Первый свободный позывной фракции или null, если все заняты. */
    @Nullable
    public String freeCallsign(String teamId) {
        Collection<Squad> existing = squadsOf(teamId);
        for (String callsign : Squad.CALLSIGNS) {
            boolean taken = existing.stream().anyMatch(s -> s.callsign().equals(callsign));
            if (!taken) return callsign;
        }
        return null;
    }

    public Squad create(String teamId, String callsign, UUID leader, boolean open) {
        String team = Teams.normalize(teamId);
        Squad squad = new Squad(nextId++, team, callsign, leader, open);
        byTeam.computeIfAbsent(team, k -> new LinkedHashMap<>()).put(squad.id(), squad);
        setDirty();
        return squad;
    }

    public void remove(Squad squad) {
        Map<Integer, Squad> team = byTeam.get(squad.teamId());
        if (team == null) return;
        team.remove(squad.id());
        if (team.isEmpty()) byTeam.remove(squad.teamId());
        invites.values().forEach(map -> map.remove(squad.id()));
        invites.values().removeIf(Map::isEmpty);
        setDirty();
    }

    /** Убирает игрока из его сквада; пустой сквад удаляется. Возвращает покинутый сквад. */
    @Nullable
    public Squad removeMember(UUID playerId) {
        Squad squad = squadOf(playerId);
        if (squad == null) return null;
        squad.remove(playerId);
        if (squad.isEmpty()) {
            remove(squad);
        } else {
            setDirty();
        }
        return squad;
    }

    public void clearAll() {
        if (byTeam.isEmpty() && invites.isEmpty()) return;
        byTeam.clear();
        invites.clear();
        nextId = 1;
        setDirty();
    }

    public void clearTeam(String teamId) {
        Map<Integer, Squad> removed = byTeam.remove(Teams.normalize(teamId));
        if (removed == null) return;
        removed.keySet().forEach(id -> invites.values().forEach(map -> map.remove(id)));
        invites.values().removeIf(Map::isEmpty);
        setDirty();
    }

    // ===== приглашения =====

    public void invite(UUID playerId, int squadId, long expiresAtMs) {
        if (playerId == null) return;
        invites.computeIfAbsent(playerId, k -> new LinkedHashMap<>()).put(squadId, expiresAtMs);
        setDirty();
    }

    /** Есть ли действующее приглашение. Протухшие записи выбрасываются на месте. */
    public boolean hasInvite(UUID playerId, int squadId) {
        Map<Integer, Long> player = invites.get(playerId);
        if (player == null) return false;
        Long expires = player.get(squadId);
        if (expires == null) return false;
        if (expires > 0 && System.currentTimeMillis() > expires) {
            player.remove(squadId);
            if (player.isEmpty()) invites.remove(playerId);
            setDirty();
            return false;
        }
        return true;
    }

    public void clearInvites(UUID playerId) {
        if (invites.remove(playerId) != null) setDirty();
    }
}
