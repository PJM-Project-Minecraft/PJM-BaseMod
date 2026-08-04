package ru.liko.pjmbasemod.common.compat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

import java.util.List;

/**
 * Безопасный опциональный мост к Curios: перечисление слотов игрока и надевание предметов.
 *
 * <p>Слоты не описываются в конфиге — они спрашиваются у самого игрока в рантайме
 * ({@code getCurios()}), потому что состав слотов задают другие моды и он меняется от сборки
 * к сборке.</p>
 *
 * <p>Каждый публичный метод безопасен без мода и отдаёт нейтральное значение: {@code false},
 * пустой список либо ничего не делает — сервер обязан работать без Curios.</p>
 */
public final class CuriosCompat {

    private CuriosCompat() {}

    public static boolean isLoaded() {
        return ModList.get().isLoaded("curios");
    }

    /** Id слотов curios этого игрока в порядке Curios; пусто — мода нет или слотов нет. */
    public static List<String> slotIds(ServerPlayer player) {
        return isLoaded() && player != null ? CuriosHolder.slotIds(player) : List.of();
    }

    /**
     * Надевает предмет в первый свободный слот с этим id.
     * {@code false} — мода нет, слота нет либо все его ячейки заняты (тогда вызывающий
     * сам решает, что делать с предметом; кит уводит его в инвентарь).
     */
    public static boolean equip(ServerPlayer player, String slotId, ItemStack stack) {
        if (!isLoaded() || player == null || slotId == null || slotId.isBlank()) return false;
        if (stack == null || stack.isEmpty()) return false;
        return CuriosHolder.equip(player, slotId, stack);
    }

    /** Опустошает все ячейки слота. Без мода и без такого слота — ничего не делает. */
    public static void clear(ServerPlayer player, String slotId) {
        if (!isLoaded() || player == null || slotId == null || slotId.isBlank()) return;
        CuriosHolder.clear(player, slotId);
    }

    /** Отдельный класс, чтобы classloader не трогал Curios API без установленного мода. */
    private static final class CuriosHolder {

        static List<String> slotIds(ServerPlayer player) {
            return CuriosApi.getCuriosInventory(player)
                    .map(inv -> List.copyOf(inv.getCurios().keySet()))
                    .orElse(List.of());
        }

        static boolean equip(ServerPlayer player, String slotId, ItemStack stack) {
            return CuriosApi.getCuriosInventory(player).map(inv -> {
                ICurioStacksHandler handler = inv.getStacksHandler(slotId).orElse(null);
                if (handler == null) return false;
                IDynamicStackHandler stacks = handler.getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    if (!stacks.getStackInSlot(i).isEmpty()) continue;
                    // setEquippedCurio, а не setStackInSlot: он же обновляет атрибуты и синк.
                    inv.setEquippedCurio(slotId, i, stack);
                    return true;
                }
                return false;
            }).orElse(false);
        }

        static void clear(ServerPlayer player, String slotId) {
            CuriosApi.getCuriosInventory(player).ifPresent(inv -> {
                ICurioStacksHandler handler = inv.getStacksHandler(slotId).orElse(null);
                if (handler == null) return;
                int slots = handler.getStacks().getSlots();
                for (int i = 0; i < slots; i++) {
                    inv.setEquippedCurio(slotId, i, ItemStack.EMPTY);
                }
            });
        }
    }
}
