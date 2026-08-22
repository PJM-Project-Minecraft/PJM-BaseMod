package ru.liko.pjmbasemod.common.construction;

/** Единое соответствие между режимом RallyEntity и геометрией размещения. */
public final class ConstructionEntityGeometry {

    private ConstructionEntityGeometry() {}

    public static PlacementKind kind(boolean standaloneAmmoPallet) {
        return standaloneAmmoPallet ? PlacementKind.AMMO_PALLET : PlacementKind.RALLY;
    }
}
