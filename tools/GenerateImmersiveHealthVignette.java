import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Генерирует белую RGBA-маску для красной HUD-виньетки.
 * Цвет накладывает рендер; текстура хранит только прозрачность.
 */
public final class GenerateImmersiveHealthVignette {

    private static final int SIZE = 256;
    private static final Path OUTPUT = Path.of(
            "src/client/resources/assets/pjmbasemod/textures/gui/immersive_health_vignette.png");

    private GenerateImmersiveHealthVignette() {
    }

    public static void main(String[] args) throws IOException {
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);

        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                double nx = ((x + 0.5d) / SIZE) * 2d - 1d;
                double ny = ((y + 0.5d) / SIZE) * 2d - 1d;
                double radius = Math.sqrt(nx * nx + ny * ny);
                double angle = Math.atan2(ny, nx);

                // Небольшая асимметрия убирает вид идеального круга,
                // но не создаёт крупных пятен в области прицела.
                double irregularity = Math.sin(angle * 7d + 0.8d) * 0.018d
                        + Math.sin(angle * 13d - 1.1d) * 0.010d;
                double alpha = smoothStep(0.60d + irregularity, 1.20d + irregularity, radius);
                int alphaByte = (int) Math.round(alpha * 235d);
                image.setRGB(x, y, alphaByte << 24 | 0xFFFFFF);
            }
        }

        Files.createDirectories(OUTPUT.getParent());
        if (!ImageIO.write(image, "png", OUTPUT.toFile())) {
            throw new IOException("Нет PNG writer для " + OUTPUT);
        }
    }

    private static double smoothStep(double edge0, double edge1, double value) {
        double x = Math.max(0d, Math.min(1d, (value - edge0) / (edge1 - edge0)));
        return x * x * (3d - 2d * x);
    }
}
