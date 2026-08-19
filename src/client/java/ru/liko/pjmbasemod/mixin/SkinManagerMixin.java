package ru.liko.pjmbasemod.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.SkinManager;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.customization.PlayerSkinClientCache;

/**
 * То же, что {@link AbstractClientPlayerMixin}, но для рендеров, которые берут скин не у
 * {@code AbstractClientPlayer}, а напрямую по {@link GameProfile}: регдоллы sable-player-ragdoll
 * ({@code RagdollPartBlockEntityRenderer}, {@code RagdollDollEntityRenderer}) и головы игроков.
 *
 * <p>Клиент-only миксин. {@code AbstractClientPlayer#getSkin()} сюда не заходит — он идёт через
 * {@code PlayerInfo} → {@code lookupInsecure}, поэтому оба миксина нужны.</p>
 */
@Mixin(SkinManager.class)
public abstract class SkinManagerMixin {

    @Inject(method = "getInsecureSkin", at = @At("RETURN"), cancellable = true)
    private void pjm_overrideInsecureSkin(GameProfile profile, CallbackInfoReturnable<PlayerSkin> cir) {
        String skin = PlayerSkinClientCache.get(profile.getId());
        if (skin == null || skin.isBlank()) return;

        ResourceLocation texture = ResourceLocation.tryBuild(Pjmbasemod.MODID, "textures/skins/" + skin + ".png");
        if (texture == null) return;

        PlayerSkin original = cir.getReturnValue();
        if (original == null) return;

        cir.setReturnValue(new PlayerSkin(
                texture,
                original.textureUrl(),
                original.capeTexture(),
                original.elytraTexture(),
                PlayerSkin.Model.WIDE,
                original.secure()));
    }
}
