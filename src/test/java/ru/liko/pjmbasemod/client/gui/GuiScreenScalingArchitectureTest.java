package ru.liko.pjmbasemod.client.gui;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuiScreenScalingArchitectureTest {

    private static final String SCREEN = "net.minecraft.client.gui.screens.Screen";
    private static final String FIXED = "ru.liko.pjmbasemod.client.gui.screen.PjmBaseScreen";
    private static final String RESOLUTION = "ru.liko.pjmbasemod.client.gui.screen.PjmResolutionScaledScreen";

    @Test
    void everyConcreteModScreenUsesItsDeclaredScalingContract() throws Exception {
        Map<String, String> expectedParents = expectedParents();

        assertEquals(expectedParents.keySet(), concreteModScreens(),
                "Новый или удалённый GUI-экран должен быть явно классифицирован по типу масштабирования");

        for (Map.Entry<String, String> entry : expectedParents.entrySet()) {
            Class<?> screen = loadClass(entry.getKey());
            assertEquals(entry.getValue(), screen.getSuperclass().getName(),
                    () -> screen.getSimpleName() + " использует неверный контракт масштабирования");
        }
    }

    @Test
    void directVanillaScreenSubclassesAreLimitedToEdgeToEdgeCanvasesAndScaledBase() throws Exception {
        Set<String> expected = Set.of(
                "ru.liko.pjmbasemod.client.gui.screen.DeploymentMapScreen",
                "ru.liko.pjmbasemod.client.gui.screen.KitScreen",
                "ru.liko.pjmbasemod.client.gui.screen.MatchResultsScreen",
                "ru.liko.pjmbasemod.client.worldmap.gui.MapScreen",
                "ru.liko.pjmbasemod.client.gui.screen.PjmScaledScreen"
        );

        Set<String> actual = allModScreens().stream()
                .filter(type -> type.getSuperclass().getName().equals(SCREEN))
                .map(Class::getName)
                .collect(Collectors.toSet());

        assertEquals(expected, actual,
                "Напрямую наследовать Screen могут только edge-to-edge полотна и PjmScaledScreen");
    }

    private static Map<String, String> expectedParents() {
        Map<String, String> expected = new LinkedHashMap<>();

        expected.put("ru.liko.pjmbasemod.client.gui.RadialMenuScreen", RESOLUTION);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.CapturePointRenameScreen", FIXED);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.FactionInviteScreen", FIXED);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.FactionSelectionScreen", FIXED);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.FieldGuideScreen", FIXED);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.GarageScreen", FIXED);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.KitAdminScreen", FIXED);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.ModerationScreen", FIXED);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.ReportAdminScreen", FIXED);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.ReportScreen", FIXED);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.SquadScreen", FIXED);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.WelcomeGuideScreen", FIXED);

        expected.put("ru.liko.pjmbasemod.client.gui.screen.PjmDeathScreen", RESOLUTION);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.TacticalMainMenuScreen", RESOLUTION);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.TacticalPauseMenuScreen", RESOLUTION);

        expected.put("ru.liko.pjmbasemod.client.gui.screen.DeploymentMapScreen", SCREEN);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.KitScreen", SCREEN);
        expected.put("ru.liko.pjmbasemod.client.gui.screen.MatchResultsScreen", SCREEN);
        expected.put("ru.liko.pjmbasemod.client.worldmap.gui.MapScreen", SCREEN);
        return expected;
    }

    private static Set<String> concreteModScreens() throws Exception {
        return allModScreens().stream()
                .filter(type -> !Modifier.isAbstract(type.getModifiers()))
                .map(Class::getName)
                .collect(Collectors.toSet());
    }

    private static Set<Class<?>> allModScreens() throws Exception {
        Class<?> vanillaScreen = loadClass(SCREEN);
        Path classesRoot = clientClassesRoot();
        Path packageRoot = classesRoot.resolve("ru/liko/pjmbasemod");

        try (var paths = Files.walk(packageRoot)) {
            return paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith("Screen.class"))
                    .filter(path -> !path.getFileName().toString().contains("$"))
                    .map(path -> className(classesRoot, path))
                    .map(GuiScreenScalingArchitectureTest::loadClass)
                    .filter(vanillaScreen::isAssignableFrom)
                    .collect(Collectors.toSet());
        }
    }

    private static Path clientClassesRoot() throws ClassNotFoundException, URISyntaxException {
        Class<?> anchor = loadClass(FIXED);
        return Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    private static String className(Path root, Path classFile) {
        return root.relativize(classFile).toString()
                .replace(classFile.getFileSystem().getSeparator(), ".")
                .replaceFirst("\\.class$", "");
    }

    private static Class<?> loadClass(String name) {
        try {
            return Class.forName(name, false, GuiScreenScalingArchitectureTest.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Не удалось загрузить client-класс " + name, e);
        }
    }
}
