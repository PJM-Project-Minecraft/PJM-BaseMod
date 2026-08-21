package ru.liko.pjmbasemod.client.renderer.item;

import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

public final class MedkitItemRenderer extends StaticBedrockItemRenderer {
    public MedkitItemRenderer() {
        super(id("geo/item/medkit.geo.json"), id("textures/item/medkit.png"));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, path);
    }
}
