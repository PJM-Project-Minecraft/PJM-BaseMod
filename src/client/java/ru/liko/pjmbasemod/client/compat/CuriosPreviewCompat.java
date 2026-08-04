package ru.liko.pjmbasemod.client.compat;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Клиентская подмена Curios ровно на один вызов рендера куклы.
 * Благодаря этому родные render-layer'ы модов снаряжения (в том числе WarBorn
 * Renewed) видят черновик кита и рисуют свои настоящие 3D-модели.
 *
 * <p>Мы пишем напрямую в клиентский {@link IDynamicStackHandler}, не зовём
 * {@code setEquippedCurio}: так не срабатывают хуки экипировки и не уходит пакет
 * на сервер. Все ссылки возвращаются в {@link Scope#close()}.</p>
 */
public final class CuriosPreviewCompat {

    private static final Scope NOOP = () -> {};

    private CuriosPreviewCompat() {}

    /**
     * @param gear карта кита {@code curio:<slot> -> stack}; пустой стек очищает
     *             управляемый китом слот на время предпросмотра
     */
    public static Scope begin(LocalPlayer player, Map<String, ItemStack> gear) {
        if (player == null || gear == null || gear.isEmpty() || !ModList.get().isLoaded("curios")) {
            return NOOP;
        }
        return Holder.begin(player, gear);
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    /** Отдельный holder не даёт JVM резолвить типы Curios без установленного мода. */
    private static final class Holder {

        private record Saved(ICurioStacksHandler slot, IDynamicStackHandler handler, List<ItemStack> stacks,
                             List<ItemStack> previousStacks, IDynamicStackHandler cosmetics,
                             List<ItemStack> cosmeticStacks, List<ItemStack> previousCosmeticStacks,
                             List<Boolean> renders) {}

        static Scope begin(LocalPlayer player, Map<String, ItemStack> gear) {
            ICuriosItemHandler inventory = CuriosApi.getCuriosInventory(player).orElse(null);
            if (inventory == null) return NOOP;

            List<Saved> saved = new ArrayList<>();
            try {
                for (Map.Entry<String, ItemStack> entry : gear.entrySet()) {
                    String key = entry.getKey();
                    if (key == null || !key.startsWith("curio:")) continue;
                    ICurioStacksHandler slot = stacks(inventory, key.substring("curio:".length()));
                    if (slot == null || slot.getSlots() == 0) continue;
                    IDynamicStackHandler handler = slot.getStacks();
                    IDynamicStackHandler cosmetics = slot.getCosmeticStacks();

                    List<ItemStack> before = new ArrayList<>(handler.getSlots());
                    List<ItemStack> previous = new ArrayList<>(handler.getSlots());
                    List<ItemStack> beforeCosmetics = new ArrayList<>(cosmetics.getSlots());
                    List<ItemStack> previousCosmetics = new ArrayList<>(cosmetics.getSlots());
                    // Сохраняем весь слот до первой записи в него: если чужой handler
                    // бросит на следующей ячейке, этот слот уже можно полностью вернуть.
                    for (int i = 0; i < handler.getSlots(); i++) {
                        before.add(handler.getStackInSlot(i));
                        previous.add(handler.getPreviousStackInSlot(i));
                    }
                    for (int i = 0; i < cosmetics.getSlots(); i++) {
                        beforeCosmetics.add(cosmetics.getStackInSlot(i));
                        previousCosmetics.add(cosmetics.getPreviousStackInSlot(i));
                    }
                    saved.add(new Saved(slot, handler, before, previous, cosmetics,
                            beforeCosmetics, previousCosmetics, List.copyOf(slot.getRenders())));
                    for (int i = 0; i < handler.getSlots(); i++) handler.setStackInSlot(i, ItemStack.EMPTY);
                    // Косметический стек имеет приоритет над основным; на кадр очищаем его
                    // и форсируем visibility, иначе WarBorn-layer не увидит выбранный рюкзак.
                    for (int i = 0; i < cosmetics.getSlots(); i++) cosmetics.setStackInSlot(i, ItemStack.EMPTY);
                    for (int i = 0; i < slot.getRenders().size(); i++) slot.getRenders().set(i, true);
                    ItemStack selected = entry.getValue();
                    if (selected != null && !selected.isEmpty()) handler.setStackInSlot(0, selected);
                }
            } catch (RuntimeException | LinkageError e) {
                restore(saved);
                throw e;
            }
            if (saved.isEmpty()) return NOOP;
            return () -> restore(saved);
        }

        private static void restore(List<Saved> saved) {
            for (Saved slot : saved) {
                for (int i = 0; i < slot.stacks().size() && i < slot.handler().getSlots(); i++) {
                    try {
                        slot.handler().setStackInSlot(i, slot.stacks().get(i));
                        slot.handler().setPreviousStackInSlot(i, slot.previousStacks().get(i));
                    } catch (RuntimeException | LinkageError e) {
                        // Один сломанный handler не должен помешать вернуть остальные слоты
                        // и ванильную экипировку игрока во внешнем finally.
                        Pjmbasemod.LOGGER.error("Киты: Curios не вернул ячейку {} после 3D-предпросмотра", i, e);
                    }
                }
                for (int i = 0; i < slot.cosmeticStacks().size() && i < slot.cosmetics().getSlots(); i++) {
                    try {
                        slot.cosmetics().setStackInSlot(i, slot.cosmeticStacks().get(i));
                        slot.cosmetics().setPreviousStackInSlot(i, slot.previousCosmeticStacks().get(i));
                    } catch (RuntimeException | LinkageError e) {
                        Pjmbasemod.LOGGER.error("Киты: Curios не вернул косметическую ячейку {}", i, e);
                    }
                }
                // getRenders — живой NonNullList; размер мог измениться уже после снимка.
                for (int i = 0; i < slot.renders().size() && i < slot.slot().getRenders().size(); i++) {
                    try {
                        slot.slot().getRenders().set(i, slot.renders().get(i));
                    } catch (RuntimeException | LinkageError e) {
                        Pjmbasemod.LOGGER.error("Киты: Curios не вернул видимость ячейки {}", i, e);
                    }
                }
            }
        }

        private static ICurioStacksHandler stacks(ICuriosItemHandler inventory, String requested) {
            String normalized = requested.toLowerCase(Locale.ROOT);
            return inventory.getCurios().entrySet().stream()
                    .filter(entry -> entry.getKey().toLowerCase(Locale.ROOT).equals(normalized))
                    .map(Map.Entry::getValue)
                    .findFirst().orElse(null);
        }
    }
}
