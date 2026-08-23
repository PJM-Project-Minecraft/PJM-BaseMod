package ru.liko.pjmbasemod.common.allowlist;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Персистентный per-world allowlist, не связанный с ванильным {@code whitelist.json}. */
public final class PlayerAllowlistSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_player_allowlist";
    private static final SavedData.Factory<PlayerAllowlistSavedData> FACTORY = new SavedData.Factory<>(
            PlayerAllowlistSavedData::new,
            PlayerAllowlistSavedData::load
    );

    private final PlayerAllowlistState state;

    public PlayerAllowlistSavedData() {
        this(new PlayerAllowlistState());
    }

    private PlayerAllowlistSavedData(PlayerAllowlistState state) {
        this.state = state;
    }

    public static PlayerAllowlistSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static PlayerAllowlistSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        PlayerAllowlistEntries entries = new PlayerAllowlistEntries();
        ListTag players = tag.getList("players", Tag.TAG_COMPOUND);
        for (int index = 0; index < players.size(); index++) {
            CompoundTag player = players.getCompound(index);
            try {
                entries.add(UUID.fromString(player.getString("uuid")), player.getString("name"));
            } catch (IllegalArgumentException ignored) {
            }
        }
        boolean enabled = !tag.contains("enabled") || tag.getBoolean("enabled");
        return new PlayerAllowlistSavedData(PlayerAllowlistState.restore(
                new PlayerAllowlistState.Snapshot(enabled, entries.snapshot())));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag players = new ListTag();
        PlayerAllowlistState.Snapshot snapshot = state.snapshot();
        for (PlayerAllowlistEntries.Entry entry : snapshot.entries()) {
            CompoundTag player = new CompoundTag();
            player.putString("uuid", entry.playerId().toString());
            player.putString("name", entry.lastKnownName());
            players.add(player);
        }
        tag.put("players", players);
        tag.putBoolean("enabled", snapshot.enabled());
        return tag;
    }

    public boolean contains(UUID playerId) {
        return state.contains(playerId);
    }

    public boolean isAllowed(boolean dedicatedServer, UUID playerId) {
        return state.isAllowed(dedicatedServer, playerId);
    }

    public boolean add(UUID playerId, String lastKnownName) {
        String previousName = state.nameOf(playerId);
        boolean added = state.add(playerId, lastKnownName);
        if (added || !Objects.equals(previousName, state.nameOf(playerId))) setDirty();
        return added;
    }

    public boolean remove(UUID playerId) {
        boolean removed = state.remove(playerId);
        if (removed) setDirty();
        return removed;
    }

    public List<PlayerAllowlistEntries.Entry> entries() {
        return state.entries();
    }

    public boolean enabled() {
        return state.enabled();
    }

    public PlayerAllowlistCommandActions.Result apply(PlayerAllowlistCommandActions.Action action) {
        PlayerAllowlistCommandActions.Result result = PlayerAllowlistCommandActions.execute(state, action);
        if (result.changed()) setDirty();
        return result;
    }
}
