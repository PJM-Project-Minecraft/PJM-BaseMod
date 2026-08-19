package ru.liko.pjmbasemod.client.compat;

import net.minecraft.client.player.LocalPlayer;
import ru.liko.pjmbasemod.Pjmbasemod;

import javax.annotation.Nullable;
import java.lang.reflect.Method;

/**
 * Мягкий мост к PJM-расширению TaCZ, которое убирает оружие на время перелаза.
 * Официальный TaCZ 1.1.8 не содержит этот класс, поэтому прямой import приводит
 * к NoClassDefFoundError при первом прыжке даже при установленном самом TaCZ.
 */
public final class TaczTraversalAnimationCompat {

    private static final String CLASS_NAME = "com.tacz.guns.client.event.TraversalWeaponAnimation";
    @Nullable private static final Bridge BRIDGE = loadBridge();
    private static boolean invocationFailed;

    private TaczTraversalAnimationCompat() {}

    /** @return длительность анимации убирания; 0 — расширение отсутствует. */
    public static int holster(LocalPlayer player) {
        Object result = invoke(BRIDGE == null ? null : BRIDGE.holsterPlayer(), player);
        return result instanceof Integer ticks ? Math.max(0, ticks) : 0;
    }

    public static void holster(int entityId) {
        invoke(BRIDGE == null ? null : BRIDGE.holsterEntity(), entityId);
    }

    public static void draw(LocalPlayer player) {
        invoke(BRIDGE == null ? null : BRIDGE.drawPlayer(), player);
    }

    public static void draw(int entityId) {
        invoke(BRIDGE == null ? null : BRIDGE.drawEntity(), entityId);
    }

    @Nullable
    private static Bridge loadBridge() {
        try {
            Class<?> type = Class.forName(CLASS_NAME);
            return new Bridge(
                    type.getMethod("holster", LocalPlayer.class),
                    type.getMethod("holster", int.class),
                    type.getMethod("draw", LocalPlayer.class),
                    type.getMethod("draw", int.class));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            Pjmbasemod.LOGGER.warn(
                    "TaCZ не содержит PJM-анимацию перелаза: убирание оружия отключено, сам перелаз продолжит работать.");
            return null;
        }
    }

    @Nullable
    private static Object invoke(@Nullable Method method, Object argument) {
        if (method == null || invocationFailed) return null;
        try {
            return method.invoke(null, argument);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            invocationFailed = true;
            Pjmbasemod.LOGGER.warn(
                    "PJM-анимация перелаза TaCZ несовместима: отключаю её до перезапуска клиента.", error);
            return null;
        }
    }

    private record Bridge(Method holsterPlayer, Method holsterEntity, Method drawPlayer, Method drawEntity) {}
}
