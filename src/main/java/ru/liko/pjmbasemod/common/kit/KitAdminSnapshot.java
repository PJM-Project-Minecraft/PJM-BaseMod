package ru.liko.pjmbasemod.common.kit;

import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Снимок состояния редактора китов: редактируемая роль, открытый слот, выбранная запись,
 * её записи и справочники (все стволы ганпака, все звания, все фракции) для выпадашек.
 *
 * <p>Выбор ({@code slot} + {@code selectedId}) считает сервер, а не клиент: от него зависит,
 * для какой строки собраны кандидаты обвесов, и две независимые реализации одного правила
 * разъезжались бы молча.</p>
 */
public record KitAdminSnapshot(String roleId, String slot, String selectedId, List<String> roles,
                               List<WeaponRow> primary, List<WeaponRow> sidearm,
                               List<String> allGunIds, List<String> allRankIds,
                               List<String> allTeamIds) {

    /**
     * {@code attachments} — слот TACZ → список кандидатов; выбранные помечены {@code allowed}.
     * Карта заполнена только у записи {@link KitAdminSnapshot#selectedId()} — только её обвесы
     * рисует редактор, а полный перебор ганпака на каждую запись пула раздувал бы пакет.
     */
    public record WeaponRow(String id, String gunId, String displayName, String minRank,
                            String fireMode, int magazines, List<String> allowedTeams,
                            Map<String, List<AttachmentRow>> attachments) {}

    public record AttachmentRow(String id, boolean allowed, String minRank) {}

    public static KitAdminSnapshot empty() {
        return new KitAdminSnapshot("", "primary", "", List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of());
    }

    /** Пул слота по имени: {@code "primary"} или {@code "sidearm"}. */
    public List<WeaponRow> pool(String slot) {
        return "sidearm".equalsIgnoreCase(slot) ? sidearm : primary;
    }

    public static void write(RegistryFriendlyByteBuf buf, KitAdminSnapshot snapshot) {
        buf.writeUtf(snapshot.roleId, 64);
        buf.writeUtf(snapshot.slot, 32);
        buf.writeUtf(snapshot.selectedId, 64);
        writeStrings(buf, snapshot.roles);
        writeRows(buf, snapshot.primary);
        writeRows(buf, snapshot.sidearm);
        writeStrings(buf, snapshot.allGunIds);
        writeStrings(buf, snapshot.allRankIds);
        writeStrings(buf, snapshot.allTeamIds);
    }

    public static KitAdminSnapshot read(RegistryFriendlyByteBuf buf) {
        return new KitAdminSnapshot(buf.readUtf(64), buf.readUtf(32), buf.readUtf(64),
                readStrings(buf), readRows(buf), readRows(buf),
                readStrings(buf), readStrings(buf), readStrings(buf));
    }

    private static void writeStrings(RegistryFriendlyByteBuf buf, List<String> values) {
        buf.writeVarInt(values.size());
        for (String value : values) buf.writeUtf(value, 128);
    }

    private static List<String> readStrings(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > 4096) throw new IllegalArgumentException("Список редактора: " + size);
        List<String> values = new ArrayList<>(size);
        for (int i = 0; i < size; i++) values.add(buf.readUtf(128));
        return values;
    }

    private static void writeRows(RegistryFriendlyByteBuf buf, List<WeaponRow> rows) {
        buf.writeVarInt(rows.size());
        for (WeaponRow row : rows) {
            buf.writeUtf(row.id(), 64);
            buf.writeUtf(row.gunId(), 128);
            buf.writeUtf(row.displayName(), 128);
            buf.writeUtf(row.minRank(), 64);
            buf.writeUtf(row.fireMode(), 32);
            buf.writeVarInt(row.magazines());
            writeStrings(buf, row.allowedTeams());
            buf.writeVarInt(row.attachments().size());
            row.attachments().forEach((slot, list) -> {
                buf.writeUtf(slot, 32);
                buf.writeVarInt(list.size());
                for (AttachmentRow attachment : list) {
                    buf.writeUtf(attachment.id(), 128);
                    buf.writeBoolean(attachment.allowed());
                    buf.writeUtf(attachment.minRank(), 64);
                }
            });
        }
    }

    private static List<WeaponRow> readRows(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > 256) throw new IllegalArgumentException("Записей редактора: " + count);
        List<WeaponRow> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = buf.readUtf(64);
            String gunId = buf.readUtf(128);
            String displayName = buf.readUtf(128);
            String minRank = buf.readUtf(64);
            String fireMode = buf.readUtf(32);
            int magazines = buf.readVarInt();
            List<String> teams = readStrings(buf);
            int slots = buf.readVarInt();
            if (slots < 0 || slots > 16) throw new IllegalArgumentException("Слотов обвесов: " + slots);
            Map<String, List<AttachmentRow>> attachments = new LinkedHashMap<>();
            for (int s = 0; s < slots; s++) {
                String slot = buf.readUtf(32);
                int size = buf.readVarInt();
                if (size < 0 || size > 512) throw new IllegalArgumentException("Кандидатов: " + size);
                List<AttachmentRow> list = new ArrayList<>(size);
                for (int a = 0; a < size; a++) {
                    list.add(new AttachmentRow(buf.readUtf(128), buf.readBoolean(), buf.readUtf(64)));
                }
                attachments.put(slot, list);
            }
            rows.add(new WeaponRow(id, gunId, displayName, minRank, fireMode, magazines, teams, attachments));
        }
        return rows;
    }
}
