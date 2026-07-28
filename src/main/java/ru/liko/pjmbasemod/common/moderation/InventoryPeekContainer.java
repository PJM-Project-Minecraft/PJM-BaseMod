package ru.liko.pjmbasemod.common.moderation;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.CuriosApi;

/**
 * Живое зеркало инвентаря игрока в виде {@link Container} на 54 слота (6 рядов сундука):
 * 0–35 — основной инвентарь, 36–39 — броня, 40 — offhand, 41–44 — пустой хвост,
 * 45–53 — слоты Curios (рюкзак, аксессуары), если мод установлен.
 * Открывается админу как ванильное меню {@code GENERIC_9x6} — клиентского кода не требуется.
 * Правки идут прямо в инвентарь цели (админ может изъять контрабанду).
 */
public final class InventoryPeekContainer implements Container {

    /** Реальных слотов у ванильного {@link Inventory}: 36 + 4 брони + 1 offhand. */
    private static final int REAL = 41;
    /** Первый слот последнего ряда — под Curios. */
    private static final int CURIO_START = 45;
    /** 6 рядов сундука. */
    private static final int SIZE = 54;

    private final ServerPlayer target;
    private final Inventory inv;
    /** Живой хендлер надетых curio-предметов; null — мод не установлен. */
    @Nullable
    private final IItemHandlerModifiable curios;

    public InventoryPeekContainer(ServerPlayer target) {
        this.target = target;
        this.inv = target.getInventory();
        this.curios = ModList.get().isLoaded("curios") ? CuriosHolder.handler(target) : null;
    }

    /** Отдельный класс, чтобы classloader не трогал Curios API без установленного мода. */
    private static final class CuriosHolder {
        @Nullable
        static IItemHandlerModifiable handler(ServerPlayer player) {
            return CuriosApi.getCuriosInventory(player)
                    .map(inv -> inv.getEquippedCurios()).orElse(null);
        }
    }

    /**
     * Индекс в хендлере Curios или -1. ponytail: показываем первые 9 слотов (один ряд) —
     * если у сборки их больше, поднять до двух рядов (SIZE 63 меню не бывает, нужен свой Screen).
     */
    private int curioIndex(int slot) {
        if (curios == null || slot < CURIO_START) return -1;
        int index = slot - CURIO_START;
        return index < curios.getSlots() ? index : -1;
    }

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < REAL; i++) {
            if (!inv.getItem(i).isEmpty()) return false;
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        if (slot < REAL) return inv.getItem(slot);
        int curio = curioIndex(slot);
        return curio < 0 ? ItemStack.EMPTY : curios.getStackInSlot(curio);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot < REAL) return inv.removeItem(slot, amount);
        int curio = curioIndex(slot);
        return curio < 0 ? ItemStack.EMPTY : curios.extractItem(curio, amount, false);
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot < REAL) return inv.removeItemNoUpdate(slot);
        int curio = curioIndex(slot);
        if (curio < 0) return ItemStack.EMPTY;
        ItemStack stack = curios.getStackInSlot(curio);
        curios.setStackInSlot(curio, ItemStack.EMPTY);
        return stack;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot < REAL) {
            inv.setItem(slot, stack);
            return;
        }
        int curio = curioIndex(slot);
        if (curio >= 0) curios.setStackInSlot(curio, stack);
    }

    @Override
    public void setChanged() {
        inv.setChanged();
    }

    /** Пока цель онлайн — меню валидно; на дисконнекте entity удаляется и меню закрывается само. */
    @Override
    public boolean stillValid(Player player) {
        return !target.isRemoved();
    }

    /**
     * Хвостовые 41–44 не принимают предметы — иначе они уходили бы в никуда.
     * В curio-слот кладём только то, что Curios считает для него допустимым.
     */
    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (slot < REAL) return true;
        int curio = curioIndex(slot);
        return curio >= 0 && curios.isItemValid(curio, stack);
    }

    /** Не даём «очистить» через меню — это стёрло бы инвентарь игрока целиком. */
    @Override
    public void clearContent() {
    }
}
