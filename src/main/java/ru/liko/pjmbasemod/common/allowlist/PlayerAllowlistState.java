package ru.liko.pjmbasemod.common.allowlist;

import java.util.List;
import java.util.UUID;

/** Чистое состояние allowlist для проверки политики и сохранения без Minecraft runtime. */
public final class PlayerAllowlistState {

    private final PlayerAllowlistEntries entries;
    private boolean enabled;

    public PlayerAllowlistState() {
        this(true, new PlayerAllowlistEntries());
    }

    private PlayerAllowlistState(boolean enabled, PlayerAllowlistEntries entries) {
        this.enabled = enabled;
        this.entries = entries;
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean setEnabled(boolean enabled) {
        if (this.enabled == enabled) return false;
        this.enabled = enabled;
        return true;
    }

    public boolean add(UUID playerId, String lastKnownName) {
        return entries.add(playerId, lastKnownName);
    }

    public boolean contains(UUID playerId) {
        return entries.contains(playerId);
    }

    public boolean isAllowed(boolean dedicatedServer, UUID playerId) {
        return PlayerAllowlistPolicy.isAllowed(dedicatedServer, enabled, entries, playerId);
    }

    public String nameOf(UUID playerId) {
        return entries.nameOf(playerId);
    }

    public boolean remove(UUID playerId) {
        return entries.remove(playerId);
    }

    public List<PlayerAllowlistEntries.Entry> entries() {
        return entries.snapshot();
    }

    public Snapshot snapshot() {
        return new Snapshot(enabled, entries.snapshot());
    }

    public static PlayerAllowlistState restore(Snapshot snapshot) {
        if (snapshot == null) return new PlayerAllowlistState();
        return new PlayerAllowlistState(
                snapshot.enabled(), new PlayerAllowlistEntries(snapshot.entries()));
    }

    public record Snapshot(boolean enabled, List<PlayerAllowlistEntries.Entry> entries) {
        public Snapshot {
            entries = entries == null ? List.of() : List.copyOf(entries);
        }
    }
}
