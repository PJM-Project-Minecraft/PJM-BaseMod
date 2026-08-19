package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import ru.liko.pjmbasemod.client.squad.ClientSquadState;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagRules;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.ContextInteractPacket;
import ru.liko.pjmbasemod.common.entity.AmmoBagEntity;
import ru.liko.pjmbasemod.common.entity.NotebookEntity;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier;
import ru.liko.pjmbasemod.common.init.PjmItems;
import ru.liko.pjmbasemod.common.teams.Teams;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Контекстный якорь действий в духе Arma Reforger: список расположен рядом с прицелом,
 * активное действие белое, остальные остаются видимыми серым.
 */
public final class InteractionAnchorOverlay {

    private static final InputConstants.Key INTERACTION_KEY =
            InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F);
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

    /**
     * Перехватывает F до ванильной раздачи по KeyMapping. Пока есть контекстная цель,
     * событие не должно попасть ни в один другой бинд; действие выполняется один раз на PRESS.
     */
    public static boolean handleKeyEvent(long window, int key, int action) {
        Minecraft minecraft = Minecraft.getInstance();
        if (window != minecraft.getWindow().getWindow() || key != GLFW.GLFW_KEY_F
                || minecraft.screen != null) {
            return false;
        }
        Target target = resolve(minecraft);
        if (target == null) return false;
        if (action == GLFW.GLFW_PRESS && target.hasActiveAction()) {
            PjmNetworking.sendToServer(new ContextInteractPacket(
                    target.entity().getId(), minecraft.player != null && minecraft.player.isShiftKeyDown()));
        }
        return true;
    }

    /**
     * Сбрасывает уже зажатые/накопленные F-бинды при наведении на цель. Это закрывает случай,
     * когда игрок зажал F раньше, чем перевёл прицел на интерактивную сущность.
     */
    public static void suppressBoundKeys() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null || resolve(minecraft) == null) return;
        KeyMapping.set(INTERACTION_KEY, false);
        for (KeyMapping mapping : minecraft.options.keyMappings) {
            if (!mapping.matches(GLFW.GLFW_KEY_F, 0)) continue;
            mapping.setDown(false);
            while (mapping.consumeClick()) {
                // Удаляем клики всех назначенных на F действий, пока якорь захватил ввод.
            }
        }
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

        String key = INTERACTION_KEY.getDisplayName().getString();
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
            actions = List.of(new Action(Component.translatable("interaction.pjmbasemod.notebook.open"), true));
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
        return new Target(entity, actions);
    }

    private record Action(Component label, boolean active) {}
    private record Target(Entity entity, List<Action> actions) {
        private boolean hasActiveAction() {
            return actions.stream().anyMatch(Action::active);
        }
    }
}
