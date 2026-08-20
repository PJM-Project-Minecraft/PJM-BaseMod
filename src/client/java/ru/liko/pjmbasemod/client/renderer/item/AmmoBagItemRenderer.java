package ru.liko.pjmbasemod.client.renderer.item;

import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

public final class AmmoBagItemRenderer extends StaticBedrockItemRenderer {
    public AmmoBagItemRenderer() {
        super(id("geo/entity/ammo_bag.geo.json"), id("textures/entity/ammo_bag.png"));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, path);
    }
}
