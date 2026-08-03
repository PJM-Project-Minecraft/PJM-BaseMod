package ru.liko.pjmbasemod.mixin;

import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.network.message.ClientMessageRefitGun;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.common.inventory.AttachmentLockService;

/**
 * Вторая половина запрета из {@link TaczAttachmentUnloadMixin}: установка обвеса в занятый слот —
 * это замена, старый обвес TACZ возвращает игроку в инвентарь. Для залоченного слота такая
 * подмена запрещена; свободные слоты ствола игрок по-прежнему комплектует сам.
 */
@Mixin(value = ClientMessageRefitGun.class, remap = false)
public class TaczAttachmentRefitMixin {

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, remap = false)
    private static void pjm$blockLockedRefit(ClientMessageRefitGun message,
                                             IPayloadContext context, CallbackInfo ci) {
        TaczRefitPacketAccessor packet = (TaczRefitPacketAccessor) message;
        AttachmentType type = packet.pjm$attachmentType();
        if (AttachmentLockService.denyDetach(context.player(), packet.pjm$gunSlotIndex(),
                type == null ? null : type.name())) {
            ci.cancel();
        }
    }
}
