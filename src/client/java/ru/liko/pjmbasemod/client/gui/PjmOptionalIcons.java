package ru.liko.pjmbasemod.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Резолв <b>необязательной</b> текстуры мода. Иконки фракций ищутся по соглашению
 * {@code textures/icon/team/<teamId>.png}: id команд задаёт сервер в конфиге, артов на
 * все возможные id не бывает, а блит отсутствующей текстуры даёт розово-чёрный квадрат
 * вместо пустоты. Поэтому наличие проверяется через менеджер ресурсов заранее,
 * а результат кэшируется — проверка идёт из кода отрисовки, каждый кадр.
 *
 * <p>ponytail: кэш живёт до дисконнекта ({@code clearCache} из клиентского состояния).
 * Смена ресурспака без перезахода оставит его устаревшим; апгрейд — подписка на
 * {@code RegisterClientReloadListenersEvent}, если это станет мешать.</p>
 */
public final class PjmOptionalIcons {

    private static final Map<String, Boolean> PRESENT = new ConcurrentHashMap<>();

    private PjmOptionalIcons() {}

    /**
     * @param path путь относительно {@code assets/pjmbasemod/}, например
     *             {@code "textures/icon/team/team1.png"}
     * @return локация текстуры или {@code null}, если файла нет
     */
    @Nullable
    public static ResourceLocation find(String path) {
        if (path == null || path.isBlank()) return null;
        ResourceLocation rl = ResourceLocation.tryBuild(Pjmbasemod.MODID, path);
        if (rl == null) return null;
        Boolean present = PRESENT.computeIfAbsent(path, key -> {
            Minecraft mc = Minecraft.getInstance();
            return mc.getResourceManager() != null
                    && mc.getResourceManager().getResource(rl).isPresent();
        });
        return present ? rl : null;
    }

    /** Иконка фракции по её id из конфига сервера; {@code null} — рисуй цветной квадрат. */
    @Nullable
    public static ResourceLocation teamIcon(String teamId) {
        if (teamId == null || teamId.isBlank()) return null;
        return find("textures/icon/team/" + teamId.toLowerCase(Locale.ROOT) + ".png");
    }

    public static void clearCache() {
        PRESENT.clear();
    }
}
