package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * S→C: кинематографичный экран смерти. {@code message} — ванильное сообщение о смерти,
 * {@code icon} — стек оружия для иконки (целиком, а не id: у TACZ-стволов конкретный ствол
 * лежит в компонентах стека, по одному id получилась бы «пустая» модель), {@code vehicleId} —
 * id entity техники SuperbWarfare для 3D-модели (или пусто), {@code distance} — дистанция до
 * убийцы в блоках (0 — неизвестна/сам виноват). {@code baseDelaySeconds}/{@code radioDelaySeconds} —
 * задержка респавна на базе/на рации в секундах, отсчитывается от момента смерти; 0 при
 * выключенных матчах или нулевой настройке — гейт на экране развёртывания ничего не блокирует.
 */
public record DeathScreenPacket(Component message, ItemStack icon, String vehicleId, float distance,
                                int baseDelaySeconds, int radioDelaySeconds)
        implements CustomPacketPayload {

    public static final Type<DeathScreenPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "death_screen"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DeathScreenPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ComponentSerialization.STREAM_CODEC, DeathScreenPacket::message,
                    ItemStack.OPTIONAL_STREAM_CODEC, DeathScreenPacket::icon,
                    ByteBufCodecs.STRING_UTF8, DeathScreenPacket::vehicleId,
                    ByteBufCodecs.FLOAT, DeathScreenPacket::distance,
                    ByteBufCodecs.VAR_INT, DeathScreenPacket::baseDelaySeconds,
                    ByteBufCodecs.VAR_INT, DeathScreenPacket::radioDelaySeconds,
                    DeathScreenPacket::new
            );

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
