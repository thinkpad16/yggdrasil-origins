package org.origins_yggdrasil.yggdrasil_origins.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.origins_yggdrasil.yggdrasil_origins.power.AttributeGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every server player's attribute map is watched for changes from the wrong thread. */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerAttributesMixin {

    @Inject(method = "<init>", at = @At("TAIL"), require = 0)
    private void yggdrasil$watchAttributes(CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (self.getAttributes() instanceof AttributeGuard.Watched watched) watched.yggdrasil$watch(self);
    }
}
