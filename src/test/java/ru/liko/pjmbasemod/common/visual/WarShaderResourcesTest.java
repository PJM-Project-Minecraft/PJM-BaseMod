package ru.liko.pjmbasemod.common.visual;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarShaderResourcesTest {
    private static final Path SHADERS = Path.of("src/client/resources/assets/pjmbasemod/shaders");

    @Test
    void postChainsKeepRequiredPassOrder() throws IOException {
        assertEquals(List.of("pjmbasemod:war_grade", "blit"), passNames("war_grade"));
        assertEquals(List.of("pjmbasemod:hit_blur", "pjmbasemod:war_grade"), passNames("war_hit_blur"));
        assertEquals(List.of("color_convolve", "pjmbasemod:hit_blur", "pjmbasemod:hit_blur",
                        "pjmbasemod:war_grade"),
                passNames("war_low_health"));
    }

    @Test
    void programAndFragmentDeclareGradeControls() throws IOException {
        JsonObject program = parse(SHADERS.resolve("program/war_grade.json"));
        List<String> uniforms = program.getAsJsonArray("uniforms").asList().stream()
                .map(element -> element.getAsJsonObject().get("name").getAsString())
                .toList();

        assertTrue(uniforms.containsAll(List.of("GradeStrength", "WarmStrength", "GlowStrength")));

        String fragment = Files.readString(SHADERS.resolve("program/war_grade.fsh"));
        assertTrue(fragment.contains("uniform float GradeStrength;"));
        assertTrue(fragment.contains("uniform float WarmStrength;"));
        assertTrue(fragment.contains("uniform float GlowStrength;"));
    }

    @Test
    void everyPjmPostPassAndProgramStageExists() throws IOException {
        List<String> missing = new ArrayList<>();

        try (var posts = Files.list(SHADERS.resolve("post"))) {
            for (Path post : posts.filter(path -> path.toString().endsWith(".json")).toList()) {
                JsonArray passes = parse(post).getAsJsonArray("passes");
                for (var pass : passes) {
                    String name = pass.getAsJsonObject().get("name").getAsString();
                    if (name.startsWith("pjmbasemod:")) {
                        require(missing, "post " + post.getFileName(), programPath(name));
                    }
                }
            }
        }

        try (var programs = Files.list(SHADERS.resolve("program"))) {
            for (Path program : programs.filter(path -> path.toString().endsWith(".json")).toList()) {
                JsonObject definition = parse(program);
                requireStage(missing, program, definition, "vertex", ".vsh");
                requireStage(missing, program, definition, "fragment", ".fsh");
            }
        }

        assertTrue(missing.isEmpty(), () -> "Shader graph contains missing PJM resources:\n - "
                + String.join("\n - ", missing));
    }

    private static List<String> passNames(String chain) throws IOException {
        JsonArray passes = parse(SHADERS.resolve("post/" + chain + ".json")).getAsJsonArray("passes");
        return passes.asList().stream()
                .map(element -> element.getAsJsonObject().get("name").getAsString())
                .toList();
    }

    private static JsonObject parse(Path path) throws IOException {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }

    private static void requireStage(List<String> missing, Path program, JsonObject definition,
                                     String key, String extension) {
        String stage = definition.get(key).getAsString();
        if (stage.startsWith("pjmbasemod:")) {
            require(missing, "program " + program.getFileName(),
                    SHADERS.resolve("program/" + localName(stage) + extension));
        }
    }

    private static Path programPath(String id) {
        return SHADERS.resolve("program/" + localName(id) + ".json");
    }

    private static String localName(String id) {
        return id.substring(id.indexOf(':') + 1);
    }

    private static void require(List<String> missing, String owner, Path dependency) {
        if (!Files.isRegularFile(dependency)) {
            missing.add(owner + " -> " + SHADERS.relativize(dependency));
        }
    }
}
