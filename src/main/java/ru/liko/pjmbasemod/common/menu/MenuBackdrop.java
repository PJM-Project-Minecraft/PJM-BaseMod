package ru.liko.pjmbasemod.common.menu;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * Слайд-шоу фонов меню — замена ванильной панорамы. Единственный источник фона: его рисует и
 * главное меню, и {@code ScreenPanoramaMixin} на всех экранах без загруженного мира.
 *
 * <p>Состояние статическое: таймер не сбрасывается при переходе между экранами, поэтому фон
 * не «прыгает» при открытии настроек или подключении к серверу.</p>
 *
 * <p>Класс клиентский по факту вызова, но лежит в {@code src/main}: его зовёт миксин, а миксины
 * из main не имеют права импортировать {@code src/client} (см. {@code PlayerSkinClientCache}).</p>
 */
public final class MenuBackdrop {

    private static final ResourceLocation[] SLIDES = {
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_1.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_2.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_3.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_4.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_5.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_6.png"),
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/gui/menu_background_7.png")
    };

    private static final long SLIDE_MS = 10_000L;
    private static final long FADE_MS = 2_000L;
    private static final int TEX_W = 640;
    private static final int TEX_H = 330;

    /** Текстуры прогреваются по одной за кадр: разом семь штук дают заметный фриз на открытии. */
    private static int preloadIndex = 0;
    private static long startMs = 0L;

    private MenuBackdrop() {}

    public static void render(GuiGraphics g, int width, int height) {
        try {
            if (preloadIndex < SLIDES.length) {
                preloadNext(g);
                draw(g, SLIDES[0], width, height, 1f);
                return;
            }
            long elapsed = Util.getMillis() - startMs;
            int index = MenuTiming.indexAt(elapsed, SLIDE_MS, SLIDES.length);
            float fade = MenuTiming.fadeAt(elapsed, SLIDE_MS, FADE_MS);

            draw(g, SLIDES[index], width, height, 1f);
            if (fade > 0f) {
                // Через smoothstep: на линейной альфе видно, где кадр начал и закончил меняться.
                draw(g, SLIDES[(index + 1) % SLIDES.length], width, height, MenuTiming.smooth(fade));
            }
        } catch (Exception e) {
            // Отсутствующая текстура сама по себе исключения не бросает — TextureManager
            // подставляет missing-texture спрайт (чёрно-фиолетовая шахматка), это не тот
            // случай. Ловим прочие сбои рендера (например, в MenuTiming при кривом
            // конфиге), чтобы они не роняли весь экран меню, а не маскируем шахматку.
            g.fill(0, 0, width, height, 0xFF000000);
        }
    }

    private static void preloadNext(GuiGraphics g) {
        try {
            g.blit(SLIDES[preloadIndex], -1, -1, 1, 1, 0f, 0f, 1, 1, TEX_W, TEX_H);
        } catch (Exception ignored) {
        }
        preloadIndex++;
        if (preloadIndex >= SLIDES.length) {
            startMs = Util.getMillis();
        }
    }

    private static void draw(GuiGraphics g, ResourceLocation texture, int width, int height, float alpha) {
        if (alpha >= 1f) {
            RenderSystem.disableBlend();
            g.setColor(1f, 1f, 1f, 1f);
        } else {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.setColor(1f, 1f, 1f, alpha);
        }
        g.blit(texture, 0, 0, width, height, 0f, 0f, TEX_W, TEX_H, TEX_W, TEX_H);
        RenderSystem.disableBlend();
        g.setColor(1f, 1f, 1f, 1f);
    }
}
