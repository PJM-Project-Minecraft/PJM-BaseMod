package ru.liko.pjmbasemod.common.ammobag;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Развёрнутые сумки: запись переживает выгрузку чанка и участвует в лимите владельца. */
public final class AmmoBagSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_ammo_bags";
    private static final SavedData.Factory<AmmoBagSavedData> FACTORY = new SavedData.Factory<>(
            AmmoBagSavedData::new, AmmoBagSavedData::load);

    private final Map<UUID, AmmoBag> bags = new LinkedHashMap<>();

    public static AmmoBagSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static AmmoBagSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        AmmoBagSavedData data = new AmmoBagSavedData();
        ListTag list = tag.getList("bags", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            AmmoBag bag = AmmoBag.load(list.getCompound(i));
            if (bag != null) data.bags.put(bag.id(), bag);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (AmmoBag bag : bags.values()) list.add(bag.save());
        tag.put("bags", list);
        return tag;
    }

    public Collection<AmmoBag> all() {
        return bags.values();
    }

    @Nullable
    public AmmoBag byId(UUID id) {
        return bags.get(id);
    }

    public int countByOwner(UUID ownerId) {
        int count = 0;
        for (AmmoBag bag : bags.values()) {
            if (bag.ownerId().equals(ownerId)) count++;
        }
        return count;
    }

    public void put(AmmoBag bag) {
        bags.put(bag.id(), bag);
        setDirty();
    }

    public boolean remove(UUID id) {
        if (bags.remove(id) == null) return false;
        setDirty();
        return true;
    }

    public void clearAll() {
        if (bags.isEmpty()) return;
        bags.clear();
        setDirty();
    }
}
