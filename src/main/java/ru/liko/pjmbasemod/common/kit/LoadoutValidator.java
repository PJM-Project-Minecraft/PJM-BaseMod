package ru.liko.pjmbasemod.common.kit;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Приводит сохранённый лоадаут в соответствие с текущим китом и правами игрока.
 *
 * <p>Инвариант оружия: реестр — единственный источник правды. Недоступная запись не приводит
 * к отказу в выдаче, а молча заменяется первой доступной. Так админ может резать пул
 * и менять {@code minRank}, не ломая сохранённые лоадауты игроков, а сброс звания после
 * вайпа не оставляет игрока с элитной винтовкой.</p>
 *
 * <p>Снаряжение (броня, curios) валидируется теми же правилами доступа. Обычный
 * недоступный или несуществующий выбор даёт пустой слот: «без шлема» — законно.
 * Исключение — обязательные слоты из {@link KitGearRules}: для них пустой или устаревший
 * выбор заменяется первой доступной записью пула.</p>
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

        Map<String, String> gear = validGear(definition, source.gear(), access);
        List<String> specialistItems = validSpecialistItems(definition, source.specialistItems(), access);
        return new Loadout(
                primary == null ? "" : primary.id(),
                sidearm == null ? "" : sidearm.id(),
                primaryKept ? validAttachments(primary, source.primaryAttachments(), access) : Map.of(),
                sidearmKept ? validAttachments(sidearm, source.sidearmAttachments(), access) : Map.of(),
                gear,
                specialistItems,
                validAmmo(definition, gear, specialistItems, source.ammo(), access));
    }

    /**
     * Тип боеприпаса выбранного снаряжения. В отличие от снаряжения фоллбэк здесь есть, как у
     * оружия: пустой слот патрона означал бы ствол без боезапаса, а это не выбор игрока, а
     * поломка. Недоступный по званию или исчезнувший из белого списка тип падает на первый
     * доступный; слоты без белого списка сюда не попадают вовсе — там патрон определяет оружие.
     */
    private static Map<String, String> validAmmo(KitDefinition kit, Map<String, String> gear,
                                                 List<String> specialistItems,
                                                 Map<String, String> chosen, KitAccess access) {
        Map<String, String> result = new LinkedHashMap<>();
        gear.forEach((slot, itemId) -> {
            KitGearItem item = kit.gearItem(slot, itemId);
            if (item == null || item.ammo().isEmpty()) return;
            KitAttachment saved = item.ammoOption(chosen.get(slot));
            if (saved != null && access.rankOk(saved.minRank())
                    && access.permissionOk(saved.permission())) {
                result.put(slot, saved.id());
                return;
            }
            for (KitAttachment option : item.ammo()) {
                if (!access.rankOk(option.minRank())) continue;
                if (!access.permissionOk(option.permission())) continue;
                result.put(slot, option.id());
                return;
            }
        });
        // У нескольких предметов специалиста белый список боеприпасов пока общий для карточки
        // слота, поэтому выбор типа патрона применяется к первому выбранному предмету; остальные
        // получают безопасный дефолт от своего оружия при выдаче.
        if (!specialistItems.isEmpty()) {
            KitGearItem item = kit.gearItem(KitManager.CLASS_ITEM_SLOT, specialistItems.getFirst());
            if (item != null && !item.ammo().isEmpty()) {
                KitAttachment saved = item.ammoOption(chosen.get(KitManager.CLASS_ITEM_SLOT));
                if (saved != null && access.rankOk(saved.minRank()) && access.permissionOk(saved.permission())) {
                    result.put(KitManager.CLASS_ITEM_SLOT, saved.id());
                } else {
                    for (KitAttachment option : item.ammo()) {
                        if (access.rankOk(option.minRank()) && access.permissionOk(option.permission())) {
                            result.put(KitManager.CLASS_ITEM_SLOT, option.id());
                            break;
                        }
                    }
                }
            }
        }
        return Map.copyOf(result);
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
        return access.rankOk(weapon.minRank()) && access.teamOk(weapon)
                && access.permissionOk(weapon.permission());
    }

    /** Снаряжение по слотам; обязательные слоты получают фоллбэк на первую доступную запись. */
    private static Map<String, String> validGear(KitDefinition kit, Map<String, String> chosen, KitAccess access) {
        Map<String, String> result = new LinkedHashMap<>();
        kit.gear().forEach((slot, pool) -> {
            String itemId = chosen.get(slot);
            KitGearItem item = kit.gearItem(slot, itemId);
            if (item != null && availableGear(item, access)) {
                result.put(slot, item.id());
                return;
            }
            if (!KitGearRules.requiresSelection(slot)) return;
            KitGearItem fallback = firstAvailableGear(pool, access);
            if (fallback != null) result.put(slot, fallback.id());
        });
        return Map.copyOf(result);
    }

    /** Первая доступная запись обязательного слота; {@code null}, если админ не настроил ни одной. */
    private static KitGearItem firstAvailableGear(List<KitGearItem> pool, KitAccess access) {
        if (pool == null) return null;
        for (KitGearItem item : pool) {
            if (availableGear(item, access)) return item;
        }
        return null;
    }

    /** Предметы специалиста — единственный пул снаряжения, из которого разрешены несколько отметок. */
    private static List<String> validSpecialistItems(KitDefinition kit, List<String> chosen, KitAccess access) {
        List<String> result = new java.util.ArrayList<>();
        if (chosen == null) return List.of();
        for (String itemId : chosen) {
            KitGearItem item = kit.gearItem(KitManager.CLASS_ITEM_SLOT, itemId);
            if (item != null && availableGear(item, access)) result.add(item.id());
        }
        return List.copyOf(result);
    }

    private static boolean availableGear(KitGearItem gear, KitAccess access) {
        return access.rankOk(gear.minRank()) && access.teamOk(gear)
                && access.permissionOk(gear.permission());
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
            if (!access.permissionOk(attachment.permission())) return;
            if (!access.attachmentFits(weapon.gunId(), attachment.id())) return;
            result.put(slot, attachment.id());
        });
        return Map.copyOf(result);
    }
}
