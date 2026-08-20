package ru.liko.pjmbasemod.client.renderer.item;

import ru.liko.pjmbasemod.common.item.MedkitItem;
import software.bernie.geckolib.renderer.GeoItemRenderer;

public final class MedkitItemRenderer extends GeoItemRenderer<MedkitItem> {
    public MedkitItemRenderer() {
        super(new MedkitItemModel());
    }
}
