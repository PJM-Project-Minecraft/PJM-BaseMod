package ru.liko.pjmbasemod.trauma.client.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import ru.liko.pjmbasemod.client.visual.ClientWarVisualState;
import ru.liko.pjmbasemod.common.hud.ImmersiveHealthEffectMath;
import ru.liko.pjmbasemod.common.hud.PostEffectLoadGuard;
import ru.liko.pjmbasemod.trauma.Config;
import ru.liko.pjmbasemod.trauma.Trauma;

/**
 * Battlefield-style обратная связь об уроне без постоянного захвата post-effect слота Minecraft.
 *
 * <p>Центр экрана остаётся чистым для прицеливания: вся тяжесть эффекта
 * живёт в красной виньетке и коротком направленном маркере.</p>
 */
@EventBusSubscriber(modid = Trauma.MODID, value = Dist.CLIENT)
public final class ImmersiveHealthOverlay {

    private static final ResourceLocation LAYER_ID = ResourceLocation.fromNamespaceAndPath(
            Trauma.MODID, "immersive_health_effects");
    private static final ResourceLocation VIGNETTE_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            Trauma.MODID, "textures/gui/immersive_health_vignette.png");
    private static final ResourceLocation DAMAGE_BLUR = ResourceLocation.fromNamespaceAndPath(
            Trauma.MODID, "shaders/post/hit_blur.json");
    private static final ResourceLocation WAR_GRADE = ResourceLocation.fromNamespaceAndPath(
            Trauma.MODID, "shaders/post/war_grade.json");
    private static final ResourceLocation WAR_DAMAGE_BLUR = ResourceLocation.fromNamespaceAndPath(
            Trauma.MODID, "shaders/post/war_hit_blur.json");
    private static final EffectTarget DAMAGE_BLUR_TARGET = new EffectTarget(
            PostEffectLoadGuard.Effect.DAMAGE_BLUR, DAMAGE_BLUR);
    private static final EffectTarget WAR_GRADE_TARGET = new EffectTarget(
            PostEffectLoadGuard.Effect.WAR_GRADE, WAR_GRADE);
    private static final EffectTarget WAR_DAMAGE_BLUR_TARGET = new EffectTarget(
            PostEffectLoadGuard.Effect.WAR_HIT_BLUR, WAR_DAMAGE_BLUR);
    private static final PostEffectLoadGuard EFFECT_LOAD_GUARD = new PostEffectLoadGuard();

    private static float lastHealth = -1f;
    private static float displayedVignette;
    private static float displayedCriticalPressure;
    private static float hitImpulse;
    private static boolean directionalHit;
    private static double damageSourceX;
    private static double damageSourceZ;
    private static int trackedPlayerId = Integer.MIN_VALUE;

    private ImmersiveHealthOverlay() {
    }

    public static void register(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CROSSHAIR, LAYER_ID, ImmersiveHealthOverlay::render);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isDeadOrDying() || !Config.ENABLE_IMMERSIVE_HEALTH_EFFECTS.get()) {
            reset(mc);
            return;
        }

        if (mc.player.getId() != trackedPlayerId) {
            reset(mc);
            trackedPlayerId = mc.player.getId();
        }

        float health = mc.player.getHealth();
        float maxHealth = mc.player.getMaxHealth();

        hitImpulse = Math.max(0f, hitImpulse - 0.095f);
        float newImpulse = ImmersiveHealthEffectMath.damageImpulse(lastHealth, health, maxHealth);
        if (newImpulse > 0f) {
            hitImpulse = Math.max(hitImpulse, newImpulse);
            captureDamageDirection(mc.player.getLastDamageSource());
        }

        float vignetteTarget = ImmersiveHealthEffectMath.lowHealthVignette(health, maxHealth);
        float criticalTarget = ImmersiveHealthEffectMath.criticalPressure(health, maxHealth);
        displayedVignette = ImmersiveHealthEffectMath.smoothTowards(
                displayedVignette, vignetteTarget, 0.22f, 0.055f);
        displayedCriticalPressure = ImmersiveHealthEffectMath.smoothTowards(
                displayedCriticalPressure, criticalTarget, 0.28f, 0.07f);
        updateDamageBlur(mc);
        lastHealth = health;
    }

    /** Minecraft даёт модам один post-effect слот, поэтому чужой NVG/thermal не вытесняем. */
    private static void updateDamageBlur(Minecraft mc) {
        PostChain current = mc.gameRenderer.currentEffect();
        boolean wantsBlur = Config.ENABLE_DAMAGE_BLUR.get() && hitImpulse > 0.035f;
        EffectTarget desired = wantsBlur
                ? (ClientWarVisualState.enabled() ? WAR_DAMAGE_BLUR_TARGET : DAMAGE_BLUR_TARGET)
                : (ClientWarVisualState.enabled() ? WAR_GRADE_TARGET : null);
        if (desired == null) {
            if (isOwnEffect(current)) mc.gameRenderer.shutdownEffect();
            return;
        }

        if (!EFFECT_LOAD_GUARD.shouldAttempt(desired.effect())) return;
        if (current == null || (isOwnEffect(current) && !desired.name().equals(current.getName()))) {
            try {
                mc.gameRenderer.loadEffect(desired.location());
            } catch (RuntimeException ignored) {
                EFFECT_LOAD_GUARD.recordFailure(desired.effect());
                return;
            }

            PostChain loaded = mc.gameRenderer.currentEffect();
            if (loaded == null || !desired.name().equals(loaded.getName())) {
                EFFECT_LOAD_GUARD.recordFailure(desired.effect());
            }
        }
    }

    private static boolean isOwnEffect(PostChain chain) {
        if (chain == null) return false;
        String name = chain.getName();
        return DAMAGE_BLUR.toString().equals(name)
                || WAR_GRADE.toString().equals(name)
                || WAR_DAMAGE_BLUR.toString().equals(name);
    }

    public static void resetPresentation() {
        reset(Minecraft.getInstance());
    }

    public static void onResourceReload() {
        Minecraft mc = Minecraft.getInstance();
        EFFECT_LOAD_GUARD.onResourcesReloaded();
        if (isOwnEffect(mc.gameRenderer.currentEffect())) {
            mc.gameRenderer.shutdownEffect();
        }
    }

    private static void captureDamageDirection(DamageSource source) {
        directionalHit = false;
        if (source == null) return;

        Vec3 sourcePosition = source.getSourcePosition();
        if (sourcePosition == null && source.getEntity() != null) {
            sourcePosition = source.getEntity().position();
        }
        if (sourcePosition == null) return;

        damageSourceX = sourcePosition.x;
        damageSourceZ = sourcePosition.z;
        directionalHit = true;
    }

    private static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !Config.ENABLE_IMMERSIVE_HEALTH_EFFECTS.get()) return;

        float configuredIntensity = Config.DAMAGE_EFFECT_INTENSITY.get().floatValue();
        long sinceHeartbeat = ModOverlays.lastHeartbeatTime == 0L
                ? Long.MAX_VALUE
                : System.currentTimeMillis() - ModOverlays.lastHeartbeatTime;
        float heartbeatPulse = 1f + (ImmersiveHealthEffectMath.heartbeatPulse(sinceHeartbeat) - 1f)
                * displayedCriticalPressure;

        float vignetteStrength = Math.min(1f,
                displayedVignette * heartbeatPulse * 0.78f + hitImpulse * 0.48f);
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();

        if (vignetteStrength > 0.005f) {
            renderVignette(graphics, width, height, vignetteStrength * configuredIntensity);
        }
        if (hitImpulse > 0.02f) {
            if (directionalHit) {
                float angle = ImmersiveHealthEffectMath.relativeDamageAngleDegrees(
                        mc.player.getYRot(), mc.player.getX(), mc.player.getZ(), damageSourceX, damageSourceZ);
                renderDirectionalMarker(graphics, width, height, angle, hitImpulse * configuredIntensity);
            }
        }
    }

    private static void renderVignette(GuiGraphics graphics, int width, int height, float strength) {
        float alpha = Math.min(0.64f, strength);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 0.055f, 0.025f, alpha);
        graphics.blit(VIGNETTE_TEXTURE, 0, 0, 0f, 0f, width, height, width, height);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
    }

    /**
     * Два разорванных штриха образуют угловой маркер: он читается боковым
     * зрением и не перекрывает прицел, как в Battlefield 3/4.
     */
    private static void renderDirectionalMarker(GuiGraphics graphics, int width, int height,
                                                 float angleDegrees, float strength) {
        int alpha = Math.min(230, Math.max(0, Math.round(strength * 220f)));
        if (alpha <= 3) return;

        int color = alpha << 24 | 0xC43B2E;
        int softColor = Math.max(0, alpha / 2) << 24 | 0x791B16;
        int radius = Math.max(42, Math.round(Math.min(width, height) * 0.29f));
        int halfWidth = Math.max(28, Math.round(Math.min(width, height) * 0.065f));

        graphics.pose().pushPose();
        graphics.pose().translate(width / 2f, height / 2f, 0f);
        graphics.pose().mulPose(Axis.ZP.rotationDegrees(angleDegrees));
        graphics.pose().translate(0f, -radius, 0f);

        graphics.fill(-halfWidth, -2, -7, 1, color);
        graphics.fill(7, -2, halfWidth, 1, color);
        graphics.fill(-halfWidth + 8, 2, -7, 4, softColor);
        graphics.fill(7, 2, halfWidth - 8, 4, softColor);
        graphics.pose().popPose();
    }

    private static void reset(Minecraft mc) {
        if (isOwnEffect(mc.gameRenderer.currentEffect())) {
            mc.gameRenderer.shutdownEffect();
        }
        lastHealth = -1f;
        displayedVignette = 0f;
        displayedCriticalPressure = 0f;
        hitImpulse = 0f;
        directionalHit = false;
        trackedPlayerId = Integer.MIN_VALUE;
    }

    private record EffectTarget(PostEffectLoadGuard.Effect effect, ResourceLocation location, String name) {
        private EffectTarget(PostEffectLoadGuard.Effect effect, ResourceLocation location) {
            this(effect, location, location.toString());
        }
    }
}
