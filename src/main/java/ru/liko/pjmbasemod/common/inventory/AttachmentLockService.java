package ru.liko.pjmbasemod.common.inventory;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Locale;

/**
 * Несъёмные обвесы на оружии, выданном модом. При сборке ствола модом
 * ({@code TaczCompat.createGun}) слоты, которые он заполнил сам, пишутся в
 * {@code CUSTOM_DATA} ствола — снять или заменить обвес в таком слоте нельзя, чтобы выданный
 * комплект не разбирали на запчасти. Слоты, которые игрок заполнил сам, остаются свободными:
 * лок хранится по типам слотов, а не флагом на всём стволе.
 *
 * <p>Проверка авторитетно серверная: TACZ смотрит свой {@code attachment_lock} только на клиенте
 * (кнопка открытия экрана модификации), поэтому запрет висит на обработчиках пакетов TACZ —
 * {@code mixin/TaczAttachmentUnloadMixin}, {@code mixin/TaczAttachmentRefitMixin}.</p>
 */
public final class AttachmentLockService {

    /** Ключ в CUSTOM_DATA ствола: список типов слотов TACZ, обвесы в которых сняты быть не могут. */
    private static final String LOCKED_TAG = "PjmLockedAttachments";

    private AttachmentLockService() {}

    /** Помечает слоты ствола несъёмными. Типы — имена {@code AttachmentType} в любом регистре. */
    public static void lock(ItemStack gun, @Nullable Collection<String> slotTypes) {
        if (gun.isEmpty() || slotTypes == null || slotTypes.isEmpty()) return;
        ListTag list = new ListTag();
        for (String slotType : slotTypes) {
            String normalized = normalize(slotType);
            if (!normalized.isBlank()) list.add(StringTag.valueOf(normalized));
        }
        if (list.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, gun, tag -> tag.put(LOCKED_TAG, list));
    }

    public static boolean isLocked(ItemStack gun, @Nullable String slotType) {
        String normalized = normalize(slotType);
        if (gun.isEmpty() || normalized.isBlank()) return false;
        CompoundTag tag = gun.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!tag.contains(LOCKED_TAG, Tag.TAG_LIST)) return false;
        ListTag list = tag.getList(LOCKED_TAG, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            if (normalized.equals(list.getString(i))) return true;
        }
        return false;
    }

    /**
     * Точка отказа для TACZ-миксинов: {@code true} — снятие/замену обвеса нужно отменить.
     * Индекс слота приходит из клиентского пакета, поэтому границы инвентаря проверяем сами.
     */
    public static boolean denyDetach(@Nullable Player player, int gunSlotIndex, @Nullable String slotType) {
        if (!(player instanceof ServerPlayer serverPlayer)) return false;
        if (gunSlotIndex < 0 || gunSlotIndex >= serverPlayer.getInventory().getContainerSize()) return false;
        if (!isLocked(serverPlayer.getInventory().getItem(gunSlotIndex), slotType)) return false;
        serverPlayer.displayClientMessage(
                Component.translatable("message.pjmbasemod.attachment.locked"), true);
        return true;
    }

    private static String normalize(@Nullable String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }
}
