package ru.liko.pjmbasemod.common.compat;

import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;
import ru.liko.pjmbasemod.Pjmbasemod;

import javax.annotation.Nullable;
import java.lang.reflect.Method;

/** Безопасный опциональный мост к состоянию нока Trauma. */
public final class TraumaCompat {

    @Nullable
    private static final Method IS_DOWNED = findIsDowned();

    private TraumaCompat() {}

    public static boolean isDowned(Player player) {
        if (player == null || IS_DOWNED == null) return false;
        try {
            return Boolean.TRUE.equals(IS_DOWNED.invoke(null, player));
        } catch (ReflectiveOperationException | LinkageError error) {
            Pjmbasemod.LOGGER.debug("Не удалось прочитать состояние нока Trauma", error);
            return false;
        }
    }

    @Nullable
    private static Method findIsDowned() {
        if (!ModList.get().isLoaded("trauma")) return null;
        try {
            Class<?> manager = Class.forName("ru.liko.trauma.common.knockdown.KnockdownManager",
                    false, TraumaCompat.class.getClassLoader());
            return manager.getMethod("isDowned", Player.class);
        } catch (ReflectiveOperationException | LinkageError error) {
            Pjmbasemod.LOGGER.warn("Trauma загружен, но его API нока несовместим с PJM-BaseMod", error);
            return null;
        }
    }
}
