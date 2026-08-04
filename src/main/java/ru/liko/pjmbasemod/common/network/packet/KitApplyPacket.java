package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.kit.KitSnapshot;
import ru.liko.pjmbasemod.common.kit.Loadout;

/**
 * C→S: применить черновик — роль и лоадаут разом. Едет целиком, а не по клику на слот:
 * сервер всё равно ревалидирует его полностью, промежуточные состояния ему не нужны.
 *
 * <p>{@code roleId} — роль, под которую собран черновик. Без него сервер не отличил бы
 * лоадаут чужой роли (клиент мог собрать его до того, как роль сменилась со стороны)
 * и затёр бы сохранённый лоадаут текущей роли.</p>
 */
public record KitApplyPacket(String roleId, Loadout loadout) implements CustomPacketPayload {

    public static final Type<KitApplyPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "kit_apply"));

    public static final StreamCodec<RegistryFriendlyByteBuf, KitApplyPacket> STREAM_CODEC =
            StreamCodec.of((buf, packet) -> {
                               buf.writeUtf(packet.roleId, 64);
                               KitSnapshot.writeLoadout(buf, packet.loadout);
                           },
                           buf -> new KitApplyPacket(buf.readUtf(64), KitSnapshot.readLoadout(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
