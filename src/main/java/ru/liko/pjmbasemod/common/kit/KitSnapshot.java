package ru.liko.pjmbasemod.common.kit;

import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Снимок кита текущей роли игрока для экрана.
 *
 * <p>Едет только то, что знает сервер: доступность, причина блокировки, сохранённый выбор.
 * Имя ствола, иконку и статы клиент берёт у TACZ по {@code gunId} — в пакете их нет.</p>
 */
public record KitSnapshot(String roleId, Loadout current,
                          List<WeaponView> primary, List<WeaponView> sidearm,
                          boolean canEdit) {

    /**
     * {@code lockReason} — ключ локализации либо пустая строка. {@code requiredRank} —
     * отображаемое имя звания для подстановки в {@code %s} ключа {@code lockReason}
     * (пусто, если блокировка не по рангу либо блокировки нет вовсе).
     */
    public record WeaponView(String id, String gunId, String displayName, int magazines,
                             boolean locked, String lockReason, String requiredRank,
                             Map<String, List<AttachmentView>> attachments) {}

    public record AttachmentView(String id, String displayName, boolean locked, String lockReason,
                                 String requiredRank) {}

    public static KitSnapshot empty() {
        return new KitSnapshot("", Loadout.empty(), List.of(), List.of(), false);
    }

    public List<WeaponView> pool(String slot) {
        return "sidearm".equalsIgnoreCase(slot) ? sidearm : primary;
    }

    public static void write(RegistryFriendlyByteBuf buf, KitSnapshot snapshot) {
        buf.writeUtf(snapshot.roleId, 64);
        writeLoadout(buf, snapshot.current);
        writePool(buf, snapshot.primary);
        writePool(buf, snapshot.sidearm);
        buf.writeBoolean(snapshot.canEdit);
    }

    public static KitSnapshot read(RegistryFriendlyByteBuf buf) {
        String roleId = buf.readUtf(64);
        Loadout current = readLoadout(buf);
        List<WeaponView> primary = readPool(buf);
        List<WeaponView> sidearm = readPool(buf);
        boolean canEdit = buf.readBoolean();
        return new KitSnapshot(roleId, current, primary, sidearm, canEdit);
    }

    public static void writeLoadout(RegistryFriendlyByteBuf buf, Loadout loadout) {
        buf.writeUtf(loadout.primaryId(), 64);
        buf.writeUtf(loadout.sidearmId(), 64);
        writeStringMap(buf, loadout.primaryAttachments());
        writeStringMap(buf, loadout.sidearmAttachments());
    }

    public static Loadout readLoadout(RegistryFriendlyByteBuf buf) {
        String primaryId = buf.readUtf(64);
        String sidearmId = buf.readUtf(64);
        Map<String, String> primaryAttachments = readStringMap(buf);
        Map<String, String> sidearmAttachments = readStringMap(buf);
        return new Loadout(primaryId, sidearmId, primaryAttachments, sidearmAttachments);
    }

    private static void writeStringMap(RegistryFriendlyByteBuf buf, Map<String, String> map) {
        buf.writeVarInt(map.size());
        map.forEach((key, value) -> {
            buf.writeUtf(key, 32);
            buf.writeUtf(value, 128);
        });
    }

    private static Map<String, String> readStringMap(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > 32) throw new IllegalArgumentException("Некорректный размер карты обвесов: " + size);
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < size; i++) {
            map.put(buf.readUtf(32), buf.readUtf(128));
        }
        return map;
    }

    private static void writePool(RegistryFriendlyByteBuf buf, List<WeaponView> pool) {
        buf.writeVarInt(pool.size());
        for (WeaponView view : pool) {
            buf.writeUtf(view.id(), 64);
            buf.writeUtf(view.gunId(), 128);
            buf.writeUtf(view.displayName(), 128);
            buf.writeVarInt(view.magazines());
            buf.writeBoolean(view.locked());
            buf.writeUtf(view.lockReason(), 128);
            buf.writeUtf(view.requiredRank(), 64);
            buf.writeVarInt(view.attachments().size());
            view.attachments().forEach((slot, list) -> {
                buf.writeUtf(slot, 32);
                buf.writeVarInt(list.size());
                for (AttachmentView attachment : list) {
                    buf.writeUtf(attachment.id(), 128);
                    buf.writeUtf(attachment.displayName(), 128);
                    buf.writeBoolean(attachment.locked());
                    buf.writeUtf(attachment.lockReason(), 128);
                    buf.writeUtf(attachment.requiredRank(), 64);
                }
            });
        }
    }

    private static List<WeaponView> readPool(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > 128) throw new IllegalArgumentException("Некорректный размер пула: " + count);
        List<WeaponView> pool = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = buf.readUtf(64);
            String gunId = buf.readUtf(128);
            String displayName = buf.readUtf(128);
            int magazines = buf.readVarInt();
            boolean locked = buf.readBoolean();
            String lockReason = buf.readUtf(128);
            String requiredRank = buf.readUtf(64);
            int slotCount = buf.readVarInt();
            if (slotCount < 0 || slotCount > 16) throw new IllegalArgumentException("Слотов обвесов: " + slotCount);
            Map<String, List<AttachmentView>> attachments = new LinkedHashMap<>();
            for (int s = 0; s < slotCount; s++) {
                String slot = buf.readUtf(32);
                int attachmentCount = buf.readVarInt();
                if (attachmentCount < 0 || attachmentCount > 128) {
                    throw new IllegalArgumentException("Обвесов в слоте: " + attachmentCount);
                }
                List<AttachmentView> list = new ArrayList<>(attachmentCount);
                for (int a = 0; a < attachmentCount; a++) {
                    list.add(new AttachmentView(buf.readUtf(128), buf.readUtf(128),
                            buf.readBoolean(), buf.readUtf(128), buf.readUtf(64)));
                }
                attachments.put(slot, list);
            }
            pool.add(new WeaponView(id, gunId, displayName, magazines, locked, lockReason, requiredRank, attachments));
        }
        return pool;
    }
}
