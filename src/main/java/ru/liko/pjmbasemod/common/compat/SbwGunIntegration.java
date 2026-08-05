package ru.liko.pjmbasemod.common.compat;

import com.atsuishio.superbwarfare.data.gun.GunData;
import com.atsuishio.superbwarfare.data.gun.GunProp;
import com.atsuishio.superbwarfare.item.gun.GunItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Прямые compileOnly-вызовы SuperbWarfare. Использовать только через {@link SbwGunCompat}. */
final class SbwGunIntegration {

    private SbwGunIntegration() {}

    static boolean isGun(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof GunItem;
    }

    static ItemStack ammoForGun(ItemStack gun) {
        if (!isGun(gun)) return ItemStack.EMPTY;
        ItemStack ammo = GunData.from(gun).selectedAmmoConsumer().stack();
        if (ammo == null || ammo.isEmpty()) return ItemStack.EMPTY;
        ItemStack copy = ammo.copy();
        copy.setCount(1);
        return copy;
    }

    static List<ItemStack> ammoOptions(ItemStack gun) {
        if (!isGun(gun)) return List.of();
        List<ItemStack> options = new ArrayList<>();
        Set<Item> seen = new LinkedHashSet<>();
        for (var consumer : GunData.from(gun).get(GunProp.AMMO_CONSUMER)) {
            ItemStack ammo = consumer.stack();
            if (ammo == null || ammo.isEmpty() || !seen.add(ammo.getItem())) continue;
            ItemStack copy = ammo.copy();
            copy.setCount(1);
            options.add(copy);
        }
        return options;
    }

    static boolean isAmmo(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        for (Item item : BuiltInRegistries.ITEM) {
            if (!(item instanceof GunItem)) continue;
            GunData data = GunData.from(new ItemStack(item));
            // У одного ствола могут быть альтернативные AmmoType. Проверка только
            // selectedAmmoConsumer() пропускала невыбранную ракету и разрешала ей hotbar.
            for (var consumer : data.get(GunProp.AMMO_CONSUMER)) {
                ItemStack ammo = consumer.stack();
                if (ammo != null && !ammo.isEmpty()
                        && ItemStack.isSameItemSameComponents(stack, ammo)) return true;
            }
        }
        return false;
    }
}
