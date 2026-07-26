package ru.liko.pjmbasemod.common.faction;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.Locale;

/** Тип приказа фракции: свободный текст либо боевая задача по точке захвата. */
public enum OrderType {

    /** Произвольный текст — как было до боевых приказов. */
    TEXT,
    /** Захватить точку: бонус в зоне, XP при переходе точки к команде. */
    ATTACK,
    /** Удержать точку: бонус в зоне, XP, если точка осталась своей к истечению TTL. */
    DEFEND;

    public static final StreamCodec<ByteBuf, OrderType> STREAM_CODEC =
            ByteBufCodecs.idMapper(i -> i >= 0 && i < values().length ? values()[i] : TEXT, OrderType::ordinal);

    /** Требует цели-точки и даёт бонус/XP. */
    public boolean isCombat() {
        return this != TEXT;
    }

    public String translationKey() {
        return "gui.pjmbasemod.faction.order.type." + name().toLowerCase(Locale.ROOT);
    }

    /** Цвет акцента: атака — алый, оборона — синий, текст — цвет команды (0 = «взять командный»). */
    public int accentColor() {
        return switch (this) {
            case ATTACK -> 0xE05050;
            case DEFEND -> 0x5090E0;
            case TEXT -> 0;
        };
    }

    public static OrderType byName(String name) {
        if (name == null) return TEXT;
        for (OrderType type : values()) {
            if (type.name().equalsIgnoreCase(name)) return type;
        }
        return TEXT;
    }
}
