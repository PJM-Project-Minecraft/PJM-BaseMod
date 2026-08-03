package ru.liko.pjmbasemod.mixin;

import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.network.message.ClientMessageRefitGun;
import com.tacz.guns.network.message.ClientMessageUnloadAttachment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Доступ к полям пакетов модификации оружия TACZ: обработчики у них статические
 * ({@code handle(msg, ctx)}), поэтому слот ствола и тип обвеса читаются с самого пакета.
 * Оба пакета несут одинаковые поля — один аксессор на два таргета.
 */
@Mixin(value = {ClientMessageUnloadAttachment.class, ClientMessageRefitGun.class}, remap = false)
public interface TaczRefitPacketAccessor {

    @Accessor(value = "gunSlotIndex", remap = false)
    int pjm$gunSlotIndex();

    @Accessor(value = "attachmentType", remap = false)
    AttachmentType pjm$attachmentType();
}
