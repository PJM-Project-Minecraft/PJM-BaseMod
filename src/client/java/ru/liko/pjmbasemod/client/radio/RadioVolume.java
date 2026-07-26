package ru.liko.pjmbasemod.client.radio;

import com.mojang.logging.LogUtils;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import ru.liko.pjmbasemod.common.voice.PjmVoiceChatPlugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Громкость канала рации — обёртка над категорией громкости Simple Voice Chat.
 * Своего хранилища нет: значение живёт в конфиге SVC и переживает перезаход.
 *
 * <p>Доступ через рефлексию: {@code CATEGORY_VOLUME_CONFIG} появился только в SVC 2.6,
 * а компилируемся мы против 2.5 (см. {@code voicechat_version}). Без мода или на старой
 * версии геттер отдаёт 1.0, сеттер — no-op.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class RadioVolume {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Шаги громкости в круговом меню. */
    public static final double[] STEPS = {0.0, 0.25, 0.5, 0.75, 1.0};

    private static boolean initAttempted;
    private static Object config;
    private static Method getVolume;
    private static Method setVolume;
    private static Method save;

    private RadioVolume() {}

    private static void ensureInit() {
        if (initAttempted) return;
        initAttempted = true;
        try {
            Class<?> clientCls = Class.forName("de.maxhenkel.voicechat.VoicechatClient");
            Field field = clientCls.getField("CATEGORY_VOLUME_CONFIG");
            Object instance = field.get(null);
            if (instance == null) return;

            Class<?> base = instance.getClass();
            while (base != null && getVolume == null) {
                for (Method m : base.getDeclaredMethods()) {
                    if (m.getParameterCount() == 2 && "getVolume".equals(m.getName())) {
                        m.setAccessible(true);
                        getVolume = m;
                    } else if (m.getParameterCount() == 3 && "setVolume".equals(m.getName())) {
                        m.setAccessible(true);
                        setVolume = m;
                    } else if (m.getParameterCount() == 0 && "save".equals(m.getName())) {
                        m.setAccessible(true);
                        save = m;
                    }
                }
                base = base.getSuperclass();
            }
            if (getVolume != null && setVolume != null) config = instance;
        } catch (Throwable t) {
            LOGGER.info("[PJM Radio] SVC category volume unavailable ({}), radio volume menu is a no-op",
                    t.getClass().getSimpleName());
        }
    }

    public static double get() {
        ensureInit();
        if (config == null) return 1.0D;
        try {
            Object value = getVolume.invoke(config, PjmVoiceChatPlugin.RADIO_CATEGORY_ID, 1.0D);
            return value instanceof Number number ? number.doubleValue() : 1.0D;
        } catch (Throwable t) {
            LOGGER.debug("[PJM Radio] volume read failed: {}", t.getMessage());
            return 1.0D;
        }
    }

    public static void set(double volume) {
        ensureInit();
        if (config == null) return;
        try {
            setVolume.invoke(config, PjmVoiceChatPlugin.RADIO_CATEGORY_ID, volume, new String[0]);
            if (save != null) save.invoke(config);
        } catch (Throwable t) {
            LOGGER.debug("[PJM Radio] volume write failed: {}", t.getMessage());
        }
    }

    /** Доступна ли регулировка (SVC 2.6+ и мод установлен). */
    public static boolean available() {
        ensureInit();
        return config != null;
    }

    /** Рация «выключена» = громкость на нуле: приём глушится, передача блокируется. */
    public static boolean isMuted() {
        return available() && get() <= 0.001D;
    }

    /** Индекс ближайшего шага громкости — для подсветки активного сегмента. */
    public static int currentStep() {
        double current = get();
        int best = 0;
        for (int i = 1; i < STEPS.length; i++) {
            if (Math.abs(STEPS[i] - current) < Math.abs(STEPS[best] - current)) best = i;
        }
        return best;
    }
}
