package ru.liko.pjmbasemod.common.interaction;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagManager;
import ru.liko.pjmbasemod.common.entity.AmmoBagEntity;
import ru.liko.pjmbasemod.common.entity.NotebookEntity;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.garage.GarageManager;
import ru.liko.pjmbasemod.common.garage.GarageType;
import ru.liko.pjmbasemod.common.init.PjmItems;
import ru.liko.pjmbasemod.common.rally.RallyManager;

/** Серверная точка входа всех действий контекстного якоря. */
public final class ContextInteractionManager {

    private ContextInteractionManager() {}

    public static void handle(ServerPlayer player, int entityId, boolean secondaryAction) {
        if (player == null || player.isSpectator()) return;
        Entity entity = player.serverLevel().getEntity(entityId);
        if (entity == null || entity.isRemoved() || entity == player) return;
        if (!player.serverLevel().getWorldBorder().isWithinBounds(entity.blockPosition())) return;
        // Та же серверная проверка досягаемости, что у ванильного ServerboundInteractPacket.
        if (!player.canInteractWithEntity(entity.getBoundingBox(), 1.0D)) return;
        player.resetLastActionTime();

        if (entity instanceof AmmoBagEntity bag) {
            AmmoBagManager.interact(player, bag.getUUID(), secondaryAction);
            return;
        }
        if (entity instanceof NotebookEntity notebook) {
            GarageManager.openGarage(player, notebook);
            return;
        }
        if (entity instanceof RallyEntity rally) {
            if (secondaryAction) {
                RallyManager.handleRemove(player, rally.getUUID());
            } else if (rally.isStandaloneAmmoPallet()) {
                RallyManager.handleStandaloneAmmoPalletInteract(player, rally);
            } else if (rally.hasAmmoPallet()) {
                RallyManager.handleInteract(player, rally.getUUID());
            }
            return;
        }

        GarageType garageType;
        if (player.getMainHandItem().is(PjmItems.NOTEBOOK.get())) {
            garageType = GarageType.GROUND;
        } else if (player.getMainHandItem().is(PjmItems.NOTEBOOK_AIR.get())) {
            garageType = GarageType.AVIATION;
        } else {
            return;
        }
        GarageManager.storeVehicle(player, entity, garageType);
    }
}
