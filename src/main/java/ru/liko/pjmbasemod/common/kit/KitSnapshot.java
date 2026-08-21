package ru.liko.pjmbasemod.common.kit;

import net.minecraft.network.RegistryFriendlyByteBuf;
import ru.liko.pjmbasemod.Pjmbasemod;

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
public record KitSnapshot(String roleId, List<RoleView> roles, Loadout current,
                          List<WeaponView> primary, List<WeaponView> sidearm,
                          Map<String, List<GearView>> gear,
                          boolean hasFixed,
                          boolean canEdit) {

    /**
     * Пределы кодека. Запись и чтение обязаны брать их отсюда: если писать без границы,
     * а читать с ней, слишком большой {@code kits.json} проходит запись и роняет декодирование
     * на клиенте — то есть дисконнект без единой строки в серверном логе. Поэтому запись
     * усекает список с варнингом, и админ видит причину.
     */
    static final int MAX_POOL = 128;
    static final int MAX_ATTACHMENT_SLOTS = 16;
    static final int MAX_ATTACHMENTS_PER_SLOT = 128;
    static final int MAX_LOADOUT_ATTACHMENTS = 32;
    /** Текущих ролей восемь, но лимит держим с запасом и общим для записи и чтения. */
    static final int MAX_ROLES = 32;
    /** Слотов снаряжения: четыре брони плюс curios-слоты сборки. */
    static final int MAX_GEAR_SLOTS = 32;
    /** Записей в пуле одного слота снаряжения. */
    static final int MAX_GEAR_ITEMS = 128;
    /** Типов боеприпаса в белом списке одной записи снаряжения. */
    static final int MAX_AMMO_OPTIONS = 32;
    /** SNBT компонентов одной записи снаряжения. */
    static final int MAX_GEAR_NBT = 4096;
    /** Выбранных слотов снаряжения в лоадауте — столько же, сколько слотов в снапшоте. */
    static final int MAX_LOADOUT_GEAR = MAX_GEAR_SLOTS;
    /** Отмеченных одновременно предметов специалиста; ограничение защищает сетевой пакет. */
    static final int MAX_SPECIALIST_ITEMS = MAX_GEAR_ITEMS;

    /**
     * {@code lockReason} — ключ локализации либо пустая строка. {@code requiredRank} —
     * отображаемое имя минимального звания для строки доступности и для подстановки в
     * {@code %s} ключа {@code lockReason}; пусто только у записи без ограничения по званию.
     */
    public record WeaponView(String id, String gunId, String displayName, int magazines,
                             boolean locked, String lockReason, String requiredRank,
                             Map<String, List<AttachmentView>> attachments) {}

    public record AttachmentView(String id, String displayName, boolean locked, String lockReason,
                                 String requiredRank) {}

    /**
     * Запись пула снаряжения: броня или предмет curios-слота. {@code slotId} дублирует ключ
     * карты — так вьюхе не нужно таскать ключ отдельно; по сети он едет один раз, ключом.
     * {@code itemId} и {@code nbt} нужны клиенту, чтобы предпросмотр собрал
     * ровно тот стек, который выдаст сервер (например, с цветом повязки Warborn).
     */
    public record GearView(String slotId, String id, String itemId, String displayName, String nbt,
                           boolean locked, String lockReason, String requiredRank,
                           int ammoCount, String ammoItemId,
                           List<AttachmentView> ammoOptions) {

        public GearView {
            nbt = nbt == null ? "" : nbt;
        }

        /** Совместимость вызовов без NBT и белого списка боеприпасов. */
        public GearView(String slotId, String id, String itemId, String displayName,
                        boolean locked, String lockReason, String requiredRank,
                        int ammoCount, String ammoItemId) {
            this(slotId, id, itemId, displayName, "", locked, lockReason, requiredRank,
                    ammoCount, ammoItemId, List.of());
        }

        /** Совместимость вызовов без NBT. */
        public GearView(String slotId, String id, String itemId, String displayName,
                        boolean locked, String lockReason, String requiredRank,
                        int ammoCount, String ammoItemId, List<AttachmentView> ammoOptions) {
            this(slotId, id, itemId, displayName, "", locked, lockReason, requiredRank,
                    ammoCount, ammoItemId, ammoOptions);
        }
    }

    /**
     * Роль в списке выбора. {@code limit} = -1 — без ограничения; {@code taken} — сколько
     * игроков команды уже держат роль (по сохранённым записям, включая оффлайн).
     * {@code lockReason} — ключ локализации либо пустая строка.
     */
    public record RoleView(String roleId, int taken, int limit, boolean locked, String lockReason,
                           String requiredRank) {

        /** Совместимость вызовов без порога звания роли. */
        public RoleView(String roleId, int taken, int limit, boolean locked, String lockReason) {
            this(roleId, taken, limit, locked, lockReason, "");
        }
    }

    public static KitSnapshot empty() {
        return new KitSnapshot("", List.of(), Loadout.empty(), List.of(), List.of(), Map.of(), false, false);
    }

    public List<WeaponView> pool(String slot) {
        return "sidearm".equalsIgnoreCase(slot) ? sidearm : primary;
    }

    public static void write(RegistryFriendlyByteBuf buf, KitSnapshot snapshot) {
        buf.writeUtf(snapshot.roleId, 64);
        writeRoles(buf, snapshot.roles);
        writeLoadout(buf, snapshot.current);
        writePool(buf, snapshot.primary);
        writePool(buf, snapshot.sidearm);
        writeGear(buf, snapshot.gear);
        buf.writeBoolean(snapshot.hasFixed);
        buf.writeBoolean(snapshot.canEdit);
    }

    public static KitSnapshot read(RegistryFriendlyByteBuf buf) {
        String roleId = buf.readUtf(64);
        List<RoleView> roles = readRoles(buf);
        Loadout current = readLoadout(buf);
        List<WeaponView> primary = readPool(buf);
        List<WeaponView> sidearm = readPool(buf);
        Map<String, List<GearView>> gear = readGear(buf);
        boolean hasFixed = buf.readBoolean();
        boolean canEdit = buf.readBoolean();
        return new KitSnapshot(roleId, roles, current, primary, sidearm, gear, hasFixed, canEdit);
    }

    private static void writeRoles(RegistryFriendlyByteBuf buf, List<RoleView> roles) {
        List<RoleView> clamped = clamp(roles, MAX_ROLES, "роли");
        buf.writeVarInt(clamped.size());
        for (RoleView role : clamped) {
            buf.writeUtf(role.roleId(), 64);
            buf.writeVarInt(Math.max(0, role.taken()));
            buf.writeVarInt(Math.max(-1, role.limit()) + 1);   // -1 (безлимит) едет как 0
            buf.writeBoolean(role.locked());
            buf.writeUtf(role.lockReason(), 128);
            buf.writeUtf(role.requiredRank(), 64);
        }
    }

    private static List<RoleView> readRoles(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_ROLES) throw new IllegalArgumentException("Ролей: " + count);
        List<RoleView> roles = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            roles.add(new RoleView(buf.readUtf(64), buf.readVarInt(), buf.readVarInt() - 1,
                    buf.readBoolean(), buf.readUtf(128), buf.readUtf(64)));
        }
        return roles;
    }

    public static void writeLoadout(RegistryFriendlyByteBuf buf, Loadout loadout) {
        buf.writeUtf(loadout.primaryId(), 64);
        buf.writeUtf(loadout.sidearmId(), 64);
        writeStringMap(buf, loadout.primaryAttachments(), MAX_LOADOUT_ATTACHMENTS, 32, 128, "обвесы лоадаута");
        writeStringMap(buf, loadout.sidearmAttachments(), MAX_LOADOUT_ATTACHMENTS, 32, 128, "обвесы лоадаута");
        // Ключ — id слота (у curios это "curio:<id>", он длиннее ключа обвеса), значение —
        // id записи пула: те же 64 символа, что и у id в самом пуле снаряжения.
        writeStringMap(buf, loadout.gear(), MAX_LOADOUT_GEAR, 64, 64, "снаряжение лоадаута");
        writeStringList(buf, loadout.specialistItems(), MAX_SPECIALIST_ITEMS, 64,
                "предметы специалиста лоадаута");
        // Значение здесь — registry-id патрона, а не id записи пула: длина как у itemId.
        writeStringMap(buf, loadout.ammo(), MAX_LOADOUT_GEAR, 64, 128, "боеприпасы лоадаута");
    }

    public static Loadout readLoadout(RegistryFriendlyByteBuf buf) {
        String primaryId = buf.readUtf(64);
        String sidearmId = buf.readUtf(64);
        Map<String, String> primaryAttachments = readStringMap(buf, MAX_LOADOUT_ATTACHMENTS, 32, 128);
        Map<String, String> sidearmAttachments = readStringMap(buf, MAX_LOADOUT_ATTACHMENTS, 32, 128);
        Map<String, String> gear = readStringMap(buf, MAX_LOADOUT_GEAR, 64, 64);
        List<String> specialistItems = readStringList(buf, MAX_SPECIALIST_ITEMS, 64);
        Map<String, String> ammo = readStringMap(buf, MAX_LOADOUT_GEAR, 64, 128);
        return new Loadout(primaryId, sidearmId, primaryAttachments, sidearmAttachments,
                gear, specialistItems, ammo);
    }

    /**
     * Обрезает список до предела кодека. Общий помощник для обоих снимков подсистемы:
     * усечение с варнингом деградирует некорректный конфиг в неполный список вместо кика клиента.
     */
    static <T> List<T> clamp(List<T> values, int max, String what) {
        if (values.size() <= max) return values;
        Pjmbasemod.LOGGER.warn("Киты: {} — {} записей при пределе пакета {}, список усечён;"
                + " уменьши каталог в kits.json, иначе игрок не увидит остаток", what, values.size(), max);
        return values.subList(0, max);
    }

    /** Пределы передаются параметрами, чтобы чтение брало ровно те же — иначе кодек разъедется. */
    private static void writeStringMap(RegistryFriendlyByteBuf buf, Map<String, String> map,
                                       int max, int keyLength, int valueLength, String what) {
        List<Map.Entry<String, String>> entries = clamp(List.copyOf(map.entrySet()), max, what);
        buf.writeVarInt(entries.size());
        for (Map.Entry<String, String> entry : entries) {
            buf.writeUtf(entry.getKey(), keyLength);
            buf.writeUtf(entry.getValue(), valueLength);
        }
    }

    private static Map<String, String> readStringMap(RegistryFriendlyByteBuf buf, int max,
                                                     int keyLength, int valueLength) {
        int size = buf.readVarInt();
        if (size < 0 || size > max) {
            throw new IllegalArgumentException("Некорректный размер карты: " + size);
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < size; i++) {
            map.put(buf.readUtf(keyLength), buf.readUtf(valueLength));
        }
        return map;
    }

    private static void writeStringList(RegistryFriendlyByteBuf buf, List<String> values,
                                        int max, int valueLength, String what) {
        List<String> clamped = clamp(values, max, what);
        buf.writeVarInt(clamped.size());
        for (String value : clamped) buf.writeUtf(value, valueLength);
    }

    private static List<String> readStringList(RegistryFriendlyByteBuf buf, int max, int valueLength) {
        int size = buf.readVarInt();
        if (size < 0 || size > max) throw new IllegalArgumentException("Некорректный размер списка: " + size);
        List<String> values = new ArrayList<>(size);
        for (int i = 0; i < size; i++) values.add(buf.readUtf(valueLength));
        return values;
    }

    /**
     * Пулы снаряжения по слотам. {@code slotId} самой записи по сети не едет — он один раз
     * пишется ключом карты и восстанавливается из него при чтении.
     */
    private static void writeGear(RegistryFriendlyByteBuf buf, Map<String, List<GearView>> gear) {
        List<Map.Entry<String, List<GearView>>> slots =
                clamp(List.copyOf(gear.entrySet()), MAX_GEAR_SLOTS, "слоты снаряжения");
        buf.writeVarInt(slots.size());
        for (Map.Entry<String, List<GearView>> entry : slots) {
            buf.writeUtf(entry.getKey(), 64);
            List<GearView> list = clamp(entry.getValue(), MAX_GEAR_ITEMS, "пул снаряжения");
            buf.writeVarInt(list.size());
            for (GearView view : list) {
                buf.writeUtf(view.id(), 64);
                buf.writeUtf(view.itemId(), 128);
                buf.writeUtf(view.displayName(), 128);
                buf.writeUtf(view.nbt(), MAX_GEAR_NBT);
                buf.writeBoolean(view.locked());
                buf.writeUtf(view.lockReason(), 128);
                buf.writeUtf(view.requiredRank(), 64);
                buf.writeVarInt(Math.max(0, Math.min(KitGearItem.MAX_AMMO, view.ammoCount())));
                buf.writeUtf(view.ammoItemId(), 128);
                List<AttachmentView> options =
                        clamp(view.ammoOptions(), MAX_AMMO_OPTIONS, "белый список боеприпасов");
                buf.writeVarInt(options.size());
                for (AttachmentView option : options) {
                    buf.writeUtf(option.id(), 128);
                    buf.writeUtf(option.displayName(), 128);
                    buf.writeBoolean(option.locked());
                    buf.writeUtf(option.lockReason(), 128);
                    buf.writeUtf(option.requiredRank(), 64);
                }
            }
        }
    }

    private static Map<String, List<GearView>> readGear(RegistryFriendlyByteBuf buf) {
        int slotCount = buf.readVarInt();
        if (slotCount < 0 || slotCount > MAX_GEAR_SLOTS) {
            throw new IllegalArgumentException("Слотов снаряжения: " + slotCount);
        }
        Map<String, List<GearView>> gear = new LinkedHashMap<>();
        for (int s = 0; s < slotCount; s++) {
            String slotId = buf.readUtf(64);
            int count = buf.readVarInt();
            if (count < 0 || count > MAX_GEAR_ITEMS) {
                throw new IllegalArgumentException("Записей снаряжения в слоте: " + count);
            }
            List<GearView> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                // Аргументы вычисляются слева направо — порядок совпадает с writeGear.
                String id = buf.readUtf(64);
                String itemId = buf.readUtf(128);
                String displayName = buf.readUtf(128);
                String nbt = buf.readUtf(MAX_GEAR_NBT);
                boolean locked = buf.readBoolean();
                String lockReason = buf.readUtf(128);
                String requiredRank = buf.readUtf(64);
                int ammoCount = Math.max(0, Math.min(KitGearItem.MAX_AMMO, buf.readVarInt()));
                String ammoItemId = buf.readUtf(128);
                int optionCount = buf.readVarInt();
                if (optionCount < 0 || optionCount > MAX_AMMO_OPTIONS) {
                    throw new IllegalArgumentException("Типов боеприпаса: " + optionCount);
                }
                List<AttachmentView> options = new ArrayList<>(optionCount);
                for (int a = 0; a < optionCount; a++) {
                    options.add(new AttachmentView(buf.readUtf(128), buf.readUtf(128),
                            buf.readBoolean(), buf.readUtf(128), buf.readUtf(64)));
                }
                list.add(new GearView(slotId, id, itemId, displayName, nbt, locked, lockReason,
                        requiredRank, ammoCount, ammoItemId, options));
            }
            gear.put(slotId, list);
        }
        return gear;
    }

    private static void writePool(RegistryFriendlyByteBuf buf, List<WeaponView> pool) {
        List<WeaponView> clamped = clamp(pool, MAX_POOL, "пул оружия");
        buf.writeVarInt(clamped.size());
        for (WeaponView view : clamped) {
            buf.writeUtf(view.id(), 64);
            buf.writeUtf(view.gunId(), 128);
            buf.writeUtf(view.displayName(), 128);
            buf.writeVarInt(view.magazines());
            buf.writeBoolean(view.locked());
            buf.writeUtf(view.lockReason(), 128);
            buf.writeUtf(view.requiredRank(), 64);
            List<Map.Entry<String, List<AttachmentView>>> slots = clamp(
                    List.copyOf(view.attachments().entrySet()), MAX_ATTACHMENT_SLOTS, "слоты обвесов");
            buf.writeVarInt(slots.size());
            for (Map.Entry<String, List<AttachmentView>> entry : slots) {
                buf.writeUtf(entry.getKey(), 32);
                List<AttachmentView> list =
                        clamp(entry.getValue(), MAX_ATTACHMENTS_PER_SLOT, "обвесы слота");
                buf.writeVarInt(list.size());
                for (AttachmentView attachment : list) {
                    buf.writeUtf(attachment.id(), 128);
                    buf.writeUtf(attachment.displayName(), 128);
                    buf.writeBoolean(attachment.locked());
                    buf.writeUtf(attachment.lockReason(), 128);
                    buf.writeUtf(attachment.requiredRank(), 64);
                }
            }
        }
    }

    private static List<WeaponView> readPool(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_POOL) throw new IllegalArgumentException("Некорректный размер пула: " + count);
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
            if (slotCount < 0 || slotCount > MAX_ATTACHMENT_SLOTS) {
                throw new IllegalArgumentException("Слотов обвесов: " + slotCount);
            }
            Map<String, List<AttachmentView>> attachments = new LinkedHashMap<>();
            for (int s = 0; s < slotCount; s++) {
                String slot = buf.readUtf(32);
                int attachmentCount = buf.readVarInt();
                if (attachmentCount < 0 || attachmentCount > MAX_ATTACHMENTS_PER_SLOT) {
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
