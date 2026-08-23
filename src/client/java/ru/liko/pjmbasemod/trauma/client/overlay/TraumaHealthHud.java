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
import ru.liko.pjmbasemod.common.hud.HealthBarMath;
import ru.liko.pjmbasemod.common.hud.HealthBarTextCache;
import ru.liko.pjmbasemod.common.hud.TraumaHudVisibility;
import ru.liko.pjmbasemod.trauma.Config;
import ru.liko.pjmbasemod.trauma.Trauma;

@EventBusSubscriber(modid = Trauma.MODID, value = Dist.CLIENT)
public final class TraumaHealthHud {

    private static final ResourceLocation LAYER_ID = ResourceLocation.fromNamespaceAndPath(Trauma.MODID, "health_bar");
    private static final HealthBarTextCache TEXT_CACHE = new HealthBarTextCache();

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
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        if (!TraumaHudVisibility.showTraumaHealthBar(
                Config.SHOW_VANILLA_HEALTH.get(), ClientKnockdownState.downed())) {
            return;
        }

        int screenH = mc.getWindow().getGuiScaledHeight();

        float health = mc.player.getHealth();
        float maxHealth = mc.player.getMaxHealth();
        float healthRatio = HealthBarMath.ratio(health, maxHealth);
        int hp = Mth.ceil(health);
        int maxHp = Mth.ceil(maxHealth);
        int healthColor = healthRatio <= 0.25F
                ? 0xFFE04A3A
                : healthRatio <= 0.50F ? 0xFFF0A12A : 0xFFE7EEF0;

        int panelW = 164;
        int panelH = 27;
        int x = 10;
        int y = screenH - panelH - 10;

        // Battlefield-style: строгая плоская подложка, тонкий верхний маркер и без карточек/лейблов.
        graphics.fill(x, y, x + panelW, y + panelH, 0xB5090C0F);
        graphics.fill(x, y, x + panelW, y + 1, 0xFF465158);
        graphics.fill(x, y, x + 3, y + panelH, healthColor);

        int crossX = x + 9;
        int crossY = y + 9;
        graphics.fill(crossX + 3, crossY, crossX + 6, crossY + 9, 0xFF161B1E);
        graphics.fill(crossX, crossY + 3, crossX + 9, crossY + 6, 0xFF161B1E);
        graphics.fill(crossX + 3, crossY - 1, crossX + 6, crossY + 8, 0xFFE7EEF0);
        graphics.fill(crossX - 1, crossY + 2, crossX + 8, crossY + 5, 0xFFE7EEF0);

        TEXT_CACHE.update(hp, maxHp);
        String hpText = TEXT_CACHE.healthText();
        String maxHpText = TEXT_CACHE.maxHealthText();
        int textX = x + 26;
        graphics.drawString(mc.font, hpText, textX, y + 5, healthColor, true);
        graphics.drawString(mc.font, maxHpText, textX + mc.font.width(hpText), y + 6, 0xFF718087, false);

        int barX = x + 68;
        int barY = y + 9;
        int barW = 87;
        int barH = 8;
        int segments = 10;
        int gap = 2;
        int segmentW = (barW - gap * (segments - 1)) / segments;
        int filled = HealthBarMath.filledSegments(health, maxHealth, segments);
        for (int segment = 0; segment < segments; segment++) {
            int segmentX = barX + segment * (segmentW + gap);
            int color = segment < filled ? healthColor : 0xFF263036;
            graphics.fill(segmentX, barY, segmentX + segmentW, barY + barH, color);
            if (segment < filled) {
                graphics.fill(segmentX, barY, segmentX + segmentW, barY + 1, 0xFFFFFFFF);
            }
        }
    }
}
