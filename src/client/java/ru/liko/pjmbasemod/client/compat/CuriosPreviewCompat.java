package ru.liko.pjmbasemod.client.compat;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.HashMap;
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
     *             соответствующий слот на время предпросмотра. Остальные Curios-слоты
     *             тоже временно очищаются: кукла должна показывать кит, а не реально
     *             надетые на игрока предметы, которых в этом ките нет.
     */
    public static Scope begin(LocalPlayer player, Map<String, ItemStack> gear) {
        if (player == null || gear == null || !ModList.get().isLoaded("curios")) {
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

            Map<String, ItemStack> selected = new HashMap<>();
            for (Map.Entry<String, ItemStack> entry : gear.entrySet()) {
                String key = entry.getKey();
                if (key == null || !key.startsWith("curio:")) continue;
                ItemStack stack = entry.getValue();
                selected.put(key.substring("curio:".length()).toLowerCase(Locale.ROOT),
                        stack == null ? ItemStack.EMPTY : stack);
            }

            List<Saved> saved = new ArrayList<>();
            try {
                // WarBorn ищет броню через CuriosApi.findCurios(entity, ...), то есть видит
                // все реальные слоты сущности. Поэтому очищаем весь Curios-инвентарь, а не
                // только слоты, перечисленные в ките, и затем ставим выбранный черновик.
                for (Map.Entry<String, ICurioStacksHandler> entry : inventory.getCurios().entrySet()) {
                    ICurioStacksHandler slot = entry.getValue();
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
                    for (int i = 0; i < handler.getSlots(); i++) {
                        handler.setStackInSlot(i, ItemStack.EMPTY);
                        handler.setPreviousStackInSlot(i, ItemStack.EMPTY);
                    }
                    // Косметический стек имеет приоритет над основным; на кадр очищаем его
                    // и форсируем visibility, иначе WarBorn-layer не увидит выбранный рюкзак.
                    for (int i = 0; i < cosmetics.getSlots(); i++) {
                        cosmetics.setStackInSlot(i, ItemStack.EMPTY);
                        cosmetics.setPreviousStackInSlot(i, ItemStack.EMPTY);
                    }
                    for (int i = 0; i < slot.getRenders().size(); i++) slot.getRenders().set(i, true);
                    ItemStack selectedStack = selected.get(entry.getKey().toLowerCase(Locale.ROOT));
                    if (selectedStack != null && !selectedStack.isEmpty()) {
                        handler.setStackInSlot(0, selectedStack);
                        handler.setPreviousStackInSlot(0, selectedStack);
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                restore(saved);
                throw e;
            }
            invalidateWarbornPreview(player);
            if (saved.isEmpty()) return NOOP;
            return () -> {
                restore(saved);
                invalidateWarbornPreview(player);
            };
        }

        /** Warborn caches Curios for five ticks; its optional hook makes a one-frame kit swap visible. */
        private static void invalidateWarbornPreview(LivingEntity player) {
            try {
                Class<?> layer = Class.forName("ru.liko.warbornrenewed.client.renderer.WarbornCuriosArmorLayer");
                layer.getMethod("invalidatePreview", LivingEntity.class).invoke(null, player);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // Warborn is optional, and older builds simply do not have this cache hook.
            }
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

    }
}
