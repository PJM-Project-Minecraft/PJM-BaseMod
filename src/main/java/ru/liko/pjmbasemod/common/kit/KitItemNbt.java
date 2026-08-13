package ru.liko.pjmbasemod.common.kit;

import com.mojang.serialization.DynamicOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.Pjmbasemod;

import javax.annotation.Nullable;

/**
 * Данные предмета кита сверх его registry-id: SNBT-строка патча компонентов
 * ({@link ItemStack#getComponentsPatch()}).
 *
 * <p>Без неё «Из руки» сохраняло бы только id, и предмет с настройками в NBT (рация и прочие
 * curios, крашеная броня, именованный инструмент) выдавался бы пустой заготовкой. Патч, а не
 * весь стак: id и количество у записи кита уже есть, дублировать их — значит держать два
 * источника правды.</p>
 */
public final class KitItemNbt {

    private KitItemNbt() {}

    /** SNBT патча компонентов предмета; пусто — предмет ничем не отличается от свежего. */
    public static String capture(ItemStack stack, @Nullable HolderLookup.Provider registries) {
        if (stack == null || stack.isEmpty()) return "";
        DataComponentPatch patch = stack.getComponentsPatch();
        if (patch.isEmpty()) return "";
        return DataComponentPatch.CODEC.encodeStart(ops(registries), patch)
                .resultOrPartial(error -> Pjmbasemod.LOGGER.warn(
                        "Киты: NBT предмета не снялось: {}", error))
                .map(Tag::toString)
                .orElse("");
    }

    /**
     * Накладывает сохранённое NBT на собранный предмет. Битая строка (правка конфига руками)
     * игнорируется с записью в лог: предмет всё равно выдаётся, пусть и без настроек.
     */
    public static void apply(ItemStack stack, String nbt, @Nullable HolderLookup.Provider registries) {
        if (stack == null || stack.isEmpty() || nbt == null || nbt.isBlank()) return;
        try {
            DataComponentPatch.CODEC.parse(ops(registries), TagParser.parseTag(nbt))
                    .resultOrPartial(error -> Pjmbasemod.LOGGER.warn(
                            "Киты: NBT '{}' не разобрано: {}", nbt, error))
                    .ifPresent(stack::applyComponents);
        } catch (Exception e) {
            Pjmbasemod.LOGGER.warn("Киты: NBT '{}' не разобрано: {}", nbt, e.getMessage());
        }
    }

    /**
     * Без доступа к реестрам компоненты со ссылками (зачарования, эффекты) не кодируются.
     * Провайдер есть везде, где мы реально работаем с предметом (игрок на сервере, мир на
     * клиенте), поэтому {@code null} — только страховка.
     */
    private static DynamicOps<Tag> ops(@Nullable HolderLookup.Provider registries) {
        return registries == null ? NbtOps.INSTANCE : registries.createSerializationContext(NbtOps.INSTANCE);
    }
}
