package ru.liko.pjmbasemod.client.kit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import ru.liko.pjmbasemod.common.kit.KitSnapshot;
import ru.liko.pjmbasemod.common.kit.Loadout;

/**
 * Клиентское зеркало снимка кита плюс черновик выбора игрока.
 *
 * <p>Черновик правится локально по кликам и уходит на сервер одним пакетом по
 * «Экипировать» — сервер всё равно ревалидирует его целиком.</p>
 */
public final class ClientKitState {

    private static volatile KitSnapshot snapshot = KitSnapshot.empty();
    private static volatile Loadout draft = Loadout.empty();
    private static volatile boolean menuAvailable;

    private ClientKitState() {}

    public static KitSnapshot snapshot() { return snapshot; }

    public static Loadout draft() { return draft; }

    public static boolean menuAvailable() { return menuAvailable; }

    public static void setMenuAvailable(boolean available) { menuAvailable = available; }

    public static void setDraft(Loadout loadout) {
        draft = loadout == null ? Loadout.empty() : loadout;
    }

    /**
     * Принять снимок с сервера и наложить локальные сборки текущего игрока для этой роли.
     * Сам сервер по-прежнему остаётся источником пулов, ограничений и выбранных стволов.
     */
    public static void update(KitSnapshot incoming) {
        snapshot = incoming == null ? KitSnapshot.empty() : incoming;
        LocalPlayer player = Minecraft.getInstance().player;
        draft = player == null ? snapshot.current() : ClientWeaponBuilds.applySnapshot(
                player.getUUID(), player.getName().getString(), snapshot);
    }

    /** Выбрать ствол и восстановить его сборку для текущих игрока и класса. */
    public static void selectWeapon(String slot, KitSnapshot.WeaponView weapon) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            draft = draft.withWeapon(slot, weapon.id());
            return;
        }
        draft = ClientWeaponBuilds.selectWeapon(player.getUUID(), player.getName().getString(),
                snapshot.roleId(), draft, slot, weapon);
    }

    /** Изменить обвес и сразу сохранить полную сборку выбранного ствола на клиенте. */
    public static void setAttachment(String weaponSlot, KitSnapshot.WeaponView weapon,
                                     String attachmentSlot, String attachmentId) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            draft = draft.withAttachment(weaponSlot, attachmentSlot, attachmentId);
            return;
        }
        draft = ClientWeaponBuilds.setAttachment(player.getUUID(), player.getName().getString(),
                snapshot.roleId(), draft, weaponSlot, weapon, attachmentSlot, attachmentId);
    }

    /** Код текущей сборки, пригодный для отправки другому игроку. */
    public static String exportWeaponBuild(String weaponSlot, KitSnapshot.WeaponView weapon) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return "";
        return ClientWeaponBuilds.exportCode(player.getUUID(), player.getName().getString(),
                snapshot.roleId(), draft, weaponSlot, weapon);
    }

    /** Импортировать код в совпадающие текущие класс и оружие. */
    public static ClientWeaponBuilds.ImportResult importWeaponBuild(
            String weaponSlot, KitSnapshot.WeaponView weapon, String code) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return new ClientWeaponBuilds.ImportResult(
                    ClientWeaponBuilds.ImportStatus.INVALID_CODE, draft, 0, 0);
        }
        ClientWeaponBuilds.ImportResult result = ClientWeaponBuilds.importCode(
                player.getUUID(), player.getName().getString(), snapshot.roleId(),
                draft, weaponSlot, weapon, code);
        if (result.success()) draft = result.loadout();
        return result;
    }

    public static void reset() {
        snapshot = KitSnapshot.empty();
        draft = Loadout.empty();
        menuAvailable = false;
    }
}
