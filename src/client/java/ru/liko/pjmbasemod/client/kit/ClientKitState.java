package ru.liko.pjmbasemod.client.kit;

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

    private ClientKitState() {}

    public static KitSnapshot snapshot() { return snapshot; }

    public static Loadout draft() { return draft; }

    public static void setDraft(Loadout loadout) {
        draft = loadout == null ? Loadout.empty() : loadout;
    }

    /** Принять снимок с сервера: черновик сбрасывается на сохранённый выбор. */
    public static void update(KitSnapshot incoming) {
        snapshot = incoming == null ? KitSnapshot.empty() : incoming;
        draft = snapshot.current();
    }

    public static void reset() {
        snapshot = KitSnapshot.empty();
        draft = Loadout.empty();
    }
}
