package ru.liko.pjmbasemod.trauma.client.render;

import com.github.mcmodderanchor.simplebedrockmodel.v1.common.model.BedrockModel;
import com.github.mcmodderanchor.simplebedrockmodel.v1.common.resource.GsonUtil;
import com.github.mcmodderanchor.simplebedrockmodel.v1.common.resource.pojo.BedrockModelPOJO;
import com.google.gson.JsonObject;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

/** Cached, bind-pose Bedrock models for medical item rendering. */
final class MedicalModelCache {
    private static final Map<ResourceLocation, BedrockModel> MODELS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Boolean> FAILED = new ConcurrentHashMap<>();

    private MedicalModelCache() {
    }

    @Nullable
    static BedrockModel get(ResourceLocation location) {
        BedrockModel cached = MODELS.get(location);
        if (cached != null) {
            return cached;
        }
        if (FAILED.containsKey(location)) {
            return null;
        }
        BedrockModel loaded = load(location);
        if (loaded == null) {
            FAILED.put(location, Boolean.TRUE);
        } else {
            MODELS.put(location, loaded);
        }
        return loaded;
    }

    @Nullable
    private static BedrockModel load(ResourceLocation location) {
        Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(location);
        if (resource.isEmpty()) {
            return null;
        }
        try (InputStreamReader reader = new InputStreamReader(resource.get().open(), StandardCharsets.UTF_8)) {
            JsonObject json = GsonUtil.CLIENT_GSON.fromJson(reader, JsonObject.class);
            return json == null ? null : new BedrockModel(GsonUtil.CLIENT_GSON.fromJson(json, BedrockModelPOJO.class));
        } catch (Exception ignored) {
            return null;
        }
    }
}
