package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.kit.KitAdminSnapshot;

/**
 * C→S: одно действие редактора китов. Сервер применяет его, пишет {@code kits.json}
 * и отвечает свежим снапшотом — поэтому кнопки «Сохранить» в редакторе нет.
 *
 * <p>{@code weaponId} — <b>цель</b> действия, {@code selectedId} — <b>текущий выбор</b> админа.
 * Для кнопок {@code ↑}/{@code ↓}/{@code ✕} это разные записи: они действуют на свою строку
 * списка, а выбранной должна остаться прежняя. Выбор проставляет клиент одним местом
 * ({@code withSelection}), фабрики его не требуют.</p>
 */
public record KitAdminActionPacket(Action action, String roleId, String slot,
                                   String weaponId, String field, String value, int amount,
                                   String selectedId)
        implements CustomPacketPayload {

    public enum Action {
        /** Открыть редактор. */                    OPEN,
        /** Переключить редактируемую роль. */      SELECT_ROLE,
        /** Переключить слот и/или выбранную запись. */ SELECT_WEAPON,
        /** Добавить пустую запись в слот. */       ADD_WEAPON,
        /** Удалить запись. */                      REMOVE_WEAPON,
        /** Сдвинуть запись в списке на amount. */  MOVE_WEAPON,
        /** Записать поле записи. */                SET_FIELD,
        /** Взять ствол из руки в запись. */        CAPTURE_FROM_HAND,
        /** Включить/выключить обвес в белом списке. */ TOGGLE_ATTACHMENT,
        /** Звание для обвеса. */                   SET_ATTACHMENT_RANK,
        /** Ключ доступа для обвеса. */             SET_ATTACHMENT_PERMISSION,
        /** Включить/выключить тип боеприпаса. */   TOGGLE_AMMO,
        /** Звание для типа боеприпаса. */          SET_AMMO_RANK
    }

    public static final Type<KitAdminActionPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "kit_admin_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, KitAdminActionPacket> STREAM_CODEC =
            StreamCodec.of(KitAdminActionPacket::write, KitAdminActionPacket::read);

    private static void write(RegistryFriendlyByteBuf buf, KitAdminActionPacket packet) {
        buf.writeEnum(packet.action);
        buf.writeUtf(packet.roleId, 64);
        buf.writeUtf(packet.slot, 32);
        buf.writeUtf(packet.weaponId, 64);
        buf.writeUtf(packet.field, 64);
        // value несёт и SNBT записи — потолок общий с полем nbt снапшота.
        buf.writeUtf(packet.value, KitAdminSnapshot.MAX_NBT);
        buf.writeVarInt(packet.amount);
        buf.writeUtf(packet.selectedId, 64);
    }

    private static KitAdminActionPacket read(RegistryFriendlyByteBuf buf) {
        return new KitAdminActionPacket(buf.readEnum(Action.class), buf.readUtf(64), buf.readUtf(32),
                buf.readUtf(64), buf.readUtf(64), buf.readUtf(KitAdminSnapshot.MAX_NBT),
                buf.readVarInt(), buf.readUtf(64));
    }

    /** Копия с текущим выбором админа: клиент штампует его в каждый исходящий пакет. */
    public KitAdminActionPacket withSelection(String selected) {
        return new KitAdminActionPacket(action, roleId, slot, weaponId, field, value, amount,
                selected == null ? "" : selected);
    }

    public static KitAdminActionPacket open() {
        return new KitAdminActionPacket(Action.OPEN, "", "", "", "", "", 0, "");
    }

    public static KitAdminActionPacket selectRole(String roleId, String slot) {
        return new KitAdminActionPacket(Action.SELECT_ROLE, roleId, slot, "", "", "", 0, "");
    }

    /** Смена слота и/или выбранной записи: конфиг не правит, но снимок нужен новый —
     *  кандидаты обвесов сервер шлёт только для выбранной строки. */
    public static KitAdminActionPacket selectWeapon(String roleId, String slot, String weaponId) {
        return new KitAdminActionPacket(Action.SELECT_WEAPON, roleId, slot, weaponId, "", "", 0, "");
    }

    public static KitAdminActionPacket addWeapon(String roleId, String slot) {
        return new KitAdminActionPacket(Action.ADD_WEAPON, roleId, slot, "", "", "", 0, "");
    }

    public static KitAdminActionPacket removeWeapon(String roleId, String slot, String weaponId) {
        return new KitAdminActionPacket(Action.REMOVE_WEAPON, roleId, slot, weaponId, "", "", 0, "");
    }

    public static KitAdminActionPacket moveWeapon(String roleId, String slot, String weaponId, int delta) {
        return new KitAdminActionPacket(Action.MOVE_WEAPON, roleId, slot, weaponId, "", "", delta, "");
    }

    public static KitAdminActionPacket setField(String roleId, String slot, String weaponId,
                                                String field, String value) {
        return new KitAdminActionPacket(Action.SET_FIELD, roleId, slot, weaponId, field, value, 0, "");
    }

    public static KitAdminActionPacket captureFromHand(String roleId, String slot, String weaponId) {
        return new KitAdminActionPacket(Action.CAPTURE_FROM_HAND, roleId, slot, weaponId, "", "", 0, "");
    }

    public static KitAdminActionPacket toggleAttachment(String roleId, String slot, String weaponId,
                                                        String attachSlot, String attachmentId) {
        return new KitAdminActionPacket(Action.TOGGLE_ATTACHMENT, roleId, slot, weaponId,
                attachSlot, attachmentId, 0, "");
    }

    public static KitAdminActionPacket setAttachmentRank(String roleId, String slot, String weaponId,
                                                         String attachmentId, String rankId) {
        return new KitAdminActionPacket(Action.SET_ATTACHMENT_RANK, roleId, slot, weaponId,
                attachmentId, rankId, 0, "");
    }

    public static KitAdminActionPacket setAttachmentPermission(String roleId, String slot, String weaponId,
                                                               String attachmentId, String permission) {
        return new KitAdminActionPacket(Action.SET_ATTACHMENT_PERMISSION, roleId, slot, weaponId,
                attachmentId, permission, 0, "");
    }

    /** Тот же белый список, что у обвесов, но для типов боеприпаса записи снаряжения. */
    public static KitAdminActionPacket toggleAmmo(String roleId, String slot, String gearId,
                                                  String ammoItemId) {
        return new KitAdminActionPacket(Action.TOGGLE_AMMO, roleId, slot, gearId,
                ammoItemId, "", 0, "");
    }

    public static KitAdminActionPacket setAmmoRank(String roleId, String slot, String gearId,
                                                   String ammoItemId, String rankId) {
        return new KitAdminActionPacket(Action.SET_AMMO_RANK, roleId, slot, gearId,
                ammoItemId, rankId, 0, "");
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
