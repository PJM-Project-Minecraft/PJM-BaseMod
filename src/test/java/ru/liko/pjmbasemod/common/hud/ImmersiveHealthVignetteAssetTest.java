package ru.liko.pjmbasemod.common.hud;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImmersiveHealthVignetteAssetTest {

    private static final Path TEXTURE = Path.of(
            "src/client/resources/assets/pjmbasemod/textures/gui/immersive_health_vignette.png");

    @Test
    void vignetteLeavesAimAreaTransparentAndUsesOnlyAnAlphaMask() throws IOException {
        BufferedImage image = ImageIO.read(TEXTURE.toFile());
        assertNotNull(image, "PNG-маска виньетки должна читаться");
        assertEquals(256, image.getWidth());
        assertEquals(256, image.getHeight());

        int centerAlpha = alpha(image.getRGB(image.getWidth() / 2, image.getHeight() / 2));
        assertEquals(0, centerAlpha, "центр не должен затемнять прицел");

        int visibleEdgePixels = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int argb = image.getRGB(x, y);
                int alpha = alpha(argb);
                if (alpha == 0) continue;

                visibleEdgePixels++;
                assertEquals(255, red(argb), "маска не должна затемнять кадр");
                assertEquals(255, green(argb), "цвет задаётся шейдерным tint, а PNG хранит белую маску");
                assertEquals(255, blue(argb), "цвет задаётся шейдерным tint, а PNG хранит белую маску");
            }
        }
        assertTrue(visibleEdgePixels > 2_000, "по краям должен остаться заметный эффект");
        assertTrue(alpha(image.getRGB(0, 0)) >= 180, "углы должны быть выразительными");
    }

    private static int alpha(int argb) {
        return argb >>> 24;
    }

    private static int red(int argb) {
        return argb >>> 16 & 0xFF;
    }

    private static int green(int argb) {
        return argb >>> 8 & 0xFF;
    }

    private static int blue(int argb) {
        return argb & 0xFF;
    }
}
