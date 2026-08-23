package ru.liko.pjmbasemod.common.visual;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarShaderResourcesTest {
    private static final Path SHADERS = Path.of("src/client/resources/assets/pjmbasemod/shaders");

    @Test
    void postChainsKeepRequiredPassOrder() throws IOException {
        assertEquals(List.of("pjmbasemod:war_grade", "blit"), passNames("war_grade"));
        assertEquals(List.of("pjmbasemod:hit_blur", "pjmbasemod:war_grade"), passNames("war_hit_blur"));
        assertEquals(List.of("color_convolve", "pjmbasemod:blobs2", "pjmbasemod:war_grade"),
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

    private static List<String> passNames(String chain) throws IOException {
        JsonArray passes = parse(SHADERS.resolve("post/" + chain + ".json")).getAsJsonArray("passes");
        return passes.asList().stream()
                .map(element -> element.getAsJsonObject().get("name").getAsString())
                .toList();
    }

    private static JsonObject parse(Path path) throws IOException {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }
}
