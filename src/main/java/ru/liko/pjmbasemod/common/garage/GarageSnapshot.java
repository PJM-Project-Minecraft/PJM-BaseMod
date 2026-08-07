package ru.liko.pjmbasemod.common.garage;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Снимок состояния гаража для отправки клиенту и отрисовки в GUI.
 * Содержит каталог определений, экземпляры в гараже игрока и его права.
 */
public record GarageSnapshot(List<DefEntry> definitions, List<InstanceEntry> instances,
                             List<QueueEntry> queue, List<FieldEntry> field,
                             String garageLabel, int assemblySlots,
                             boolean canCraft, boolean canSpawn, boolean canStore) {

    /**
     * Определение каталога + рассчитанная для игрока доступность.
     *
     * @param ticketCost     цена в тикетах фракции (0 — бесплатно либо матчи выключены)
     * @param affordable     хватает ли фракции тикетов прямо сейчас
     * @param pendingCount   сколько таких машин сейчас в сборке
     * @param pendingSeconds секунд до готовности ближайшей (0, если сборок нет)
     */
    public record DefEntry(String id, String displayName, String entityType, String iconItem, String category,
                           int assemblyTime, int ticketCost, boolean affordable,
                           boolean roleAllowed, List<String> allowedRoles,
                           boolean rankAllowed, String requiredRankName,
                           int pendingCount, int pendingSeconds, CompoundTag previewNbt) {}

    /**
     * Запись очереди гаража: сборка или ремонт.
     *
     * @param totalSeconds полная длительность — нормировка прогресс-бара; 0 у записей из миров,
     *                     сохранённых до появления поля (тогда рисуется только остаток)
     */
    public record QueueEntry(UUID id, boolean repair, String displayName, String requesterName,
                             int remainingSeconds, int totalSeconds) {}

    /**
     * Техника фракции, уже выехавшая в мир (вкладка «В поле»). Собирается из реестра флота,
     * отправляется только своей команде.
     *
     * @param health       ПР живой сущности; {@code -1} — сущность не прогружена
     * @param maxHealth    максимум ПР; {@code -1} — сущность не прогружена
     * @param occupantName ник того, кто внутри; "" — машина пуста либо не прогружена
     * @param dimensionId  измерение, в котором стоит техника
     * @param x            последняя известная позиция (из живой сущности либо из реестра)
     */
    public record FieldEntry(UUID entityId, String defId, String displayName, String entityType,
                             float health, float maxHealth, String occupantName,
                             String dimensionId, int x, int y, int z) {}

    public record InstanceEntry(UUID instanceId, String defId, String displayName,
                                String entityType, CompoundTag entityNbt,
                                boolean roleAllowed, List<String> allowedRoles,
                                boolean rankAllowed, String requiredRankName) {}

    public static void write(FriendlyByteBuf buf, GarageSnapshot snapshot) {
        buf.writeBoolean(snapshot.canCraft());
        buf.writeBoolean(snapshot.canSpawn());
        buf.writeBoolean(snapshot.canStore());
        buf.writeUtf(snapshot.garageLabel());
        buf.writeVarInt(snapshot.assemblySlots());
        buf.writeVarInt(snapshot.queue().size());
        for (QueueEntry entry : snapshot.queue()) {
            buf.writeUUID(entry.id());
            buf.writeBoolean(entry.repair());
            buf.writeUtf(entry.displayName());
            buf.writeUtf(entry.requesterName());
            buf.writeVarInt(entry.remainingSeconds());
            buf.writeVarInt(entry.totalSeconds());
        }

        buf.writeVarInt(snapshot.field().size());
        for (FieldEntry entry : snapshot.field()) {
            buf.writeUUID(entry.entityId());
            buf.writeUtf(entry.defId());
            buf.writeUtf(entry.displayName());
            buf.writeUtf(entry.entityType());
            buf.writeFloat(entry.health());
            buf.writeFloat(entry.maxHealth());
            buf.writeUtf(entry.occupantName());
            buf.writeUtf(entry.dimensionId());
            buf.writeInt(entry.x());
            buf.writeInt(entry.y());
            buf.writeInt(entry.z());
        }

        buf.writeVarInt(snapshot.definitions().size());
        for (DefEntry def : snapshot.definitions()) {
            buf.writeUtf(def.id());
            buf.writeUtf(def.displayName());
            buf.writeUtf(def.entityType());
            buf.writeUtf(def.iconItem());
            buf.writeUtf(def.category());
            buf.writeInt(def.assemblyTime());
            buf.writeVarInt(def.ticketCost());
            buf.writeBoolean(def.affordable());
            buf.writeBoolean(def.roleAllowed());
            buf.writeVarInt(def.allowedRoles().size());
            for (String role : def.allowedRoles()) {
                buf.writeUtf(role);
            }
            buf.writeBoolean(def.rankAllowed());
            buf.writeUtf(def.requiredRankName());
            buf.writeVarInt(def.pendingCount());
            buf.writeVarInt(def.pendingSeconds());
            buf.writeNbt(def.previewNbt());
        }

        buf.writeVarInt(snapshot.instances().size());
        for (InstanceEntry inst : snapshot.instances()) {
            buf.writeUUID(inst.instanceId());
            buf.writeUtf(inst.defId());
            buf.writeUtf(inst.displayName());
            buf.writeUtf(inst.entityType());
            buf.writeNbt(inst.entityNbt());
            buf.writeBoolean(inst.roleAllowed());
            buf.writeVarInt(inst.allowedRoles().size());
            for (String role : inst.allowedRoles()) {
                buf.writeUtf(role);
            }
            buf.writeBoolean(inst.rankAllowed());
            buf.writeUtf(inst.requiredRankName());
        }
    }

    public static GarageSnapshot read(FriendlyByteBuf buf) {
        boolean canCraft = buf.readBoolean();
        boolean canSpawn = buf.readBoolean();
        boolean canStore = buf.readBoolean();
        String garageLabel = buf.readUtf();
        int assemblySlots = buf.readVarInt();
        int queueCount = buf.readVarInt();
        List<QueueEntry> queue = new ArrayList<>(queueCount);
        for (int i = 0; i < queueCount; i++) {
            queue.add(new QueueEntry(buf.readUUID(), buf.readBoolean(), buf.readUtf(), buf.readUtf(),
                    buf.readVarInt(), buf.readVarInt()));
        }

        int fieldCount = buf.readVarInt();
        List<FieldEntry> field = new ArrayList<>(fieldCount);
        for (int i = 0; i < fieldCount; i++) {
            field.add(new FieldEntry(buf.readUUID(), buf.readUtf(), buf.readUtf(), buf.readUtf(),
                    buf.readFloat(), buf.readFloat(), buf.readUtf(), buf.readUtf(),
                    buf.readInt(), buf.readInt(), buf.readInt()));
        }

        int defCount = buf.readVarInt();
        List<DefEntry> defs = new ArrayList<>(defCount);
        for (int i = 0; i < defCount; i++) {
            String id = buf.readUtf();
            String displayName = buf.readUtf();
            String entityType = buf.readUtf();
            String icon = buf.readUtf();
            String category = buf.readUtf();
            int assemblyTime = buf.readInt();
            int ticketCost = buf.readVarInt();
            boolean affordable = buf.readBoolean();
            boolean roleAllowed = buf.readBoolean();
            int roleCount = buf.readVarInt();
            List<String> allowedRoles = new ArrayList<>(roleCount);
            for (int j = 0; j < roleCount; j++) {
                allowedRoles.add(buf.readUtf());
            }
            boolean rankAllowed = buf.readBoolean();
            String requiredRankName = buf.readUtf();
            int pendingCount = buf.readVarInt();
            int pendingSeconds = buf.readVarInt();
            CompoundTag previewNbt = buf.readNbt();
            defs.add(new DefEntry(id, displayName, entityType, icon, category, assemblyTime,
                    ticketCost, affordable,
                    roleAllowed, List.copyOf(allowedRoles),
                    rankAllowed, requiredRankName, pendingCount, pendingSeconds,
                    previewNbt == null ? new CompoundTag() : previewNbt));
        }

        int instCount = buf.readVarInt();
        List<InstanceEntry> instances = new ArrayList<>(instCount);
        for (int i = 0; i < instCount; i++) {
            UUID instanceId = buf.readUUID();
            String defId = buf.readUtf();
            String displayName = buf.readUtf();
            String entityType = buf.readUtf();
            CompoundTag entityNbt = buf.readNbt();
            boolean roleAllowed = buf.readBoolean();
            int roleCount = buf.readVarInt();
            List<String> allowedRoles = new ArrayList<>(roleCount);
            for (int j = 0; j < roleCount; j++) {
                allowedRoles.add(buf.readUtf());
            }
            boolean rankAllowed = buf.readBoolean();
            String requiredRankName = buf.readUtf();
            instances.add(new InstanceEntry(instanceId, defId, displayName,
                    entityType, entityNbt == null ? new CompoundTag() : entityNbt,
                    roleAllowed, List.copyOf(allowedRoles), rankAllowed, requiredRankName));
        }

        return new GarageSnapshot(List.copyOf(defs), List.copyOf(instances), List.copyOf(queue),
                List.copyOf(field), garageLabel, assemblySlots, canCraft, canSpawn, canStore);
    }
}
