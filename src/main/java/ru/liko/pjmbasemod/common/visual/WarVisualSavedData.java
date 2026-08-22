package ru.liko.pjmbasemod.common.visual;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Глобальное серверное состояние военной цветокоррекции для всех измерений. */
public final class WarVisualSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_war_visual";
    private static final String ENABLED_TAG = "Enabled";
    private static final Factory<WarVisualSavedData> FACTORY = new Factory<>(
            WarVisualSavedData::new,
            WarVisualSavedData::load
    );

    private boolean enabled = true;

    WarVisualSavedData() {}

    public static WarVisualSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static WarVisualSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        WarVisualSavedData data = new WarVisualSavedData();
        Boolean stored = tag.contains(ENABLED_TAG) ? tag.getBoolean(ENABLED_TAG) : null;
        data.enabled = WarVisualPersistence.decode(stored);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean(ENABLED_TAG, enabled);
        return tag;
    }

    public boolean enabled() {
        return enabled;
    }

    /** @return {@code true}, только если значение реально изменилось. */
    public boolean setEnabled(boolean enabled) {
        if (!WarVisualPersistence.changed(this.enabled, enabled)) return false;
        this.enabled = enabled;
        setDirty();
        return true;
    }
}
