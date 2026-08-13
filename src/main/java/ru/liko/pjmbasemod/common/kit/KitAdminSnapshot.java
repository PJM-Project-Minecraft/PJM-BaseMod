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
                               List<String> gearSlots, Map<String, List<GearRow>> gear,
                               List<FixedRow> fixed,
                               List<String> allGunIds, List<String> allRankIds,
                               List<String> allTeamIds) {

    /** Синтетический слот обязательных предметов выбранного класса. */
    public static final String FIXED_SLOT = "fixed";

    /**
     * Пределы кодека — общие для записи и чтения (см. {@link KitSnapshot#clamp}): писать без
     * границы, а читать с ней означало бы дисконнект клиента на большом каталоге и пустой лог.
     */
    static final int MAX_ROWS = 256;
    static final int MAX_STRINGS = 4096;
    static final int MAX_SLOTS = 16;
    static final int MAX_CANDIDATES = 512;
    /** Потолок SNBT записи: столько же принимает поле {@code value} действия редактора. */
    public static final int MAX_NBT = 4096;
    /** Слоты снаряжения: четыре слота брони плюс curios-слоты сборки. */
    static final int MAX_GEAR_SLOTS = 64;

    /**
     * {@code attachments} — слот TACZ → список кандидатов; выбранные помечены {@code allowed}.
     * Карта заполнена только у записи {@link KitAdminSnapshot#selectedId()} — только её обвесы
     * рисует редактор, а полный перебор ганпака на каждую запись пула раздувал бы пакет.
     */
    public record WeaponRow(String id, String gunId, String displayName, String minRank,
                            String fireMode, int magazines, String permission, List<String> allowedTeams,
                            Map<String, List<AttachmentRow>> attachments) {}

    /**
     * Запись пула снаряжения. Обвесов, режима огня и магазинов у снаряжения нет, а вот типы
     * боеприпаса ведут себя ровно как обвесы: {@code ammoOptions} — кандидаты, которые
     * принимает само оружие SBW, отмеченные {@code allowed} и со своим {@code minRank}.
     * Список заполнен только у выбранной записи — как и кандидаты обвесов.
     */
    public record GearRow(String id, String itemId, String displayName, String minRank,
                          String permission, List<String> allowedTeams, int ammoCount,
                          String ammoItemId, List<AttachmentRow> ammoOptions, String nbt) {}

    /** Обязательный предмет класса с постоянным id из {@link KitFixedItem}. */
    public record FixedRow(String id, String itemId, int count, String nbt) {}

    public record AttachmentRow(String id, boolean allowed, String minRank, String permission) {}

    public static KitAdminSnapshot empty() {
        return new KitAdminSnapshot("", "primary", "", List.of(), List.of(), List.of(),
                List.of(), Map.of(), List.of(), List.of(), List.of(), List.of());
    }

    /**
     * Пул слота оружия: {@code "primary"} или {@code "sidearm"}. Слот снаряжения — пустой
     * список, а не {@code primary}: см. {@link KitDefinition#pool(String)}.
     */
    public List<WeaponRow> pool(String slot) {
        if ("sidearm".equalsIgnoreCase(slot)) return sidearm;
        return "primary".equalsIgnoreCase(slot) ? primary : List.of();
    }

    /** Пул слота снаряжения; неизвестный слот — пустой список. */
    public List<GearRow> gearPool(String slot) {
        List<GearRow> rows = slot == null ? null : gear.get(slot);
        return rows == null ? List.of() : rows;
    }

    /** Слот снаряжения ли это — по составу, который прислал сервер. */
    public boolean isGearSlot(String slot) {
        return slot != null && gearSlots.contains(slot);
    }

    public boolean isFixedSlot(String slot) {
        return FIXED_SLOT.equalsIgnoreCase(slot);
    }

    public static void write(RegistryFriendlyByteBuf buf, KitAdminSnapshot snapshot) {
        buf.writeUtf(snapshot.roleId, 64);
        buf.writeUtf(snapshot.slot, 32);
        buf.writeUtf(snapshot.selectedId, 64);
        writeStrings(buf, snapshot.roles);
        writeRows(buf, snapshot.primary);
        writeRows(buf, snapshot.sidearm);
        writeStrings(buf, snapshot.gearSlots);
        writeGear(buf, snapshot.gear);
        writeFixed(buf, snapshot.fixed);
        writeStrings(buf, snapshot.allGunIds);
        writeStrings(buf, snapshot.allRankIds);
        writeStrings(buf, snapshot.allTeamIds);
    }

    public static KitAdminSnapshot read(RegistryFriendlyByteBuf buf) {
        return new KitAdminSnapshot(buf.readUtf(64), buf.readUtf(32), buf.readUtf(64),
                readStrings(buf), readRows(buf), readRows(buf),
                readStrings(buf), readGear(buf), readFixed(buf),
                readStrings(buf), readStrings(buf), readStrings(buf));
    }

    private static void writeStrings(RegistryFriendlyByteBuf buf, List<String> values) {
        List<String> clamped = KitSnapshot.clamp(values, MAX_STRINGS, "справочник редактора");
        buf.writeVarInt(clamped.size());
        for (String value : clamped) buf.writeUtf(value, 128);
    }

    private static List<String> readStrings(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_STRINGS) throw new IllegalArgumentException("Список редактора: " + size);
        List<String> values = new ArrayList<>(size);
        for (int i = 0; i < size; i++) values.add(buf.readUtf(128));
        return values;
    }

    private static void writeRows(RegistryFriendlyByteBuf buf, List<WeaponRow> rows) {
        List<WeaponRow> clamped = KitSnapshot.clamp(rows, MAX_ROWS, "записи редактора");
        buf.writeVarInt(clamped.size());
        for (WeaponRow row : clamped) {
            buf.writeUtf(row.id(), 64);
            buf.writeUtf(row.gunId(), 128);
            buf.writeUtf(row.displayName(), 128);
            buf.writeUtf(row.minRank(), 64);
            buf.writeUtf(row.fireMode(), 32);
            buf.writeVarInt(row.magazines());
            buf.writeUtf(row.permission(), 64);
            writeStrings(buf, row.allowedTeams());
            List<Map.Entry<String, List<AttachmentRow>>> slots = KitSnapshot.clamp(
                    List.copyOf(row.attachments().entrySet()), MAX_SLOTS, "слоты обвесов редактора");
            buf.writeVarInt(slots.size());
            for (Map.Entry<String, List<AttachmentRow>> entry : slots) {
                buf.writeUtf(entry.getKey(), 32);
                List<AttachmentRow> list =
                        KitSnapshot.clamp(entry.getValue(), MAX_CANDIDATES, "кандидаты обвесов");
                buf.writeVarInt(list.size());
                for (AttachmentRow attachment : list) {
                    buf.writeUtf(attachment.id(), 128);
                    buf.writeBoolean(attachment.allowed());
                    buf.writeUtf(attachment.minRank(), 64);
                    buf.writeUtf(attachment.permission(), 64);
                }
            }
        }
    }

    /**
     * Пулы снаряжения: слот → записи. Порядок полей записи ровно тот же, что в
     * {@link #readGear} — компилятор это расхождение не поймает, оно вылезло бы
     * дисконнектом клиента без строки в серверном логе.
     */
    private static void writeGear(RegistryFriendlyByteBuf buf, Map<String, List<GearRow>> gear) {
        List<Map.Entry<String, List<GearRow>>> slots =
                KitSnapshot.clamp(List.copyOf(gear.entrySet()), MAX_GEAR_SLOTS, "слоты снаряжения редактора");
        buf.writeVarInt(slots.size());
        for (Map.Entry<String, List<GearRow>> entry : slots) {
            buf.writeUtf(entry.getKey(), 64);
            List<GearRow> rows = KitSnapshot.clamp(entry.getValue(), MAX_ROWS, "записи снаряжения редактора");
            buf.writeVarInt(rows.size());
            for (GearRow row : rows) {
                buf.writeUtf(row.id(), 64);
                buf.writeUtf(row.itemId(), 128);
                buf.writeUtf(row.displayName(), 128);
                buf.writeUtf(row.minRank(), 64);
                buf.writeUtf(row.permission(), 64);
                writeStrings(buf, row.allowedTeams());
                buf.writeVarInt(Math.max(0, Math.min(KitGearItem.MAX_AMMO, row.ammoCount())));
                buf.writeUtf(row.ammoItemId(), 128);
                List<AttachmentRow> options =
                        KitSnapshot.clamp(row.ammoOptions(), MAX_CANDIDATES, "кандидаты боеприпасов");
                buf.writeVarInt(options.size());
                for (AttachmentRow option : options) {
                    buf.writeUtf(option.id(), 128);
                    buf.writeBoolean(option.allowed());
                    buf.writeUtf(option.minRank(), 64);
                    buf.writeUtf(option.permission(), 64);
                }
                buf.writeUtf(row.nbt(), MAX_NBT);
            }
        }
    }

    private static Map<String, List<GearRow>> readGear(RegistryFriendlyByteBuf buf) {
        int slots = buf.readVarInt();
        if (slots < 0 || slots > MAX_GEAR_SLOTS) throw new IllegalArgumentException("Слотов снаряжения: " + slots);
        Map<String, List<GearRow>> gear = new LinkedHashMap<>();
        for (int s = 0; s < slots; s++) {
            String slot = buf.readUtf(64);
            int count = buf.readVarInt();
            if (count < 0 || count > MAX_ROWS) throw new IllegalArgumentException("Записей снаряжения: " + count);
            List<GearRow> rows = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                // Аргументы вычисляются слева направо — порядок совпадает с writeGear.
                String id = buf.readUtf(64);
                String itemId = buf.readUtf(128);
                String displayName = buf.readUtf(128);
                String minRank = buf.readUtf(64);
                String permission = buf.readUtf(64);
                List<String> teams = readStrings(buf);
                int ammoCount = Math.max(0, Math.min(KitGearItem.MAX_AMMO, buf.readVarInt()));
                String ammoItemId = buf.readUtf(128);
                int optionCount = buf.readVarInt();
                if (optionCount < 0 || optionCount > MAX_CANDIDATES) {
                    throw new IllegalArgumentException("Кандидатов боеприпаса: " + optionCount);
                }
                List<AttachmentRow> options = new ArrayList<>(optionCount);
                for (int a = 0; a < optionCount; a++) {
                    options.add(new AttachmentRow(buf.readUtf(128), buf.readBoolean(),
                            buf.readUtf(64), buf.readUtf(64)));
                }
                rows.add(new GearRow(id, itemId, displayName, minRank, permission, teams,
                        ammoCount, ammoItemId, options, buf.readUtf(MAX_NBT)));
            }
            gear.put(slot, rows);
        }
        return gear;
    }

    private static void writeFixed(RegistryFriendlyByteBuf buf, List<FixedRow> rows) {
        List<FixedRow> clamped = KitSnapshot.clamp(rows, MAX_ROWS, "предметы класса редактора");
        buf.writeVarInt(clamped.size());
        for (FixedRow row : clamped) {
            buf.writeUtf(row.id(), 64);
            buf.writeUtf(row.itemId(), 128);
            buf.writeVarInt(row.count());
            buf.writeUtf(row.nbt(), MAX_NBT);
        }
    }

    private static List<FixedRow> readFixed(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_ROWS) throw new IllegalArgumentException("Предметов класса: " + count);
        List<FixedRow> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            rows.add(new FixedRow(buf.readUtf(64), buf.readUtf(128),
                    Math.max(1, Math.min(64, buf.readVarInt())), buf.readUtf(MAX_NBT)));
        }
        return rows;
    }

    private static List<WeaponRow> readRows(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_ROWS) throw new IllegalArgumentException("Записей редактора: " + count);
        List<WeaponRow> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = buf.readUtf(64);
            String gunId = buf.readUtf(128);
            String displayName = buf.readUtf(128);
            String minRank = buf.readUtf(64);
            String fireMode = buf.readUtf(32);
            int magazines = buf.readVarInt();
            String permission = buf.readUtf(64);
            List<String> teams = readStrings(buf);
            int slots = buf.readVarInt();
            if (slots < 0 || slots > MAX_SLOTS) throw new IllegalArgumentException("Слотов обвесов: " + slots);
            Map<String, List<AttachmentRow>> attachments = new LinkedHashMap<>();
            for (int s = 0; s < slots; s++) {
                String slot = buf.readUtf(32);
                int size = buf.readVarInt();
                if (size < 0 || size > MAX_CANDIDATES) throw new IllegalArgumentException("Кандидатов: " + size);
                List<AttachmentRow> list = new ArrayList<>(size);
                for (int a = 0; a < size; a++) {
                    list.add(new AttachmentRow(buf.readUtf(128), buf.readBoolean(),
                            buf.readUtf(64), buf.readUtf(64)));
                }
                attachments.put(slot, list);
            }
            rows.add(new WeaponRow(id, gunId, displayName, minRank, fireMode, magazines,
                    permission, teams, attachments));
        }
        return rows;
    }
}
