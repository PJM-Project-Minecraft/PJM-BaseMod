package ru.liko.pjmbasemod.common.compat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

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

    /**
     * Id слотов curios этого игрока в порядке Curios, приведённые к нижнему регистру;
     * пусто — мода нет или слотов нет.
     *
     * <p>Регистр нормализуется, потому что ключи кита ({@code curio:<id>}) конфиг опускает
     * в нижний принудительно: слот, зарегистрированный сборкой как {@code Back}, иначе молча
     * не совпал бы с конфигом и исчез из меню. Обратно к настоящему регистру
     * {@link #equip} и {@link #clear} приводят сами.</p>
     */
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

    /**
     * Лежит ли уже в слоте предмет того же типа, что {@code sample}.
     *
     * <p>Сравнение по самому предмету, а не по равенству стеков: у надетого экземпляра NBT
     * успел измениться (в рюкзак сложили вещи), и полное сравнение всегда давало бы «не равны».</p>
     */
    public static boolean holds(ServerPlayer player, String slotId, ItemStack sample) {
        if (!isLoaded() || player == null || slotId == null || slotId.isBlank()) return false;
        if (sample == null || sample.isEmpty()) return false;
        return CuriosHolder.holds(player, slotId, sample);
    }

    /** Есть ли хотя бы один предмет в ячейках указанного Curios-слота. */
    public static boolean occupied(ServerPlayer player, String slotId) {
        if (!isLoaded() || player == null || slotId == null || slotId.isBlank()) return false;
        return CuriosHolder.occupied(player, slotId);
    }

    /**
     * Опустошает ячейки слота, кроме тех, чьё содержимое проходит по {@code keep}.
     * Без мода и без такого слота — ничего не делает.
     *
     * @param keep предмет, который остаётся на месте ({@code null} — очищать всё)
     */
    public static void clear(ServerPlayer player, String slotId, @Nullable Predicate<ItemStack> keep) {
        if (!isLoaded() || player == null || slotId == null || slotId.isBlank()) return;
        CuriosHolder.clear(player, slotId, keep == null ? stack -> false : keep);
    }

    /** Отдельный класс, чтобы classloader не трогал Curios API без установленного мода. */
    private static final class CuriosHolder {

        static List<String> slotIds(ServerPlayer player) {
            return CuriosApi.getCuriosInventory(player)
                    .map(inv -> inv.getCurios().keySet().stream()
                            .map(id -> id.toLowerCase(Locale.ROOT))
                            .toList())
                    .orElse(List.of());
        }

        static boolean equip(ServerPlayer player, String slotId, ItemStack stack) {
            return CuriosApi.getCuriosInventory(player).map(inv -> {
                String real = realSlot(inv, slotId);
                if (real == null) return false;
                IDynamicStackHandler stacks = inv.getStacksHandler(real).orElseThrow().getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    if (!stacks.getStackInSlot(i).isEmpty()) continue;
                    // setEquippedCurio, а не setStackInSlot: он же обновляет атрибуты и синк.
                    inv.setEquippedCurio(real, i, stack);
                    return true;
                }
                return false;
            }).orElse(false);
        }

        static boolean holds(ServerPlayer player, String slotId, ItemStack sample) {
            return CuriosApi.getCuriosInventory(player).map(inv -> {
                String real = realSlot(inv, slotId);
                if (real == null) return false;
                IDynamicStackHandler stacks = inv.getStacksHandler(real).orElseThrow().getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    if (stacks.getStackInSlot(i).is(sample.getItem())) return true;
                }
                return false;
            }).orElse(false);
        }

        static boolean occupied(ServerPlayer player, String slotId) {
            return CuriosApi.getCuriosInventory(player).map(inv -> {
                String real = realSlot(inv, slotId);
                if (real == null) return false;
                IDynamicStackHandler stacks = inv.getStacksHandler(real).orElseThrow().getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    if (!stacks.getStackInSlot(i).isEmpty()) return true;
                }
                return false;
            }).orElse(false);
        }

        static void clear(ServerPlayer player, String slotId, Predicate<ItemStack> keep) {
            CuriosApi.getCuriosInventory(player).ifPresent(inv -> {
                String real = realSlot(inv, slotId);
                if (real == null) return;
                IDynamicStackHandler stacks = inv.getStacksHandler(real).orElseThrow().getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    ItemStack stack = stacks.getStackInSlot(i);
                    if (stack.isEmpty() || keep.test(stack)) continue;
                    inv.setEquippedCurio(real, i, ItemStack.EMPTY);
                }
            });
        }

        /**
         * Настоящий id слота в регистре Curios; {@code null} — такого слота у игрока нет.
         * Наружу id уходят в нижнем регистре ({@link #slotIds}), а API Curios различает
         * регистр — поэтому обратный поиск нечувствителен к нему.
         */
        @Nullable
        static String realSlot(ICuriosItemHandler inv, String slotId) {
            if (inv.getStacksHandler(slotId).isPresent()) return slotId;
            for (String key : inv.getCurios().keySet()) {
                if (key.equalsIgnoreCase(slotId)) return key;
            }
            return null;
        }
    }
}
