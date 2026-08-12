package ru.liko.pjmbasemod.common.maprestore;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.Map;

/** Персистентный журнал исходных состояний блоков, изменённых в одном раунде. */
public final class MapRestoreSavedData extends SavedData {

    private static final String DATA_NAME = "pjmbasemod_map_restore";
    private static final SavedData.Factory<MapRestoreSavedData> FACTORY = new SavedData.Factory<>(
            MapRestoreSavedData::new, MapRestoreSavedData::load);

    /** Измерение, в котором записан текущий журнал. Не берётся заново из конфига при сбросе. */
    private String dimension = "";
    private final FirstWriteJournal<Long, BlockSnapshot> originals = new FirstWriteJournal<>();

    public static MapRestoreSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static MapRestoreSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        MapRestoreSavedData data = new MapRestoreSavedData();
        data.dimension = tag.getString("dimension");
        ListTag entries = tag.getList("originals", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            BlockSnapshot snapshot = BlockSnapshot.load(entry);
            if (snapshot != null) data.originals.record(entry.getLong("pos"), snapshot);
        }
        if (data.originals.isEmpty()) data.dimension = "";
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("dimension", dimension);
        ListTag entries = new ListTag();
        for (Map.Entry<Long, BlockSnapshot> entry : originals.entries()) {
            CompoundTag serialized = entry.getValue().save();
            serialized.putLong("pos", entry.getKey());
            entries.add(serialized);
        }
        tag.put("originals", entries);
        return tag;
    }

    /** @return true, если позиция впервые попала в журнал. */
    public boolean recordOriginal(String dimension, BlockPos pos, BlockState state) {
        if (dimension == null || dimension.isBlank() || pos == null || state == null) return false;
        if (originals.isEmpty()) this.dimension = dimension;
        // Изменение конфига на другой dimension во время раунда не должно смешать два мира.
        if (!this.dimension.equals(dimension)) return false;
        boolean added = originals.record(pos.asLong(), BlockSnapshot.of(state));
        if (added) setDirty();
        return added;
    }

    public int size() {
        return originals.size();
    }

    public boolean isEmpty() {
        return originals.isEmpty();
    }

    public String dimension() {
        return dimension;
    }

    public Map.Entry<Long, BlockSnapshot> first() {
        return originals.first();
    }

    /** Удаляет следующую запись только после того, как сервис применил её к миру. */
    public Map.Entry<Long, BlockSnapshot> removeFirst() {
        Map.Entry<Long, BlockSnapshot> entry = originals.removeFirst();
        if (entry != null) setDirty();
        if (originals.isEmpty()) dimension = "";
        return entry;
    }

    public void clear() {
        if (originals.isEmpty() && dimension.isEmpty()) return;
        originals.clear();
        dimension = "";
        setDirty();
    }

    /** Снимок именно BlockState: NBT block entity намеренно не входит в восстановление карты. */
    public record BlockSnapshot(String blockId, Map<String, String> properties) {

        static BlockSnapshot of(BlockState state) {
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            Map<String, String> values = new LinkedHashMap<>();
            for (Map.Entry<Property<?>, Comparable<?>> entry : state.getValues().entrySet()) {
                values.put(entry.getKey().getName(), propertyValueName(entry.getKey(), entry.getValue()));
            }
            return new BlockSnapshot(id.toString(), Map.copyOf(values));
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("block", blockId);
            CompoundTag values = new CompoundTag();
            properties.forEach(values::putString);
            tag.put("properties", values);
            return tag;
        }

        static BlockSnapshot load(CompoundTag tag) {
            String blockId = tag.getString("block");
            if (ResourceLocation.tryParse(blockId) == null) return null;
            Map<String, String> values = new LinkedHashMap<>();
            CompoundTag raw = tag.getCompound("properties");
            for (String key : raw.getAllKeys()) values.put(key, raw.getString(key));
            return new BlockSnapshot(blockId, Map.copyOf(values));
        }

        BlockState resolve() {
            ResourceLocation id = ResourceLocation.tryParse(blockId);
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return Blocks.AIR.defaultBlockState();
            BlockState state = BuiltInRegistries.BLOCK.get(id).defaultBlockState();
            for (Property<?> property : state.getProperties()) {
                String raw = properties.get(property.getName());
                if (raw != null) state = setProperty(state, property, raw);
            }
            return state;
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private static String propertyValueName(Property property, Comparable value) {
            return property.getName(value);
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private static BlockState setProperty(BlockState state, Property property, String raw) {
            java.util.Optional value = property.getValue(raw);
            if (value.isEmpty()) return state;
            return (BlockState) state.setValue(property, (Comparable) value.get());
        }
    }
}
