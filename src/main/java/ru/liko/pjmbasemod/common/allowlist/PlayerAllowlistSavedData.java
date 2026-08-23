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

    private final PlayerAllowlistEntries entries;

    public PlayerAllowlistSavedData() {
        this(new PlayerAllowlistEntries());
    }

    private PlayerAllowlistSavedData(PlayerAllowlistEntries entries) {
        this.entries = entries;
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
        return new PlayerAllowlistSavedData(entries);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag players = new ListTag();
        for (PlayerAllowlistEntries.Entry entry : entries.snapshot()) {
            CompoundTag player = new CompoundTag();
            player.putString("uuid", entry.playerId().toString());
            player.putString("name", entry.lastKnownName());
            players.add(player);
        }
        tag.put("players", players);
        return tag;
    }

    public boolean contains(UUID playerId) {
        return entries.contains(playerId);
    }

    public boolean isAllowed(boolean dedicatedServer, UUID playerId) {
        return PlayerAllowlistPolicy.isAllowed(dedicatedServer, entries, playerId);
    }

    public boolean add(UUID playerId, String lastKnownName) {
        String previousName = entries.nameOf(playerId);
        boolean added = entries.add(playerId, lastKnownName);
        if (added || !Objects.equals(previousName, entries.nameOf(playerId))) setDirty();
        return added;
    }

    public boolean remove(UUID playerId) {
        boolean removed = entries.remove(playerId);
        if (removed) setDirty();
        return removed;
    }

    public List<PlayerAllowlistEntries.Entry> entries() {
        return entries.snapshot();
    }
}
