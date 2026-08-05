package ru.liko.pjmbasemod.common.compat;

import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

import java.util.List;

/**
 * Безопасный опциональный мост к ручному оружию SuperbWarfare.
 * Все сигнатуры состоят только из ванильных типов, а прямые ссылки на классы SBW
 * изолированы в {@link SbwGunIntegration}.
 */
public final class SbwGunCompat {

    private SbwGunCompat() {}

    public static boolean isLoaded() {
        return ModList.get().isLoaded("superbwarfare");
    }

    /** Является ли стек ручным оружием SuperbWarfare. */
    public static boolean isGun(ItemStack stack) {
        return isLoaded() && SbwGunIntegration.isGun(stack);
    }

    /**
     * Шаблон боеприпаса выбранного типа оружия. SuperbWarfare сам описывает его через
     * {@code GunData.selectedAmmoConsumer()}, поэтому работают и патроны, и ракеты.
     */
    public static ItemStack ammoForGun(ItemStack gun) {
        return isLoaded() ? SbwGunIntegration.ammoForGun(gun) : ItemStack.EMPTY;
    }

    /**
     * Все типы боеприпаса, которые принимает этот ствол — по одному шаблонному стеку на тип,
     * без повторов. У РПГ и ПТУР их несколько, и белый список кита строится именно по ним:
     * ввести id ракеты руками админ не может, а несовместимый тип ствол просто не примет.
     */
    public static List<ItemStack> ammoOptions(ItemStack gun) {
        return isLoaded() ? SbwGunIntegration.ammoOptions(gun) : List.of();
    }

    /** Является ли стек боеприпасом хотя бы одного зарегистрированного оружия SBW. */
    public static boolean isAmmo(ItemStack stack) {
        return isLoaded() && SbwGunIntegration.isAmmo(stack);
    }
}
