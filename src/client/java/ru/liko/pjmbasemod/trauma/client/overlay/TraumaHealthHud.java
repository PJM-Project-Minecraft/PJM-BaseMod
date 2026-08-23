package ru.liko.pjmbasemod.trauma.client.overlay;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import ru.liko.pjmbasemod.client.knockdown.ClientKnockdownState;
import ru.liko.pjmbasemod.common.hud.BattlefieldHealthHudMath;
import ru.liko.pjmbasemod.common.hud.HealthBarMath;
import ru.liko.pjmbasemod.common.hud.HealthBarTextCache;
import ru.liko.pjmbasemod.common.hud.TraumaHudVisibility;
import ru.liko.pjmbasemod.trauma.Config;
import ru.liko.pjmbasemod.trauma.Trauma;

@EventBusSubscriber(modid = Trauma.MODID, value = Dist.CLIENT)
public final class TraumaHealthHud {

    private static final ResourceLocation LAYER_ID = ResourceLocation.fromNamespaceAndPath(Trauma.MODID, "health_bar");
    private static final HealthBarTextCache TEXT_CACHE = new HealthBarTextCache();

    private static final int PANEL_W = 156;
    private static final int PANEL_H = 36;
    private static final int CROSS_SIZE = 17;
    private static final int CROSS_THICKNESS = 5;
    private static final int CROSS_OFFSET = BattlefieldHealthHudMath.crossArmOffset(
            CROSS_SIZE, CROSS_THICKNESS);
    private static final int READOUT_X_OFFSET = 38;
    private static final int READOUT_Y_OFFSET = 7;
    private static final int READOUT_W = 108;
    private static final int READOUT_H = 22;
    private static final float READOUT_SCALE = 1.25F;

    private static final int PANEL_BG = 0xB8090C10;
    private static final int PANEL_EDGE = 0xA05A6269;
    private static final int READOUT_FRAME = 0xB86A737A;
    private static final int READOUT_BG = 0xD20C1014;
    private static final int CROSS_BACK = 0xD20C1014;

    private TraumaHealthHud() {
    }

    /** Вызывается с MOD event bus из {@link ru.liko.pjmbasemod.trauma.Trauma.ClientModEvents}. */
    public static void register(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR, LAYER_ID, TraumaHealthHud::renderBar);
    }

    @SubscribeEvent
    public static void hideVanillaHearts(RenderGuiLayerEvent.Pre event) {
        boolean downed = ClientKnockdownState.downed();
        boolean playerHealth = VanillaGuiLayers.PLAYER_HEALTH.equals(event.getName())
                && !TraumaHudVisibility.showVanillaPlayerHealth(Config.SHOW_VANILLA_HEALTH.get(), downed);
        boolean ragdollVehicleHealth = VanillaGuiLayers.VEHICLE_HEALTH.equals(event.getName())
                && TraumaHudVisibility.hideVehicleHealth(downed);
        if (playerHealth || ragdollVehicleHealth) {
            event.setCanceled(true);
        }
    }

    private static void renderBar(GuiGraphics graphics, net.minecraft.client.DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) {
            return;
        }
        if (!TraumaHudVisibility.showTraumaHealthBar(
                Config.SHOW_VANILLA_HEALTH.get(), ClientKnockdownState.downed(),
                Config.effectiveHudPresentation(), Config.MEDICAL_DIFFICULTY.get(),
                Config.HUD_GUI_POSITION.get())) {
            return;
        }

        float health = mc.player.getHealth();
        float maxHealth = mc.player.getMaxHealth();
        float healthRatio = HealthBarMath.ratio(health, maxHealth);
        int hp = Mth.ceil(health);
        int maxHp = Mth.ceil(maxHealth);
        int healthColor = BattlefieldHealthHudMath.healthColor(healthRatio);

        int x = BattlefieldHealthHudMath.panelX(graphics.guiWidth(), PANEL_W);
        int y = BattlefieldHealthHudMath.panelY(graphics.guiHeight(), PANEL_H);

        graphics.fill(x, y, x + PANEL_W, y + PANEL_H, PANEL_BG);
        drawFrame(graphics, x, y, PANEL_W, PANEL_H, PANEL_EDGE);

        int crossX = x + 10;
        int crossY = y + (PANEL_H - CROSS_SIZE) / 2;
        drawMedicalCross(graphics, crossX, crossY, healthColor);

        TEXT_CACHE.update(hp, maxHp);
        String readout = TEXT_CACHE.readoutText();
        int readoutX = x + READOUT_X_OFFSET;
        int readoutY = y + READOUT_Y_OFFSET;
        graphics.fill(readoutX, readoutY, readoutX + READOUT_W, readoutY + READOUT_H, READOUT_FRAME);
        graphics.fill(readoutX + 1, readoutY + 1,
                readoutX + READOUT_W - 1, readoutY + READOUT_H - 1, READOUT_BG);

        int scaledTextWidth = Math.round(mc.font.width(readout) * READOUT_SCALE);
        float textX = readoutX + (READOUT_W - scaledTextWidth) / 2.0F;
        float textY = readoutY + (READOUT_H - mc.font.lineHeight * READOUT_SCALE) / 2.0F;
        graphics.pose().pushPose();
        graphics.pose().translate(textX, textY, 0.0F);
        graphics.pose().scale(READOUT_SCALE, READOUT_SCALE, 1.0F);
        graphics.drawString(mc.font, readout, 0, 0, healthColor, true);
        graphics.pose().popPose();
    }

    private static void drawMedicalCross(GuiGraphics graphics, int x, int y, int color) {
        int backingOffset = CROSS_OFFSET - 1;
        int backingThickness = CROSS_THICKNESS + 2;
        graphics.fill(x + backingOffset, y,
                x + backingOffset + backingThickness, y + CROSS_SIZE, CROSS_BACK);
        graphics.fill(x, y + backingOffset,
                x + CROSS_SIZE, y + backingOffset + backingThickness, CROSS_BACK);

        graphics.fill(x + CROSS_OFFSET, y + 1,
                x + CROSS_OFFSET + CROSS_THICKNESS, y + CROSS_SIZE - 1, color);
        graphics.fill(x + 1, y + CROSS_OFFSET,
                x + CROSS_SIZE - 1, y + CROSS_OFFSET + CROSS_THICKNESS, color);
    }

    private static void drawFrame(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y + 1, x + 1, y + height - 1, color);
        graphics.fill(x + width - 1, y + 1, x + width, y + height - 1, color);
    }
}
