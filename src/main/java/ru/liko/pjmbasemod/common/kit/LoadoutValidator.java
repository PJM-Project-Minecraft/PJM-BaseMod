package ru.liko.pjmbasemod.common.kit;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Приводит сохранённый лоадаут в соответствие с текущим китом и правами игрока.
 *
 * <p>Инвариант: реестр — единственный источник правды. Недоступная запись не приводит
 * к отказу в выдаче, а молча заменяется первой доступной. Так админ может резать пул
 * и менять {@code minRank}, не ломая сохранённые лоадауты игроков, а сброс звания после
 * вайпа не оставляет игрока с элитной винтовкой.</p>
 */
public final class LoadoutValidator {

    private LoadoutValidator() {}

    public static Loadout validate(KitDefinition kit, Loadout saved, KitAccess access) {
        Loadout source = saved == null ? Loadout.empty() : saved;
        KitDefinition definition = kit == null ? KitDefinition.empty("") : kit;

        KitWeapon primary = resolve(definition, "primary", source.primaryId(), access);
        KitWeapon sidearm = resolve(definition, "sidearm", source.sidearmId(), access);

        // Обвесы сохраняются только если ствол остался прежним: прицел от удалённого
        // ствола на подставленном по фоллбэку — не то, что игрок выбирал.
        boolean primaryKept = primary != null && primary.id().equals(source.primaryId());
        boolean sidearmKept = sidearm != null && sidearm.id().equals(source.sidearmId());

        return new Loadout(
                primary == null ? "" : primary.id(),
                sidearm == null ? "" : sidearm.id(),
                primaryKept ? validAttachments(primary, source.primaryAttachments(), access) : Map.of(),
                sidearmKept ? validAttachments(sidearm, source.sidearmAttachments(), access) : Map.of());
    }

    /** Сохранённая запись, если она ещё доступна; иначе первая доступная в пуле. */
    private static KitWeapon resolve(KitDefinition kit, String slot, String savedId, KitAccess access) {
        KitWeapon saved = kit.weapon(slot, savedId);
        if (saved != null && available(saved, access)) return saved;
        return firstAvailable(kit.pool(slot), access);
    }

    /** Первая запись пула, доступная игроку; {@code null} — доступных нет. */
    public static KitWeapon firstAvailable(List<KitWeapon> pool, KitAccess access) {
        if (pool == null) return null;
        for (KitWeapon weapon : pool) {
            if (available(weapon, access)) return weapon;
        }
        return null;
    }

    private static boolean available(KitWeapon weapon, KitAccess access) {
        return access.rankOk(weapon.minRank()) && access.teamOk(weapon);
    }

    /** Оставляет только обвесы из белого списка, проходящие по званию и совместимые со стволом. */
    private static Map<String, String> validAttachments(KitWeapon weapon,
                                                        Map<String, String> chosen,
                                                        KitAccess access) {
        Map<String, String> result = new LinkedHashMap<>();
        chosen.forEach((slot, attachmentId) -> {
            KitAttachment attachment = weapon.attachment(slot, attachmentId);
            if (attachment == null) return;
            if (!access.rankOk(attachment.minRank())) return;
            if (!access.attachmentFits(weapon.gunId(), attachment.id())) return;
            result.put(slot, attachment.id());
        });
        return Map.copyOf(result);
    }
}
