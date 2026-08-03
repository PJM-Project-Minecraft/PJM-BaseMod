package ru.liko.pjmbasemod.mixin;

import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.network.message.ClientMessageUnloadAttachment;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.common.inventory.AttachmentLockService;

/**
 * Запрет снятия обвесов, поставленных модом при выдаче оружия ({@link AttachmentLockService}).
 *
 * <p>Отмена именно на входе в обработчик: TACZ сначала достаёт стек обвеса, потом снимает его со
 * ствола и только затем кладёт игроку — прервать эту цепочку в середине значит выдать обвес
 * дважды либо потерять его.</p>
 *
 * <p>Собственный флаг TACZ ({@code attachment_lock}) не подходит: его проверяет только клиент
 * при открытии экрана модификации, и он глушит экран целиком — ставить свои обвесы в свободные
 * слоты было бы нельзя.</p>
 */
@Mixin(value = ClientMessageUnloadAttachment.class, remap = false)
public class TaczAttachmentUnloadMixin {

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, remap = false)
    private static void pjm$blockLockedUnload(ClientMessageUnloadAttachment message,
                                              IPayloadContext context, CallbackInfo ci) {
        TaczRefitPacketAccessor packet = (TaczRefitPacketAccessor) message;
        AttachmentType type = packet.pjm$attachmentType();
        if (AttachmentLockService.denyDetach(context.player(), packet.pjm$gunSlotIndex(),
                type == null ? null : type.name())) {
            ci.cancel();
        }
    }
}
