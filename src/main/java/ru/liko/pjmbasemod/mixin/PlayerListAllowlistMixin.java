package ru.liko.pjmbasemod.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.liko.pjmbasemod.common.allowlist.PlayerAllowlistMessages;
import ru.liko.pjmbasemod.common.allowlist.PlayerAllowlistService;

import java.net.SocketAddress;

/** Подменяет только whitelist-шаг ванильной login-проверки, сохраняя баны, IP-баны и лимит слотов. */
@Mixin(PlayerList.class)
public abstract class PlayerListAllowlistMixin {

    @Shadow
    @Final
    private MinecraftServer server;

    @Inject(
            method = "canPlayerLogin",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;isWhiteListed(Lcom/mojang/authlib/GameProfile;)Z"
            ),
            cancellable = true
    )
    private void pjm$enforceCustomAllowlist(SocketAddress address, GameProfile profile,
                                            CallbackInfoReturnable<Component> callback) {
        if (!PlayerAllowlistService.isAllowed(server, profile)) {
            callback.setReturnValue(PlayerAllowlistMessages.rejection());
        }
    }

    /** Ванильный {@code whitelist.json} не участвует в gate после нашей проверки. */
    @Redirect(
            method = "canPlayerLogin",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;isWhiteListed(Lcom/mojang/authlib/GameProfile;)Z"
            )
    )
    private boolean pjm$ignoreVanillaWhitelist(PlayerList playerList, GameProfile profile) {
        return true;
    }
}
