package ru.liko.pjmbasemod.client.gui.overlay;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.fml.ModList;
import ru.liko.pjmbasemod.client.compat.TaczInteractionClientCompat;
import ru.liko.pjmbasemod.client.squad.ClientSquadState;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagRules;
import ru.liko.pjmbasemod.common.entity.AmmoBagEntity;
import ru.liko.pjmbasemod.common.entity.NotebookEntity;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier;
import ru.liko.pjmbasemod.common.init.PjmItems;
import ru.liko.pjmbasemod.common.inventory.WeaponLimitService;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.List;

/**
 * Контекстный якорь действий в духе Arma Reforger: список расположен рядом с прицелом,
 * активное действие белое, остальные остаются видимыми серым.
 */
public final class InteractionAnchorOverlay {

    private static final int ROW_HEIGHT = 14;
    private static final int ACTIVE = 0xFFF4F4F0;
    private static final int DISABLED = 0x708F938F;
    private static final int KEY_BG = 0xD5B88755;
    private static final int KEY_BORDER = 0xFFE0C58C;

    public static final net.minecraft.client.gui.LayeredDraw.Layer OVERLAY =
            (graphics, deltaTracker) -> render(graphics);

    private InteractionAnchorOverlay() {}

    public static boolean hasVisibleTarget() {
        return resolve(Minecraft.getInstance()) != null;
    }

    private static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        Target target = resolve(minecraft);
        if (target == null || minecraft.options.hideGui || minecraft.screen != null) return;

        int anchorX = graphics.guiWidth() / 2 + 10;
        int anchorY = graphics.guiHeight() / 2;
        int listX = anchorX + 22;
        int top = anchorY - target.actions().size() * ROW_HEIGHT / 2;

        // Тонкая связь с точкой прицеливания: меню не выглядит отдельным экранным виджетом.
        graphics.fill(graphics.guiWidth() / 2 + 2, anchorY, listX - 5, anchorY + 1, 0x80D3D3CD);
        graphics.fill(listX - 7, top - 3, listX - 6,
                top + target.actions().size() * ROW_HEIGHT + 2, 0x50D3D3CD);

        String key = target.key().getTranslatedKeyMessage().getString();
        for (int i = 0; i < target.actions().size(); i++) {
            Action action = target.actions().get(i);
            int y = top + i * ROW_HEIGHT;
            int color = action.active() ? ACTIVE : DISABLED;
            int badgeWidth = action.active() ? drawKeyBadge(graphics, listX, y + 1, key) : 14;
            if (!action.active()) graphics.drawString(minecraft.font, "⊘", listX + 1, y + 2, color, true);
            graphics.drawString(minecraft.font, action.label(), listX + badgeWidth + 8, y + 2, color, true);
        }
    }

    private static int drawKeyBadge(GuiGraphics graphics, int x, int y, String key) {
        Minecraft minecraft = Minecraft.getInstance();
        int width = Math.max(14, minecraft.font.width(key) + 6);
        graphics.fill(x, y, x + width, y + 11, KEY_BORDER);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 10, KEY_BG);
        graphics.drawString(minecraft.font, key, x + (width - minecraft.font.width(key)) / 2,
                y + 2, 0xFF2B251B, false);
        return width;
    }

    private static Target resolve(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null || player.isSpectator() || !(minecraft.hitResult instanceof EntityHitResult hit)) {
            return null;
        }
        Entity entity = hit.getEntity();
        List<Action> actions;
        if (entity instanceof AmmoBagEntity bag) {
            String playerTeam = player.getTeam() == null ? null : Teams.normalize(player.getTeam().getName());
            boolean ally = AmmoBagRules.sameTeam(playerTeam, bag.teamId());
            boolean owner = AmmoBagRules.isOwner(player.getUUID(), bag.ownerId());
            boolean pickup = owner && player.isShiftKeyDown();
            actions = List.of(
                    new Action(Component.translatable("interaction.pjmbasemod.ammo_bag.refill",
                            bag.remainingUses(), AmmoBagRules.MAX_USES), ally && !pickup),
                    new Action(Component.translatable("interaction.pjmbasemod.ammo_bag.pickup"), pickup));
        } else if (entity instanceof NotebookEntity) {
            boolean taczGun = holdsTaczGun(player);
            boolean supportedHand = WeaponLimitService.weaponType(player.getMainHandItem()) == null || taczGun;
            actions = List.of(new Action(Component.translatable("interaction.pjmbasemod.notebook.open"),
                    supportedHand));
        } else if (entity instanceof RallyEntity rally) {
            boolean renew = ClientSquadState.amLeader()
                    && ClientSquadState.mySquadId() == rally.squadId()
                    && rally.remainingSpawns() == 1;
            actions = List.of(new Action(Component.translatable("interaction.pjmbasemod.rally.renew"), renew));
        } else if ((player.getMainHandItem().is(PjmItems.NOTEBOOK.get())
                || player.getMainHandItem().is(PjmItems.NOTEBOOK_AIR.get()))
                && SbwVehicleClassifier.isVehicleEntity(entity)) {
            actions = List.of(new Action(Component.translatable("interaction.pjmbasemod.garage.store_vehicle"), true));
        } else {
            return null;
        }
        return new Target(actions, interactionKey(minecraft, player));
    }

    private static KeyMapping interactionKey(Minecraft minecraft, LocalPlayer player) {
        if (holdsTaczGun(player)) {
            try {
                return TaczInteractionClientCompat.interactKey();
            } catch (LinkageError ignored) {
                // TaCZ другой версии: остаётся ванильная клавиша использования.
            }
        }
        return minecraft.options.keyUse;
    }

    private static boolean holdsTaczGun(LocalPlayer player) {
        if (!ModList.get().isLoaded("tacz")) return false;
        try {
            return TaczInteractionClientCompat.holdsGun(player);
        } catch (LinkageError ignored) {
            // TaCZ другой версии: остаётся ванильная клавиша использования.
            return false;
        }
    }

    private record Action(Component label, boolean active) {}
    private record Target(List<Action> actions, KeyMapping key) {}
}
