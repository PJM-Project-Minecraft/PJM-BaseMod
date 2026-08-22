package ru.liko.pjmbasemod.common.knockdown;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** Маленькая persisted-метка: после рестарта игрок не останется живым без тела и сессии. */
public final class KnockdownRecovery {
    private static final String KEY = "pjmbasemod:knockdown_recovery";

    private KnockdownRecovery() {}

    public static void mark(ServerPlayer player) {
        CompoundTag persisted = persisted(player);
        persisted.putBoolean(KEY, true);
        save(player, persisted);
    }

    public static void clear(ServerPlayer player) {
        CompoundTag persisted = persisted(player);
        persisted.remove(KEY);
        save(player, persisted);
    }

    public static boolean marked(ServerPlayer player) {
        return persisted(player).getBoolean(KEY);
    }

    private static CompoundTag persisted(ServerPlayer player) {
        return player.getPersistentData().getCompound(ServerPlayer.PERSISTED_NBT_TAG);
    }

    private static void save(ServerPlayer player, CompoundTag persisted) {
        player.getPersistentData().put(ServerPlayer.PERSISTED_NBT_TAG, persisted);
    }
}
